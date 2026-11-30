package com.gathin.weatherstation;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The longer, wider radar loop: the Iowa Environmental Mesonet (Iowa State University) renders the national NEXRAD
 * composite for any 5-minute time and any box, with counties and cities drawn in. One PNG per frame, centred on
 * the place; frames already read are kept, so a refresh fetches one new frame. It covers the lower 48 states only;
 * elsewhere the station falls back to the NWS loop of the nearest radar. Plain Java, so it is tested on the JVM.
 */
final class Mesonet {
    /** The newest composite's time, as {"meta": {"valid": "2026-11-30T18:25:00Z", ...}}. */
    static final String LATEST = "https://mesonet.agron.iastate.edu/data/gis/images/4326/USCOMP/n0q_0.json";
    private static final String MAP = "https://mesonet.agron.iastate.edu/GIS/radmap.php";

    /** The frame as shown, after the crop, and what is cut: the title bar on top, the logo at either side. */
    static final int WIDTH = 800, HEIGHT = 480, CUT_TOP = 36, CUT_SIDE = 90;
    static final int FRAMES = 12;

    /** Loop lengths offered in settings, in hours; 12 frames each, so 5, 10 or 15 minutes apart. */
    static final int[] HOURS = {1, 2, 3, 6};
    /** Map heights offered in settings, in degrees of latitude: about 280, 550 and 1100 km. */
    static final String[] RANGES = {"local", "regional", "wide"};
    private static final double[] RANGE_DEG = {2.5, 5, 10};
    /** Miles in one degree of latitude. */
    static final double MI_PER_DEG = 69.05;

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmm", Locale.US)
            .withZone(ZoneOffset.UTC);

    private Mesonet() { }

    /** Whether the national composite covers a place: the lower 48 states and a margin around them. */
    static boolean covers(double lat, double lon) {
        return lat >= 24 && lat <= 50 && lon >= -126 && lon <= -66;
    }

    static int rangeIndex(String key) {
        for (int i = 0; i < RANGES.length; i++) if (RANGES[i].equals(key)) return i;
        return 1;
    }

    /** The map's height in degrees of latitude for a range key, or NaN for a key that is not one. */
    static double rangeDeg(String key) {
        for (int i = 0; i < RANGES.length; i++) if (RANGES[i].equalsIgnoreCase(key)) return RANGE_DEG[i];
        return Double.NaN;
    }

    /**
     * The step between range rings, in miles, for a map this many miles from the centre to the top: a round number
     * that puts two or three rings inside the height.
     */
    static int ringMiles(double halfMiles) {
        int[] steps = {10, 20, 25, 50, 100, 200, 250, 500};
        for (int s : steps) if (halfMiles / s <= 2.6) return s;
        return 1000;
    }

    /** Minutes between frames for a loop of the given hours. */
    static int stepMinutes(int hours) {
        return Math.max(1, hours) * 60 / FRAMES;
    }

    /**
     * The frame times, oldest first, ending at the newest composite. Times are whole multiples of the step, so a
     * frame read on one refresh is the same frame on the next.
     */
    static long[] frameTimes(long latestMs, int stepMinutes) {
        long step = stepMinutes * 60_000L;
        long newest = latestMs - Math.floorMod(latestMs, step);
        long[] out = new long[FRAMES];
        for (int i = 0; i < FRAMES; i++) out[i] = newest - (FRAMES - 1 - i) * step;
        return out;
    }

    /** The newest composite's time from {@link #LATEST}, or -1 when the reply does not carry one. */
    static long parseLatest(String json) {
        int k = json.indexOf("\"valid\"");
        if (k < 0) return -1;
        int a = json.indexOf('"', json.indexOf(':', k) + 1), b = a < 0 ? -1 : json.indexOf('"', a + 1);
        if (b < 0) return -1;
        try {
            return Instant.parse(json.substring(a + 1, b)).toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /** The map request for one frame, centred on the place; the image is larger than shown by the cut edges. */
    static String url(double lat, double lon, String range, long timeMs) {
        double halfLat = RANGE_DEG[rangeIndex(range)] / 2;
        int fullW = WIDTH + 2 * CUT_SIDE, fullH = HEIGHT + CUT_TOP;
        // Degrees of longitude are shorter away from the equator: widen the box so the map is not stretched.
        double perPx = halfLat * 2 / HEIGHT;
        double halfLon = perPx * fullW / 2 / Math.cos(Math.toRadians(lat));
        double top = lat + halfLat + perPx * CUT_TOP, bottom = lat - halfLat;
        return String.format(Locale.US,
                "%s?layers[]=nexrad&layers[]=uscounties&layers[]=cities&ts=%s&bbox=%.3f,%.3f,%.3f,%.3f&width=%d&height=%d",
                MAP, TS.format(Instant.ofEpochMilli(timeMs)), lon - halfLon, bottom, lon + halfLon, top, fullW, fullH);
    }

    /** The map's greys turned 1994: grey land goes dark green, black county lines go bright; colours stay. */
    static int vintage(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        // Water is drawn pure blue, a colour the reflectivity scale does not use: it goes dark navy.
        if ((c & 0xFFFFFF) == 0x0000FF) return WATER;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max - min > 48) return c | 0xFF000000;
        // The land is 0x696969; anything that light or lighter is land, darker shades run to the line colour.
        float t = Math.min(1f, (r + g + b) / 3f / 0x69);
        return lerp(LINE, LAND, t);
    }

    /** The radar map's dark land and glowing lines, shared with the NWS loop. */
    static final int LAND = 0xFF0E2E26, LINE = 0xFFDDF6E8, WATER = 0xFF07162E;

    static int lerp(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
