package ru.asrudoy.moischeta.core;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class AlertsTest {

    private final Map<String, String> shown = new HashMap<>();
    private final Alerts.Shown store = (id, kind) -> shown.get(id + kind);
    private static final long DAY = 24L * 60 * 60 * 1000;

    private List<Alerts.Alert> run(Account a, SimpleDate today, long now) {
        List<Alerts.Alert> l = Alerts.check(a, today, now, store);
        for (Alerts.Alert x : l) shown.put(a.id + x.kind, x.key);
        return l;
    }

    private static Account acc(double balance, SimpleDate until) {
        Account a = new Account();
        a.name = "Мегалайн";
        a.ruleBalance = new ValueRule();
        a.balance = balance;
        a.until = until;
        a.updatedAt = 1000;
        return a;
    }

    @Test
    public void warnOnceThenLastDay() {
        SimpleDate until = new SimpleDate(2026, 12, 14);
        Account a = acc(120, until);
        assertTrue(run(a, new SimpleDate(2026, 12, 1), 2000).isEmpty()); // 13 дней — рано

        List<Alerts.Alert> l = run(a, new SimpleDate(2026, 12, 11), 2000);
        assertEquals(1, l.size());
        assertEquals("Мегалайн: осталось 3 дня", l.get(0).title);
        assertEquals("Баланс 120 ₽, оплачено до 14.12.2026", l.get(0).text);
        assertTrue(run(a, new SimpleDate(2026, 12, 12), 2000).isEmpty()); // уже предупреждали

        l = run(a, new SimpleDate(2026, 12, 14), 2000);
        assertEquals("Мегалайн: сегодня последний день", l.get(0).title);
        assertTrue(run(a, new SimpleDate(2026, 12, 15), 2000).isEmpty());

        // оплатили — новый срок, снова предупредим в своё время
        a.until = new SimpleDate(2027, 1, 14);
        assertTrue(run(a, new SimpleDate(2026, 12, 16), 2000).isEmpty());
        assertEquals(1, run(a, new SimpleDate(2027, 1, 10), 2000).size());
    }

    @Test
    public void personalWarnDays() {
        Account a = acc(500, new SimpleDate(2026, 12, 19));
        a.warnDays = 10;
        assertEquals("Мегалайн: осталось 10 дней", run(a, new SimpleDate(2026, 12, 9), 1).get(0).title);
    }

    @Test
    public void debtWithoutDate() {
        Account a = acc(-20.5, null);
        List<Alerts.Alert> l = run(a, new SimpleDate(2026, 12, 9), 2000);
        assertEquals("Мегалайн: долг −20,50 ₽", l.get(0).title);
        assertTrue(run(a, new SimpleDate(2026, 12, 10), 3000).isEmpty());
    }

    @Test
    public void staleErrorAfterThreeDays() {
        Account a = acc(300, new SimpleDate(2027, 2, 1));
        a.error = "Вход не удался";
        assertTrue(run(a, new SimpleDate(2026, 12, 9), 1000 + 2 * DAY).isEmpty());
        List<Alerts.Alert> l = run(a, new SimpleDate(2026, 12, 9), 1000 + 3 * DAY);
        assertEquals("Мегалайн: не обновляется 3 дня", l.get(0).title);
        assertTrue(l.get(0).text.startsWith("Вход не удался. Последние данные: 300 ₽"));
        assertTrue(run(a, new SimpleDate(2026, 12, 10), 1000 + 4 * DAY).isEmpty());
    }

    @Test
    public void moneyRounding() {
        try {
            Money.round = false;
            assertEquals("1 967,83 ₽", Money.format(1967.83));
            assertEquals("−20,50 ₽", Money.format(-20.5));
            assertEquals("1 234 567 ₽", Money.format(1234567.0));
            Money.round = true;
            assertEquals("1 968 ₽", Money.format(1967.83));
            assertEquals("−21 ₽", Money.format(-20.5));
            assertEquals("0 ₽", Money.format(-0.3));
            assertEquals("6 948 ₽", Money.format(6947.5));
        } finally {
            Money.round = false;
        }
    }

    @Test
    public void notConfiguredIsSilent() {
        Account a = new Account();
        a.balance = -5.0;
        a.updatedAt = 1;
        assertTrue(run(a, new SimpleDate(2026, 12, 9), 2).isEmpty());
    }
}
