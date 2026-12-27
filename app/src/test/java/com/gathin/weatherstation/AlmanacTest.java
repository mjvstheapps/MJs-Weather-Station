package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Calendar;
import java.util.TimeZone;

import org.junit.Test;

public class AlmanacTest {
    private static final TimeZone EASTERN = TimeZone.getTimeZone("America/New_York");

    private static long at(int y, int m, int d, int h, int min) {
        Calendar c = Calendar.getInstance(EASTERN);
        c.clear();
        c.set(y, m - 1, d, h, min);
        return c.getTimeInMillis();
    }

    @Test
    public void sunriseAndSunsetInRoanoke() {
        // 7 November 2026: sunrise about 6:53 AM, sunset about 5:14 PM, Eastern Standard Time.
        long[] s = Almanac.sun(37.27, -79.94, at(2026, 11, 7, 12, 0), EASTERN);
        assertNotNull(s);
        assertEquals(at(2026, 11, 7, 6, 53), s[0], 10 * 60000);
        assertEquals(at(2026, 11, 7, 17, 14), s[1], 10 * 60000);
    }

    @Test
    public void noSunsetInArcticSummer() {
        assertNull(Almanac.sun(78.2, 15.6, at(2026, 6, 21, 12, 0), TimeZone.getTimeZone("Europe/Oslo")));
    }

    @Test
    public void nextFullMoon() {
        // The full moon of November 2026 is on the 24th.
        long full = Almanac.nextFull(at(2026, 11, 7, 12, 0));
        assertEquals(at(2026, 11, 24, 12, 0), full, 36 * 3600000L);
        assertEquals("FULL MOON", Almanac.phaseName(Almanac.moonAge(full)));
        assertEquals(1.0, Almanac.illumination(29.530588853 / 2), 1e-9);
    }

    @Test
    public void firstLightComesBeforeSunrise() {
        long noon = at(2026, 11, 7, 12, 0);
        long[] s = Almanac.sun(37.27, -79.94, noon, EASTERN), tw = Almanac.twilight(37.27, -79.94, noon, EASTERN);
        assertNotNull(tw);
        // Civil twilight in Roanoke in November lasts about 27 minutes.
        assertEquals(27 * 60000, s[0] - tw[0], 5 * 60000);
        assertEquals(27 * 60000, tw[1] - s[1], 5 * 60000);
    }

    @Test
    public void nextPhasesComeAWeekApart() {
        long from = at(2026, 11, 30, 12, 0);
        // The new moon after the full moon of 24 November is on 9 December.
        assertEquals(at(2026, 12, 9, 12, 0), Almanac.nextPhase(from, 0), 36 * 3600000L);
        assertEquals(Almanac.nextFull(from), Almanac.nextPhase(from, 2));
        long first = Almanac.nextPhase(from, 1) - Almanac.nextPhase(from, 0);
        assertEquals(7.38 * 86400000L, first, 3600000L);
    }

    @Test
    public void regionalAlertLines() {
        assertEquals("WIND ADVISORY: FLOYD, PATRICK, CARROLL AND MORE",
                Nws.regionalLine("Wind Advisory", "Floyd; Patrick; Carroll; Grayson"));
        assertEquals("FROST ADVISORY: AMHERST", Nws.regionalLine("Frost Advisory", "Amherst"));
        assertEquals("", Nws.regionalLine("", "Floyd"));
        assertEquals(true, Nws.names("Floyd; Roanoke; City of Roanoke", "Roanoke"));
        assertEquals(false, Nws.names("Floyd; Patrick", "Roanoke"));
    }

    @Test
    public void announcerScript() {
        assertEquals("a northwest", Station.windWords("NW"));
        assertEquals("an east", Station.windWords("E"));
        assertEquals("a north-northwest", Station.windWords("NNW"));
        Report r = new Report();
        r.place = "Roanoke, VA";
        r.tempF = 57;
        r.condition = "Clear";
        r.windDir = "NW";
        r.windMph = 18;
        String s = Station.script("M J's", r, new Alerts(), 14, false, true);
        assertEquals("Good afternoon, and welcome to M J's Weather Station. Right now in Roanoke, it's 57 degrees and "
                + "clear, with a northwest wind at 18 miles per hour. Stay with us for your complete local forecast.", s);
        String m = Station.script("M J's", r, new Alerts(), 14, true, true);
        assertEquals("Good afternoon, and welcome to M J's Weather Station. Right now in Roanoke, it's 14 degrees and "
                + "clear, with a northwest wind at 29 kilometers per hour. Stay with us for your complete local forecast.", m);
    }
}
