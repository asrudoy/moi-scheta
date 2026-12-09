package ru.asrudoy.moischeta.core;

import java.util.Locale;

/** Запись суммы для показа: «1 967,83 ₽» или, с округлением, «1 968 ₽». */
public final class Money {

    /** Округлять до рублей (настройка устройства; задаётся приложением при запуске и при изменении). */
    public static volatile boolean round;

    private Money() {
    }

    public static String format(Double v) {
        if (v == null) return "—";
        double a = Math.abs(v);
        if (round) a = Math.round(a);
        boolean whole = Math.abs(a - Math.rint(a)) < 0.005;
        String s = String.format(Locale.ROOT, whole ? "%.0f" : "%.2f", a).replace('.', ',');
        // разряды через пробел
        int end = s.indexOf(',') < 0 ? s.length() : s.indexOf(',');
        StringBuilder b = new StringBuilder(s);
        for (int i = end - 3; i > 0; i -= 3) b.insert(i, ' ');
        boolean negative = v < 0 && !(round && a == 0);
        return (negative ? "−" : "") + b + " ₽";
    }
}
