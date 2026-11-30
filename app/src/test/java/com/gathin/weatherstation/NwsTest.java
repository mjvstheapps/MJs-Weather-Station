package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NwsTest {
    @Test
    public void skyFromIcons() {
        assertEquals(Report.Sky.STORM, Nws.sky("https://api.weather.gov/icons/land/day/tsra_sct,40?size=medium", ""));
        assertEquals(Report.Sky.RAIN, Nws.sky("https://api.weather.gov/icons/land/night/rain_showers,30/tsra,50", ""));
        assertEquals(Report.Sky.CLEAR, Nws.sky("https://api.weather.gov/icons/land/night/skc?size=small", ""));
        assertEquals(Report.Sky.PARTLY, Nws.sky("https://api.weather.gov/icons/land/day/few", ""));
        assertEquals(Report.Sky.SNOW, Nws.sky("https://api.weather.gov/icons/land/day/blizzard", ""));
    }

    @Test
    public void skyFromWordsWhenNoIcon() {
        assertEquals(Report.Sky.FOG, Nws.sky("", "Patchy Fog"));
        assertEquals(Report.Sky.PARTLY, Nws.sky(null, "Partly Cloudy"));
        assertEquals(Report.Sky.CLOUDY, Nws.sky("", "Overcast"));
        assertEquals(Report.Sky.CLEAR, Nws.sky("", "Mostly Sunny".replace("Mostly ", "")));
    }

    @Test
    public void compassAndUnits() {
        assertEquals("N", Nws.compass(359));
        assertEquals("NW", Nws.compass(315));
        assertEquals("SSE", Nws.compass(157.5));
        assertEquals(32.0, Nws.cToF(0), 1e-9);
        assertEquals(212.0, Nws.toF(100, "C"), 1e-9);
        assertEquals(70.0, Nws.toF(70, "F"), 1e-9);
    }

    @Test
    public void hourAndDayLabels() {
        assertEquals("3P", Nws.hourLabel("2026-11-07T15:00:00-05:00"));
        assertEquals("12A", Nws.hourLabel("2026-11-08T00:00:00-05:00"));
        assertEquals("SAT", Nws.weekday("2026-11-07T06:00:00-05:00"));
        assertEquals("", Nws.weekday("not a time"));
    }
}
