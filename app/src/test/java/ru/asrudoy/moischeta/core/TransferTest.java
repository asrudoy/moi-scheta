package ru.asrudoy.moischeta.core;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class TransferTest {

    @Test
    public void codeEncryption() throws Exception {
        String code = Transfer.newCode();
        assertEquals(6, code.length());
        byte[] data = "кабинеты".getBytes(StandardCharsets.UTF_8);
        byte[] enc = Transfer.encrypt(data, code);
        assertArrayEquals(data, Transfer.decrypt(enc, code));
        String wrong = code.equals("000000") ? "000001" : "000000";
        try {
            Transfer.decrypt(enc, wrong);
            fail();
        } catch (Transfer.BadCodeException expected) {
        }
    }

    @Test
    public void sendToServer() throws Exception {
        AtomicReference<String> got = new AtomicReference<>();
        Transfer.Server srv = new Transfer.Server("123456", "Телевизор", new Transfer.Receiver() {
            @Override
            public String onPayload(byte[] plain) {
                got.set(new String(plain, StandardCharsets.UTF_8));
                return "Получено: 2";
            }

            @Override
            public void onStopped(String reason) {
            }
        });
        try {
            assertEquals("Телевизор", Transfer.ping("127.0.0.1", srv.port()));
            try {
                Transfer.send("127.0.0.1", srv.port(), "654321", "x".getBytes(StandardCharsets.UTF_8));
                fail();
            } catch (Transfer.BadCodeException expected) {
            }
            assertNull(got.get());
            String ans = Transfer.send("127.0.0.1", srv.port(), "123456", "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
            assertEquals("Получено: 2", ans);
            assertEquals("{\"a\":1}", got.get());
        } finally {
            srv.stop();
        }
        assertNull(Transfer.ping("127.0.0.1", srv.port()));
    }

    @Test
    public void mergeBySiteAndLogin() {
        Account a = acc("https://stat.megalink.net.ru/", "user", 1);
        Account b = acc("stat.alchevsk.net.ru", "abon", 2);
        Account a2 = acc("stat.megalink.net.ru", "user", 7);
        a2.name = "Мегалайн (с телефона)";
        Account c = acc("stats.m3x.org", "x", 3);
        c.id = b.id; // совпадающий id другого кабинета не должен затереть его
        Transfer.MergeResult r = Transfer.merge(new ArrayList<>(Arrays.asList(a, b)), Arrays.asList(a2, c));
        assertEquals(1, r.updated);
        assertEquals(1, r.added);
        assertEquals(3, r.accounts.size());
        assertEquals("Мегалайн (с телефона)", r.accounts.get(0).name);
        assertEquals(a.id, r.accounts.get(0).id);
        assertEquals(1, r.accounts.get(0).order);
        assertNotEquals(b.id, r.accounts.get(2).id);
    }

    private static Account acc(String url, String login, int order) {
        Account a = new Account();
        a.url = url;
        a.login = login;
        a.order = order;
        return a;
    }
}
