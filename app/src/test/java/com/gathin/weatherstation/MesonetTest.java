package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.Test;

/** The composite radar: coverage, frame times, the latest-time reply, the map request and the repaint. */
public class MesonetTest {
    @Test
    public void coversTheLower48Only() {
        assertTrue(Mesonet.covers(40.71, -74.01));
        assertTrue(Mesonet.covers(34.05, -118.24));
        assertFalse(Mesonet.covers(21.31, -157.86));
        assertFalse(Mesonet.covers(61.22, -149.90));
        assertFalse(Mesonet.covers(51.51, -0.13));
    }

    @Test
    public void steps() {
        assertEquals(5, Mesonet.stepMinutes(1));
        assertEquals(10, Mesonet.stepMinutes(2));
        assertEquals(15, Mesonet.stepMinutes(3));
        assertEquals(30, Mesonet.stepMinutes(6));
        assertEquals(1, Mesonet.rangeIndex("regional"));
        assertEquals(1, Mesonet.rangeIndex("nonsense"));
        assertEquals(2, Mesonet.rangeIndex("wide"));
    }

    @Test
    public void frameTimesEndOnAWholeStep() {
        long latest = Instant.parse("2026-11-30T18:25:00Z").toEpochMilli();
        long[] t = Mesonet.frameTimes(latest, 10);
        assertEquals(Mesonet.FRAMES, t.length);
        assertEquals(Instant.parse("2026-11-30T18:20:00Z").toEpochMilli(), t[t.length - 1]);
        assertEquals(Instant.parse("2026-11-30T16:30:00Z").toEpochMilli(), t[0]);
        // The same frames on the next refresh, so cached ones are reused.
        assertEquals(t[5], Mesonet.frameTimes(latest + 4 * 60_000L, 10)[5]);
    }

    @Test
    public void parseLatest() {
        assertEquals(Instant.parse("2026-11-30T18:25:00Z").toEpochMilli(),
                Mesonet.parseLatest("{\"meta\": {\"valid\": \"2026-11-30T18:25:00Z\", \"product\": \"n0q\"}}"));
        assertEquals(-1, Mesonet.parseLatest("{}"));
        assertEquals(-1, Mesonet.parseLatest("{\"valid\": \"soon\"}"));
    }

    @Test
    public void theMapIsCentredOnThePlace() {
        long ts = Instant.parse("2026-11-30T18:20:00Z").toEpochMilli();
        String url = Mesonet.url(40, -75, "regional", ts);
        assertTrue(url, url.contains("ts=202611301820"));
        assertTrue(url, url.contains("width=980&height=516"));
        Matcher m = Pattern.compile("bbox=([-0-9.]+),([-0-9.]+),([-0-9.]+),([-0-9.]+)").matcher(url);
        assertTrue(m.find());
        double w = Double.parseDouble(m.group(1)), s = Double.parseDouble(m.group(2));
        double e = Double.parseDouble(m.group(3)), n = Double.parseDouble(m.group(4));
        assertEquals(-75, (w + e) / 2, 0.01);
        assertEquals(37.5, s, 0.01);
        // The shown part, below the cut title bar, runs 2.5 degrees either side of the place.
        assertEquals(42.5 + 5.0 / 480 * Mesonet.CUT_TOP, n, 0.01);
        assertTrue(e - w > n - s);
    }

    @Test
    public void vintage() {
        assertEquals(Mesonet.LAND, Mesonet.vintage(0xFF696969));
        assertEquals(Mesonet.LAND, Mesonet.vintage(0xFFFFFFFF));
        assertEquals(Mesonet.LINE, Mesonet.vintage(0xFF000000));
        assertEquals(0xFF02FD02, Mesonet.vintage(0xFF02FD02));
        assertEquals(Mesonet.WATER, Mesonet.vintage(0xFF0000FF));
        assertEquals(0xFF019FF4, Mesonet.vintage(0xFF019FF4));
    }
}
