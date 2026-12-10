package ru.asrudoy.moischeta;

import android.content.Context;
import android.content.SharedPreferences;

import ru.asrudoy.moischeta.core.Weather;

/** Настройки устройства: город для погоды и последний прогноз. */
final class Prefs {

    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
        ru.asrudoy.moischeta.core.Money.round = sp.getBoolean("round_money", false);
    }

    Weather.City city() {
        String name = sp.getString("city_name", "");
        if (name.isEmpty()) return null;
        Weather.City c = new Weather.City();
        c.name = name;
        c.region = sp.getString("city_region", "");
        c.lat = Double.longBitsToDouble(sp.getLong("city_lat", 0));
        c.lon = Double.longBitsToDouble(sp.getLong("city_lon", 0));
        return c;
    }

    void setCity(Weather.City c) {
        SharedPreferences.Editor e = sp.edit();
        if (c == null) {
            e.remove("city_name").remove("city_region").remove("city_lat").remove("city_lon");
        } else {
            e.putString("city_name", c.name).putString("city_region", c.region)
                    .putLong("city_lat", Double.doubleToLongBits(c.lat))
                    .putLong("city_lon", Double.doubleToLongBits(c.lon));
        }
        e.remove("fc_at").commit(); // прогноз для старого города больше не нужен
    }

    /** Через сколько минут бездействия включать заставку в приложении (0 — не включать). */
    int saverMinutes(boolean tvDefault) {
        return sp.getInt("saver_min", tvDefault ? 10 : 0);
    }

    void setSaverMinutes(int m) {
        sp.edit().putInt("saver_min", m).apply();
    }

    /** Автоматически обновлять не чаще, чем раз в столько часов. */
    int refreshHours() {
        return sp.getInt("refresh_hours", 8);
    }

    long refreshIntervalMs() {
        return refreshHours() * 60L * 60 * 1000;
    }

    void setRefreshHours(int h) {
        sp.edit().putInt("refresh_hours", h).apply();
    }

    boolean roundMoney() {
        return sp.getBoolean("round_money", false);
    }

    void setRoundMoney(boolean on) {
        sp.edit().putBoolean("round_money", on).apply();
        ru.asrudoy.moischeta.core.Money.round = on;
    }

    /** Применить сохранённые настройки показа (вызывать при старте любого экрана). */
    void apply() {
        ru.asrudoy.moischeta.core.Money.round = roundMoney();
    }

    Weather.Forecast forecast() {
        long at = sp.getLong("fc_at", 0);
        if (at == 0) return null;
        Weather.Forecast f = new Weather.Forecast();
        f.fetchedAt = at;
        f.temp = Double.longBitsToDouble(sp.getLong("fc_temp", 0));
        f.code = sp.getInt("fc_code", 0);
        f.day = sp.getBoolean("fc_day", true);
        f.hasTomorrow = sp.getBoolean("fc_has_tm", false);
        f.tomorrowMin = Double.longBitsToDouble(sp.getLong("fc_tmin", 0));
        f.tomorrowMax = Double.longBitsToDouble(sp.getLong("fc_tmax", 0));
        f.tomorrowCode = sp.getInt("fc_tcode", 0);
        return f;
    }

    void setForecast(Weather.Forecast f) {
        sp.edit().putLong("fc_at", f.fetchedAt)
                .putLong("fc_temp", Double.doubleToLongBits(f.temp))
                .putInt("fc_code", f.code)
                .putBoolean("fc_day", f.day)
                .putBoolean("fc_has_tm", f.hasTomorrow)
                .putLong("fc_tmin", Double.doubleToLongBits(f.tomorrowMin))
                .putLong("fc_tmax", Double.doubleToLongBits(f.tomorrowMax))
                .putInt("fc_tcode", f.tomorrowCode)
                .apply();
    }
}
