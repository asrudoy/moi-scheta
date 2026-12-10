package ru.asrudoy.moischeta;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.Money;
import ru.asrudoy.moischeta.core.Palette;
import ru.asrudoy.moischeta.core.SimpleDate;

/** Общие элементы интерфейса: тёмная тема, крупный шрифт, заметный фокус для пульта. */
final class Ui {

    static final int BG = Color.rgb(11, 15, 20);
    static final int TEXT = Color.rgb(236, 240, 245);
    static final int MUTED = Color.rgb(150, 160, 175);
    static final int ACCENT = Color.rgb(255, 196, 0);

    private Ui() {
    }

    static int px(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static TextView bold(TextView t) {
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static Button button(Context c, String s) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTextColor(TEXT);
        b.setFocusable(true);
        b.setBackground(focusable(c, Color.rgb(38, 48, 64), Color.rgb(60, 75, 98), 10));
        int p = px(c, 14);
        b.setPadding(p, px(c, 8), p, px(c, 8));
        b.setMinHeight(px(c, 48));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    /** Квадратная кнопка-значок; подпись видна при долгом нажатии и для экранного диктора. */
    static android.widget.ImageButton iconButton(Context c, int icon, String label) {
        android.widget.ImageButton b = new android.widget.ImageButton(c);
        b.setImageResource(icon);
        b.setContentDescription(label);
        b.setFocusable(true);
        b.setBackground(focusable(c, Color.rgb(38, 48, 64), Color.rgb(60, 75, 98), 10));
        int p = px(c, 10);
        b.setPadding(p, p, p, p);
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        b.setOnLongClickListener(v -> {
            android.widget.Toast.makeText(c, label, android.widget.Toast.LENGTH_SHORT).show();
            return true;
        });
        return b;
    }

    /** Фон с яркой рамкой в фокусе — чтобы на ТВ было видно, где курсор. */
    static StateListDrawable focusable(Context c, int normal, int pressed, float radiusDp) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, rounded(c, pressed, radiusDp, ACCENT));
        s.addState(new int[]{android.R.attr.state_pressed}, rounded(c, pressed, radiusDp, 0));
        s.addState(new int[]{}, rounded(c, normal, radiusDp, 0));
        return s;
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(c, radiusDp));
        if (stroke != 0) g.setStroke(px(c, 3), stroke);
        return g;
    }

    static EditText field(Context c, String hint, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(inputType);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setTextColor(TEXT);
        e.setHintTextColor(Color.rgb(100, 110, 125));
        e.setBackground(focusable(c, Color.rgb(24, 31, 42), Color.rgb(32, 42, 56), 8));
        int p = px(c, 12);
        e.setPadding(p, p, p, p);
        return e;
    }

    static final int TYPE_TEXT = InputType.TYPE_CLASS_TEXT;
    static final int TYPE_URL = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
    static final int TYPE_PASSWORD = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
    static final int TYPE_DECIMAL = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
    static final int TYPE_NUMBER = InputType.TYPE_CLASS_NUMBER;

    static LinearLayout.LayoutParams lp(int w, int h, int topMarginPx) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = topMarginPx;
        return p;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ---------- форматирование ----------

    static String money(double v) {
        return Money.format(v);
    }

    static String number(double v) {
        boolean whole = Math.abs(v - Math.rint(v)) < 0.005;
        return String.format(new Locale("ru", "RU"), whole ? "%.0f" : "%.2f", v);
    }

    static String time(long ms) {
        return new SimpleDateFormat("dd.MM HH:mm", Locale.US).format(new Date(ms));
    }

    static String days(long d) {
        long a = Math.abs(d);
        long m10 = a % 10, m100 = a % 100;
        String w = m10 == 1 && m100 != 11 ? "день" : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? "дня" : "дней";
        return a + " " + w;
    }

    /** «до 14.12.2026 · ещё 5 дней» */
    static String untilLine(Account a, SimpleDate today) {
        if (a.until == null) return a.balance != null ? "срок не определён" : "";
        long d = today.daysUntil(a.until);
        String s = (a.untilEstimated ? "≈ до " : "до ") + a.until.format();
        // откуда срок: с сайта — без пометки; посчитан — помечаем
        String src = !a.untilEstimated ? "" : a.untilSource == Account.SOURCE_HISTORY ? " · по списаниям" : " · расчёт";
        if (d < 0) return s + " · срок прошёл" + src;
        if (d == 0) return s + " · сегодня последний день" + src;
        return s + " · ещё " + days(d) + src;
    }

    // ---------- цвета шапок карточек ----------

    static final String[] PALETTE_NAMES = Palette.NAMES;

    /** Цвет шапки: выбранный или автоматический (стабильный для кабинета). */
    static int headerColor(Account a) {
        return 0xFF000000 | Palette.rgb(a);
    }

    static GradientDrawable topRounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float r = px(c, radiusDp);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return g;
    }

    static int levelColor(int level) {
        switch (level) {
            case Account.LEVEL_OK: return Color.rgb(22, 58, 40);
            case Account.LEVEL_WARN: return Color.rgb(92, 70, 0);
            case Account.LEVEL_CRITICAL: return Color.rgb(100, 24, 24);
            case Account.LEVEL_ERROR: return Color.rgb(52, 55, 60);
            default: return Color.rgb(30, 40, 56);
        }
    }

    static String roleName(int role) {
        switch (role) {
            case 0: return "Баланс";
            case 1: return "Оплачено до";
            case 2: return "Абонплата";
            default: return "Дата списания";
        }
    }
}
