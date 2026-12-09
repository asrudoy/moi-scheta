package ru.asrudoy.moischeta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

import ru.asrudoy.moischeta.core.Account;

/** Главный экран: часы и погода, карточки кабинетов с балансом и сроком. */
public class MainActivity extends Activity {

    /** При открытии обновляем, если последняя попытка была давно. */
    private static final long AUTO_REFRESH_MS = 15 * 60 * 1000L;

    private Store store;
    private Prefs prefs;
    private Header header;
    private LinearLayout list;
    private Button refreshBtn;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean firstRender = true;
    private long lastInteraction;

    private final Runnable onChange = this::render;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            header.update();
            WeatherLoader.loadIfStale(MainActivity.this, header::update);
            checkSaver();
            main.postDelayed(this, 10000);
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

        boolean wide = wide();
        // на телефоне часы и погода мельче, на ТВ и в горизонтальном положении — крупно
        header = new Header(this, true, wide ? 1f : 0.6f);
        header.view.setPadding(0, 0, 0, Ui.px(this, wide ? 12 : 8));
        root.addView(header.view);

        TextView title = Ui.bold(Ui.text(this, getString(R.string.app_name), wide ? 26 : 22, Ui.TEXT));
        refreshBtn = Ui.button(this, "Обновить");
        refreshBtn.setOnClickListener(v -> Refresher.refresh(this, 0));
        Button add = Ui.button(this, "+ Добавить");
        add.setOnClickListener(v -> startActivity(new Intent(this, AccountActivity.class)));
        Button more = Ui.button(this, "Ещё…");
        more.setOnClickListener(v -> showMenu());
        if (wide) {
            // всё в одну строку
            LinearLayout top = Ui.row(this);
            top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(refreshBtn);
            top.addView(add, gapLeft());
            top.addView(more, gapLeft());
            root.addView(top);
        } else {
            // узкий экран: название отдельной строкой, кнопки под ним поровну
            root.addView(title);
            LinearLayout buttons = Ui.row(this);
            buttons.addView(refreshBtn, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.leftMargin = Ui.px(this, 8);
            buttons.addView(add, lp);
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, -2, 1);
            lp2.leftMargin = Ui.px(this, 8);
            buttons.addView(more, lp2);
            root.addView(buttons, Ui.lp(-1, -2, Ui.px(this, 8)));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.px(this, 12), 0, Ui.px(this, 16));
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(root);
        UpdateJob.schedule(this);
    }

    private LinearLayout.LayoutParams gapLeft() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.px(this, 10);
        return lp;
    }

    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= 720;
    }

    @Override
    protected void onResume() {
        super.onResume();
        lastInteraction = System.currentTimeMillis();
        Refresher.listen(onChange);
        render();
        Refresher.refresh(this, AUTO_REFRESH_MS);
        main.post(tick);
        askNotificationsOnce();
    }

    // ---------- уведомления ----------

    private static final String[] AGGRESSIVE = {"xiaomi", "redmi", "poco", "huawei", "honor", "oppo", "realme",
            "vivo", "oneplus", "meizu", "tecno", "infinix", "itel", "asus", "samsung"};

    private android.content.SharedPreferences flags() {
        return getSharedPreferences("flags", MODE_PRIVATE);
    }

    /** На телефоне, когда появился первый кабинет: один раз спросить разрешение и подсказать про батарею. */
    private void askNotificationsOnce() {
        if (Notifier.isTv(this) || store.load().isEmpty()) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 && !Notifier.permitted(this) && !flags().getBoolean("asked_perm", false)) {
            flags().edit().putBoolean("asked_perm", true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            return;
        }
        if (!flags().getBoolean("battery_hint", false) && Notifier.enabled(this) && needsBatteryHint()) {
            flags().edit().putBoolean("battery_hint", true).apply();
            batteryHint();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (!Notifier.permitted(this)) {
            Toast.makeText(this, "Без разрешения уведомления о балансе не придут. Включить можно в «Ещё…» → «Настройки…» → «Уведомления…»",
                    Toast.LENGTH_LONG).show();
        }
    }

    private static boolean needsBatteryHint() {
        String m = (android.os.Build.MANUFACTURER + " " + android.os.Build.BRAND).toLowerCase(java.util.Locale.ROOT);
        for (String a : AGGRESSIVE) if (m.contains(a)) return true;
        return false;
    }

    private void batteryHint() {
        new AlertDialog.Builder(this)
                .setTitle("Проверка в фоне")
                .setMessage("Раз в день приложение само проверяет баланс и присылает уведомление, когда деньги заканчиваются.\n\n"
                        + "Телефоны " + android.os.Build.MANUFACTURER + " часто выключают такие проверки ради экономии батареи. "
                        + "Чтобы уведомления приходили, откройте: Батарея (или Контроль активности) → «Без ограничений».")
                .setPositiveButton("Открыть настройки", (d, w) -> openAppSettings())
                .setNegativeButton("Позже", null)
                .show();
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Откройте настройки приложения «Мои счета» вручную", Toast.LENGTH_LONG).show();
        }
    }

    private void notificationsMenu() {
        boolean on = Notifier.enabled(this);
        String[] items = {
                (on ? "● " : "○ ") + "Уведомления включены",
                (!on ? "● " : "○ ") + "Уведомления выключены",
                "Показать пример уведомления",
                "Батарея: разрешить работу в фоне…",
                "Проверить кабинеты сейчас"};
        new AlertDialog.Builder(this)
                .setTitle("Уведомления")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0:
                        case 1:
                            Notifier.setEnabled(this, w == 0);
                            if (w == 0 && android.os.Build.VERSION.SDK_INT >= 33 && !Notifier.permitted(this)) {
                                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                            }
                            break;
                        case 2:
                            if (!Notifier.permitted(this)) {
                                if (android.os.Build.VERSION.SDK_INT >= 33) {
                                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                                }
                                break;
                            }
                            Notifier.show(this, 999, "Пример: Интернет дома — осталось 3 дня",
                                    "Баланс 120 ₽, оплачено до " + ru.asrudoy.moischeta.core.SimpleDate.today().plusDays(3).format());
                            break;
                        case 3:
                            batteryHint();
                            break;
                        default:
                            Toast.makeText(this, "Проверяю кабинеты…", Toast.LENGTH_SHORT).show();
                            Runnable[] once = new Runnable[1];
                            once[0] = () -> {
                                if (Refresher.anyRunning()) return;
                                Refresher.unlisten(once[0]);
                                Notifier.checkAll(this);
                            };
                            Refresher.listen(once[0]);
                            Refresher.refresh(this, 0);
                    }
                })
                .show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        Refresher.unlisten(onChange);
        main.removeCallbacks(tick);
    }

    // ---------- заставка ----------

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        lastInteraction = System.currentTimeMillis();
    }

    private void checkSaver() {
        int min = prefs.saverMinutes(wide());
        if (min <= 0 || store.load().isEmpty()) return;
        if (System.currentTimeMillis() - lastInteraction >= min * 60_000L) {
            lastInteraction = System.currentTimeMillis();
            startActivity(new Intent(this, ScreensaverActivity.class));
        }
    }

    private void saverMenu() {
        int cur = prefs.saverMinutes(wide());
        int[] values = {0, 5, 10, 15, 30, 60};
        String[] items = new String[values.length + 2];
        items[0] = "Показать заставку сейчас";
        for (int i = 0; i < values.length; i++) {
            String v = values[i] == 0 ? "Не включать сама" : "Включать через " + values[i] + " мин";
            items[i + 1] = (values[i] == cur ? "● " : "○ ") + v;
        }
        items[items.length - 1] = "Системная заставка телевизора…";
        new AlertDialog.Builder(this)
                .setTitle("Заставка")
                .setItems(items, (d, w) -> {
                    if (w == 0) {
                        startActivity(new Intent(this, ScreensaverActivity.class));
                    } else if (w == items.length - 1) {
                        systemSaverHelp();
                    } else {
                        prefs.setSaverMinutes(values[w - 1]);
                        Toast.makeText(this, values[w - 1] == 0 ? "Заставка сама не включается"
                                : "Заставка через " + values[w - 1] + " мин без нажатий", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private void systemSaverHelp() {
        String adb = "adb shell settings put secure screensaver_components " + getPackageName() + "/.MoiDream";
        new AlertDialog.Builder(this)
                .setTitle("Системная заставка")
                .setMessage("«Мои счета» можно сделать заставкой самого телевизора: она включится, даже если приложение закрыто.\n\n"
                        + "Обычно это: Настройки → Устройство (или Экран) → Заставка → «Мои счета».\n\n"
                        + "На Google TV выбора заставки в меню нет — её включают один раз с компьютера командой:\n"
                        + adb + "\n\nЗаставка не управляется пультом: любая кнопка её закрывает.")
                .setPositiveButton("Открыть настройки", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_DREAM_SETTINGS));
                    } catch (RuntimeException e) {
                        Toast.makeText(this, "На этом устройстве нет настроек заставки — используйте команду adb",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    // ---------- меню ----------

    private void showMenu() {
        String[] items = {"Настройки…", "Настроить с телефона (QR-код)",
                "Передать кабинеты на другое устройство", "Получить кабинеты с другого устройства",
                "Удалить все кабинеты"};
        new AlertDialog.Builder(this)
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0:
                            settingsMenu();
                            break;
                        case 1:
                            startActivity(new Intent(this, SetupActivity.class));
                            break;
                        case 2:
                        case 3:
                            Intent i = new Intent(this, TransferActivity.class);
                            i.putExtra(TransferActivity.EXTRA_MODE, w == 2 ? TransferActivity.MODE_SEND : TransferActivity.MODE_RECEIVE);
                            startActivity(i);
                            break;
                        default:
                            confirmClear();
                    }
                })
                .show();
    }

    /** Настройки показа и работы приложения на этом устройстве. */
    private void settingsMenu() {
        boolean round = prefs.roundMoney();
        String[] items = {
                (round ? "☑ " : "☐ ") + "Округлять баланс до рублей (1 968 ₽ вместо 1 967,83 ₽)",
                "Погода: выбрать город…",
                "Заставка…",
                "Уведомления…"};
        new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setItems(items, (d, w) -> {
                    switch (w) {
                        case 0:
                            prefs.setRoundMoney(!round);
                            render();
                            Toast.makeText(this, !round ? "Баланс округляется до рублей" : "Баланс показывается с копейками",
                                    Toast.LENGTH_SHORT).show();
                            break;
                        case 1:
                            startActivity(new Intent(this, CityActivity.class));
                            break;
                        case 2:
                            saverMenu();
                            break;
                        default:
                            notificationsMenu();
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

    // ---------- карточки ----------

    private void render() {
        List<Account> accounts = store.load();
        View focused = getCurrentFocus();
        Object focusTag = focused == null ? null : focused.getTag();
        list.removeAllViews();
        refreshBtn.setText(Refresher.anyRunning() ? "Обновление…" : "Обновить");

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

        final View[] first = {null};
        // на широком экране при 5 и более кабинетах — три колонки, чтобы больше помещалось сразу
        int cols = !wide() ? 1 : accounts.size() >= 5 ? 3 : 2;
        Cards.grid(this, list, accounts, cols, false, cols == 3 ? 0.85f : 1f, (card, a) -> {
            card.setFocusable(true);
            card.setClickable(true);
            card.setOnClickListener(v -> {
                Intent i = new Intent(this, AccountActivity.class);
                i.putExtra(AccountActivity.EXTRA_ID, a.id);
                startActivity(i);
            });
            if (first[0] == null) first[0] = card;
            if (focusTag != null && focusTag.equals(a.id)) card.post(card::requestFocus);
        });
        if (firstRender && first[0] != null) {
            first[0].requestFocus();
            firstRender = false;
        }
    }
}
