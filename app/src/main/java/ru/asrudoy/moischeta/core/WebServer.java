package ru.asrudoy.moischeta.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Простой HTTP-сервер для домашней сети: поток на каждое подключение, без keep-alive. */
public final class WebServer {

    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_BODY = 1024 * 1024;

    public static final class Request {
        public String method, path;
        public final Map<String, String> query = new HashMap<>();
        public final Map<String, String> headers = new HashMap<>();
        public byte[] body = new byte[0];

        public String bodyText() {
            return new String(body, UTF8);
        }
    }

    public static final class Response {
        public int status = 200;
        public String type = "text/plain; charset=utf-8";
        public byte[] body = new byte[0];

        public static Response text(int status, String s) {
            Response r = new Response();
            r.status = status;
            r.body = s.getBytes(UTF8);
            return r;
        }

        public static Response html(String s) {
            Response r = text(200, s);
            r.type = "text/html; charset=utf-8";
            return r;
        }

        public static Response json(Object o) {
            Response r = text(200, Json.write(o));
            r.type = "application/json; charset=utf-8";
            return r;
        }
    }

    public interface Handler {
        Response handle(Request r) throws Exception;
    }

    private final ServerSocket socket;
    private final Handler handler;
    private volatile boolean running = true;

    public WebServer(int preferredPort, Handler handler) throws IOException {
        this.handler = handler;
        ServerSocket s;
        try {
            s = new ServerSocket(preferredPort);
        } catch (IOException e) {
            s = new ServerSocket(0);
        }
        socket = s;
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket c = socket.accept();
                    if (!running) {
                        c.close();
                        break;
                    }
                    Thread w = new Thread(() -> serve(c), "web-conn");
                    w.setDaemon(true);
                    w.start();
                } catch (IOException ignored) {
                    // сокет закрыт или сбой одного подключения
                }
            }
        }, "web-server");
        t.setDaemon(true);
        t.start();
    }

    public int port() {
        return socket.getLocalPort();
    }

    public void stop() {
        running = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private void serve(Socket s) {
        try {
            s.setSoTimeout(60000);
            Request r = read(s.getInputStream());
            if (r == null) return;
            Response resp;
            try {
                resp = handler.handle(r);
            } catch (Exception e) {
                resp = Response.text(500, "Ошибка: " + e);
            }
            write(s.getOutputStream(), resp);
        } catch (IOException ignored) {
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static Request read(InputStream in) throws IOException {
        String first = line(in);
        if (first == null || first.isEmpty()) return null;
        String[] p = first.split(" ");
        if (p.length < 2) return null;
        Request r = new Request();
        r.method = p[0].toUpperCase(Locale.ROOT);
        String target = p[1];
        int q = target.indexOf('?');
        r.path = q < 0 ? target : target.substring(0, q);
        if (q >= 0) parseQuery(target.substring(q + 1), r.query);
        String h;
        while ((h = line(in)) != null && !h.isEmpty()) {
            int i = h.indexOf(':');
            if (i > 0) r.headers.put(h.substring(0, i).trim().toLowerCase(Locale.ROOT), h.substring(i + 1).trim());
        }
        String len = r.headers.get("content-length");
        if (len != null) {
            int n = Integer.parseInt(len.trim());
            if (n < 0 || n > MAX_BODY) throw new IOException("body too large");
            r.body = new byte[n];
            int off = 0;
            while (off < n) {
                int k = in.read(r.body, off, n - off);
                if (k < 0) break;
                off += k;
            }
        }
        return r;
    }

    static void parseQuery(String q, Map<String, String> out) {
        for (String kv : q.split("&")) {
            if (kv.isEmpty()) continue;
            int i = kv.indexOf('=');
            try {
                String k = URLDecoder.decode(i < 0 ? kv : kv.substring(0, i), "UTF-8");
                String v = i < 0 ? "" : URLDecoder.decode(kv.substring(i + 1), "UTF-8");
                out.put(k, v);
            } catch (IllegalArgumentException | IOException ignored) {
            }
        }
    }

    private static void write(OutputStream os, Response r) throws IOException {
        String head = "HTTP/1.1 " + r.status + " " + (r.status == 200 ? "OK" : "Error") + "\r\n"
                + "Content-Type: " + r.type + "\r\n"
                + "Content-Length: " + r.body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        os.write(head.getBytes(UTF8));
        os.write(r.body);
        os.flush();
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) throw new IOException("line too long");
        }
        if (c < 0 && b.size() == 0) return null;
        return new String(b.toByteArray(), UTF8);
    }
}
