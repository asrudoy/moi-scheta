package ru.asrudoy.moischeta.core;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

/** Проверка ядра на двух учебных «кабинетах», устроенных как реальные сайты провайдеров. */
public class CoreTest {

    private MiniServer server;
    private String base;

    // состояние «сайтов»
    private String megaBalance = "1 234,56";
    private String megaFee = "711";
    private String alcBalance = "991.17";
    private String alcDate = "14.12.2026";
    private boolean alcNewLayout = false;
    private final Map<String, String> alcTokens = new HashMap<>();
    private int alcLogins = 0;

    @Before
    public void start() throws IOException {
        server = new MiniServer(r -> {
            if (r.path.startsWith("/mega/")) mega(r);
            else if (r.path.startsWith("/alc/")) alc(r);
            else r.html(404, "nf");
        });
        base = "http://127.0.0.1:" + server.port();
    }

    @After
    public void stop() throws IOException {
        server.stop();
    }

    // ---------- «Мегалайн»: форма без токенов, кабинет в /inc/main.php, даты ДД-ММ-ГГГГ ----------

    private void mega(MiniServer.Request ex) {
        String path = ex.path.replaceFirst("\\?.*$", "");
        String cookie = ex.header("Cookie");
        boolean auth = cookie != null && cookie.contains("mega_sid=ok");
        if (path.equals("/mega/")) {
            send(ex, 200, "<html><body><h1>Мегалайн</h1><form action='login.php' method='post'>"
                    + "Логин <input name='login'> Пароль <input type='password' name='password'>"
                    + "<input type='submit' value='Войти'></form></body></html>");
        } else if (path.equals("/mega/login.php")) {
            Map<String, String> f = form(ex);
            if ("user".equals(f.get("login")) && "secret".equals(f.get("password"))) {
                ex.addHeader("Set-Cookie", "mega_sid=ok; path=/");
                redirect(ex, "/mega/inc/main.php");
            } else {
                send(ex, 200, "<html><body>Неверный пароль<form action='login.php' method='post'>"
                        + "<input name='login'><input type='password' name='password'></form></body></html>");
            }
        } else if (path.equals("/mega/inc/main.php")) {
            if (!auth) {
                redirect(ex, "/mega/");
                return;
            }
            send(ex, 200, "<html><body><div class='row'>"
                    + "<div class='card'><h6>Договор</h6><h2>12345</h2></div>"
                    + "<div class='card'><h6>Баланс</h6><h2>" + megaBalance + " руб.</h2></div></div>"
                    + "<p>Тариф: Безлимит 100 - " + megaFee + " руб/мес</p>"
                    + "<table><tr><th colspan=2>Текущий расчётный период</th></tr>"
                    + "<tr><td>Начало</td><td>01-12-2026 00:00:00</td></tr>"
                    + "<tr><td>Конец</td><td>01-01-2027 00:00:00</td></tr></table>"
                    + "<form><h3>Смена пароля</h3><input type='password' name='old'>"
                    + "<input type='password' name='new1'><input type='password' name='new2'></form>"
                    + "</body></html>");
        } else {
            send(ex, 404, "nf");
        }
    }

    // ---------- «Алчевск»: одноразовый токен ordtik, сессия по cookie ----------

    private void alc(MiniServer.Request ex) {
        String path = ex.path.replaceFirst("\\?.*$", "");
        String cookie = ex.header("Cookie");
        String sid = null;
        if (cookie != null) {
            for (String c : cookie.split(";\\s*")) if (c.startsWith("PHPSESSID=")) sid = c.substring(10);
        }
        if (sid == null) {
            sid = UUID.randomUUID().toString();
            ex.addHeader("Set-Cookie", "PHPSESSID=" + sid + "; path=/; HttpOnly");
        }
        if (path.equals("/alc/")) {
            redirect(ex, "/alc/login.php");
        } else if (path.equals("/alc/login.php") && ex.method.equals("GET")) {
            String tok = UUID.randomUUID().toString().substring(0, 8);
            alcTokens.put(sid, tok);
            send(ex, 200, "<html><body><form method='POST' action='/alc/login.php'>"
                    + "<input type='hidden' name='ordtik' value='" + tok + "'>"
                    + "<input type='text' name='login' placeholder='Логин'>"
                    + "<input type='password' name='password'><button type='submit'>Вход</button></form></body></html>");
        } else if (path.equals("/alc/login.php")) {
            Map<String, String> f = form(ex);
            boolean ok = f.get("ordtik") != null && f.get("ordtik").equals(alcTokens.get(sid))
                    && "abon".equals(f.get("login")) && "пароль".equals(f.get("password"));
            alcTokens.remove(sid);
            if (ok) {
                alcLogins++;
                alcTokens.put("auth:" + sid, "1");
                redirect(ex, "/alc/index.php");
            } else {
                redirect(ex, "/alc/login.php");
            }
        } else if (path.equals("/alc/index.php")) {
            if (!alcTokens.containsKey("auth:" + sid)) {
                redirect(ex, "/alc/login.php");
                return;
            }
            String cls = alcBalance.startsWith("-") ? "deposit-danger" : "deposit-success";
            String body = alcNewLayout
                    ? "<header><nav>Меню</nav></header><main><section><div class='box'>"
                    + "<div>Текущий баланс, руб.</div><div><b><span class='big " + cls + "'>" + alcBalance
                    + "</span></b></div></div><div class='info'><p>Внимание!</p>"
                    + "<p>Средств на 2 дня по " + alcDate + " г.</p></div></section></main>"
                    : "<div class='box'><label>Текущий баланс, руб.</label> <span class='big " + cls + "'>"
                    + alcBalance + "</span></div><div class='info'>Средств на 5 дня по " + alcDate + " г.</div>";
            send(ex, 200, "<html><head><meta charset='utf-8'></head><body>" + body + "</body></html>");
        } else {
            send(ex, 404, "nf");
        }
    }

    // ---------- тесты ----------

    @Test
    public void megalinkPickAndRefresh() throws Exception {
        Fetcher f = new Fetcher(base + "/mega/", "user", "secret");
        HttpSession.Page home = f.openEntry();
        assertTrue(home.url.endsWith("/mega/inc/main.php"));
        Extractor.Page page = new Extractor.Page(home.doc, home.url);

        ValueRule bal = Extractor.buildRule(page, pick(page, "1 234,56"));
        assertEquals("баланс", bal.label);
        ValueRule fee = Extractor.buildRule(page, pick(page, "711"));
        ValueRule end = Extractor.buildRule(page, pick(page, "01-01-2027"));
        assertEquals("конец", end.label);
        assertTrue(Snapshot.build(page).contains("data-ms="));

        Account a = new Account();
        a.url = base + "/mega/";
        a.login = "user";
        a.password = "secret";
        a.ruleBalance = bal;
        a.ruleFee = fee;
        a.ruleCharge = end;

        megaBalance = "1 500";
        SimpleDate today = new SimpleDate(2026, 12, 9);
        Updater.update(a, 1000, today);
        assertNull(a.error, a.error);
        assertEquals(1500.0, a.balance, 0.001);
        // 1500 / 711 = 2 полных списания: 01.01 и 01.02 оплачены, деньги кончатся к 01.03
        assertEquals(new SimpleDate(2027, 3, 1), a.until);
        assertTrue(a.untilEstimated);

        megaBalance = "-20,50";
        Updater.update(a, 2000, today);
        assertEquals(-20.5, a.balance, 0.001);
        assertEquals(new SimpleDate(2027, 1, 1), a.until);
        assertEquals(Account.LEVEL_CRITICAL, a.level(today));
    }

    @Test
    public void alchevskTokenAndLayoutChange() throws Exception {
        Fetcher f = new Fetcher(base + "/alc/", "abon", "пароль");
        HttpSession.Page home = f.openEntry();
        assertTrue(home.url.endsWith("/alc/index.php"));
        Extractor.Page page = new Extractor.Page(home.doc, home.url);
        ValueRule bal = Extractor.buildRule(page, pick(page, "991.17"));
        ValueRule until = Extractor.buildRule(page, pick(page, "14.12.2026"));
        assertEquals("текущий баланс руб", bal.label);
        assertEquals("средств на дня по", until.label);

        Account a = new Account();
        a.url = base + "/alc/";
        a.login = "abon";
        a.password = "пароль";
        a.ruleBalance = bal;
        a.ruleUntil = until;

        // сайт поменял вёрстку и значения — находим по подписи
        alcNewLayout = true;
        alcBalance = "-15.00";
        alcDate = "11.12.2026";
        SimpleDate today = new SimpleDate(2026, 12, 9);
        Updater.update(a, 5000, today);
        assertNull(a.error, a.error);
        assertEquals(-15.0, a.balance, 0.001);
        assertEquals(new SimpleDate(2026, 12, 11), a.until);
        assertFalse(a.untilEstimated);
        assertEquals(2, alcLogins);
    }

    @Test
    public void sessionIsReusedBetweenUpdates() throws Exception {
        Extractor.Page page = alcPage();
        Account a = alcAccount(page);
        SimpleDate today = new SimpleDate(2026, 12, 9);
        Updater.update(a, 1000, today);
        assertNull(a.error, a.error);
        int logins = alcLogins;
        assertFalse(a.cookies.isEmpty());
        alcBalance = "800.00";
        Updater.update(a, 2000, today);
        assertNull(a.error, a.error);
        assertEquals(800.0, a.balance, 0.001);
        assertEquals("второе обновление — без ввода пароля", logins, alcLogins);

        // сайт «забыл» сессию — приложение входит заново само
        alcTokens.clear();
        alcBalance = "700.00";
        Updater.update(a, 3000, today);
        assertNull(a.error, a.error);
        assertEquals(700.0, a.balance, 0.001);
        assertEquals(logins + 1, alcLogins);
    }

    @Test
    public void wrongPasswordIsNotRetriedAutomatically() throws Exception {
        Account a = alcAccount(alcPage());
        a.password = "неверно";
        Updater.update(a, 1000, new SimpleDate(2026, 12, 9));
        assertEquals(Fetcher.KIND_AUTH, a.errorKind);
        assertEquals(Long.MAX_VALUE, Updater.nextDue(a, 8 * 3600_000L));
        assertTrue(a.cookies.isEmpty());
    }

    @Test
    public void networkErrorsBackOff() {
        Account a = new Account();
        a.ruleBalance = new ValueRule();
        long h8 = 8 * 3600_000L;
        assertEquals(0, Updater.nextDue(a, h8)); // никогда не обновлялся
        a.attemptAt = 1_000_000;
        assertEquals(1_000_000 + h8, Updater.nextDue(a, h8));
        a.error = "Сайт не отвечает";
        a.errorKind = Fetcher.KIND_NETWORK;
        int[] expect = {5, 10, 20, 40, 80};
        for (int i = 0; i < 5; i++) {
            a.failCount = i + 1;
            assertEquals(1_000_000 + expect[i] * 60_000L, Updater.nextDue(a, h8));
        }
        a.failCount = 6; // повторы кончились — по обычному расписанию
        assertEquals(1_000_000 + h8, Updater.nextDue(a, h8));
    }

    @Test
    public void suspiciousFeeIsRejectedUntilConfirmed() throws Exception {
        Fetcher f = new Fetcher(base + "/mega/", "user", "secret");
        HttpSession.Page home = f.openEntry();
        Extractor.Page page = new Extractor.Page(home.doc, home.url);
        Account a = new Account();
        a.url = base + "/mega/";
        a.login = "user";
        a.password = "secret";
        a.ruleBalance = Extractor.buildRule(page, pick(page, "1 234,56"));
        a.ruleFee = Extractor.buildRule(page, pick(page, "711"));
        a.ruleCharge = Extractor.buildRule(page, pick(page, "01-01-2027"));
        SimpleDate today = new SimpleDate(2026, 12, 9);
        Updater.update(a, 1000, today);
        assertNull(a.error, a.error);
        assertEquals(711.0, a.lastFee, 0.001);

        megaFee = "7";
        long h = 3600_000L;
        Updater.update(a, 2 * h, today);
        assertEquals(Fetcher.KIND_DATA, a.errorKind);
        assertTrue(a.error, a.error.startsWith("Подозрительные данные: абонплата 7 ₽"));
        assertEquals(new SimpleDate(2027, 2, 1), a.until); // старый срок не испорчен
        Updater.update(a, 3 * h, today); // повтор через час — ещё не подтверждено
        assertNotNull(a.error);
        Updater.update(a, 9 * h, today); // через 6+ часов то же значение — тариф сменился
        assertNull(a.error, a.error);
        assertEquals(7.0, a.lastFee, 0.001);
    }

    @Test
    public void pingWithoutLogin() {
        Fetcher.Ping p = Fetcher.ping(base + "/mega/");
        assertTrue(p.message, p.ok);
        assertTrue(p.hasLoginForm);
        Fetcher.Ping bad = Fetcher.ping("http://127.0.0.1:1/");
        assertFalse(bad.ok);
        assertTrue(bad.message, bad.message.startsWith("✗ Сайт недоступен"));
    }

    @Test
    public void untilFromChargeHistory() {
        Account a = new Account();
        long day = 24 * 3600_000L;
        long t0 = new SimpleDate(2026, 11, 20).toEpochDay() * day + 12 * 3600_000L;
        a.addHistory(t0, 1500);
        a.addHistory(t0 + 5 * day, 1500);
        a.addHistory(t0 + 11 * day, 789);     // 01.12 списано 711
        a.addHistory(t0 + 15 * day, 2789);    // пополнение
        a.addHistory(t0 + 19 * day, 2789);
        Charges.Result r = Charges.detect(a.history);
        assertEquals(Charges.MONTHLY, r.type);
        assertEquals(711.0, r.fee, 0.001);
        assertEquals(0, r.day); // между точками 6 дней — день неточен
        a.history.clear();
        a.addHistory(t0, 1500);
        a.addHistory(t0 + 10 * day, 1500);
        a.addHistory(t0 + 11 * day, 789);
        r = Charges.detect(a.history);
        assertEquals(1, r.day);

        Updater.Values v = new Updater.Values();
        v.balance = 2789.0;
        Updater.apply(a, v, new SimpleDate(2026, 12, 9));
        // 2789 / 711 = 3 полных списания: 01.01, 01.02, 01.03 → хватит до 01.04
        assertEquals(new SimpleDate(2027, 4, 1), a.until);
        assertEquals(Account.SOURCE_HISTORY, a.untilSource);

        // ежедневное списание
        Account d = new Account();
        for (int i = 0; i <= 10; i++) d.addHistory(t0 + i * day, 300 - 10 * i);
        r = Charges.detect(d.history);
        assertEquals(Charges.DAILY, r.type);
        assertEquals(10.0, r.perDay, 0.01);
    }

    @Test
    public void addressWithoutSchemeFallsBackToHttp() throws Exception {
        String noScheme = base.replace("http://", "") + "/mega/";
        HttpSession.Page home = new Fetcher(noScheme, "user", "secret").openEntry();
        assertTrue(home.url, home.url.startsWith("http://") && home.url.endsWith("/mega/inc/main.php"));
        // явно указанный https не подменяется на http
        try {
            new Fetcher("https://" + noScheme, "user", "secret").openEntry();
            fail();
        } catch (Fetcher.FetchException expected) {
        }
    }

    @Test
    public void wrongPasswordKeepsOldValues() {
        Account a = new Account();
        a.url = base + "/alc/";
        a.login = "abon";
        a.password = "неверно";
        a.ruleBalance = new ValueRule();
        a.ruleBalance.kind = TextScanner.NUMBER;
        a.ruleBalance.pageUrl = base + "/alc/index.php";
        a.ruleBalance.label = "текущий баланс руб";
        a.balance = 100.0;
        a.updatedAt = 1;
        Updater.update(a, 10, new SimpleDate(2026, 12, 9));
        assertNotNull(a.error);
        assertTrue(a.error, a.error.contains("неверный логин"));
        assertEquals(100.0, a.balance, 0.001);
        assertEquals(1, a.updatedAt);
    }

    @Test
    public void unreachableSite() {
        Account a = new Account();
        a.url = "http://127.0.0.1:1/";
        a.ruleBalance = new ValueRule();
        Updater.update(a, 10, new SimpleDate(2026, 12, 9));
        assertNotNull(a.error);
    }

    @Test
    public void scannerAndDates() {
        assertEquals(1234.56, TextScanner.parseNumber("1 234,56 руб."), 0.001);
        assertEquals(-5.0, TextScanner.parseNumber("−5"), 0.001);
        assertEquals(new SimpleDate(2026, 12, 14), TextScanner.parseDate("по 14.12.2026 г."));
        assertEquals(new SimpleDate(2027, 1, 1), TextScanner.parseDate("01-01-2027 00:00:00"));
        assertEquals(new SimpleDate(2027, 3, 5), TextScanner.parseDate("до 5 марта 2027"));
        java.util.List<TextScanner.Match> ms = TextScanner.scanText(0, "Конец 01-01-2027 00:00:00, тариф 711 руб");
        assertEquals(2, ms.size());
        assertEquals("01-01-2027", ms.get(0).text);
        assertEquals("711", ms.get(1).text);
        SimpleDate d = new SimpleDate(2026, 1, 31);
        assertEquals(new SimpleDate(2026, 2, 28), d.plusMonths(1, 31));
        assertEquals(d, SimpleDate.ofEpochDay(d.toEpochDay()));
        assertEquals(20462, new SimpleDate(2026, 1, 9).toEpochDay());
        assertEquals(new SimpleDate(2026, 12, 10),
                Updater.estimateUntil(100.0, 300, null, 10, new SimpleDate(2026, 12, 9)));
        assertEquals("https://stat.site.ru/", Fetcher.normalizeUrl(" stat.site.ru "));
    }

    // ---------- помощники ----------

    private Extractor.Page alcPage() throws Exception {
        HttpSession.Page home = new Fetcher(base + "/alc/", "abon", "пароль").openEntry();
        return new Extractor.Page(home.doc, home.url);
    }

    private Account alcAccount(Extractor.Page page) {
        Account a = new Account();
        a.url = base + "/alc/";
        a.login = "abon";
        a.password = "пароль";
        a.ruleBalance = Extractor.buildRule(page, pick(page, "991.17"));
        a.ruleUntil = Extractor.buildRule(page, pick(page, "14.12.2026"));
        return a;
    }

    private static TextScanner.Match pick(Extractor.Page p, String text) {
        for (TextScanner.Match m : p.matches) if (m.text.equals(text)) return m;
        throw new AssertionError("нет значения " + text);
    }

    private static Map<String, String> form(MiniServer.Request ex) {
        Map<String, String> m = new HashMap<>();
        try {
            for (String kv : new String(ex.body, "US-ASCII").split("&")) {
                int i = kv.indexOf('=');
                if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return m;
    }

    private static void redirect(MiniServer.Request ex, String to) {
        ex.redirect(to);
    }

    private static void send(MiniServer.Request ex, int code, String html) {
        ex.html(code, html);
    }
}
