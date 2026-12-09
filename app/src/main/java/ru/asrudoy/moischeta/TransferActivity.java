package ru.asrudoy.moischeta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.Charset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.Transfer;

/**
 * Перенос кабинетов между устройствами в домашней сети.
 * Режим «получить»: устройство ждёт пакет и показывает код. Режим «передать»: находит такие устройства
 * в сети (или по адресу) и отправляет все кабинеты, зашифрованные этим кодом.
 */
public class TransferActivity extends Activity {

    static final String EXTRA_MODE = "mode";
    static final String MODE_RECEIVE = "receive";
    static final String MODE_SEND = "send";

    private static final String NSD_TYPE = "_moischeta._tcp";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Store store;
    private LinearLayout col;
    private TextView status;
    private NsdManager nsd;

    // приём
    private Transfer.Server server;
    private NsdManager.RegistrationListener registration;

    // отправка
    private NsdManager.DiscoveryListener discovery;
    private final Queue<NsdServiceInfo> toResolve = new ArrayDeque<>();
    private boolean resolving;
    private final Set<String> shownHosts = new HashSet<>();
    private LinearLayout devices;
    private TextView searching;
    private EditText codeField;
    private boolean sending;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(this, 20);
        col.setPadding(p, p, p, p);
        int maxW = Math.min(Ui.px(this, 640), getResources().getDisplayMetrics().widthPixels);
        LinearLayout outer = new LinearLayout(this);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(col, new LinearLayout.LayoutParams(maxW, -2));
        scroll.addView(outer, new ViewGroup.LayoutParams(-1, -2));
        setContentView(scroll);

        if (MODE_SEND.equals(getIntent().getStringExtra(EXTRA_MODE))) buildSend();
        else buildReceive();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.shutdownNow();
        if (server != null) server.stop();
        try {
            if (registration != null) nsd.unregisterService(registration);
        } catch (RuntimeException ignored) {
        }
        try {
            if (discovery != null) nsd.stopServiceDiscovery(discovery);
        } catch (RuntimeException ignored) {
        }
    }

    private static String deviceName() {
        String m = Build.MODEL == null ? "" : Build.MODEL.trim();
        String b = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        if (!b.isEmpty() && !m.toLowerCase().startsWith(b.toLowerCase())) m = b + " " + m;
        return m.isEmpty() ? "Android" : m;
    }

    // =====================================================================
    // Приём
    // =====================================================================

    private void buildReceive() {
        col.addView(Ui.bold(Ui.text(this, "Получить кабинеты", 24, Ui.TEXT)));
        col.addView(Ui.text(this, "На другом устройстве откройте «Мои счета» → «Ещё…» → «Передать кабинеты на другое устройство», "
                + "выберите «" + deviceName() + "» и введите код:", 17, Ui.MUTED), Ui.lp(-1, -2, Ui.px(this, 12)));

        String code = Transfer.newCode();
        TextView codeView = Ui.bold(Ui.text(this, code.substring(0, 3) + " " + code.substring(3), 64, Ui.ACCENT));
        codeView.setGravity(Gravity.CENTER);
        col.addView(codeView, Ui.lp(-1, -2, Ui.px(this, 16)));

        status = Ui.text(this, "Ожидание…", 18, Ui.TEXT);
        status.setGravity(Gravity.CENTER);
        col.addView(status, Ui.lp(-1, -2, Ui.px(this, 12)));

        try {
            server = new Transfer.Server(code, deviceName(), new Transfer.Receiver() {
                @Override
                public String onPayload(byte[] plain) throws Exception {
                    return receive(plain);
                }

                @Override
                public void onStopped(String reason) {
                    main.post(() -> status.setText(reason));
                }
            });
        } catch (java.io.IOException e) {
            status.setText("Не удалось начать приём: " + e.getMessage());
            return;
        }

        List<String> ips = Transfer.localAddresses();
        StringBuilder addr = new StringBuilder();
        for (String ip : ips) addr.append(addr.length() == 0 ? "" : "   ").append(ip).append(':').append(server.port());
        col.addView(Ui.text(this, ips.isEmpty()
                        ? "Устройство не подключено к сети."
                        : "Если это устройство не находится автоматически, введите на другом адрес:\n" + addr,
                15, Ui.MUTED), Ui.lp(-1, -2, Ui.px(this, 24)));

        Button done = Ui.button(this, "Готово");
        done.setOnClickListener(v -> finish());
        col.addView(done, Ui.lp(-2, -2, Ui.px(this, 24)));
        done.requestFocus();

        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName("Мои счета · " + deviceName());
        info.setServiceType(NSD_TYPE);
        info.setPort(server.port());
        registration = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo s) {
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo s, int err) {
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo s) {
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo s, int err) {
            }
        };
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registration);
        } catch (RuntimeException e) {
            registration = null; // остаётся ручной ввод адреса
        }
    }

    /** Вызывается в потоке сервера. */
    private String receive(byte[] plain) throws Exception {
        JSONObject o = new JSONObject(new String(plain, UTF8));
        JSONArray arr = o.getJSONArray("accounts");
        List<Account> in = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            Account a = Store.fromJson(arr.getJSONObject(i));
            a.attemptAt = 0; // обновить сразу на этом устройстве
            in.add(a);
        }
        Transfer.MergeResult r;
        synchronized (store) {
            r = Transfer.merge(store.load(), in);
            store.save(r.accounts);
        }
        String msg = "Получено кабинетов: " + in.size()
                + (r.updated > 0 ? " (новых " + r.added + ", обновлено " + r.updated + ")" : "");
        String from = o.optString("from");
        main.post(() -> status.setText("✓ " + msg + (from.isEmpty() ? "" : "\nот «" + from + "»")));
        return msg;
    }

    // =====================================================================
    // Отправка
    // =====================================================================

    private void buildSend() {
        int count = store.load().size();
        col.addView(Ui.bold(Ui.text(this, "Передать кабинеты", 24, Ui.TEXT)));
        if (count == 0) {
            col.addView(Ui.text(this, "Здесь пока нет кабинетов — передавать нечего.", 17, Ui.MUTED),
                    Ui.lp(-1, -2, Ui.px(this, 12)));
            return;
        }
        col.addView(Ui.text(this, "Будет передано кабинетов: " + count + ", вместе с паролями. "
                + "На другом устройстве откройте «Ещё…» → «Получить кабинеты с другого устройства» — там появится код.",
                17, Ui.MUTED), Ui.lp(-1, -2, Ui.px(this, 12)));

        col.addView(Ui.text(this, "Код с экрана другого устройства", 15, Ui.MUTED), Ui.lp(-2, -2, Ui.px(this, 20)));
        codeField = Ui.field(this, "6 цифр", InputType.TYPE_CLASS_NUMBER);
        codeField.setTextSize(28);
        col.addView(codeField, Ui.lp(-1, -2, Ui.px(this, 4)));
        codeField.requestFocus();

        col.addView(Ui.text(this, "Устройства в сети — нажмите, чтобы передать:", 15, Ui.MUTED),
                Ui.lp(-2, -2, Ui.px(this, 20)));
        devices = new LinearLayout(this);
        devices.setOrientation(LinearLayout.VERTICAL);
        col.addView(devices, Ui.lp(-1, -2, Ui.px(this, 4)));
        searching = Ui.text(this, "Поиск…", 16, Ui.TEXT);
        devices.addView(searching);

        col.addView(Ui.text(this, "Или адрес вручную (показан на другом устройстве)", 15, Ui.MUTED),
                Ui.lp(-2, -2, Ui.px(this, 20)));
        LinearLayout manual = Ui.row(this);
        EditText addr = Ui.field(this, "192.168.1.50:" + Transfer.DEFAULT_PORT, Ui.TYPE_URL);
        manual.addView(addr, new LinearLayout.LayoutParams(0, -2, 1));
        Button go = Ui.button(this, "Передать");
        go.setOnClickListener(v -> sendManual(addr.getText().toString().trim()));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
        glp.leftMargin = Ui.px(this, 8);
        manual.addView(go, glp);
        col.addView(manual, Ui.lp(-1, -2, Ui.px(this, 4)));

        status = Ui.text(this, "", 17, Ui.TEXT);
        col.addView(status, Ui.lp(-1, -2, Ui.px(this, 16)));

        startDiscovery();
    }

    private void sendManual(String text) {
        if (text.isEmpty()) {
            Toast.makeText(this, "Введите адрес", Toast.LENGTH_SHORT).show();
            return;
        }
        String host = text.replaceFirst("(?i)^https?://", "");
        int port = Transfer.DEFAULT_PORT;
        int colon = host.lastIndexOf(':');
        if (colon > 0) {
            try {
                port = Integer.parseInt(host.substring(colon + 1).replaceAll("/.*$", ""));
            } catch (NumberFormatException ignored) {
            }
            host = host.substring(0, colon);
        }
        send(host, port, host);
    }

    private void send(String host, int port, String title) {
        if (sending) return;
        String code = codeField.getText().toString().replaceAll("\\D", "");
        if (code.length() != 6) {
            Toast.makeText(this, "Введите 6-значный код с экрана другого устройства", Toast.LENGTH_LONG).show();
            codeField.requestFocus();
            return;
        }
        sending = true;
        status.setText("Передаю на «" + title + "»…");
        worker.execute(() -> {
            String result;
            boolean ok = false;
            try {
                JSONObject o = new JSONObject();
                o.put("v", 1);
                o.put("from", deviceName());
                JSONArray arr = new JSONArray();
                for (Account a : store.load()) arr.put(Store.toJson(a, true));
                o.put("accounts", arr);
                result = Transfer.send(host, port, code, o.toString().getBytes(UTF8));
                ok = true;
            } catch (Transfer.BadCodeException e) {
                result = "Неверный код. Проверьте цифры на экране другого устройства.";
            } catch (java.io.IOException e) {
                result = "Не удалось связаться с «" + title + "». Оба устройства должны быть в одной домашней сети, "
                        + "а на другом должен быть открыт экран «Получить».";
            } catch (Exception e) {
                result = "Ошибка: " + e.getMessage();
            }
            final String msg = result;
            final boolean success = ok;
            main.post(() -> {
                sending = false;
                if (isFinishing()) return;
                status.setText(success ? "✓ " + msg : msg);
                new AlertDialog.Builder(this)
                        .setMessage(success ? "Готово. " + msg : msg)
                        .setPositiveButton("OK", (d, w) -> {
                            if (success) finish();
                        })
                        .show();
            });
        });
    }

    // ---------- поиск устройств (DNS-SD) ----------

    private void startDiscovery() {
        discovery = new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String type, int err) {
                main.post(() -> searching.setText("Автопоиск недоступен — введите адрес вручную."));
                discovery = null;
            }

            @Override
            public void onStopDiscoveryFailed(String type, int err) {
            }

            @Override
            public void onDiscoveryStarted(String type) {
            }

            @Override
            public void onDiscoveryStopped(String type) {
            }

            @Override
            public void onServiceFound(NsdServiceInfo s) {
                main.post(() -> {
                    toResolve.add(s);
                    resolveNext();
                });
            }

            @Override
            public void onServiceLost(NsdServiceInfo s) {
            }
        };
        try {
            nsd.discoverServices(NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery);
        } catch (RuntimeException e) {
            discovery = null;
            searching.setText("Автопоиск недоступен — введите адрес вручную.");
        }
        main.postDelayed(() -> {
            if (shownHosts.isEmpty() && !isFinishing()) {
                searching.setText("Пока ничего не найдено. Проверьте, что на другом устройстве открыт экран «Получить», "
                        + "или введите адрес вручную.");
            }
        }, 8000);
    }

    /** Старые Android умеют разрешать только один сервис за раз — идём по очереди. */
    @SuppressWarnings("deprecation")
    private void resolveNext() {
        if (resolving || toResolve.isEmpty() || isFinishing()) return;
        resolving = true;
        NsdServiceInfo s = toResolve.poll();
        try {
            nsd.resolveService(s, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo info, int err) {
                    main.post(() -> {
                        resolving = false;
                        resolveNext();
                    });
                }

                @Override
                public void onServiceResolved(NsdServiceInfo info) {
                    main.post(() -> {
                        resolving = false;
                        if (info.getHost() != null) addDevice(info);
                        resolveNext();
                    });
                }
            });
        } catch (RuntimeException e) {
            resolving = false;
        }
    }

    private void addDevice(NsdServiceInfo info) {
        String host = info.getHost().getHostAddress();
        if (host == null || host.contains(":")) return; // IPv6 пропускаем, обычно есть и IPv4
        if (Transfer.localAddresses().contains(host)) return; // это мы сами
        if (!shownHosts.add(host + ":" + info.getPort())) return;
        if (shownHosts.size() == 1) devices.removeView(searching);
        String name = info.getServiceName().replaceFirst("^Мои счета · ", "");
        Button b = Ui.button(this, name + "   (" + host + ")");
        int port = info.getPort();
        b.setOnClickListener(v -> send(host, port, name));
        devices.addView(b, Ui.lp(-1, -2, Ui.px(this, 6)));
    }
}
