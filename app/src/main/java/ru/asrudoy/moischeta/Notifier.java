package ru.asrudoy.moischeta;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;

import java.util.List;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.Alerts;
import ru.asrudoy.moischeta.core.SimpleDate;

/** Уведомления на телефоне: мало дней, последний день или долг, кабинет давно не обновляется. */
final class Notifier {

    private static final String CHANNEL = "balance";

    private Notifier() {
    }

    static boolean isTv(Context c) {
        UiModeManager m = (UiModeManager) c.getSystemService(Context.UI_MODE_SERVICE);
        return m != null && m.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("alerts", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return sp(c).getBoolean("enabled", !isTv(c));
    }

    static void setEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean("enabled", on).apply();
    }

    static boolean permitted(Context c) {
        return Build.VERSION.SDK_INT < 33
                || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Проверить все кабинеты и показать новые уведомления. */
    static void checkAll(Context c) {
        if (!enabled(c) || !permitted(c)) return;
        SharedPreferences sp = sp(c);
        SimpleDate today = SimpleDate.today();
        long now = System.currentTimeMillis();
        for (Account a : Store.get(c).load()) {
            List<Alerts.Alert> list = Alerts.check(a, today, now, (id, kind) -> sp.getString(id + "|" + kind, null));
            for (Alerts.Alert al : list) {
                show(c, (a.id + al.kind).hashCode(), al.title, al.text);
                sp.edit().putString(a.id + "|" + al.kind, al.key).apply();
            }
        }
    }

    @SuppressWarnings("deprecation")
    static void show(Context c, int id, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            if (nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Баланс и срок оплаты",
                        NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Когда деньги заканчиваются или кабинет не обновляется");
                nm.createNotificationChannel(ch);
            }
            b = new Notification.Builder(c, CHANNEL);
        } else {
            b = new Notification.Builder(c).setPriority(Notification.PRIORITY_DEFAULT)
                    .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        }
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        b.setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setColor(0xFFFFC400)
                .setContentIntent(PendingIntent.getActivity(c, 0, open, flags));
        try {
            nm.notify(id, b.build());
        } catch (SecurityException ignored) {
            // разрешение отозвали
        }
    }
}
