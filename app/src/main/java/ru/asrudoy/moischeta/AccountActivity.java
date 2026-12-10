package ru.asrudoy.moischeta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.Charges;
import ru.asrudoy.moischeta.core.Fetcher;
import ru.asrudoy.moischeta.core.ValueRule;

/** Добавление и изменение кабинета. */
public class AccountActivity extends Activity {

    static final String EXTRA_ID = "id";

    /** Черновик, который правит экран выбора значений (одно окно за раз — статического поля достаточно). */
    static Account draft;
    /** Кабинет до правки — чтобы понять, изменились ли адрес, логин, пароль или правила. */
    private static Account original;

    private Store store;
    private boolean isNew;
    private EditText name, url, login, password, fee, chargeDay, order, warn;
    private Button colorBtn;
    private boolean passwordShown;
    private TextView rules;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        String id = getIntent().getStringExtra(EXTRA_ID);
        Account existing = id == null ? null : store.get(id);
        isNew = existing == null;
        if (state == null || draft == null) {
            draft = isNew ? new Account() : existing;
            original = isNew ? null : existing.copy();
            if (isNew) draft.order = store.nextOrder();
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, 20);
        col.setPadding(p, p, p, p);
        int maxW = Math.min(Ui.px(this, 640), getResources().getDisplayMetrics().widthPixels);
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        scroll.addView(outer, new ViewGroup.LayoutParams(-1, -2));

        col.addView(Ui.bold(Ui.text(this, isNew ? "Новый кабинет" : "Кабинет", 24, Ui.TEXT)));

        // ---- 1. Вход в кабинет ----
        col.addView(section("Вход в кабинет"), Ui.lp(-1, -2, Ui.px(this, 16)));
        url = addField(col, "Адрес личного кабинета", "stat.provider.ru или http://…", Ui.TYPE_URL, draft.url);
        // «Пинг» — проверить, отвечает ли сайт, без логина и пароля
        col.removeView(url);
        LinearLayout urlRow = Ui.row(this);
        urlRow.addView(url, new LinearLayout.LayoutParams(0, -2, 1));
        Button ping = Ui.button(this, "Пинг");
        ping.setOnClickListener(v -> ping());
        LinearLayout.LayoutParams pingLp = new LinearLayout.LayoutParams(-2, -2);
        pingLp.leftMargin = Ui.px(this, 8);
        urlRow.addView(ping, pingLp);
        col.addView(urlRow, Ui.lp(-1, -2, Ui.px(this, 4)));
        col.addView(Ui.text(this, "Без http:// приложение сначала пробует https://, затем http://", 13, Ui.MUTED),
                Ui.lp(-2, -2, Ui.px(this, 4)));
        login = addField(col, "Логин", "", Ui.TYPE_TEXT, draft.login);
        password = addField(col, "Пароль", isNew || draft.password.isEmpty() ? ""
                : "сохранён — оставьте пустым, чтобы не менять", Ui.TYPE_PASSWORD, "");
        // «глазик»: показать вводимый пароль (сохранённый не показывается никогда)
        col.removeView(password);
        LinearLayout pwRow = Ui.row(this);
        pwRow.addView(password, new LinearLayout.LayoutParams(0, -2, 1));
        Button eye = Ui.button(this, "Показать");
        eye.setOnClickListener(v -> {
            passwordShown = !passwordShown;
            int sel = password.getSelectionEnd();
            password.setInputType(passwordShown ? Ui.TYPE_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : Ui.TYPE_PASSWORD);
            password.setSelection(Math.max(0, Math.min(sel, password.length())));
            eye.setText(passwordShown ? "Скрыть" : "Показать");
        });
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(-2, -2);
        eyeLp.leftMargin = Ui.px(this, 8);
        pwRow.addView(eye, eyeLp);
        col.addView(pwRow, Ui.lp(-1, -2, Ui.px(this, 4)));


        Button pick = Ui.button(this, "Войти и показать, где баланс");
        pick.setOnClickListener(v -> openPicker());
        col.addView(pick, Ui.lp(-1, -2, Ui.px(this, 20)));

        rules = Ui.text(this, "", 16, Ui.TEXT);
        col.addView(rules, Ui.lp(-1, -2, Ui.px(this, 12)));

        Button reset = Ui.button(this, "Сбросить выбранные значения");
        reset.setOnClickListener(v -> {
            for (int r = 0; r < 4; r++) draft.setRule(r, null);
            showRules();
        });
        col.addView(reset, Ui.lp(-2, -2, Ui.px(this, 8)));

        // ---- 2. Карточка ----
        col.addView(divider(), Ui.lp(-1, Ui.px(this, 1), Ui.px(this, 28)));
        col.addView(section("Карточка на экране"), Ui.lp(-1, -2, Ui.px(this, 20)));
        name = addField(col, "Название", "например, Интернет дома", Ui.TYPE_TEXT, draft.name);
        colorBtn = Ui.button(this, "");
        colorBtn.setOnClickListener(v -> chooseColor());
        col.addView(Ui.text(this, "Цвет шапки карточки", 15, Ui.MUTED), Ui.lp(-2, -2, Ui.px(this, 16)));
        col.addView(colorBtn, Ui.lp(-1, -2, Ui.px(this, 4)));
        showColor();
        order = addField(col, "Порядок на экране (меньше — выше)", "1", Ui.TYPE_NUMBER, String.valueOf(draft.order));
        warn = addField(col, "Предупреждать, когда осталось дней", "5", Ui.TYPE_NUMBER, String.valueOf(draft.warnDays));

        // ---- 3. Расчёт срока ----
        col.addView(divider(), Ui.lp(-1, Ui.px(this, 1), Ui.px(this, 28)));
        col.addView(section("Расчёт срока"), Ui.lp(-1, -2, Ui.px(this, 20)));
        TextView est = Ui.text(this, "Нужно, только если на сайте нет даты «оплачено до»: срок посчитается по абонплате. "
                + "Её и дату списания можно выбрать на странице или ввести здесь:", 15, Ui.MUTED);
        col.addView(est, Ui.lp(-1, -2, Ui.px(this, 6)));
        fee = addField(col, "Абонплата в месяц, ₽", "например, 711", Ui.TYPE_DECIMAL,
                draft.feeManual > 0 ? Ui.number(draft.feeManual) : "");
        chargeDay = addField(col, "День списания (число месяца)", "1–31", Ui.TYPE_NUMBER,
                draft.chargeDay > 0 ? String.valueOf(draft.chargeDay) : "");
        // подсказка по истории баланса: сколько и когда списывается
        Charges.Result hist = Charges.detect(draft.history);
        if (hist != null) {
            col.addView(Ui.text(this, "По истории баланса: " + hist.describe(), 15, Ui.TEXT), Ui.lp(-1, -2, Ui.px(this, 12)));
            if (hist.type == Charges.MONTHLY) {
                Button use = Ui.button(this, "Подставить из истории");
                use.setOnClickListener(v -> {
                    fee.setText(Ui.number(hist.fee));
                    if (hist.day > 0) chargeDay.setText(String.valueOf(hist.day));
                });
                col.addView(use, Ui.lp(-2, -2, Ui.px(this, 6)));
            }
        } else {
            col.addView(Ui.text(this, "Если ничего не ввести, приложение само вычислит абонплату по истории баланса "
                    + "после первого списания.", 13, Ui.MUTED), Ui.lp(-1, -2, Ui.px(this, 10)));
        }

        LinearLayout buttons = Ui.row(this);
        Button save = Ui.button(this, "Сохранить");
        save.setOnClickListener(v -> save());
        buttons.addView(save);
        if (!isNew) {
            Button del = Ui.button(this, "Удалить");
            del.setOnClickListener(v -> confirmDelete());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.px(this, 12);
            buttons.addView(del, lp);
        }
        col.addView(buttons, Ui.lp(-1, -2, Ui.px(this, 28)));

        setContentView(scroll);
        if (isNew) url.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        showRules();
    }

    private TextView section(String title) {
        return Ui.bold(Ui.text(this, title, 19, Ui.ACCENT));
    }

    private android.view.View divider() {
        android.view.View v = new android.view.View(this);
        v.setBackgroundColor(0xFF2A3546);
        return v;
    }

    private EditText addField(LinearLayout col, String label, String hint, int type, String value) {
        col.addView(Ui.text(this, label, 15, Ui.MUTED), Ui.lp(-2, -2, Ui.px(this, 16)));
        EditText e = Ui.field(this, hint, type);
        e.setText(value);
        col.addView(e, Ui.lp(-1, -2, Ui.px(this, 4)));
        return e;
    }

    private void chooseColor() {
        String[] items = new String[Ui.PALETTE_NAMES.length + 1];
        items[0] = "Автоматически";
        System.arraycopy(Ui.PALETTE_NAMES, 0, items, 1, Ui.PALETTE_NAMES.length);
        new AlertDialog.Builder(this)
                .setTitle("Цвет шапки")
                .setItems(items, (d, w) -> {
                    draft.color = w - 1;
                    showColor();
                })
                .show();
    }

    private void showColor() {
        String n = draft.color >= 0 && draft.color < Ui.PALETTE_NAMES.length ? Ui.PALETTE_NAMES[draft.color] : "Автоматически";
        colorBtn.setText(n);
        int c = Ui.headerColor(draft);
        colorBtn.setBackground(Ui.focusable(this, c, c, 10));
    }

    /** Перенести введённое в черновик. */
    private void collect() {
        draft.name = name.getText().toString().trim();
        draft.url = url.getText().toString().trim();
        try {
            String wd = warn.getText().toString().trim();
            int v = wd.isEmpty() ? 5 : Integer.parseInt(wd);
            draft.warnDays = Math.max(1, Math.min(60, v));
        } catch (NumberFormatException e) {
            draft.warnDays = 5;
        }
        try {
            String o = order.getText().toString().trim();
            draft.order = o.isEmpty() ? 0 : Integer.parseInt(o);
        } catch (NumberFormatException e) {
            draft.order = 0;
        }
        draft.login = login.getText().toString().trim();
        String pw = password.getText().toString();
        if (!pw.isEmpty()) draft.password = pw;
        try {
            String f = fee.getText().toString().trim().replace(',', '.').replace(" ", "");
            draft.feeManual = f.isEmpty() ? 0 : Double.parseDouble(f);
        } catch (NumberFormatException e) {
            draft.feeManual = 0;
        }
        try {
            String d = chargeDay.getText().toString().trim();
            int v = d.isEmpty() ? 0 : Integer.parseInt(d);
            draft.chargeDay = v >= 1 && v <= 31 ? v : 0;
        } catch (NumberFormatException e) {
            draft.chargeDay = 0;
        }
    }

    private void openPicker() {
        collect();
        if (draft.url.isEmpty() || draft.login.isEmpty() || draft.password.isEmpty()) {
            Toast.makeText(this, "Заполните адрес, логин и пароль", Toast.LENGTH_LONG).show();
            return;
        }
        startActivity(new Intent(this, PickActivity.class));
    }

    private void ping() {
        String u = url.getText().toString().trim();
        if (u.isEmpty()) {
            Toast.makeText(this, "Введите адрес", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Проверяю " + u + "…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Fetcher.Ping r = Fetcher.ping(u);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(this).setTitle("Пинг").setMessage(r.message).setPositiveButton("OK", null).show();
            });
        }).start();
    }

    private void showRules() {
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < 4; r++) {
            ValueRule v = draft.rule(r);
            if (v == null) continue;
            if (b.length() > 0) b.append('\n');
            b.append("✓ ").append(Ui.roleName(r)).append(": ").append(v.sample);
            if (!v.label.isEmpty()) b.append("  (рядом «").append(v.label).append("»)");
        }
        rules.setText(b.length() == 0 ? "Значения ещё не выбраны." : b.toString());
    }

    private void save() {
        collect();
        if (draft.url.isEmpty()) {
            Toast.makeText(this, "Укажите адрес кабинета", Toast.LENGTH_LONG).show();
            return;
        }
        if (!draft.hasRules()) {
            new AlertDialog.Builder(this)
                    .setMessage("Баланс на странице ещё не выбран — без этого приложение не сможет его показать. Сохранить всё равно?")
                    .setPositiveButton("Сохранить", (d, w) -> doSave())
                    .setNegativeButton("Отмена", null)
                    .show();
            return;
        }
        doSave();
    }

    private void doSave() {
        // Адрес, логин, пароль или правила изменились — обновить сразу и войти заново.
        // Поменяли только название, цвет, порядок — лишний раз сайт не трогаем.
        if (!draft.sameSource(original)) draft.resetUpdateState();
        store.put(draft);
        draft = null;
        finish();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setMessage("Удалить кабинет «" + draft.displayName() + "»?")
                .setPositiveButton("Удалить", (d, w) -> {
                    store.remove(draft.id);
                    draft = null;
                    finish();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        draft = null;
        super.onBackPressed();
    }
}
