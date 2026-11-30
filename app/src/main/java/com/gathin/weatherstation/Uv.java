package com.gathin.weatherstation;

import java.util.TimeZone;

/**
 * An estimated UV index, worked out on the TV from the sun's height and the sky, the way the almanac works out the
 * sunrise. It is a clear-sky curve dimmed by cloud, not a measured reading, so the station labels it as an estimate
 * and leans on the category word, which small errors do not move.
 */
final class Uv {
    private Uv() { }

    /** The estimated UV index now: 0 at night, up past 10 under a high summer sun. */
    static int index(double lat, double lon, long ms, TimeZone zone, Report.Sky sky) {
        if (Double.isNaN(lat) || Double.isNaN(lon)) return -1;
        double elev = Almanac.solarElevation(lat, lon, ms, zone);
        if (elev <= 0) return 0;
        double clear = 12.5 * Math.pow(Math.sin(Math.toRadians(elev)), 2.5);
        return (int) Math.round(Math.max(0, clear * cloudFactor(sky)));
    }

    /** How much of the clear-sky UV gets through each kind of sky. */
    private static double cloudFactor(Report.Sky sky) {
        switch (sky) {
            case CLEAR: return 1.0;
            case PARTLY: return 0.85;
            case CLOUDY: return 0.6;
            case FOG: return 0.5;
            case SNOW: return 0.6;
            case RAIN: return 0.35;
            case STORM: return 0.3;
            default: return 0.7;
        }
    }

    /** The WHO exposure band for a UV index. */
    static String category(int uv) {
        if (uv <= 2) return "LOW";
        if (uv <= 5) return "MODERATE";
        if (uv <= 7) return "HIGH";
        if (uv <= 10) return "VERY HIGH";
        return "EXTREME";
    }

    /** The band's colour, green through violet, as the index rises. */
    static int color(int uv) {
        if (uv <= 2) return 0xFF55C933;
        if (uv <= 5) return 0xFFF6D808;
        if (uv <= 7) return 0xFFFD9500;
        if (uv <= 10) return 0xFFFD3A3A;
        return 0xFFB06BFF;
    }
}
