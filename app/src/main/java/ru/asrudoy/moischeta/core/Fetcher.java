package ru.asrudoy.moischeta.core;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;

import javax.net.ssl.SSLException;

/** Вход в кабинет и получение его страниц; при истёкшей сессии входит заново. */
public final class Fetcher {

    public static final class FetchException extends Exception {
        public FetchException(String message) {
            super(message);
        }
    }

    private final HttpSession session = new HttpSession();
    private final String login, password;
    private String entryUrl;
    /** Адрес введён без http:// / https:// — если https не откроется, пробуем http. */
    private final boolean schemeGuessed;
    private HttpSession.Page home;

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
            throw new FetchException(describe(e));
        }
    }

    /** Открыть страницу кабинета; если сайт снова показал форму входа — войти и повторить. */
    public HttpSession.Page open(String url) throws FetchException {
        if (home == null) openEntry();
        if (sameUrl(home.url, url)) return home;
        try {
            HttpSession.Page p = session.get(url);
            if (LoginForm.find(p.doc) != null) {
                p = login(p);
                if (!sameUrl(p.url, url)) {
                    p = session.get(url);
                    if (LoginForm.find(p.doc) != null) {
                        throw new FetchException("Сайт снова просит вход на странице " + url);
                    }
                }
            }
            return p;
        } catch (IOException e) {
            throw new FetchException(describe(e));
        }
    }

    private HttpSession.Page login(HttpSession.Page p) throws IOException, FetchException {
        LoginForm f = LoginForm.find(p.doc);
        if (f == null || !f.isUsable()) {
            throw new FetchException("Не удалось найти поля логина и пароля на странице входа");
        }
        if (login.isEmpty() || password.isEmpty()) throw new FetchException("Не указан логин или пароль");
        String body = f.encode(login, password);
        HttpSession.Page r = f.post ? session.post(f.action, body)
                : session.get(f.action + (f.action.contains("?") ? "&" : "?") + body);
        if (LoginForm.find(r.doc) != null) {
            throw new FetchException("Вход не удался: неверный логин или пароль (или сайт требует капчу)");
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
        return s.toLowerCase(java.util.Locale.ROOT);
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
}
