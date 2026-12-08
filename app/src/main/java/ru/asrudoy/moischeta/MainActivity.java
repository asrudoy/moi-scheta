package ru.asrudoy.moischeta;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.Updater;

/** Главный экран: карточки кабинетов с балансом и сроком. */
public class MainActivity extends Activity {

    /** При открытии обновляем, если последняя попытка была давно. */
    private static final long AUTO_REFRESH_MS = 15 * 60 * 1000L;

    private Store store;
    private LinearLayout list;
    private Button refreshBtn;
    private final Set<String> refreshing = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private boolean firstRender = true;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.px(this, 16);
        root.setPadding(p, p, p, 0);

        LinearLayout top = Ui.row(this);
        TextView title = Ui.bold(Ui.text(this, getString(R.string.app_name), 26, Ui.TEXT));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        refreshBtn = Ui.button(this, "Обновить");
        refreshBtn.setOnClickListener(v -> refreshAll(true));
        top.addView(refreshBtn);
        Button add = Ui.button(this, "+ Добавить");
        add.setOnClickListener(v -> startActivity(new Intent(this, AccountActivity.class)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.leftMargin = Ui.px(this, 10);
        top.addView(add, alp);
        root.addView(top);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.px(this, 12), 0, Ui.px(this, 16));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        refreshAll(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    private void refreshAll(boolean force) {
        long now = System.currentTimeMillis();
        for (Account a : store.load()) {
            if (refreshing.contains(a.id) || !a.hasRules()) continue;
            if (!force && now - a.attemptAt < AUTO_REFRESH_MS) continue;
            refreshing.add(a.id);
            final Account work = a.copy();
            pool.execute(() -> {
                Updater.update(work, System.currentTimeMillis(), SimpleDate.today());
                main.post(() -> {
                    store.putState(work);
                    refreshing.remove(work.id);
                    render();
                });
            });
        }
        render();
    }

    private void render() {
        List<Account> accounts = store.load();
        View focused = getCurrentFocus();
        Object focusTag = focused == null ? null : focused.getTag();
        list.removeAllViews();
        refreshBtn.setText(refreshing.isEmpty() ? "Обновить" : "Обновление…");

        if (accounts.isEmpty()) {
            TextView t = Ui.text(this, "Кабинетов пока нет.\n\nНажмите «+ Добавить», введите адрес личного кабинета, "
                    + "логин и пароль, а затем покажите, где на странице баланс.", 18, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.px(this, 48), 0, 0);
            list.addView(t);
            return;
        }

        int cols = getResources().getConfiguration().screenWidthDp >= 720 ? 2 : 1;
        SimpleDate today = SimpleDate.today();
        LinearLayout row = null;
        View firstCard = null;
        for (int i = 0; i < accounts.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                list.addView(row, Ui.lp(-1, -2, i == 0 ? 0 : Ui.px(this, 12)));
            }
            View card = card(accounts.get(i), today);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % cols > 0) cp.leftMargin = Ui.px(this, 12);
            row.addView(card, cp);
            if (firstCard == null) firstCard = card;
            if (focusTag != null && focusTag.equals(card.getTag())) card.requestFocus();
        }
        // пустое место в последнем ряду, чтобы карточка не растягивалась на всю ширину
        if (row != null && accounts.size() % cols != 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (firstRender && firstCard != null) {
            firstCard.requestFocus();
            firstRender = false;
        }
    }

    private View card(Account a, SimpleDate today) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, 16);
        c.setPadding(p, p, p, p);
        c.setFocusable(true);
        c.setClickable(true);
        c.setTag(a.id);
        int bg = Ui.levelColor(a.level(today));
        c.setBackground(Ui.focusable(this, bg, bg, 14));
        c.setOnClickListener(v -> {
            Intent i = new Intent(this, AccountActivity.class);
            i.putExtra(AccountActivity.EXTRA_ID, a.id);
            startActivity(i);
        });

        c.addView(Ui.text(this, a.displayName(), 18, Ui.TEXT));

        String big = a.balance != null ? Ui.money(a.balance) : a.hasRules() ? "—" : "не настроено";
        TextView bal = Ui.bold(Ui.text(this, big, a.balance != null ? 40 : 26, Ui.TEXT));
        c.addView(bal, Ui.lp(-2, -2, Ui.px(this, 4)));

        String until = Ui.untilLine(a, today);
        if (!until.isEmpty()) c.addView(Ui.text(this, until, 19, Ui.TEXT), Ui.lp(-2, -2, Ui.px(this, 2)));

        String status;
        if (refreshing.contains(a.id)) {
            status = "обновление…";
        } else if (!a.hasRules()) {
            status = "Нажмите, чтобы указать, где на странице баланс";
        } else if (a.error != null) {
            status = "⚠ " + a.error + (a.updatedAt > 0 ? "\nне обновлялось с " + Ui.time(a.updatedAt) : "");
        } else if (a.updatedAt > 0) {
            status = "обновлено " + Ui.time(a.updatedAt);
        } else {
            status = "";
        }
        if (!status.isEmpty()) {
            TextView st = Ui.text(this, status, 14, a.error != null ? Ui.ACCENT : Ui.MUTED);
            st.setMaxLines(4);
            st.setEllipsize(TextUtils.TruncateAt.END);
            c.addView(st, Ui.lp(-2, -2, Ui.px(this, 8)));
        }
        return c;
    }
}
