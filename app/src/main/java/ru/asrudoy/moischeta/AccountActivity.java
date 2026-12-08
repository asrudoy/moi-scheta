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
import ru.asrudoy.moischeta.core.Fetcher;
import ru.asrudoy.moischeta.core.ValueRule;

/** Добавление и изменение кабинета. */
public class AccountActivity extends Activity {

    static final String EXTRA_ID = "id";

    /** Черновик, который правит экран выбора значений (одно окно за раз — статического поля достаточно). */
    static Account draft;

    private Store store;
    private boolean isNew;
    private EditText name, url, login, password, fee, chargeDay;
    private TextView rules;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        String id = getIntent().getStringExtra(EXTRA_ID);
        Account existing = id == null ? null : store.get(id);
        isNew = existing == null;
        if (state == null || draft == null) draft = isNew ? new Account() : existing;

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

        name = addField(col, "Название", "например, Интернет дома", Ui.TYPE_TEXT, draft.name);
        url = addField(col, "Адрес личного кабинета", "stat.provider.ru", Ui.TYPE_URL, draft.url);
        login = addField(col, "Логин", "", Ui.TYPE_TEXT, draft.login);
        password = addField(col, "Пароль", isNew || draft.password.isEmpty() ? ""
                : "сохранён — оставьте пустым, чтобы не менять", Ui.TYPE_PASSWORD, "");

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

        TextView est = Ui.text(this, "Если на сайте нет даты «оплачено до», срок можно посчитать по абонплате. "
                + "Её и дату списания можно выбрать на странице или ввести здесь:", 15, Ui.MUTED);
        col.addView(est, Ui.lp(-1, -2, Ui.px(this, 24)));
        fee = addField(col, "Абонплата в месяц, ₽", "например, 711", Ui.TYPE_DECIMAL,
                draft.feeManual > 0 ? Ui.number(draft.feeManual) : "");
        chargeDay = addField(col, "День списания (число месяца)", "1–31", Ui.TYPE_NUMBER,
                draft.chargeDay > 0 ? String.valueOf(draft.chargeDay) : "");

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

    private EditText addField(LinearLayout col, String label, String hint, int type, String value) {
        col.addView(Ui.text(this, label, 15, Ui.MUTED), Ui.lp(-2, -2, Ui.px(this, 16)));
        EditText e = Ui.field(this, hint, type);
        e.setText(value);
        col.addView(e, Ui.lp(-1, -2, Ui.px(this, 4)));
        return e;
    }

    /** Перенести введённое в черновик. */
    private void collect() {
        draft.name = name.getText().toString().trim();
        String u = url.getText().toString().trim();
        draft.url = u.isEmpty() ? "" : Fetcher.normalizeUrl(u);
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
        draft.attemptAt = 0; // обновить при возврате на главный экран
        draft.error = null;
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
