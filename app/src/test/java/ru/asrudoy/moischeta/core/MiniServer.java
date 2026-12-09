package ru.asrudoy.moischeta.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Крошечный HTTP-сервер для тестов (com.sun.net.httpserver в Android-тестах недоступен). */
final class MiniServer {

    static final class Request {
        String method, path;
        final Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];
        // ответ
        int status = 200;
        final List<String[]> outHeaders = new ArrayList<>();
        byte[] out = new byte[0];

        String header(String name) {
            return headers.get(name.toLowerCase(Locale.ROOT));
        }

        void addHeader(String k, String v) {
            outHeaders.add(new String[]{k, v});
        }

        void redirect(String to) {
            status = 302;
            addHeader("Location", to);
        }

        void html(int code, String s) {
            status = code;
            addHeader("Content-Type", "text/html; charset=utf-8");
            out = s.getBytes(StandardCharsets.UTF_8);
        }
    }

    interface Handler {
        void handle(Request r) throws IOException;
    }

    private final ServerSocket ss;
    private volatile boolean running = true;

    MiniServer(Handler h) throws IOException {
        ss = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(() -> {
            while (running) {
                try {
                    Socket s = ss.accept();
                    Thread w = new Thread(() -> {
                        try (Socket c = s) {
                            c.setSoTimeout(1000);
                            serve(c, h);
                        } catch (IOException ignored) {
                        }
                    });
                    w.setDaemon(true);
                    w.start();
                } catch (IOException ignored) {
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    int port() {
        return ss.getLocalPort();
    }

    void stop() throws IOException {
        running = false;
        ss.close();
    }

    private static void serve(Socket s, Handler h) throws IOException {
        InputStream in = s.getInputStream();
        Request r = new Request();
        String line = readLine(in);
        if (line == null || line.isEmpty()) return;
        String[] p = line.split(" ");
        r.method = p[0];
        r.path = p[1];
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int i = line.indexOf(':');
            if (i > 0) r.headers.put(line.substring(0, i).trim().toLowerCase(Locale.ROOT), line.substring(i + 1).trim());
        }
        String len = r.header("Content-Length");
        if (len != null) {
            int n = Integer.parseInt(len);
            r.body = new byte[n];
            int off = 0;
            while (off < n) {
                int k = in.read(r.body, off, n - off);
                if (k < 0) break;
                off += k;
            }
        }
        h.handle(r);
        StringBuilder b = new StringBuilder("HTTP/1.1 ").append(r.status).append(" X\r\n");
        for (String[] kv : r.outHeaders) b.append(kv[0]).append(": ").append(kv[1]).append("\r\n");
        b.append("Content-Length: ").append(r.out.length).append("\r\nConnection: close\r\n\r\n");
        OutputStream os = s.getOutputStream();
        os.write(b.toString().getBytes(StandardCharsets.UTF_8));
        os.write(r.out);
        os.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
        }
        if (c < 0 && b.size() == 0) return null;
        return b.toString("UTF-8");
    }
}
