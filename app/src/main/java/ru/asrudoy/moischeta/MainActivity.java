package ru.asrudoy.moischeta;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.Toast;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.Updater;
import ru.asrudoy.moischeta.core.Weather;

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
    private Prefs prefs;
    private TextView clock, date, weatherNow, weatherMore;
    private LinearLayout weatherBox;
    private boolean weatherLoading;
    private static final long WEATHER_MS = 60 * 60 * 1000L;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            main.postDelayed(this, 10000);
        }
    };
    private final Runnable weatherTick = new Runnable() {
        @Override
        public void run() {
            loadWeather(false);
            main.postDelayed(this, 10 * 60 * 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        prefs = new Prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        int p = Ui.px(this, 16);
        root.setPadding(p, p, p, 0);

        root.addView(buildHeader());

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
        Button more = Ui.button(this, "Ещё…");
        more.setOnClickListener(v -> showMenu());
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-2, -2);
        mlp.leftMargin = Ui.px(this, 10);
        top.addView(more, mlp);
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
        main.post(tick);
        main.post(weatherTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(tick);
        main.removeCallbacks(weatherTick);
    }

    // ---------- часы и погода ----------

    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= 720;
    }

    private View buildHeader() {
        LinearLayout h = Ui.row(this);
        h.setPadding(0, 0, 0, Ui.px(this, 12));
        boolean wide = wide();
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        clock = Ui.bold(Ui.text(this, "", 64, Ui.TEXT));
        clock.setIncludeFontPadding(false);
        date = Ui.text(this, "", 20, Ui.MUTED);
        left.addView(clock);
        left.addView(date);
        left.setVisibility(wide ? View.VISIBLE : View.GONE); // на телефоне часы и так есть
        h.addView(left, new LinearLayout.LayoutParams(0, -2, 1));

        weatherBox = new LinearLayout(this);
        weatherBox.setOrientation(LinearLayout.VERTICAL);
        weatherBox.setGravity(wide ? Gravity.END : Gravity.START);
        weatherNow = Ui.bold(Ui.text(this, "", wide ? 44 : 28, Ui.TEXT));
        weatherNow.setGravity(wide ? Gravity.END : Gravity.START);
        weatherMore = Ui.text(this, "", wide ? 18 : 15, Ui.MUTED);
        weatherMore.setGravity(wide ? Gravity.END : Gravity.START);
        weatherBox.addView(weatherNow);
        weatherBox.addView(weatherMore);
        h.addView(weatherBox, wide ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1));
        return h;
    }

    private void updateClock() {
        java.util.Date now = new java.util.Date();
        clock.setText(android.text.format.DateFormat.getTimeFormat(this).format(now));
        String d = new java.text.SimpleDateFormat("EEEE, d MMMM", new java.util.Locale("ru")).format(now);
        date.setText(d);
        showWeather();
    }

    private void showWeather() {
        Weather.City city = prefs.city();
        Weather.Forecast f = city == null ? null : prefs.forecast();
        if (city == null) {
            weatherBox.setVisibility(View.GONE);
            return;
        }
        weatherBox.setVisibility(View.VISIBLE);
        if (f == null) {
            weatherNow.setText("");
            weatherMore.setText(weatherLoading ? "Погода: загрузка…" : "Погода: нет данных");
            return;
        }
        weatherNow.setText(Weather.temp(f.temp) + "  " + Weather.icon(f.code, f.day));
        StringBuilder b = new StringBuilder(city.name);
        String desc = Weather.describe(f.code);
        if (!desc.isEmpty()) b.append(" · ").append(desc);
        if (f.hasTomorrow) {
            b.append("\nзавтра ").append(Weather.temp(f.tomorrowMin)).append("…").append(Weather.temp(f.tomorrowMax))
                    .append(" ").append(Weather.icon(f.tomorrowCode, true));
        }
        if (System.currentTimeMillis() - f.fetchedAt > 3 * WEATHER_MS) b.append("\nданные от ").append(Ui.time(f.fetchedAt));
        weatherMore.setText(b.toString());
    }

    private void loadWeather(boolean force) {
        Weather.City city = prefs.city();
        if (city == null || weatherLoading) return;
        Weather.Forecast old = prefs.forecast();
        if (!force && old != null && System.currentTimeMillis() - old.fetchedAt < WEATHER_MS) return;
        weatherLoading = true;
        showWeather();
        pool.execute(() -> {
            Weather.Forecast f = null;
            try {
                f = Weather.fetch(city.lat, city.lon);
            } catch (Exception ignored) {
                // покажем прошлые данные, попробуем позже
            }
            final Weather.Forecast res = f;
            main.post(() -> {
                weatherLoading = false;
                if (res != null && city.name.equals(prefs.city() == null ? "" : prefs.city().name)) prefs.setForecast(res);
                showWeather();
            });
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
    }

    private void showMenu() {
        String[] items = {"Настроить с телефона (QR-код)", "Погода: выбрать город",
                "Передать кабинеты на другое устройство", "Получить кабинеты с другого устройства",
                "Удалить все кабинеты"};
        new AlertDialog.Builder(this)
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        startActivity(new Intent(this, SetupActivity.class));
                    } else if (w == 1) {
                        startActivity(new Intent(this, CityActivity.class));
                    } else if (w == 2 || w == 3) {
                        Intent i = new Intent(this, TransferActivity.class);
                        i.putExtra(TransferActivity.EXTRA_MODE, w == 2 ? TransferActivity.MODE_SEND : TransferActivity.MODE_RECEIVE);
                        startActivity(i);
                    } else {
                        confirmClear();
                    }
                })
                .show();
    }

    private void confirmClear() {
        int n = store.load().size();
        if (n == 0) {
            Toast.makeText(this, "Кабинетов нет", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage("Удалить все кабинеты (" + n + ") с этого устройства вместе с паролями? Отменить это нельзя.")
                .setPositiveButton("Удалить всё", (d, w) -> {
                    store.clear();
                    render();
                })
                .setNegativeButton("Отмена", null)
                .show();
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
                    + "логин и пароль, а затем покажите, где на странице баланс.\n\n"
                    + "На телевизоре удобнее настроить с телефона: «Ещё…» → «Настроить с телефона (QR-код)». "
                    + "Или перенесите готовые кабинеты: «Ещё…» → «Получить кабинеты с другого устройства».",
                    18, Ui.MUTED);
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
        int ring = Ui.px(this, 3); // место для рамки фокуса
        c.setPadding(ring, ring, ring, ring);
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

        // шапка с названием
        TextView head = Ui.bold(Ui.text(this, a.displayName(), 20, 0xFFFFFFFF));
        int hp = Ui.px(this, 14);
        head.setPadding(hp, Ui.px(this, 9), hp, Ui.px(this, 9));
        head.setSingleLine(true);
        head.setEllipsize(TextUtils.TruncateAt.END);
        head.setBackground(Ui.topRounded(this, Ui.headerColor(a), 12));
        c.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, 14);
        body.setPadding(p, Ui.px(this, 8), p, p);
        c.addView(body, new LinearLayout.LayoutParams(-1, -2));
        View card = c;
        c = body;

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
        return card;
    }
}
