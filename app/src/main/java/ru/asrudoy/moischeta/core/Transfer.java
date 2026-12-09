package ru.asrudoy.moischeta.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.Charset;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Перенос кабинетов между устройствами в домашней сети. Принимающее устройство запускает
 * {@link Server} и показывает код; отправляющее шифрует пакет этим кодом и шлёт его {@link #send}.
 * Без верного кода пакет не расшифровать, после нескольких неверных попыток приём закрывается.
 */
public final class Transfer {

    public static final int DEFAULT_PORT = 8765;
    public static final String SERVICE_TYPE = "_moischeta._tcp.";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final byte[] MAGIC = {'M', 'S', '1'};
    private static final int ITERATIONS = 20000;
    private static final int MAX_BODY = 2 * 1024 * 1024;
    private static final int MAX_BAD_TRIES = 10;

    private Transfer() {
    }

    // ---------- код и шифрование ----------

    public static String newCode() {
        return String.format(Locale.ROOT, "%06d", new SecureRandom().nextInt(1000000));
    }

    public static final class BadCodeException extends Exception {
        BadCodeException() {
            super("Неверный код");
        }
    }

    public static byte[] encrypt(byte[] plain, String code) throws GeneralSecurityException {
        SecureRandom rnd = new SecureRandom();
        byte[] salt = new byte[16], iv = new byte[12];
        rnd.nextBytes(salt);
        rnd.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(code, salt), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[MAGIC.length + salt.length + iv.length + ct.length];
        System.arraycopy(MAGIC, 0, out, 0, 3);
        System.arraycopy(salt, 0, out, 3, 16);
        System.arraycopy(iv, 0, out, 19, 12);
        System.arraycopy(ct, 0, out, 31, ct.length);
        return out;
    }

    public static byte[] decrypt(byte[] data, String code) throws BadCodeException {
        if (data.length < 31 + 16 || data[0] != 'M' || data[1] != 'S' || data[2] != '1') throw new BadCodeException();
        try {
            byte[] salt = new byte[16], iv = new byte[12];
            System.arraycopy(data, 3, salt, 0, 16);
            System.arraycopy(data, 19, iv, 0, 12);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(code, salt), new GCMParameterSpec(128, iv));
            return c.doFinal(data, 31, data.length - 31);
        } catch (GeneralSecurityException e) {
            throw new BadCodeException();
        }
    }

    private static SecretKeySpec key(String code, byte[] salt) throws GeneralSecurityException {
        // PBKDF2WithHmacSHA1 есть на всех Android с 5-й версии
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
        byte[] k = f.generateSecret(new PBEKeySpec(code.toCharArray(), salt, ITERATIONS, 256)).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    // ---------- приём ----------

    /** Что делать с расшифрованным пакетом. Возвращает текст ответа отправителю. */
    public interface Receiver {
        String onPayload(byte[] plain) throws Exception;

        void onStopped(String reason);
    }

    /** Приёмник в локальной сети. Один объект — один сеанс приёма с одним кодом. */
    public static final class Server {
        private final ServerSocket socket;
        private final String code;
        private final String deviceName;
        private final Receiver receiver;
        private volatile boolean running = true;
        private int badTries;

        public Server(String code, String deviceName, Receiver receiver) throws IOException {
            this.code = code;
            this.deviceName = deviceName;
            this.receiver = receiver;
            ServerSocket s;
            try {
                s = new ServerSocket(DEFAULT_PORT);
            } catch (IOException e) {
                s = new ServerSocket(0); // порт занят — любой свободный
            }
            socket = s;
            Thread t = new Thread(this::loop, "transfer-server");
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

        private void loop() {
            while (running) {
                try (Socket s = socket.accept()) {
                    if (!running) break; // подключение пришло в момент остановки — не обслуживаем
                    s.setSoTimeout(15000);
                    handle(s);
                } catch (IOException ignored) {
                    // следующее подключение
                }
            }
        }

        private void handle(Socket s) throws IOException {
            InputStream in = s.getInputStream();
            String first = readLine(in);
            if (first == null) return;
            String[] p = first.split(" ");
            if (p.length < 2) return;
            int len = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int i = line.indexOf(':');
                if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase("Content-Length")) {
                    try {
                        len = Integer.parseInt(line.substring(i + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            String path = p[1];
            if (p[0].equals("GET") && path.startsWith("/ping")) {
                reply(s, 200, "moischeta|" + deviceName);
                return;
            }
            if (!p[0].equals("POST") || !path.startsWith("/import") || len <= 0 || len > MAX_BODY) {
                reply(s, 404, "not found");
                return;
            }
            byte[] body = new byte[len];
            int off = 0;
            while (off < len) {
                int k = in.read(body, off, len - off);
                if (k < 0) break;
                off += k;
            }
            byte[] plain;
            try {
                plain = decrypt(body, code);
            } catch (BadCodeException e) {
                badTries++;
                reply(s, 403, "Неверный код");
                if (badTries >= MAX_BAD_TRIES) {
                    stop();
                    receiver.onStopped("Слишком много попыток с неверным кодом. Приём остановлен.");
                }
                return;
            }
            String answer;
            try {
                answer = receiver.onPayload(plain);
            } catch (Exception e) {
                reply(s, 500, "Ошибка: " + e.getMessage());
                return;
            }
            reply(s, 200, answer);
        }

        private static void reply(Socket s, int status, String text) throws IOException {
            byte[] b = text.getBytes(UTF8);
            String head = "HTTP/1.1 " + status + " X\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                    + b.length + "\r\nConnection: close\r\n\r\n";
            OutputStream os = s.getOutputStream();
            os.write(head.getBytes(UTF8));
            os.write(b);
            os.flush();
        }

        private static String readLine(InputStream in) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int c;
            while ((c = in.read()) >= 0) {
                if (c == '\n') break;
                if (c != '\r') b.write(c);
                if (b.size() > 8192) throw new IOException("line too long");
            }
            if (c < 0 && b.size() == 0) return null;
            return new String(b.toByteArray(), UTF8);
        }
    }

    // ---------- отправка ----------

    /** Отправить пакет. Возвращает ответ получателя; при неверном коде — BadCodeException. */
    public static String send(String host, int port, String code, byte[] plain)
            throws IOException, BadCodeException, GeneralSecurityException {
        byte[] data = encrypt(plain, code);
        URL u = new URL("http", host, port, "/import");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(20000);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setFixedLengthStreamingMode(data.length);
            OutputStream os = c.getOutputStream();
            os.write(data);
            os.close();
            int st = c.getResponseCode();
            InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : readAll(in);
            if (st == 403) throw new BadCodeException();
            if (st != 200) throw new IOException(text.isEmpty() ? "Ошибка " + st : text);
            return text;
        } finally {
            c.disconnect();
        }
    }

    /** Проверить, что по адресу отвечает «Мои счета». Возвращает имя устройства или null. */
    public static String ping(String host, int port) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http", host, port, "/ping").openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            try {
                if (c.getResponseCode() != 200) return null;
                String t = readAll(c.getInputStream());
                return t.startsWith("moischeta|") ? t.substring(10) : null;
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try {
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        } finally {
            in.close();
        }
        return new String(b.toByteArray(), UTF8);
    }

    // ---------- слияние ----------

    /** Итог слияния. */
    public static final class MergeResult {
        public final List<Account> accounts = new ArrayList<>();
        public int added, updated;
    }

    /** Ключ «тот же кабинет»: адрес без http(s) и «/» на конце + логин. */
    public static String sameKey(Account a) {
        String u = Fetcher.normalizeUrl(a.url).replaceFirst("(?i)^https?://", "");
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return (u + "|" + (a.login == null ? "" : a.login.trim())).toLowerCase(Locale.ROOT);
    }

    /** Добавить пришедшие кабинеты; совпадающие (адрес + логин) заменяются, их место в списке сохраняется. */
    public static MergeResult merge(List<Account> existing, List<Account> incoming) {
        MergeResult r = new MergeResult();
        for (Account a : existing) r.accounts.add(a);
        for (Account in : incoming) {
            boolean found = false;
            for (int i = 0; i < r.accounts.size(); i++) {
                Account old = r.accounts.get(i);
                if (sameKey(old).equals(sameKey(in))) {
                    in.id = old.id;
                    in.order = old.order;
                    r.accounts.set(i, in);
                    r.updated++;
                    found = true;
                    break;
                }
            }
            if (!found) {
                for (Account o : r.accounts) {
                    if (o.id.equals(in.id)) {
                        in.id = java.util.UUID.randomUUID().toString();
                        break;
                    }
                }
                r.accounts.add(in);
                r.added++;
            }
        }
        return r;
    }

    /** IPv4-адреса этого устройства в локальной сети — показать на экране для ручного ввода. */
    public static List<String> localAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) out.add(a.getHostAddress());
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }
}
