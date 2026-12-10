package ru.asrudoy.moischeta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.Updater;

/**
 * Обновление кабинетов — общее для главного экрана, заставки и фоновой проверки.
 * Автоматически — только когда подошло время по правилу (Updater.nextDue): не чаще раза в N часов,
 * после сбоя связи — повторы через 5, 10, 20, 40, 80 минут, после отказа во входе — не повторять.
 * Кнопка «Обновить» и обновление одного кабинета это правило не учитывают.
 */
final class Refresher {

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> RUNNING = Collections.synchronizedSet(new HashSet<>());
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    private Refresher() {
    }

    static boolean isRefreshing(String id) {
        return RUNNING.contains(id);
    }

    static boolean anyRunning() {
        return !RUNNING.isEmpty();
    }

    /** Слушатель вызывается в главном потоке после каждого изменения. */
    static void listen(Runnable r) {
        LISTENERS.addIfAbsent(r);
    }

    static void unlisten(Runnable r) {
        LISTENERS.remove(r);
    }

    private static long lastCheck;

    /** То же, но не чаще раза в минуту — для таймеров экрана и заставки. */
    static void refreshDueThrottled(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 55_000L) return;
        refreshDue(ctx);
    }

    /** Обновить те кабинеты, которым пора по правилу. Можно вызывать часто — лишнего не сделает. */
    static void refreshDue(Context ctx) {
        lastCheck = System.currentTimeMillis();
        long interval = new Prefs(ctx).refreshIntervalMs();
        long now = System.currentTimeMillis();
        for (Account a : Store.get(ctx).load()) {
            if (Updater.isDue(a, now, interval)) start(ctx, a);
        }
    }

    /** Кнопка «Обновить»: все кабинеты сразу. */
    static void refreshAll(Context ctx) {
        for (Account a : Store.get(ctx).load()) if (a.hasRules()) start(ctx, a);
    }

    /** Обновить один кабинет сразу. */
    static void refreshOne(Context ctx, String id) {
        Account a = Store.get(ctx).get(id);
        if (a != null && a.hasRules()) start(ctx, a);
    }

    private static void start(Context ctx, Account a) {
        if (!RUNNING.add(a.id)) return;
        Context app = ctx.getApplicationContext();
        Store store = Store.get(app);
        final Account work = a.copy();
        notifyAllListeners();
        POOL.execute(() -> {
            try {
                Updater.update(work, System.currentTimeMillis(), SimpleDate.today());
                store.putState(work);
                // если нужен повтор после сбоя — попросить Android разбудить нас к этому времени
                long next = Updater.nextDue(work, new Prefs(app).refreshIntervalMs());
                if (work.error != null && next != Long.MAX_VALUE) {
                    UpdateJob.scheduleRetry(app, next - System.currentTimeMillis());
                }
            } finally {
                RUNNING.remove(work.id);
                MAIN.post(Refresher::notifyAllListeners);
            }
        });
    }

    private static void notifyAllListeners() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(Refresher::notifyAllListeners);
            return;
        }
        for (Runnable r : LISTENERS) r.run();
    }
}
