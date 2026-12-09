package ru.asrudoy.moischeta;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.QrCode;
import ru.asrudoy.moischeta.core.SetupServer;
import ru.asrudoy.moischeta.core.Transfer;
import ru.asrudoy.moischeta.core.Weather;

/**
 * Экран «Настроить с телефона»: ТВ показывает QR-код, телефон открывает страницу настройки
 * в обычном браузере. Работает, пока этот экран открыт.
 */
public class SetupActivity extends Activity {

    private final Handler main = new Handler(Looper.getMainLooper());
    private SetupServer server;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Store store = Store.get(this);
        Prefs prefs = new Prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(Ui.BG);
        root.setGravity(Gravity.CENTER);
        int p = Ui.px(this, 24);
        root.setPadding(p, p, p, p);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        root.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        setContentView(root);

        List<String> ips = Transfer.localAddresses();
        if (ips.isEmpty()) {
            root.addView(Ui.text(this, "Устройство не подключено к сети. Подключите Wi-Fi или кабель и откройте экран снова.",
                    20, Ui.TEXT));
            return;
        }
        try {
            server = new SetupServer(new SetupServer.Repo() {
                @Override
                public List<Account> load() {
                    return store.load();
                }

                @Override
                public void put(Account a) {
                    store.put(a);
                }

                @Override
                public void remove(String id) {
                    store.remove(id);
                }

                @Override
                public Weather.City city() {
                    return prefs.city();
                }

                @Override
                public void setCity(Weather.City c) {
                    prefs.setCity(c);
                }

                @Override
                public byte[] asset(String name) throws IOException {
                    InputStream in = getAssets().open(name);
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                    in.close();
                    return b.toByteArray();
                }

                @Override
                public String deviceName() {
                    String m = Build.MODEL == null ? "ТВ" : Build.MODEL;
                    return m;
                }

                @Override
                public void changed(String what) {
                    main.post(() -> {
                        if (status != null) status.setText("✓ " + what);
                    });
                }
            });
        } catch (IOException e) {
            root.addView(Ui.text(this, "Не удалось запустить настройку: " + e.getMessage(), 20, Ui.TEXT));
            return;
        }

        String ip = pickIp(ips);
        String url = server.url(ip);

        ImageView qr = new ImageView(this);
        qr.setImageDrawable(qrDrawable(url));
        int qs = Math.min(Ui.px(this, 320), (int) (getResources().getDisplayMetrics().heightPixels * 0.7));
        root.addView(qr, new LinearLayout.LayoutParams(qs, qs));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = wide ? new LinearLayout.LayoutParams(0, -2, 1) : new LinearLayout.LayoutParams(-1, -2);
        if (wide) tlp.leftMargin = Ui.px(this, 32);
        else tlp.topMargin = Ui.px(this, 20);
        root.addView(text, tlp);

        text.addView(Ui.bold(Ui.text(this, "Настройка с телефона", 26, Ui.TEXT)));
        text.addView(Ui.text(this, "1. Наведите камеру телефона на QR-код и откройте ссылку.\n"
                + "2. На открывшейся странице добавьте или измените кабинеты, выберите город для погоды.\n\n"
                + "Телефон должен быть подключён к той же домашней сети (Wi-Fi), что и телевизор.",
                18, Ui.TEXT), Ui.lp(-1, -2, Ui.px(this, 12)));
        text.addView(Ui.text(this, "Если камера не читает код, наберите в браузере телефона:\n" + url, 15, Ui.MUTED),
                Ui.lp(-1, -2, Ui.px(this, 16)));
        status = Ui.text(this, "Ожидание телефона…", 18, Ui.ACCENT);
        text.addView(status, Ui.lp(-1, -2, Ui.px(this, 16)));
        Button done = Ui.button(this, "Готово");
        done.setOnClickListener(v -> finish());
        text.addView(done, Ui.lp(-2, -2, Ui.px(this, 20)));
        done.requestFocus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (server != null) server.stop();
    }

    /** Адрес домашней сети предпочтительнее прочих (VPN, мобильной сети). */
    private static String pickIp(List<String> ips) {
        for (String ip : ips) if (ip.startsWith("192.168.")) return ip;
        for (String ip : ips) if (ip.startsWith("10.") || ip.startsWith("172.")) return ip;
        return ips.get(0);
    }

    private BitmapDrawable qrDrawable(String text) {
        QrCode q = QrCode.encode(text);
        int border = 4, scale = 8;
        int n = (q.size + border * 2) * scale;
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int mx = x / scale - border, my = y / scale - border;
                boolean dark = mx >= 0 && my >= 0 && mx < q.size && my < q.size && q.get(mx, my);
                px[y * n + x] = dark ? Color.BLACK : Color.WHITE;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
        BitmapDrawable d = new BitmapDrawable(getResources(), bmp);
        d.setFilterBitmap(false);
        return d;
    }
}
