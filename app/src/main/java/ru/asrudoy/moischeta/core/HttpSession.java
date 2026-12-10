package ru.asrudoy.moischeta.core;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Простой «браузер без окна»: запросы с cookies, ручные переадресации (в т. ч. meta refresh
 * и простые JS-переходы), определение кодировки. Один объект — одна сессия входа.
 */
public final class HttpSession {

    public static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";
    private static final int TIMEOUT_MS = 20000;
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_HOPS = 10;

    /** Результат запроса. */
    public static final class Page {
        public final String url;
        public final Document doc;

        Page(String url, Document doc) {
            this.url = url;
            this.doc = doc;
        }
    }

    private static final class Cookie {
        String name, value, domain, path;
        boolean hostOnly;
    }

    private final List<Cookie> cookies = new ArrayList<>();
    private String referer;

    public Page get(String url) throws IOException {
        return request("GET", url, null);
    }

    public Page post(String url, String formBody) throws IOException {
        return request("POST", url, formBody);
    }

    public synchronized void clearCookies() {
        cookies.clear();
    }

    /** Cookies строками «имя\tзначение\tдомен\tпуть\t1|0» — чтобы продолжить сессию позже. */
    public synchronized String exportCookies() {
        StringBuilder b = new StringBuilder();
        for (Cookie c : cookies) {
            if (b.length() > 0) b.append('\n');
            b.append(c.name).append('\t').append(c.value).append('\t').append(c.domain).append('\t')
                    .append(c.path).append('\t').append(c.hostOnly ? '1' : '0');
        }
        return b.toString();
    }

    public synchronized void importCookies(String text) {
        if (text == null) return;
        for (String line : text.split("\n")) {
            String[] p = line.split("\t", -1);
            if (p.length < 5 || p[0].isEmpty()) continue;
            Cookie c = new Cookie();
            c.name = p[0];
            c.value = p[1];
            c.domain = p[2];
            c.path = p[3].isEmpty() ? "/" : p[3];
            c.hostOnly = p[4].equals("1");
            cookies.add(c);
        }
    }

    private Page request(String method, String url, String body) throws IOException {
        String cur = url;
        String m = method;
        String b = body;
        for (int hop = 0; hop < MAX_HOPS; hop++) {
            Raw r = once(m, cur, b);
            if (r.location != null) {
                cur = new URL(new URL(cur), r.location).toString();
                if (r.status != 307 && r.status != 308) {
                    m = "GET";
                    b = null;
                }
                continue;
            }
            if (r.status >= 400) throw new HttpStatusException(r.status, cur);
            Document doc = Jsoup.parse(new ByteArrayInputStream(r.bytes), r.charset, cur);
            referer = cur;
            String next = softRedirect(doc, cur);
            if (next != null && !next.equals(cur)) {
                cur = next;
                m = "GET";
                b = null;
                continue;
            }
            return new Page(cur, doc);
        }
        throw new IOException("Слишком много переадресаций");
    }

    public static final class HttpStatusException extends IOException {
        public final int status;

        HttpStatusException(int status, String url) {
            super("HTTP " + status + " — " + url);
            this.status = status;
        }
    }

    private static final class Raw {
        int status;
        String location;
        byte[] bytes;
        String charset;
    }

    private Raw once(String method, String url, String body) throws IOException {
        URL u = new URL(url);
        String proto = u.getProtocol();
        if (!proto.equals("http") && !proto.equals("https")) throw new IOException("Неподдерживаемый адрес: " + url);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("User-Agent", USER_AGENT);
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en;q=0.5");
            if (referer != null) c.setRequestProperty("Referer", referer);
            String ck = cookieHeader(u);
            if (!ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            if (body != null) {
                byte[] data = body.getBytes("US-ASCII");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                c.setFixedLengthStreamingMode(data.length);
                OutputStream os = c.getOutputStream();
                os.write(data);
                os.close();
            }
            Raw r = new Raw();
            r.status = c.getResponseCode();
            storeCookies(u, c.getHeaderFields());
            if (r.status >= 300 && r.status < 400) {
                r.location = c.getHeaderField("Location");
                if (r.location != null) return r;
            }
            InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
            r.bytes = in == null ? new byte[0] : readAll(in);
            r.charset = charsetOf(c.getContentType());
            return r;
        } finally {
            c.disconnect();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("Страница слишком большая");
            }
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    static String charsetOf(String contentType) {
        if (contentType == null) return null;
        Matcher m = Pattern.compile("charset=\\s*\"?([\\w\\-]+)", Pattern.CASE_INSENSITIVE).matcher(contentType);
        if (!m.find()) return null;
        String cs = m.group(1);
        try {
            java.nio.charset.Charset.forName(cs);
            return cs;
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---------- meta refresh и простые JS-переходы ----------

    private static final Pattern JS_REDIRECT = Pattern.compile(
            "(?:window\\.|document\\.|top\\.|self\\.)?location(?:\\.href)?\\s*=\\s*['\"]([^'\"]+)['\"]"
                    + "|location\\.(?:replace|assign)\\(\\s*['\"]([^'\"]+)['\"]");

    static String softRedirect(Document doc, String base) {
        for (Element meta : doc.select("meta[http-equiv]")) {
            if (!meta.attr("http-equiv").equalsIgnoreCase("refresh")) continue;
            String content = meta.attr("content");
            Matcher m = Pattern.compile("^\\s*(\\d+)\\s*[;,]\\s*(?:url\\s*=\\s*)?['\"]?([^'\"]+)", Pattern.CASE_INSENSITIVE)
                    .matcher(content);
            if (m.find() && Integer.parseInt(m.group(1)) <= 5) return resolve(base, m.group(2).trim());
        }
        // Страница почти без текста, и скрипт переводит на другую — идём туда
        if (doc.body() != null && doc.body().text().trim().length() < 80
                && doc.select("input[type=password]").isEmpty()) {
            for (Element s : doc.select("script")) {
                Matcher m = JS_REDIRECT.matcher(s.data());
                if (m.find()) return resolve(base, m.group(1) != null ? m.group(1) : m.group(2));
            }
        }
        return null;
    }

    private static String resolve(String base, String rel) {
        try {
            return new URL(new URL(base), rel).toString();
        } catch (IOException e) {
            return null;
        }
    }

    // ---------- cookies ----------

    private synchronized String cookieHeader(URL u) {
        String host = u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getPath().isEmpty() ? "/" : u.getPath();
        StringBuilder b = new StringBuilder();
        for (Cookie c : cookies) {
            boolean domainOk = c.hostOnly ? host.equals(c.domain)
                    : host.equals(c.domain) || host.endsWith("." + c.domain);
            if (!domainOk || !path.startsWith(c.path)) continue;
            if (b.length() > 0) b.append("; ");
            b.append(c.name).append('=').append(c.value);
        }
        return b.toString();
    }

    private synchronized void storeCookies(URL u, Map<String, List<String>> headers) {
        if (headers == null) return;
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null || !e.getKey().equalsIgnoreCase("Set-Cookie")) continue;
            for (String h : e.getValue()) parseSetCookie(u, h);
        }
    }

    private void parseSetCookie(URL u, String header) {
        String[] parts = header.split(";");
        int eq = parts[0].indexOf('=');
        if (eq <= 0) return;
        Cookie c = new Cookie();
        c.name = parts[0].substring(0, eq).trim();
        c.value = parts[0].substring(eq + 1).trim();
        c.domain = u.getHost().toLowerCase(Locale.ROOT);
        c.hostOnly = true;
        String p = u.getPath();
        int slash = p.lastIndexOf('/');
        c.path = slash > 0 ? p.substring(0, slash) : "/";
        boolean delete = c.value.isEmpty() || c.value.equals("deleted");
        for (int i = 1; i < parts.length; i++) {
            String a = parts[i].trim();
            int k = a.indexOf('=');
            String name = (k < 0 ? a : a.substring(0, k)).trim().toLowerCase(Locale.ROOT);
            String val = k < 0 ? "" : a.substring(k + 1).trim();
            if (name.equals("domain") && !val.isEmpty()) {
                String d = val.startsWith(".") ? val.substring(1) : val;
                d = d.toLowerCase(Locale.ROOT);
                if (c.domain.equals(d) || c.domain.endsWith("." + d)) {
                    c.domain = d;
                    c.hostOnly = false;
                }
            } else if (name.equals("path") && val.startsWith("/")) {
                c.path = val;
            } else if (name.equals("max-age")) {
                try {
                    if (Long.parseLong(val) <= 0) delete = true;
                } catch (NumberFormatException ignored) {
                }
            } else if (name.equals("expires") && val.contains("1970")) {
                delete = true;
            }
        }
        for (Iterator<Cookie> it = cookies.iterator(); it.hasNext(); ) {
            Cookie o = it.next();
            if (o.name.equals(c.name) && o.domain.equals(c.domain) && o.path.equals(c.path)) it.remove();
        }
        if (!delete) cookies.add(c);
    }
}
