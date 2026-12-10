package ru.asrudoy.moischeta.core;

import java.util.HashMap;
import java.util.Map;

/**
 * Обновление одного кабинета: вход (или продолжение прошлой сессии), чтение страниц,
 * проверка правдоподобия, расчёт срока. Плюс правило, когда обновлять автоматически.
 */
public final class Updater {

    /** Повторы после сбоя: через 5, 10, 20, 40 и 80 минут; дальше — по обычному расписанию. */
    public static final int[] RETRY_MINUTES = {5, 10, 20, 40, 80};
    private static final long MIN_MS = 60_000L;
    private static final long CONFIRM_MS = 6 * 60 * MIN_MS;

    private Updater() {
    }

    // =====================================================================
    // Когда обновлять автоматически
    // =====================================================================

    /**
     * Время следующего автоматического обновления. Long.MAX_VALUE — само не обновляется
     * (не настроено, или сайт не пустил: неверный пароль / капча — ждём пользователя).
     * Кнопка «Обновить» это правило не учитывает.
     */
    public static long nextDue(Account a, long intervalMs) {
        if (!a.hasRules()) return Long.MAX_VALUE;
        if (a.attemptAt == 0) return 0; // новый или изменённый кабинет
        if (a.error != null) {
            if (Fetcher.KIND_AUTH.equals(a.errorKind) || Fetcher.KIND_CONFIG.equals(a.errorKind)) return Long.MAX_VALUE;
            if (a.failCount >= 1 && a.failCount <= RETRY_MINUTES.length) {
                return a.attemptAt + RETRY_MINUTES[a.failCount - 1] * MIN_MS;
            }
        }
        return a.attemptAt + intervalMs;
    }

    public static boolean isDue(Account a, long now, long intervalMs) {
        return now >= nextDue(a, intervalMs);
    }

    // =====================================================================
    // Обновление
    // =====================================================================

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
            if (!a.hasRules()) throw new Fetcher.FetchException(Fetcher.KIND_CONFIG, "Не выбрано, где на странице баланс");
            Fetcher f = new Fetcher(a.url, a.login, a.password);
            Values v;
            if (a.cookies != null && !a.cookies.isEmpty()) {
                f.resume(a.cookies);
                try {
                    v = read(f, a);
                } catch (Fetcher.FetchException e) {
                    // Прошлая сессия могла «протухнуть» так, что сайт не показал форму входа, а просто
                    // отдал другую страницу. Тогда входим заново — один раз. Сбои сети и отказ во входе не повторяем.
                    if (!Fetcher.KIND_DATA.equals(e.kind)) throw e;
                    f = new Fetcher(a.url, a.login, a.password);
                    f.openEntry();
                    v = read(f, a);
                }
            } else {
                f.openEntry();
                v = read(f, a);
            }
            check(a, v, today, now);
            if (v.balance != null) a.addHistory(now, v.balance);
            apply(a, v, today);
            a.cookies = f.exportCookies();
            a.updatedAt = now;
            a.error = null;
            a.errorKind = null;
            a.failCount = 0;
        } catch (Fetcher.FetchException e) {
            fail(a, e.kind, e.getMessage());
        } catch (RuntimeException e) {
            fail(a, Fetcher.KIND_DATA, "Ошибка разбора страницы: " + e);
        }
    }

    private static void fail(Account a, String kind, String message) {
        a.error = message;
        a.errorKind = kind;
        a.failCount++;
        if (Fetcher.KIND_AUTH.equals(kind) || Fetcher.KIND_CONFIG.equals(kind)) a.cookies = "";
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
        if (m == null) throw new Fetcher.FetchException(Fetcher.KIND_DATA, what + ": значение не найдено на странице");
        return m.text;
    }

    // =====================================================================
    // Проверка правдоподобия
    // =====================================================================

    /**
     * Не принимать явно странные данные (сайт отдал не ту страницу и т. п.): старые значения остаются,
     * карточка показывает ошибку. Новая абонплата, сильно отличающаяся от прежней, принимается,
     * только если повторилась при обновлении не раньше чем через 6 часов (тариф действительно сменился).
     */
    static void check(Account a, Values v, SimpleDate today, long now) throws Fetcher.FetchException {
        if (a.ruleBalance != null && v.balance == null) {
            throw new Fetcher.FetchException(Fetcher.KIND_DATA, "Баланс: на странице не число");
        }
        if (a.ruleFee != null && (v.fee == null || v.fee <= 0)) {
            throw new Fetcher.FetchException(Fetcher.KIND_DATA, "Абонплата: на странице не число");
        }
        if (v.fee != null && a.lastFee > 0) {
            double ratio = v.fee / a.lastFee;
            if (ratio > 1.5 || ratio < 1 / 1.5) {
                boolean confirmed = Math.abs(v.fee - a.pendingFee) < 0.005 && now - a.pendingFeeAt >= CONFIRM_MS;
                if (!confirmed) {
                    if (Math.abs(v.fee - a.pendingFee) >= 0.005) {
                        a.pendingFee = v.fee;
                        a.pendingFeeAt = now;
                    }
                    throw new Fetcher.FetchException(Fetcher.KIND_DATA, "Подозрительные данные: абонплата "
                            + Money.format(v.fee) + " вместо " + Money.format(a.lastFee)
                            + ". Если тариф сменился, значение примется при следующем обновлении");
                }
            }
        }
        if (v.charge != null && Math.abs(today.daysUntil(v.charge)) > 62) {
            throw new Fetcher.FetchException(Fetcher.KIND_DATA,
                    "Подозрительные данные: дата списания " + v.charge.format());
        }
        if (v.until != null && (today.daysUntil(v.until) < -400 || today.daysUntil(v.until) > 3650)) {
            throw new Fetcher.FetchException(Fetcher.KIND_DATA,
                    "Подозрительные данные: срок до " + v.until.format());
        }
    }

    // =====================================================================
    // Расчёт срока
    // =====================================================================

    static void apply(Account a, Values v, SimpleDate today) {
        a.balance = v.balance;
        if (v.fee != null) {
            a.lastFee = v.fee;
            a.pendingFee = 0;
            a.pendingFeeAt = 0;
        }
        if (v.until != null) {
            a.until = v.until;
            a.untilEstimated = false;
            a.untilSource = Account.SOURCE_SITE;
            return;
        }
        // Абонплата: со страницы → введённая вручную → по истории списаний
        Charges.Result hist = Charges.detect(a.history);
        boolean fromHistory = false;
        double fee = v.fee != null ? v.fee : a.feeManual;
        int day = a.chargeDay;
        if (fee <= 0 && hist != null && hist.type == Charges.MONTHLY) {
            fee = hist.fee;
            fromHistory = true;
        }
        if (day <= 0 && v.charge == null && hist != null && hist.type == Charges.MONTHLY && hist.day > 0) {
            day = hist.day;
            fromHistory = true;
        }
        SimpleDate est = estimateUntil(v.balance, fee, v.charge, day, today);
        if (est == null && hist != null && hist.type == Charges.DAILY && v.balance != null && hist.perDay > 0) {
            est = today.plusDays(Math.max(0, (long) Math.floor(v.balance / hist.perDay)));
            fromHistory = true;
        }
        a.until = est;
        a.untilEstimated = est != null;
        a.untilSource = est == null ? Account.SOURCE_SITE : fromHistory ? Account.SOURCE_HISTORY : Account.SOURCE_FEE;
    }

    /**
     * Срок по абонплате: баланс покрывает N полных списаний, значит услуга оплачена
     * до даты (N+1)-го списания. Дата ближайшего списания — со страницы или по дню месяца.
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
