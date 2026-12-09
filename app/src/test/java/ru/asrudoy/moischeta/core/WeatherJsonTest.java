package ru.asrudoy.moischeta.core;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class WeatherJsonTest {

    @Test
    public void json() {
        Map<String, Object> m = Json.obj(Json.parse("{\"a\":[1,2.5,-3e2],\"b\":\"x\\\"\\u0436\",\"c\":null,\"d\":true}"));
        assertEquals(-300.0, (Double) Json.arr(m.get("a")).get(2), 0);
        assertEquals("x\"ж", m.get("b"));
        assertNull(m.get("c"));
        assertEquals("{\"a\":[1,2.5,-300],\"b\":\"x\\\"ж\",\"c\":null,\"d\":true}", Json.write(m));
        assertEquals("\"\\u003c/script>\"", Json.write("</script>"));
    }

    @Test
    public void weatherParsing() {
        List<Weather.City> c = Weather.parseCities("{\"results\":[{\"id\":1,\"name\":\"Алчевск\",\"latitude\":48.4672,"
                + "\"longitude\":38.7974,\"country\":\"Украина\",\"admin1\":\"Луганская область\"}],\"generationtime_ms\":0.5}");
        assertEquals(1, c.size());
        assertEquals("Алчевск, Луганская область, Украина", c.get(0).title());
        assertEquals(38.7974, c.get(0).lon, 1e-9);
        assertTrue(Weather.parseCities("{\"generationtime_ms\":0.5}").isEmpty());

        Weather.Forecast f = Weather.parseForecast("{\"latitude\":48.47,\"current_units\":{\"temperature_2m\":\"°C\"},"
                + "\"current\":{\"time\":\"2026-12-09T17:00\",\"interval\":900,\"temperature_2m\":-2.6,\"weather_code\":71,\"is_day\":0},"
                + "\"daily\":{\"time\":[\"2026-12-09\",\"2026-12-10\"],\"weather_code\":[71,3],"
                + "\"temperature_2m_max\":[0.4,1.2],\"temperature_2m_min\":[-5.1,-6.8]}}");
        assertEquals("−3°", Weather.temp(f.temp));
        assertEquals("Небольшой снег", Weather.describe(f.code));
        assertFalse(f.day);
        assertTrue(f.hasTomorrow);
        assertEquals(-6.8, f.tomorrowMin, 1e-9);
        assertEquals(3, f.tomorrowCode);
        assertEquals("+1°", Weather.temp(1.2));
        assertEquals("0°", Weather.temp(-0.3));
    }

    @Test
    public void qrSizes() {
        assertEquals(21, QrCode.encode("HELLO").size);
        assertTrue(QrCode.encode("http://192.168.100.200:8766/?k=abcdefghijkl").size <= 33);
    }
}
