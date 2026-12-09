package ru.asrudoy.moischeta;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.Updater;

/**
 * Фоновая проверка: Android запускает её примерно раз в 6 часов, когда есть сеть.
 * Кабинеты обновляются, если данным больше 20 часов (то есть примерно раз в день),
 * а уведомления проверяются при каждом запуске — срок приближается и без обновлений.
 */
public class UpdateJob extends JobService {

    private static final int JOB_ID = 1;
    private static final long PERIOD_MS = 6 * 60 * 60 * 1000L;
    private static final long STALE_MS = 20 * 60 * 60 * 1000L;

    private volatile Thread worker;

    /** Запланировать, если ещё не запланировано (повторная постановка сбросила бы таймер). */
    static void schedule(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        if (Build.VERSION.SDK_INT >= 24) {
            if (js.getPendingJob(JOB_ID) != null) return;
        } else {
            for (JobInfo j : js.getAllPendingJobs()) if (j.getId() == JOB_ID) return;
        }
        JobInfo.Builder b = new JobInfo.Builder(JOB_ID, new ComponentName(c, UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true);
        if (Build.VERSION.SDK_INT >= 24) b.setPeriodic(PERIOD_MS, PERIOD_MS / 3);
        else b.setPeriodic(PERIOD_MS);
        try {
            js.schedule(b.build());
        } catch (RuntimeException ignored) {
            // на некоторых прошивках планировщик недоступен — останется обновление при запуске
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        worker = new Thread(() -> {
            try {
                new Prefs(this); // применяет настройку округления для текста уведомлений
                Store store = Store.get(this);
                long now = System.currentTimeMillis();
                for (Account a : store.load()) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (!a.hasRules() || now - a.attemptAt < STALE_MS || Refresher.isRefreshing(a.id)) continue;
                    Account work = a.copy();
                    Updater.update(work, System.currentTimeMillis(), SimpleDate.today());
                    store.putState(work);
                }
                Notifier.checkAll(this);
            } finally {
                jobFinished(params, false);
            }
        }, "update-job");
        worker.start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread w = worker;
        if (w != null) w.interrupt();
        return true; // повторить позже
    }
}
