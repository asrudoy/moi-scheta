package ru.asrudoy.moischeta.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.util.Locale;

import javax.net.ssl.SSLException;

/**
 * Вход в кабинет и получение его страниц. Если сайт снова показал форму входа — входит заново.
 * Может продолжить прошлую сессию (сохранённые cookies), чтобы не вводить пароль при каждом обновлении.
 */
public final class Fetcher {

    /** Вид ошибки — от него зависит, повторять ли попытку автоматически. */
    public static final String KIND_NETWORK = "network"; // сайт недоступен, не отвечает, ошибка 5xx — повторять
    public static final String KIND_AUTH = "auth";       // неверный логин/пароль, капча — НЕ повторять сам
    public static final String KIND_DATA = "data";       // значение не найдено или подозрительное — повторять
    public static final String KIND_CONFIG = "config";   // не заполнены настройки, адрес не найден (4xx) — не повторять

    public static final class FetchException extends Exception {
        public final String kind;

        public FetchException(String kind, String message) {
            super(message);
            this.kind = kind;
        }

        public FetchException(String message) {
            this(KIND_DATA, message);
        }
    }

    private final HttpSession session = new HttpSession();
    private final String login, password;
    private String entryUrl;
    /** Адрес введён без http:// / https:// — если https не откроется, пробуем http. */
    private final boolean schemeGuessed;
    private HttpSession.Page home;
    /** Продолжаем прошлую сессию: стартовую страницу и вход пропускаем, пока сайт сам не попросит. */
    private boolean resumed;

    public Fetcher(String entryUrl, String login, String password) {
        this.entryUrl = normalizeUrl(entryUrl);
        this.schemeGuessed = entryUrl != null && !entryUrl.trim().matches("(?i)^https?://.*");
        this.login = login == null ? "" : login;
        this.password = password == null ? "" : password;
    }

    /** «stat.site.ru» → «https://stat.site.ru/». */
    public static String normalizeUrl(String url) {
        String u = url == null ? "" : url.trim();
        if (u.isEmpty()) return u;
        if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
        try {
            URL parsed = new URL(u);
            if (parsed.getPath().isEmpty()) u = u + "/";
        } catch (IOException ignored) {
        }
        return u;
    }

    /** Продолжить сессию из сохранённых cookies. Пустая строка — ничего не делает. */
    public void resume(String cookies) {
        if (cookies == null || cookies.isEmpty()) return;
        session.importCookies(cookies);
        resumed = true;
    }

    public boolean isResumed() {
        return resumed;
    }

    /** Cookies текущей сессии — сохранить до следующего обновления. */
    public String exportCookies() {
        return session.exportCookies();
    }

    /** Открыть кабинет (стартовая страница после входа). */
    public HttpSession.Page openEntry() throws FetchException {
        try {
            HttpSession.Page p;
            try {
                p = session.get(entryUrl);
            } catch (IOException e) {
                if (!schemeGuessed || e instanceof UnknownHostException
                        || e instanceof HttpSession.HttpStatusException) throw e;
                entryUrl = "http://" + entryUrl.substring("https://".length());
                p = session.get(entryUrl);
            }
            if (LoginForm.find(p.doc) != null) p = login(p);
            home = p;
            return p;
        } catch (IOException e) {
            throw network(e);
        }
    }

    /** Открыть страницу кабинета; если сайт показал форму входа — войти и повторить. */
    public HttpSession.Page open(String url) throws FetchException {
        if (home == null && !resumed) openEntry();
        if (home != null && sameUrl(home.url, url)) return home;
        try {
            HttpSession.Page p = session.get(url);
            if (LoginForm.find(p.doc) != null) {
                p = login(p);
                if (!sameUrl(p.url, url)) {
                    p = session.get(url);
                    if (LoginForm.find(p.doc) != null) {
                        throw new FetchException(KIND_AUTH, "Сайт снова просит вход на странице " + url);
                    }
                }
            }
            return p;
        } catch (IOException e) {
            throw network(e);
        }
    }

    private HttpSession.Page login(HttpSession.Page p) throws IOException, FetchException {
        LoginForm f = LoginForm.find(p.doc);
        if (f == null || !f.isUsable()) {
            throw new FetchException(KIND_AUTH, "Не удалось найти поля логина и пароля на странице входа");
        }
        if (login.isEmpty() || password.isEmpty()) throw new FetchException(KIND_CONFIG, "Не указан логин или пароль");
        String body = f.encode(login, password);
        HttpSession.Page r = f.post ? session.post(f.action, body)
                : session.get(f.action + (f.action.contains("?") ? "&" : "?") + body);
        if (LoginForm.find(r.doc) != null) {
            throw new FetchException(KIND_AUTH, "Вход не удался: неверный логин или пароль (или сайт требует капчу)");
        }
        return r;
    }

    static boolean sameUrl(String a, String b) {
        return strip(a).equals(strip(b));
    }

    private static String strip(String u) {
        if (u == null) return "";
        String s = u.replaceFirst("(?i)^https?://", "").replaceFirst("#.*$", "");
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.toLowerCase(Locale.ROOT);
    }

    static FetchException network(IOException e) {
        if (e instanceof HttpSession.HttpStatusException) {
            int st = ((HttpSession.HttpStatusException) e).status;
            boolean temporary = st >= 500 || st == 429 || st == 408;
            return new FetchException(temporary ? KIND_NETWORK : KIND_CONFIG, describe(e));
        }
        return new FetchException(KIND_NETWORK, describe(e));
    }

    public static String describe(IOException e) {
        if (e instanceof UnknownHostException) return "Сайт недоступен: нет сети или неверный адрес";
        if (e instanceof SocketTimeoutException || e instanceof InterruptedIOException) return "Сайт не отвечает";
        if (e instanceof ConnectException) return "Сайт недоступен";
        if (e instanceof SSLException) return "Ошибка защищённого соединения с сайтом";
        if (e instanceof HttpSession.HttpStatusException) {
            return "Сайт ответил ошибкой " + ((HttpSession.HttpStatusException) e).status;
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "Ошибка сети" : m;
    }

    // ---------- «Пинг»: отвечает ли сайт, без входа ----------

    public static final class Ping {
        public boolean ok;
        public String message = "";
        public String finalUrl = "";
        public long ms;
        public boolean hasLoginForm;
    }

    /** Открыть адрес без логина и пароля и сказать, отвечает ли сайт. */
    public static Ping ping(String url) {
        Ping r = new Ping();
        String u = normalizeUrl(url);
        if (u.isEmpty()) {
            r.message = "Адрес не указан";
            return r;
        }
        boolean guessed = !url.trim().matches("(?i)^https?://.*");
        long t0 = System.currentTimeMillis();
        HttpSession s = new HttpSession();
        try {
            HttpSession.Page p;
            try {
                p = s.get(u);
            } catch (IOException e) {
                if (!guessed || e instanceof UnknownHostException || e instanceof HttpSession.HttpStatusException) throw e;
                u = "http://" + u.substring("https://".length());
                p = s.get(u);
            }
            r.ok = true;
            r.finalUrl = p.url;
            r.hasLoginForm = LoginForm.find(p.doc) != null;
        } catch (IOException e) {
            r.ok = false;
            r.message = describe(e);
        }
        r.ms = System.currentTimeMillis() - t0;
        String time = String.format(Locale.ROOT, "%.1f", r.ms / 1000.0).replace('.', ',') + " с";
        if (r.ok) {
            r.message = "✓ Сайт отвечает · " + time + "\n" + r.finalUrl
                    + (r.hasLoginForm ? "\nНа странице есть форма входа" : "");
        } else {
            r.message = "✗ " + r.message + " · " + time;
        }
        return r;
    }
}
