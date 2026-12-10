package ru.asrudoy.moischeta;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import ru.asrudoy.moischeta.core.Weather;

/** Часы, дата и погода — шапка главного экрана и заставки. scale увеличивает шрифты. */
final class Header {

    final LinearLayout view;
    private final Context ctx;
    private final Prefs prefs;
    private final LinearLayout clockBox, weatherBox;
    private final TextView clock, date, weatherNow, weatherMore;

    Header(Context c, boolean showClock, float scale) {
        this(c, showClock, scale, false);
    }

    /** stacked — узкий экран: погода под часами, всё по левому краю. */
    Header(Context c, boolean showClock, float scale, boolean stacked) {
        ctx = c;
        prefs = new Prefs(c);
        view = Ui.row(c);
        view.setGravity(Gravity.TOP);
        if (stacked) view.setOrientation(LinearLayout.VERTICAL);
        boolean right = showClock && !stacked; // погода справа от часов

        clockBox = new LinearLayout(c);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clock = Ui.bold(Ui.text(c, "", 64 * scale, Ui.TEXT));
        clock.setIncludeFontPadding(false);
        date = Ui.text(c, "", 20 * scale, Ui.MUTED);
        clockBox.addView(clock);
        clockBox.addView(date);
        clockBox.setVisibility(showClock ? View.VISIBLE : View.GONE);
        view.addView(clockBox, stacked ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1));

        weatherBox = new LinearLayout(c);
        weatherBox.setOrientation(LinearLayout.VERTICAL);
        int g = right ? Gravity.END : Gravity.START;
        weatherBox.setGravity(g);
        weatherNow = Ui.bold(Ui.text(c, "", stacked ? 22 : (right ? 44 : 28) * scale, Ui.TEXT));
        weatherNow.setGravity(g);
        weatherMore = Ui.text(c, "", stacked ? 13 : (right ? 18 : 15) * scale, Ui.MUTED);
        weatherMore.setGravity(g);
        weatherBox.addView(weatherNow);
        weatherBox.addView(weatherMore);
        if (stacked) {
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
            wl.topMargin = Ui.px(c, 6);
            view.addView(weatherBox, wl);
        } else {
            view.addView(weatherBox, right ? new LinearLayout.LayoutParams(-2, -2) : new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    /** Обновить часы и погоду из сохранённых данных. Вызывать раз в несколько секунд. */
    void update() {
        Date now = new Date();
        clock.setText(android.text.format.DateFormat.getTimeFormat(ctx).format(now));
        date.setText(new SimpleDateFormat("EEEE, d MMMM", new Locale("ru")).format(now));

        Weather.City city = prefs.city();
        if (city == null) {
            weatherBox.setVisibility(View.GONE);
            return;
        }
        weatherBox.setVisibility(View.VISIBLE);
        Weather.Forecast f = prefs.forecast();
        if (f == null) {
            weatherNow.setText("");
            weatherMore.setText(WeatherLoader.isLoading() ? "Погода: загрузка…" : "Погода: нет данных");
            return;
        }
        weatherNow.setText(Weather.temp(f.temp) + "  " + Weather.icon(f.code, f.day));
        StringBuilder b = new StringBuilder(city.name);
        String desc = Weather.describe(f.code);
        if (!desc.isEmpty()) b.append(" · ").append(desc);
        if (f.hasTomorrow) {
            b.append("\nзавтра ").append(Weather.temp(f.tomorrowMin)).append("…").append(Weather.temp(f.tomorrowMax))
                    .append(" ").append(Weather.icon(f.tomorrowCode, true));
        }
        if (System.currentTimeMillis() - f.fetchedAt > 3 * WeatherLoader.MAX_AGE_MS) {
            b.append("\nданные от ").append(Ui.time(f.fetchedAt));
        }
        weatherMore.setText(b.toString());
    }
}
