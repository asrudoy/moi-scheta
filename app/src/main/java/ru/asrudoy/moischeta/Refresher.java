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

/** Обновление кабинетов в фоне — общее для главного экрана и заставки. */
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

    /** Обновить кабинеты, последняя попытка которых старше maxAgeMs (0 — все). */
    static void refresh(Context ctx, long maxAgeMs) {
        Store store = Store.get(ctx);
        long now = System.currentTimeMillis();
        boolean started = false;
        for (Account a : store.load()) {
            if (!a.hasRules() || RUNNING.contains(a.id)) continue;
            if (maxAgeMs > 0 && now - a.attemptAt < maxAgeMs) continue;
            RUNNING.add(a.id);
            started = true;
            final Account work = a.copy();
            POOL.execute(() -> {
                try {
                    Updater.update(work, System.currentTimeMillis(), SimpleDate.today());
                    store.putState(work);
                } finally {
                    RUNNING.remove(work.id);
                    MAIN.post(Refresher::notifyAllListeners);
                }
            });
        }
        if (started) notifyAllListeners();
    }

    private static void notifyAllListeners() {
        for (Runnable r : LISTENERS) r.run();
    }
}
