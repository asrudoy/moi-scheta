package ru.asrudoy.moischeta.core;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Настройка ТВ с телефона: ТВ показывает QR со ссылкой, телефон открывает страницу в обычном браузере.
 * Вся работа (вход в кабинет, снимок страницы, правила) идёт на ТВ; телефон только показывает и нажимает.
 * Без ключа из QR сервер ничего не отдаёт.
 */
public final class SetupServer {

    public static final int DEFAULT_PORT = 8766;

    /** Доступ к данным устройства. Методы могут вызываться из разных потоков. */
    public interface Repo {
        List<Account> load();

        void put(Account a);

        void remove(String id);

        /** Город для погоды или null. */
        Weather.City city();

        void setCity(Weather.City c);

        byte[] asset(String name) throws IOException;

        String deviceName();

        /** Что-то изменилось — обновить экран ТВ. */
        void changed(String what);
    }

    /** Сеанс правки одного кабинета. */
    private static final class Session {
        Account draft;
        Fetcher fetcher;
        String fetcherKey = "";
        Extractor.Page page;
        String snapshot = "";
    }

    private final Repo repo;
    private final String key;
    private final WebServer server;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom rnd = new SecureRandom();

    public SetupServer(Repo repo) throws IOException {
        this.repo = repo;
        this.key = randomId(12);
        this.server = new WebServer(DEFAULT_PORT, this::handle);
    }

    public int port() {
        return server.port();
    }

    public String key() {
        return key;
    }

    public String url(String ip) {
        return "http://" + ip + ":" + port() + "/?k=" + key;
    }

    public void stop() {
        server.stop();
    }

    private String randomId(int n) {
        String abc = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append(abc.charAt(rnd.nextInt(abc.length())));
        return b.toString();
    }

    // =====================================================================

    WebServer.Response handle(WebServer.Request r) throws Exception {
        if (!key.equals(r.query.get("k"))) {
            return WebServer.Response.text(403, "Нет доступа. Отсканируйте QR-код на экране телевизора ещё раз.");
        }
        String p = r.path;
        if (p.equals("/") || p.equals("/index.html")) {
            return WebServer.Response.html(new String(repo.asset("web/index.html"), WebServer.UTF8));
        }
        if (p.equals("/snap")) {
            Session s = sessions.get(r.query.get("sid"));
            return WebServer.Response.html(s == null ? "<p>Сеанс закончился</p>" : s.snapshot);
        }
        if (p.equals("/api/cities")) return WebServer.Response.json(cities(r.query.get("q")));
        if (p.equals("/api/ping")) {
            Fetcher.Ping ping = Fetcher.ping(r.query.get("url") == null ? "" : r.query.get("url"));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", ping.ok);
            m.put("message", ping.message);
            return WebServer.Response.json(m);
        }
        if (!p.startsWith("/api/")) return WebServer.Response.text(404, "Нет такой страницы");

        Map<String, Object> in = r.body.length == 0 ? new LinkedHashMap<>() : Json.obj(Json.parse(r.bodyText()));
        try {
            switch (p) {
                case "/api/state": return WebServer.Response.json(state());
                case "/api/delete": return WebServer.Response.json(delete(in));
                case "/api/city": return WebServer.Response.json(setCity(in));
                case "/api/session/start": return WebServer.Response.json(start(in));
                case "/api/session/open": return WebServer.Response.json(open(in));
                case "/api/session/pick": return WebServer.Response.json(pick(in));
                case "/api/session/reset": return WebServer.Response.json(reset(in));
                case "/api/session/save": return WebServer.Response.json(save(in));
                default: return WebServer.Response.text(404, "Нет такого действия");
            }
        } catch (UserError e) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("error", e.getMessage());
            return WebServer.Response.json(m);
        }
    }

    private static final class UserError extends Exception {
        UserError(String m) {
            super(m);
        }
    }

    // ---------- состояние ----------

    private Map<String, Object> state() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("device", repo.deviceName());
        List<Object> list = new ArrayList<>();
        SimpleDate today = SimpleDate.today();
        for (Account a : repo.load()) {
            Map<String, Object> o = accountJson(a);
            o.put("balance", a.balance);
            o.put("until", a.until == null ? null : a.until.format());
            o.put("untilEstimated", a.untilEstimated);
            o.put("untilSource", (double) a.untilSource);
            Long d = a.daysLeft(today);
            o.put("daysLeft", d == null ? null : (double) d);
            o.put("error", a.error);
            o.put("level", (double) a.level(today));
            list.add(o);
        }
        m.put("accounts", list);
        List<Object> pal = new ArrayList<>();
        for (int i = 0; i < Palette.NAMES.length; i++) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("name", Palette.NAMES[i]);
            c.put("hex", Palette.hex(Palette.RGB[i]));
            pal.add(c);
        }
        m.put("palette", pal);
        Weather.City c = repo.city();
        m.put("city", c == null ? null : c.title());
        m.put("round", Money.round);
        return m;
    }

    private static Map<String, Object> accountJson(Account a) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", a.id);
        o.put("name", a.name);
        o.put("title", a.displayName());
        o.put("url", a.url);
        o.put("login", a.login);
        o.put("hasPassword", a.password != null && !a.password.isEmpty());
        o.put("color", (double) a.color);
        o.put("colorHex", Palette.hex(Palette.rgb(a)));
        o.put("order", (double) a.order);
        o.put("warnDays", (double) a.warnDays);
        o.put("feeManual", a.feeManual);
        o.put("chargeDay", (double) a.chargeDay);
        o.put("rules", rulesJson(a));
        Charges.Result h = Charges.detect(a.history);
        if (h != null) {
            Map<String, Object> hm = new LinkedHashMap<>();
            hm.put("text", h.describe());
            hm.put("monthly", h.type == Charges.MONTHLY);
            hm.put("fee", h.fee);
            hm.put("day", (double) h.day);
            o.put("history", hm);
        }
        return o;
    }

    private static List<Object> rulesJson(Account a) {
        String[] names = {"Баланс", "Оплачено до", "Абонплата", "Дата списания"};
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ValueRule v = a.rule(i);
            if (v == null) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("role", (double) i);
            o.put("name", names[i]);
            o.put("sample", v.sample);
            o.put("label", v.label);
            out.add(o);
        }
        return out;
    }

    private Map<String, Object> delete(Map<String, Object> in) {
        repo.remove(Json.str(in, "id", ""));
        repo.changed("Кабинет удалён");
        return ok();
    }

    private List<Object> cities(String q) {
        List<Object> out = new ArrayList<>();
        if (q == null || q.trim().length() < 2) return out;
        try {
            for (Weather.City c : Weather.search(q)) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("name", c.name);
                o.put("region", c.region);
                o.put("lat", c.lat);
                o.put("lon", c.lon);
                out.add(o);
            }
        } catch (IOException | RuntimeException ignored) {
            // пустой список — на странице будет «ничего не найдено»
        }
        return out;
    }

    private Map<String, Object> setCity(Map<String, Object> in) {
        Weather.City c = new Weather.City();
        c.name = Json.str(in, "name", "");
        c.region = Json.str(in, "region", "");
        c.lat = Json.num(in, "lat", 0);
        c.lon = Json.num(in, "lon", 0);
        repo.setCity(c.name.isEmpty() ? null : c);
        repo.changed(c.name.isEmpty() ? "Погода выключена" : "Город для погоды: " + c.name);
        return ok();
    }

    // ---------- правка кабинета ----------

    private Map<String, Object> start(Map<String, Object> in) {
        String id = Json.str(in, "id", "");
        Account a = null;
        for (Account x : repo.load()) if (x.id.equals(id)) a = x;
        if (a == null) {
            a = new Account();
            int max = 0;
            for (Account x : repo.load()) max = Math.max(max, x.order);
            a.order = max + 1;
        }
        Session s = new Session();
        s.draft = a;
        String sid = randomId(10);
        sessions.put(sid, s);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sid", sid);
        m.put("account", accountJson(a));
        return m;
    }

    private Session session(Map<String, Object> in) throws UserError {
        Session s = sessions.get(Json.str(in, "sid", ""));
        if (s == null) throw new UserError("Сеанс устарел — откройте кабинет заново");
        return s;
    }

    private static void applyFields(Account a, Map<String, Object> in) {
        Map<String, Object> f = Json.obj(in.get("fields"));
        if (f.isEmpty()) return;
        a.name = Json.str(f, "name", a.name).trim();
        a.url = Json.str(f, "url", a.url).trim();
        a.login = Json.str(f, "login", a.login).trim();
        String pw = Json.str(f, "password", "");
        if (!pw.isEmpty()) a.password = pw;
        a.color = (int) Json.num(f, "color", a.color);
        a.order = (int) Json.num(f, "order", a.order);
        int warn = (int) Json.num(f, "warnDays", a.warnDays);
        a.warnDays = Math.max(1, Math.min(60, warn));
        double fee = Json.num(f, "feeManual", 0);
        a.feeManual = fee > 0 ? fee : 0;
        int day = (int) Json.num(f, "chargeDay", 0);
        a.chargeDay = day >= 1 && day <= 31 ? day : 0;
    }

    private Map<String, Object> open(Map<String, Object> in) throws UserError {
        Session s = session(in);
        synchronized (s) {
            applyFields(s.draft, in);
            Account a = s.draft;
            if (a.url.isEmpty() || a.login.isEmpty() || a.password.isEmpty()) {
                throw new UserError("Заполните адрес, логин и пароль");
            }
            String fk = a.url + "\n" + a.login + "\n" + a.password;
            if (s.fetcher == null || !fk.equals(s.fetcherKey)) {
                s.fetcher = new Fetcher(a.url, a.login, a.password);
                s.fetcherKey = fk;
            }
            String url = Json.str(in, "url", "");
            HttpSession.Page hp;
            try {
                hp = url.isEmpty() ? s.fetcher.openEntry() : s.fetcher.open(url);
            } catch (Fetcher.FetchException e) {
                throw new UserError(e.getMessage());
            }
            s.page = new Extractor.Page(hp.doc, hp.url);
            s.snapshot = Snapshot.build(s.page);
            Map<String, Object> m = ok();
            m.put("url", hp.url);
            m.put("count", (double) s.page.matches.size());
            return m;
        }
    }

    private Map<String, Object> pick(Map<String, Object> in) throws UserError {
        Session s = session(in);
        synchronized (s) {
            if (s.page == null) throw new UserError("Страница кабинета ещё не открыта");
            int idx = (int) Json.num(in, "index", -1);
            int role = (int) Json.num(in, "role", -1);
            if (idx < 0 || idx >= s.page.matches.size() || role < 0 || role > 3) throw new UserError("Неверный выбор");
            TextScanner.Match m = s.page.matches.get(idx);
            boolean wantDate = role == Account.ROLE_UNTIL || role == Account.ROLE_CHARGE;
            if (wantDate != (m.kind == TextScanner.DATE)) {
                throw new UserError(wantDate ? "Это не дата — выберите голубое значение" : "Это дата — выберите жёлтое число");
            }
            ValueRule rule = Extractor.buildRule(s.page, m);
            TextScanner.Match check = Extractor.find(s.page, rule);
            s.draft.setRule(role, rule);
            Map<String, Object> o = ok();
            o.put("text", m.text.trim());
            o.put("label", rule.label);
            if (check != m) {
                o.put("warning", "При обновлении по этой подписи найдётся «" + (check == null ? "ничего" : check.text.trim())
                        + "». Попробуйте выбрать значение в другом месте страницы.");
            }
            o.put("rules", rulesJson(s.draft));
            return o;
        }
    }

    private Map<String, Object> reset(Map<String, Object> in) throws UserError {
        Session s = session(in);
        synchronized (s) {
            for (int r = 0; r < 4; r++) s.draft.setRule(r, null);
            Map<String, Object> o = ok();
            o.put("rules", rulesJson(s.draft));
            return o;
        }
    }

    private Map<String, Object> save(Map<String, Object> in) throws UserError {
        Session s = session(in);
        synchronized (s) {
            applyFields(s.draft, in);
            if (s.draft.url.isEmpty()) throw new UserError("Укажите адрес кабинета");
            Account stored = null;
            for (Account x : repo.load()) if (x.id.equals(s.draft.id)) stored = x;
            // адрес, логин, пароль или правила изменились — обновить сразу и войти заново
            if (!s.draft.sameSource(stored)) s.draft.resetUpdateState();
            repo.put(s.draft);
            repo.changed("Сохранён кабинет «" + s.draft.displayName() + "»");
            return ok();
        }
    }

    private static Map<String, Object> ok() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", true);
        return m;
    }
}
