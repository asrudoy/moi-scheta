package ru.asrudoy.moischeta.core;

import java.util.Calendar;

/** Дата без времени. java.time недоступен на Android 5–7, поэтому своя маленькая реализация. */
public final class SimpleDate implements Comparable<SimpleDate> {
    public final int year, month, day; // month: 1..12

    public SimpleDate(int year, int month, int day) {
        this.year = year;
        this.month = month;
        this.day = day;
    }

    public static SimpleDate today() {
        Calendar c = Calendar.getInstance();
        return new SimpleDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    /** Дата момента времени в часовом поясе устройства. */
    public static SimpleDate ofMillis(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return new SimpleDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }

    public static boolean isValid(int y, int m, int d) {
        return y >= 1990 && y <= 2200 && m >= 1 && m <= 12 && d >= 1 && d <= daysInMonth(y, m);
    }

    public static int daysInMonth(int y, int m) {
        switch (m) {
            case 2: return (y % 4 == 0 && y % 100 != 0) || y % 400 == 0 ? 29 : 28;
            case 4: case 6: case 9: case 11: return 30;
            default: return 31;
        }
    }

    /** Число дней с 1970-01-01 (алгоритм Howard Hinnant). */
    public long toEpochDay() {
        long y = month <= 2 ? year - 1 : year;
        long era = fdiv(y, 400);
        long yoe = y - era * 400;
        long mp = (month + 9) % 12;
        long doy = (153 * mp + 2) / 5 + day - 1;
        long doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    public static SimpleDate ofEpochDay(long z) {
        z += 719468;
        long era = fdiv(z, 146097);
        long doe = z - era * 146097;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long y = yoe + era * 400;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        int d = (int) (doy - (153 * mp + 2) / 5 + 1);
        int m = (int) (mp < 10 ? mp + 3 : mp - 9);
        return new SimpleDate((int) (m <= 2 ? y + 1 : y), m, d);
    }

    public SimpleDate plusDays(long n) {
        return ofEpochDay(toEpochDay() + n);
    }

    /** Прибавить месяцы; день прижимается к концу месяца (31.01 + 1 мес = 28/29.02). */
    public SimpleDate plusMonths(int n, int preferredDay) {
        int total = year * 12 + (month - 1) + n;
        int y = fdiv(total, 12);
        int m = total - y * 12 + 1;
        return new SimpleDate(y, m, Math.min(preferredDay, daysInMonth(y, m)));
    }

    private static long fdiv(long a, long b) {
        long q = a / b;
        return (a % b != 0 && ((a < 0) != (b < 0))) ? q - 1 : q;
    }

    private static int fdiv(int a, int b) {
        return (int) fdiv((long) a, (long) b);
    }

    public long daysUntil(SimpleDate other) {
        return other.toEpochDay() - toEpochDay();
    }

    /** Ключ для хранения: ГГГГММДД. */
    public int toKey() {
        return year * 10000 + month * 100 + day;
    }

    public static SimpleDate fromKey(int key) {
        if (key <= 0) return null;
        return new SimpleDate(key / 10000, key / 100 % 100, key % 100);
    }

    public String format() {
        return two(day) + "." + two(month) + "." + year;
    }

    public String formatShort() {
        return two(day) + "." + two(month);
    }

    private static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    @Override
    public int compareTo(SimpleDate o) {
        return Integer.compare(toKey(), o.toKey());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SimpleDate && ((SimpleDate) o).toKey() == toKey();
    }

    @Override
    public int hashCode() {
        return toKey();
    }

    @Override
    public String toString() {
        return format();
    }
}
