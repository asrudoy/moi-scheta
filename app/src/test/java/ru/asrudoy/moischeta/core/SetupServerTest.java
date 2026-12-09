package ru.asrudoy.moischeta.core;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Настройка ТВ с телефона: API сервера на учебном кабинете. */
public class SetupServerTest {

    /** Учебный кабинет: вход по форме, баланс на /cab. */
    static MiniServer site() throws IOException {
        return new MiniServer(r -> {
            String c = r.header("Cookie");
            boolean auth = c != null && c.contains("sid=ok");
            if (r.path.startsWith("/login") && r.method.equals("POST")) {
                String b = new String(r.body, StandardCharsets.UTF_8);
                if (b.contains("login=u") && b.contains("password=p")) {
                    r.addHeader("Set-Cookie", "sid=ok; path=/");
                    r.redirect("/cab");
                } else {
                    r.redirect("/");
                }
            } else if (r.path.equals("/cab") && auth) {
                r.html(200, "<html><body><h3>Кабинет</h3><div>Баланс: <b>250,00</b> руб.</div>"
                        + "<div>Оплачено до 20.12.2026</div><a href='/pay'>Платежи</a></body></html>");
            } else if (r.path.equals("/pay") && auth) {
                r.html(200, "<html><body>Последний платёж 500 руб.</body></html>");
            } else {
                r.html(200, "<html><body><form method=post action='/login'><input name=login>"
                        + "<input type=password name=password></form></body></html>");
            }
        });
    }

    static final class MemRepo implements SetupServer.Repo {
        final List<Account> list = new ArrayList<>();
        Weather.City city;
        final List<String> events = new ArrayList<>();

        public synchronized List<Account> load() {
            List<Account> out = new ArrayList<>();
            for (Account a : list) out.add(a.copy());
            return out;
        }

        public synchronized void put(Account a) {
            for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(a.id)) { list.set(i, a.copy()); return; }
            list.add(a.copy());
        }

        public synchronized void remove(String id) {
            list.removeIf(a -> a.id.equals(id));
        }

        public Weather.City city() { return city; }

        public void setCity(Weather.City c) { city = c; }

        public byte[] asset(String name) throws IOException {
            return java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("src/main/assets/" + name).toFile().exists()
                    ? java.nio.file.Paths.get("src/main/assets/" + name)
                    : java.nio.file.Paths.get("app/src/main/assets/" + name));
        }

        public String deviceName() { return "Тестовый ТВ"; }

        public void changed(String what) { events.add(what); }
    }

    private MiniServer site;
    private SetupServer srv;
    private MemRepo repo;
    private String base;

    @Before
    public void start() throws IOException {
        site = site();
        repo = new MemRepo();
        srv = new SetupServer(repo);
        base = "http://127.0.0.1:" + srv.port();
    }

    @After
    public void stop() throws IOException {
        srv.stop();
        site.stop();
    }

    @Test
    public void addAccountFromPhone() throws Exception {
        assertEquals(403, status(base + "/api/state", null));
        assertTrue(text(base + "/?k=" + srv.key(), null).contains("Мои счета"));

        Map<String, Object> st = obj(base + "/api/session/start?k=" + srv.key(), "{\"id\":\"\"}");
        String sid = Json.str(st, "sid", "");
        String fields = "{\"name\":\"Дом\",\"url\":\"http://127.0.0.1:" + site.port() + "/\",\"login\":\"u\",\"password\":\"p\",\"color\":2,\"order\":5}";
        Map<String, Object> op = obj(base + "/api/session/open?k=" + srv.key(), "{\"sid\":\"" + sid + "\",\"fields\":" + fields + "}");
        assertNull(op.get("error"));
        assertTrue(Json.str(op, "url", "").endsWith("/cab"));

        String snap = text(base + "/snap?k=" + srv.key() + "&sid=" + sid, null);
        assertTrue(snap.contains("ms-pick"));
        assertTrue(snap.contains("parent.msPick"));

        // найти номер значения «250,00» и «20.12.2026» в снимке
        int bal = indexOf(snap, "250,00"), date = indexOf(snap, "20.12.2026");
        Map<String, Object> wrong = obj(base + "/api/session/pick?k=" + srv.key(),
                "{\"sid\":\"" + sid + "\",\"index\":" + date + ",\"role\":0}");
        assertNotNull(wrong.get("error"));
        Map<String, Object> pk = obj(base + "/api/session/pick?k=" + srv.key(),
                "{\"sid\":\"" + sid + "\",\"index\":" + bal + ",\"role\":0}");
        assertEquals("баланс", Json.str(pk, "label", ""));
        obj(base + "/api/session/pick?k=" + srv.key(), "{\"sid\":\"" + sid + "\",\"index\":" + date + ",\"role\":1}");

        // переход по ссылке внутри кабинета
        Map<String, Object> pay = obj(base + "/api/session/open?k=" + srv.key(),
                "{\"sid\":\"" + sid + "\",\"url\":\"http://127.0.0.1:" + site.port() + "/pay\"}");
        assertTrue(Json.str(pay, "url", "").endsWith("/pay"));

        Map<String, Object> sv = obj(base + "/api/session/save?k=" + srv.key(), "{\"sid\":\"" + sid + "\",\"fields\":" + fields + "}");
        assertEquals(Boolean.TRUE, sv.get("ok"));
        assertEquals(1, repo.list.size());
        Account a = repo.list.get(0);
        assertEquals("Дом", a.name);
        assertEquals("p", a.password);
        assertEquals(2, a.color);
        assertEquals(5, a.order);

        Updater.update(a, 1, new SimpleDate(2026, 12, 9));
        assertNull(a.error);
        assertEquals(250.0, a.balance, 0.001);
        assertEquals(new SimpleDate(2026, 12, 20), a.until);

        // пароль не уходит обратно на телефон
        String state = text(base + "/api/state?k=" + srv.key(), null);
        assertFalse(state.contains("\"p\""));
        assertTrue(state.contains("\"hasPassword\":true"));
    }

    private static int indexOf(String snap, String value) {
        int i = snap.indexOf(">" + value + "</span>");
        String head = snap.substring(0, i);
        int d = head.lastIndexOf("data-ms=\"");
        return Integer.parseInt(head.substring(d + 9, head.indexOf('"', d + 9)));
    }

    private static Map<String, Object> obj(String url, String body) throws IOException {
        return Json.obj(Json.parse(text(url, body)));
    }

    private static int status(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        return c.getResponseCode();
    }

    static String text(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            OutputStream os = c.getOutputStream();
            os.write(body.getBytes(StandardCharsets.UTF_8));
            os.close();
        }
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
