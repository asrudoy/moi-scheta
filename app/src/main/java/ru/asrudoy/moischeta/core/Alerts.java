package ru.asrudoy.moischeta.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Какие уведомления показать по состоянию кабинета. Каждое уведомление показывается один раз:
 * у него есть ключ, и уже показанные ключи хранятся на устройстве.
 */
public final class Alerts {

    public static final long ERROR_DAYS_MS = 3L * 24 * 60 * 60 * 1000;

    /** Вид уведомления — у каждого вида свой «последний показанный ключ». */
    public static final String KIND_WARN = "warn", KIND_LAST = "last", KIND_ERROR = "error";

    public static final class Alert {
        public final String kind, key, title, text;

        Alert(String kind, String key, String title, String text) {
            this.kind = kind;
            this.key = key;
            this.title = title;
            this.text = text;
        }
    }

    /** Где хранятся показанные ключи. */
    public interface Shown {
        String get(String accountId, String kind);
    }

    private Alerts() {
    }

    public static List<Alert> check(Account a, SimpleDate today, long now, Shown shown) {
        List<Alert> out = new ArrayList<>();
        if (!a.hasRules()) return out;
        String name = a.displayName();

        // давно не обновляется
        if (a.error != null && a.updatedAt > 0 && now - a.updatedAt >= ERROR_DAYS_MS) {
            String key = "e" + a.updatedAt;
            if (!key.equals(shown.get(a.id, KIND_ERROR))) {
                long days = (now - a.updatedAt) / (24L * 60 * 60 * 1000);
                out.add(new Alert(KIND_ERROR, key, name + ": не обновляется " + days + " " + daysWord(days),
                        a.error + ". Последние данные: " + money(a.balance)
                                + (a.until != null ? ", оплачено до " + a.until.format() : "")));
            }
        }
        if (a.updatedAt == 0) return out;

        Long d = a.daysLeft(today);
        boolean debt = a.balance != null && a.balance < 0;
        String untilKey = a.until == null ? "-" : String.valueOf(a.until.toKey());

        if ((d != null && d <= 1) || debt) {
            String key = "l" + untilKey + (debt && d == null ? "debt" : "");
            if (!key.equals(shown.get(a.id, KIND_LAST))) {
                String title;
                if (d != null && d < 0) title = name + ": срок оплаты прошёл";
                else if (d != null && d == 0) title = name + ": сегодня последний день";
                else if (d != null && d == 1) title = name + ": завтра последний день";
                else title = name + ": долг " + money(a.balance);
                out.add(new Alert(KIND_LAST, key, title, details(a)));
            }
        } else if (d != null && d <= a.warnDays) {
            String key = "w" + untilKey;
            if (!key.equals(shown.get(a.id, KIND_WARN))) {
                out.add(new Alert(KIND_WARN, key, name + ": осталось " + d + " " + daysWord(d), details(a)));
            }
        }
        return out;
    }

    private static String details(Account a) {
        StringBuilder b = new StringBuilder("Баланс ").append(money(a.balance));
        if (a.until != null) b.append(a.untilEstimated ? ", хватит примерно до " : ", оплачено до ").append(a.until.format());
        return b.toString();
    }

    static String money(Double v) {
        if (v == null) return "—";
        boolean whole = Math.abs(v - Math.rint(v)) < 0.005;
        String s = String.format(Locale.ROOT, whole ? "%.0f" : "%.2f", Math.abs(v)).replace('.', ',');
        return (v < 0 ? "−" : "") + s + " ₽";
    }

    public static String daysWord(long n) {
        long a = Math.abs(n), m10 = a % 10, m100 = a % 100;
        return m10 == 1 && m100 != 11 ? "день" : m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14) ? "дня" : "дней";
    }
}
