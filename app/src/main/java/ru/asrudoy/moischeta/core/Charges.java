package ru.asrudoy.moischeta.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Абонплата по истории баланса, если её нет на сайте и не введена вручную.
 * Ежемесячно: баланс разом уменьшился на сумму — это абонплата, число месяца — день списания.
 * Ежедневно: баланс понемногу уменьшается почти каждый день — считаем расход в день.
 * Пополнения (рост баланса) не учитываются.
 */
public final class Charges {

    public static final int MONTHLY = 1, DAILY = 2;
    private static final double DAY_MS = 24.0 * 60 * 60 * 1000;

    public static final class Result {
        public int type;
        /** Ежемесячно: сумма и число месяца (0 — неизвестно). */
        public double fee;
        public int day;
        /** Когда замечено последнее такое списание. */
        public SimpleDate seen;
        /** Ежедневно: расход в день. */
        public double perDay;

        public String describe() {
            if (type == DAILY) return "около " + Money.format(perDay) + " в день";
            return Money.format(fee) + " в месяц" + (day > 0 ? ", списание " + day + "-го числа" : "")
                    + (seen != null ? " (замечено " + seen.format() + ")" : "");
        }
    }

    private Charges() {
    }

    private static final class Drop {
        double amount;
        long time;
        double spanDays;
    }

    public static Result detect(List<double[]> history) {
        if (history == null || history.size() < 2) return null;
        List<Drop> drops = new ArrayList<>();
        for (int i = 1; i < history.size(); i++) {
            double d = history.get(i - 1)[1] - history.get(i)[1];
            if (d > 0.5) {
                Drop x = new Drop();
                x.amount = d;
                x.time = (long) history.get(i)[0];
                x.spanDays = (history.get(i)[0] - history.get(i - 1)[0]) / DAY_MS;
                drops.add(x);
            }
        }
        if (drops.isEmpty()) return null;
        double span = (history.get(history.size() - 1)[0] - history.get(0)[0]) / DAY_MS;

        // ежедневное списание: небольшие уменьшения в большинство дней
        if (span >= 5 && drops.size() >= 4) {
            Set<Long> days = new HashSet<>();
            List<Double> amounts = new ArrayList<>();
            double sum = 0;
            for (Drop x : drops) {
                days.add(SimpleDate.ofMillis(x.time).toEpochDay());
                amounts.add(x.amount);
                sum += x.amount;
            }
            Collections.sort(amounts);
            double median = amounts.get(amounts.size() / 2);
            double max = amounts.get(amounts.size() - 1);
            if (days.size() >= 0.6 * span && max <= 4 * median) {
                Result r = new Result();
                r.type = DAILY;
                r.perDay = Math.round(sum / span * 100) / 100.0;
                return r.perDay > 0 ? r : null;
            }
        }

        // ежемесячное: последнее крупное разовое уменьшение
        double max = 0;
        for (Drop x : drops) max = Math.max(max, x.amount);
        Drop last = null;
        for (Drop x : drops) if (x.amount >= 0.6 * max) last = x;
        Result r = new Result();
        r.type = MONTHLY;
        r.fee = Math.round(last.amount * 100) / 100.0;
        r.seen = SimpleDate.ofMillis(last.time);
        // если между обновлениями прошло больше 3 дней, точный день списания неизвестен
        r.day = last.spanDays <= 3 ? r.seen.day : 0;
        return r;
    }

    static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }
}
