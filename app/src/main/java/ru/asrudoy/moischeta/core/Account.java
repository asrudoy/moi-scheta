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
    /** true — срок посчитан по абонплате, а не взят с сайта. */
    public boolean untilEstimated;
    public long updatedAt;
    public long attemptAt;
    public String error;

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
