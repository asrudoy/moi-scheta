package ru.asrudoy.moischeta.core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

/** Проверка ядра на двух учебных «кабинетах», устроенных как реальные сайты провайдеров. */
public class CoreTest {

    private HttpServer server;
    private String base;

    // состояние «сайтов»
    private String megaBalance = "1 234,56";
    private String alcBalance = "991.17";
    private String alcDate = "14.12.2026";
    private boolean alcNewLayout = false;
    private final Map<String, String> alcTokens = new HashMap<>();
    private int alcLogins = 0;

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/mega/", this::mega);
        server.createContext("/alc/", this::alc);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    // ---------- «Мегалайн»: форма без токенов, кабинет в /inc/main.php, даты ДД-ММ-ГГГГ ----------

    private void mega(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String cookie = ex.getRequestHeaders().getFirst("Cookie");
        boolean auth = cookie != null && cookie.contains("mega_sid=ok");
        if (path.equals("/mega/")) {
            send(ex, 200, "<html><body><h1>Мегалайн</h1><form action='login.php' method='post'>"
                    + "Логин <input name='login'> Пароль <input type='password' name='password'>"
                    + "<input type='submit' value='Войти'></form></body></html>");
        } else if (path.equals("/mega/login.php")) {
            Map<String, String> f = form(ex);
            if ("user".equals(f.get("login")) && "secret".equals(f.get("password"))) {
                ex.getResponseHeaders().add("Set-Cookie", "mega_sid=ok; path=/");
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
                    + "<p>Тариф: Безлимит 100 - 711 руб/мес</p>"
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

    private void alc(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String cookie = ex.getRequestHeaders().getFirst("Cookie");
        String sid = null;
        if (cookie != null) {
            for (String c : cookie.split(";\\s*")) if (c.startsWith("PHPSESSID=")) sid = c.substring(10);
        }
        if (sid == null) {
            sid = UUID.randomUUID().toString();
            ex.getResponseHeaders().add("Set-Cookie", "PHPSESSID=" + sid + "; path=/; HttpOnly");
        }
        if (path.equals("/alc/")) {
            redirect(ex, "/alc/login.php");
        } else if (path.equals("/alc/login.php") && ex.getRequestMethod().equals("GET")) {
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

    private static TextScanner.Match pick(Extractor.Page p, String text) {
        for (TextScanner.Match m : p.matches) if (m.text.equals(text)) return m;
        throw new AssertionError("нет значения " + text);
    }

    private static Map<String, String> form(HttpExchange ex) throws IOException {
        InputStream in = ex.getRequestBody();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        Map<String, String> m = new HashMap<>();
        for (String kv : b.toString("US-ASCII").split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
        }
        return m;
    }

    private static void redirect(HttpExchange ex, String to) throws IOException {
        ex.getResponseHeaders().add("Location", to);
        ex.sendResponseHeaders(302, -1);
        ex.close();
    }

    private static void send(HttpExchange ex, int code, String html) throws IOException {
        byte[] b = html.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(code, b.length);
        OutputStream os = ex.getResponseBody();
        os.write(b);
        os.close();
    }
}
