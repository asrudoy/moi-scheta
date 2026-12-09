package ru.asrudoy.moischeta.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Погода от Open-Meteo: бесплатно, без регистрации и ключа. */
public final class Weather {

    private Weather() {
    }

    public static final class City {
        public String name = "";
        /** «Луганская область, Украина» */
        public String region = "";
        public double lat, lon;

        public String title() {
            return region.isEmpty() ? name : name + ", " + region;
        }
    }

    public static final class Forecast {
        public double temp;
        public int code;
        public boolean day = true;
        public boolean hasTomorrow;
        public double tomorrowMin, tomorrowMax;
        public int tomorrowCode;
        public long fetchedAt;
    }

    // ---------- запросы ----------

    public static List<City> search(String query) throws IOException {
        String q = URLEncoder.encode(query.trim(), "UTF-8");
        return parseCities(get("https://geocoding-api.open-meteo.com/v1/search?count=8&language=ru&format=json&name=" + q));
    }

    public static Forecast fetch(double lat, double lon) throws IOException {
        String url = String.format(Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                        + "&current=temperature_2m,weather_code,is_day"
                        + "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2",
                lat, lon);
        Forecast f = parseForecast(get(url));
        f.fetchedAt = System.currentTimeMillis();
        return f;
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "MoiScheta/1.0 (Android)");
            int st = c.getResponseCode();
            if (st != 200) throw new IOException("Сервис погоды ответил " + st);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            in.close();
            return new String(b.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    // ---------- разбор ----------

    static List<City> parseCities(String json) {
        List<City> out = new ArrayList<>();
        for (Object o : Json.arr(Json.obj(Json.parse(json)).get("results"))) {
            Map<String, Object> m = Json.obj(o);
            City c = new City();
            c.name = Json.str(m, "name", "");
            String a1 = Json.str(m, "admin1", ""), country = Json.str(m, "country", "");
            c.region = a1.isEmpty() ? country : country.isEmpty() ? a1 : a1 + ", " + country;
            c.lat = Json.num(m, "latitude", 0);
            c.lon = Json.num(m, "longitude", 0);
            if (!c.name.isEmpty()) out.add(c);
        }
        return out;
    }

    static Forecast parseForecast(String json) {
        Map<String, Object> root = Json.obj(Json.parse(json));
        Map<String, Object> cur = Json.obj(root.get("current"));
        if (!cur.containsKey("temperature_2m")) throw new IllegalArgumentException("Нет текущей погоды в ответе");
        Forecast f = new Forecast();
        f.temp = Json.num(cur, "temperature_2m", 0);
        f.code = (int) Json.num(cur, "weather_code", 0);
        f.day = Json.num(cur, "is_day", 1) != 0;
        Map<String, Object> d = Json.obj(root.get("daily"));
        List<Object> max = Json.arr(d.get("temperature_2m_max")), min = Json.arr(d.get("temperature_2m_min"));
        List<Object> codes = Json.arr(d.get("weather_code"));
        if (max.size() > 1 && min.size() > 1 && codes.size() > 1
                && max.get(1) instanceof Double && min.get(1) instanceof Double && codes.get(1) instanceof Double) {
            f.hasTomorrow = true;
            f.tomorrowMax = (Double) max.get(1);
            f.tomorrowMin = (Double) min.get(1);
            f.tomorrowCode = ((Double) codes.get(1)).intValue();
        }
        return f;
    }

    // ---------- описание ----------

    /** Код погоды WMO → значок. */
    public static String icon(int code, boolean day) {
        if (code == 0) return day ? "☀" : "☾";
        if (code <= 2) return day ? "⛅" : "☁";
        if (code == 3) return "☁";
        if (code == 45 || code == 48) return "🌫";
        if (code >= 51 && code <= 67) return "🌧";
        if (code >= 71 && code <= 77) return "❄";
        if (code >= 80 && code <= 82) return "🌧";
        if (code == 85 || code == 86) return "❄";
        if (code >= 95) return "⛈";
        return "☁";
    }

    public static String describe(int code) {
        switch (code) {
            case 0: return "Ясно";
            case 1: return "Малооблачно";
            case 2: return "Переменная облачность";
            case 3: return "Пасмурно";
            case 45: case 48: return "Туман";
            case 51: case 53: case 55: return "Морось";
            case 56: case 57: return "Ледяная морось";
            case 61: return "Небольшой дождь";
            case 63: return "Дождь";
            case 65: return "Сильный дождь";
            case 66: case 67: return "Ледяной дождь";
            case 71: return "Небольшой снег";
            case 73: return "Снег";
            case 75: return "Сильный снег";
            case 77: return "Снежная крупа";
            case 80: case 81: return "Ливень";
            case 82: return "Сильный ливень";
            case 85: case 86: return "Снегопад";
            case 95: return "Гроза";
            case 96: case 99: return "Гроза с градом";
            default: return "";
        }
    }

    public static String temp(double t) {
        long r = Math.round(t);
        if (r == 0) return "0°";
        return (r > 0 ? "+" : "−") + Math.abs(r) + "°";
    }
}
