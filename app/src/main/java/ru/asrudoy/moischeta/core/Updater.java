package ru.asrudoy.moischeta.core;

import java.util.HashMap;
import java.util.Map;

/** Обновление одного кабинета: вход, чтение страниц, извлечение значений, расчёт срока. */
public final class Updater {

    private Updater() {
    }

    /** Значения, найденные на страницах. */
    public static final class Values {
        public Double balance, fee;
        public SimpleDate until, charge;
    }

    /**
     * Обновляет состояние кабинета. При ошибке старые значения сохраняются, а в error пишется причина.
     * Выполнять не в главном потоке.
     */
    public static void update(Account a, long now, SimpleDate today) {
        a.attemptAt = now;
        try {
            if (!a.hasRules()) throw new Fetcher.FetchException("Не выбрано, где на странице баланс");
            Fetcher f = new Fetcher(a.url, a.login, a.password);
            f.openEntry();
            Values v = read(f, a);
            apply(a, v, today);
            a.updatedAt = now;
            a.error = null;
        } catch (Fetcher.FetchException e) {
            a.error = e.getMessage();
        } catch (RuntimeException e) {
            a.error = "Ошибка разбора страницы: " + e;
        }
    }

    static Values read(Fetcher f, Account a) throws Fetcher.FetchException {
        Map<String, Extractor.Page> pages = new HashMap<>();
        Values v = new Values();
        String b = find(f, pages, a.ruleBalance, "Баланс");
        if (b != null) v.balance = TextScanner.parseNumber(b);
        String u = find(f, pages, a.ruleUntil, "Срок «до»");
        if (u != null) v.until = TextScanner.parseDate(u);
        String fee = find(f, pages, a.ruleFee, "Абонплата");
        if (fee != null) v.fee = TextScanner.parseNumber(fee);
        String ch = find(f, pages, a.ruleCharge, "Дата списания");
        if (ch != null) v.charge = TextScanner.parseDate(ch);
        return v;
    }

    private static String find(Fetcher f, Map<String, Extractor.Page> pages, ValueRule r, String what)
            throws Fetcher.FetchException {
        if (r == null) return null;
        Extractor.Page p = pages.get(r.pageUrl);
        if (p == null) {
            HttpSession.Page hp = f.open(r.pageUrl);
            p = new Extractor.Page(hp.doc, hp.url);
            pages.put(r.pageUrl, p);
        }
        TextScanner.Match m = Extractor.find(p, r);
        if (m == null) throw new Fetcher.FetchException(what + ": значение не найдено на странице");
        return m.text;
    }

    static void apply(Account a, Values v, SimpleDate today) {
        a.balance = v.balance;
        double fee = v.fee != null ? v.fee : a.feeManual;
        if (v.until != null) {
            a.until = v.until;
            a.untilEstimated = false;
        } else {
            a.until = estimateUntil(v.balance, fee, v.charge, a.chargeDay, today);
            a.untilEstimated = a.until != null;
        }
    }

    /**
     * Срок, если на сайте нет готовой даты: баланс покрывает N полных списаний, значит услуга
     * оплачена до даты (N+1)-го списания. Дата ближайшего списания — со страницы или по дню месяца.
     */
    public static SimpleDate estimateUntil(Double balance, double fee, SimpleDate charge, int chargeDay,
                                           SimpleDate today) {
        if (balance == null || fee <= 0) return null;
        SimpleDate next;
        int day;
        if (charge != null) {
            next = charge;
            day = chargeDay > 0 ? chargeDay : charge.day;
            while (next.compareTo(today) < 0) next = next.plusMonths(1, day);
        } else if (chargeDay > 0) {
            day = chargeDay;
            next = new SimpleDate(today.year, today.month, Math.min(day, SimpleDate.daysInMonth(today.year, today.month)));
            if (next.compareTo(today) < 0) next = next.plusMonths(1, day);
        } else {
            return null;
        }
        int n = balance <= 0 ? 0 : (int) Math.floor(balance / fee + 1e-9);
        if (n > 120) n = 120;
        return next.plusMonths(n, day);
    }
}
