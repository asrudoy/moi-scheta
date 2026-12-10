package ru.asrudoy.moischeta.core;

import java.util.UUID;

/** Личный кабинет: настройки, правила поиска значений и последнее полученное состояние. */
public final class Account {

    public static final int LEVEL_OK = 0, LEVEL_WARN = 1, LEVEL_CRITICAL = 2, LEVEL_ERROR = 3, LEVEL_NEW = 4;

    // ---- настройки ----
    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String url = "";
    public String login = "";
    public String password = "";

    public ValueRule ruleBalance;
    /** Готовая дата «оплачено до» на сайте. */
    public ValueRule ruleUntil;
    /** Абонплата на странице. */
    public ValueRule ruleFee;
    /** Дата следующего списания / конца периода на странице. */
    public ValueRule ruleCharge;

    /** Абонплата вручную (0 — не задана). */
    public double feeManual;
    /** День списания вручную (0 — не задан). */
    public int chargeDay;
    /** С какого остатка дней предупреждать. */
    public int warnDays = 5;
    /** Порядок на экране (меньше — выше). */
    public int order;
    /** Цвет шапки карточки: номер в палитре, -1 — автоматически. */
    public int color = -1;

    // ---- состояние ----
    public Double balance;
    public SimpleDate until;
    /** true — срок посчитан, а не взят с сайта (см. untilSource). */
    public boolean untilEstimated;
    public static final int SOURCE_SITE = 0, SOURCE_FEE = 1, SOURCE_HISTORY = 2;
    /** Откуда срок: с сайта, по абонплате, по истории списаний. */
    public int untilSource;
    public long updatedAt;
    public long attemptAt;
    public String error;
    /** Вид последней ошибки (Fetcher.KIND_*) — от него зависят автоматические повторы. */
    public String errorKind;
    /** Неудачных попыток подряд. */
    public int failCount;
    /** Cookies прошлой сессии (чтобы не входить с паролем каждый раз). Хранятся зашифрованными. */
    public String cookies = "";
    /** Последняя принятая абонплата со страницы и «кандидат» на новую (для проверки правдоподобия). */
    public double lastFee, pendingFee;
    public long pendingFeeAt;
    /** История баланса: пары {время, баланс}, по возрастанию времени. */
    public java.util.List<double[]> history = new java.util.ArrayList<>();

    public Account copy() {
        Account a = new Account();
        a.id = id;
        a.name = name;
        a.url = url;
        a.login = login;
        a.password = password;
        a.ruleBalance = ruleBalance == null ? null : ruleBalance.copy();
        a.ruleUntil = ruleUntil == null ? null : ruleUntil.copy();
        a.ruleFee = ruleFee == null ? null : ruleFee.copy();
        a.ruleCharge = ruleCharge == null ? null : ruleCharge.copy();
        a.feeManual = feeManual;
        a.chargeDay = chargeDay;
        a.warnDays = warnDays;
        a.order = order;
        a.color = color;
        a.balance = balance;
        a.until = until;
        a.untilEstimated = untilEstimated;
        a.updatedAt = updatedAt;
        a.attemptAt = attemptAt;
        a.error = error;
        a.untilSource = untilSource;
        a.errorKind = errorKind;
        a.failCount = failCount;
        a.cookies = cookies;
        a.lastFee = lastFee;
        a.pendingFee = pendingFee;
        a.pendingFeeAt = pendingFeeAt;
        a.history = new java.util.ArrayList<>();
        for (double[] h : history) a.history.add(h.clone());
        return a;
    }

    public static final int ROLE_BALANCE = 0, ROLE_UNTIL = 1, ROLE_FEE = 2, ROLE_CHARGE = 3;

    public ValueRule rule(int role) {
        switch (role) {
            case ROLE_BALANCE: return ruleBalance;
            case ROLE_UNTIL: return ruleUntil;
            case ROLE_FEE: return ruleFee;
            default: return ruleCharge;
        }
    }

    public void setRule(int role, ValueRule r) {
        switch (role) {
            case ROLE_BALANCE: ruleBalance = r; break;
            case ROLE_UNTIL: ruleUntil = r; break;
            case ROLE_FEE: ruleFee = r; break;
            default: ruleCharge = r;
        }
    }

    /** Адрес, логин, пароль и правила те же — значит, сохранённые данные ещё действительны. */
    public boolean sameSource(Account o) {
        if (o == null) return false;
        if (!eq(url, o.url) || !eq(login, o.login) || !eq(password, o.password)) return false;
        for (int r = 0; r < 4; r++) {
            ValueRule x = rule(r), y = o.rule(r);
            if (x == null != (y == null)) return false;
            if (x != null && !(eq(x.pageUrl, y.pageUrl) && eq(x.label, y.label) && eq(x.cssPath, y.cssPath)
                    && x.kind == y.kind && x.labelIndex == y.labelIndex && x.matchIndex == y.matchIndex)) {
                return false;
            }
        }
        return feeManual == o.feeManual && chargeDay == o.chargeDay;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /** Сбросить состояние обновлений — после изменения адреса, логина, пароля или правил. */
    public void resetUpdateState() {
        attemptAt = 0;
        error = null;
        errorKind = null;
        failCount = 0;
        cookies = "";
    }

    /** Добавить точку истории баланса; хранится до 150 дней и не больше 400 точек. */
    public void addHistory(long time, double value) {
        int n = history.size();
        // ровный участок: храним только его начало и конец
        if (n >= 2 && history.get(n - 1)[1] == value && history.get(n - 2)[1] == value) {
            history.get(n - 1)[0] = time;
        } else {
            history.add(new double[]{time, value});
        }
        long cutoff = time - 150L * 24 * 60 * 60 * 1000;
        while (history.size() > 2 && history.get(0)[0] < cutoff) history.remove(0);
        while (history.size() > 400) history.remove(0);
    }

    public boolean hasRules() {
        return ruleBalance != null || ruleUntil != null;
    }

    /** Дней до конца оплаты (null — срок неизвестен). */
    public Long daysLeft(SimpleDate today) {
        return until == null ? null : today.daysUntil(until);
    }

    public int level(SimpleDate today) {
        if (updatedAt == 0) return error != null ? LEVEL_ERROR : LEVEL_NEW;
        if (error != null) return LEVEL_ERROR;
        Long d = daysLeft(today);
        if ((balance != null && balance < 0) || (d != null && d <= 1)) return LEVEL_CRITICAL;
        if (d != null && d <= warnDays) return LEVEL_WARN;
        return LEVEL_OK;
    }

    public String displayName() {
        if (name != null && !name.trim().isEmpty()) return name.trim();
        String u = url == null ? "" : url.replaceFirst("(?i)^https?://", "");
        int s = u.indexOf('/');
        return s > 0 ? u.substring(0, s) : u;
    }
}
