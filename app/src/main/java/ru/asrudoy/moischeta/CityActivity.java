package ru.asrudoy.moischeta;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Weather;

/** Выбор города для погоды прямо на устройстве (на ТВ удобнее с телефона, но можно и здесь). */
public class CityActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Prefs prefs;
    private LinearLayout results;
    private EditText query;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, 20);
        col.setPadding(p, p, p, p);
        int maxW = Math.min(Ui.px(this, 640), getResources().getDisplayMetrics().widthPixels);
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        scroll.addView(outer, new ViewGroup.LayoutParams(-1, -2));
        setContentView(scroll);

        col.addView(Ui.bold(Ui.text(this, "Погода", 24, Ui.TEXT)));
        Weather.City c = prefs.city();
        col.addView(Ui.text(this, c == null ? "Город не выбран — погода не показывается." : "Сейчас: " + c.title(),
                17, Ui.MUTED), Ui.lp(-1, -2, Ui.px(this, 8)));

        col.addView(Ui.text(this, "Найти город", 15, Ui.MUTED), Ui.lp(-2, -2, Ui.px(this, 20)));
        LinearLayout row = Ui.row(this);
        query = Ui.field(this, "например, Алчевск", Ui.TYPE_TEXT);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                search();
                return true;
            }
            return false;
        });
        row.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
        Button find = Ui.button(this, "Найти");
        find.setOnClickListener(v -> search());
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
        flp.leftMargin = Ui.px(this, 8);
        row.addView(find, flp);
        col.addView(row, Ui.lp(-1, -2, Ui.px(this, 4)));

        results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        col.addView(results, Ui.lp(-1, -2, Ui.px(this, 8)));

        if (c != null) {
            Button off = Ui.button(this, "Не показывать погоду");
            off.setOnClickListener(v -> {
                prefs.setCity(null);
                finish();
            });
            col.addView(off, Ui.lp(-2, -2, Ui.px(this, 24)));
        }
        col.addView(Ui.text(this, "Данные о погоде: Open-Meteo (open-meteo.com)", 13, Ui.MUTED),
                Ui.lp(-2, -2, Ui.px(this, 24)));
        query.requestFocus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
    }

    private void search() {
        String q = query.getText().toString().trim();
        if (q.length() < 2) return;
        results.removeAllViews();
        results.addView(Ui.text(this, "Поиск…", 16, Ui.TEXT));
        worker.execute(() -> {
            List<Weather.City> list;
            String err = null;
            try {
                list = Weather.search(q);
            } catch (Exception e) {
                list = null;
                err = "Не удалось найти: нет интернета или сервис недоступен";
            }
            final List<Weather.City> found = list;
            final String error = err;
            main.post(() -> show(found, error));
        });
    }

    private void show(List<Weather.City> list, String error) {
        if (isFinishing()) return;
        results.removeAllViews();
        if (list == null || list.isEmpty()) {
            results.addView(Ui.text(this, error != null ? error : "Ничего не найдено", 16, Ui.MUTED));
            return;
        }
        for (Weather.City c : list) {
            Button b = Ui.button(this, c.title());
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> {
                prefs.setCity(c);
                Toast.makeText(this, "Город: " + c.name, Toast.LENGTH_SHORT).show();
                finish();
            });
            results.addView(b, Ui.lp(-1, -2, Ui.px(this, 6)));
        }
        results.getChildAt(0).requestFocus();
    }
}
