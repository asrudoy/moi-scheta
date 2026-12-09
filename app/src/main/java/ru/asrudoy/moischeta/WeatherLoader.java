package ru.asrudoy.moischeta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.asrudoy.moischeta.core.Weather;

/** Загрузка погоды не чаще раза в час; результат хранится в Prefs. */
final class WeatherLoader {

    static final long MAX_AGE_MS = 60 * 60 * 1000L;
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean loading;

    private WeatherLoader() {
    }

    static boolean isLoading() {
        return loading;
    }

    /** done вызывается в главном потоке, если что-то загружалось. */
    static void loadIfStale(Context ctx, Runnable done) {
        Prefs prefs = new Prefs(ctx);
        Weather.City city = prefs.city();
        if (city == null || loading) return;
        Weather.Forecast old = prefs.forecast();
        if (old != null && System.currentTimeMillis() - old.fetchedAt < MAX_AGE_MS) return;
        loading = true;
        ONE.execute(() -> {
            Weather.Forecast f = null;
            try {
                f = Weather.fetch(city.lat, city.lon);
            } catch (Exception ignored) {
                // покажем прошлые данные, попробуем позже
            }
            Weather.City now = prefs.city();
            if (f != null && now != null && now.name.equals(city.name)) prefs.setForecast(f);
            loading = false;
            if (done != null) MAIN.post(done);
        });
    }
}
