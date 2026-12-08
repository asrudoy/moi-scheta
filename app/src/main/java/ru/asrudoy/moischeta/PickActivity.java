package ru.asrudoy.moischeta;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.Extractor;
import ru.asrudoy.moischeta.core.Fetcher;
import ru.asrudoy.moischeta.core.HttpSession;
import ru.asrudoy.moischeta.core.Snapshot;
import ru.asrudoy.moischeta.core.TextScanner;
import ru.asrudoy.moischeta.core.ValueRule;

/**
 * Снимок страницы кабинета: приложение входит само, показывает страницу с подсвеченными числами
 * и датами, пользователь нажимает на нужное. Ссылки внутри кабинета открываются тут же.
 */
public class PickActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Account draft;
    private Fetcher fetcher;
    private WebView web;
    private TextView info;
    private Extractor.Page current;
    private final List<String> history = new ArrayList<>();
    private boolean loading;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        draft = AccountActivity.draft;
        if (draft == null) {
            finish();
            return;
        }
        fetcher = new Fetcher(draft.url, draft.login, draft.password);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);

        LinearLayout bar = Ui.row(this);
        int p = Ui.px(this, 8);
        bar.setPadding(p, p, p, p);
        Button back = Ui.button(this, "← Назад");
        back.setOnClickListener(v -> goBack());
        bar.addView(back);
        info = Ui.text(this, "Вход в кабинет…", 15, Ui.TEXT);
        info.setPadding(Ui.px(this, 12), 0, Ui.px(this, 12), 0);
        info.setMaxLines(3);
        bar.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        Button done = Ui.button(this, "Готово");
        done.setOnClickListener(v -> finish());
        bar.addView(done);
        root.addView(bar);

        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); // только для нашего скрипта нажатий: скрипты сайта из снимка удалены
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSaveFormData(false);
        web.addJavascriptInterface(new Bridge(), "MS");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) open(url, true);
                return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        open(null, true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
        if (web != null) web.destroy();
    }

    /** url == null — стартовая страница после входа. */
    private void open(String url, boolean push) {
        if (loading) return;
        loading = true;
        info.setText(url == null ? "Вход в кабинет…" : "Открываю " + url);
        worker.execute(() -> {
            try {
                HttpSession.Page hp = url == null ? fetcher.openEntry() : fetcher.open(url);
                Extractor.Page page = new Extractor.Page(hp.doc, hp.url);
                String html = Snapshot.build(page);
                main.post(() -> shown(page, html, push));
            } catch (Fetcher.FetchException e) {
                main.post(() -> failed(e.getMessage(), url == null));
            } catch (RuntimeException e) {
                main.post(() -> failed("Не удалось разобрать страницу: " + e, url == null));
            }
        });
    }

    private void shown(Extractor.Page page, String html, boolean push) {
        if (isFinishing()) return;
        loading = false;
        current = page;
        if (push) history.add(page.url);
        web.loadDataWithBaseURL(page.url, html, "text/html", "UTF-8", null);
        web.requestFocus();
        updateInfo();
    }

    private void failed(String msg, boolean fatal) {
        if (isFinishing()) return;
        loading = false;
        new AlertDialog.Builder(this)
                .setTitle("Не получилось")
                .setMessage(msg)
                .setPositiveButton("OK", (d, w) -> {
                    if (fatal) finish();
                })
                .setCancelable(!fatal)
                .show();
        updateInfo();
    }

    private void updateInfo() {
        if (current == null) return;
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < 4; r++) {
            if (draft.rule(r) == null) continue;
            b.append(b.length() == 0 ? "Выбрано: " : ", ").append(Ui.roleName(r));
        }
        String hint = current.matches.isEmpty()
                ? "На этой странице нет чисел. Перейдите по ссылке в нужный раздел."
                : "Нажмите на подсвеченное значение (жёлтые — числа, голубые — даты).";
        info.setText(b.length() == 0 ? hint : b + ". " + hint);
    }

    private void goBack() {
        if (history.size() > 1 && !loading) {
            history.remove(history.size() - 1);
            open(history.get(history.size() - 1), false);
        } else {
            finish();
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    public final class Bridge {
        @JavascriptInterface
        public void pick(String index) {
            main.post(() -> onPick(index));
        }
    }

    private void onPick(String index) {
        if (current == null || isFinishing()) return;
        int i;
        try {
            i = Integer.parseInt(index);
        } catch (NumberFormatException e) {
            return;
        }
        if (i < 0 || i >= current.matches.size()) return;
        final Extractor.Page page = current;
        final TextScanner.Match m = page.matches.get(i);
        final int[] roles = m.kind == TextScanner.DATE
                ? new int[]{Account.ROLE_UNTIL, Account.ROLE_CHARGE}
                : new int[]{Account.ROLE_BALANCE, Account.ROLE_FEE};
        String[] names = m.kind == TextScanner.DATE
                ? new String[]{"Оплачено до (срок)", "Дата следующего списания"}
                : new String[]{"Баланс", "Абонплата в месяц"};
        new AlertDialog.Builder(this)
                .setTitle("«" + m.text.trim() + "» — это…")
                .setItems(names, (d, w) -> confirm(page, m, roles[w]))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void confirm(Extractor.Page page, TextScanner.Match m, int role) {
        ValueRule rule = Extractor.buildRule(page, m);
        TextScanner.Match check = Extractor.find(page, rule);
        StringBuilder msg = new StringBuilder();
        msg.append(Ui.roleName(role)).append(": ").append(m.text.trim());
        if (!rule.label.isEmpty()) msg.append("\nПодпись рядом: «").append(rule.label).append("»");
        if (check != m) {
            msg.append("\n\nВнимание: при обновлении по этой подписи найдётся «")
                    .append(check == null ? "ничего" : check.text.trim())
                    .append("». Попробуйте выбрать значение в другом месте страницы.");
        }
        new AlertDialog.Builder(this)
                .setMessage(msg.toString())
                .setPositiveButton("Запомнить", (d, w) -> {
                    draft.setRule(role, rule);
                    Toast.makeText(this, "Запомнено: " + Ui.roleName(role), Toast.LENGTH_SHORT).show();
                    updateInfo();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
