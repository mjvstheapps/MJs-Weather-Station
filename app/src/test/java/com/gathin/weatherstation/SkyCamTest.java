package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.TimeZone;

import org.junit.Test;

/** The sky cam's sun: where it is between sunrise and sunset, and how high. */
public class SkyCamTest {
    private static final TimeZone EAST = TimeZone.getTimeZone("America/New_York");

    @Test
    public void theSunCrossesFromSunriseToSunset() {
        double[] noon = SkyCam.sunPath(37.27, -79.94, Instant.parse("2026-06-21T17:20:00Z").toEpochMilli(), EAST);
        assertEquals(0.5, noon[0], 0.05);
        assertTrue("high at midsummer noon: " + noon[1], noon[1] > 70);
        double[] morning = SkyCam.sunPath(37.27, -79.94, Instant.parse("2026-06-21T11:00:00Z").toEpochMilli(), EAST);
        assertTrue(morning[0] < 0.2);
        assertTrue(morning[1] < 25);
        double[] night = SkyCam.sunPath(37.27, -79.94, Instant.parse("2026-06-22T04:00:00Z").toEpochMilli(), EAST);
        assertTrue(night[1] < 0);
    }

    @Test
    public void noPlaceNoPath() {
        assertNull(SkyCam.sunPath(Double.NaN, -79.94, 0, EAST));
    }
}
