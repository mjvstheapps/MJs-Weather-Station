package com.gathin.weatherstation;

import java.util.Calendar;
import java.util.TimeZone;

/** Sunrise, sunset and the moon, worked out on the TV from the place and the date: no extra request. */
final class Almanac {
    private static final double SYNODIC = 29.530588853;
    /** A new moon: 6 January 2000, 18:14 UTC. */
    private static final long NEW_MOON_MS = 947182440000L;

    private Almanac() { }

    /**
     * Sunrise and sunset for the local date of {@code nowMs}, as epoch milliseconds, or null where the sun stays up or
     * down all day. The "Almanac for Computers" method: about a minute off, which a weather show can live with.
     */
    static long[] sun(double lat, double lon, long nowMs, TimeZone zone) {
        return times(lat, lon, nowMs, zone, 90.833);
    }

    /**
     * First light and last light: the start and end of civil twilight, when the sun is 6 degrees below the horizon, or
     * null where it never gets that far down or up.
     */
    static long[] twilight(double lat, double lon, long nowMs, TimeZone zone) {
        return times(lat, lon, nowMs, zone, 96);
    }

    private static long[] times(double lat, double lon, long nowMs, TimeZone zone, double zenith) {
        Calendar day = Calendar.getInstance(zone);
        day.setTimeInMillis(nowMs);
        int n = day.get(Calendar.DAY_OF_YEAR);
        day.set(Calendar.HOUR_OF_DAY, 0);
        day.set(Calendar.MINUTE, 0);
        day.set(Calendar.SECOND, 0);
        day.set(Calendar.MILLISECOND, 0);
        long midnight = day.getTimeInMillis();
        double offsetH = zone.getOffset(nowMs) / 3600000.0;
        double rise = utHour(lat, lon, n, true, zenith), set = utHour(lat, lon, n, false, zenith);
        if (Double.isNaN(rise) || Double.isNaN(set)) return null;
        return new long[] {midnight + localMs(rise + offsetH), midnight + localMs(set + offsetH)};
    }

    private static long localMs(double hour) {
        double h = ((hour % 24) + 24) % 24;
        return Math.round(h * 3600000.0);
    }

    private static double utHour(double lat, double lon, int n, boolean rising, double zenith) {
        double lngHour = lon / 15;
        double t = n + ((rising ? 6 : 18) - lngHour) / 24;
        double m = 0.9856 * t - 3.289;
        double l = norm(m + 1.916 * sin(m) + 0.020 * sin(2 * m) + 282.634);
        double ra = norm(Math.toDegrees(Math.atan(0.91764 * Math.tan(Math.toRadians(l)))));
        ra += Math.floor(l / 90) * 90 - Math.floor(ra / 90) * 90;
        ra /= 15;
        double sinDec = 0.39782 * sin(l);
        double cosDec = Math.cos(Math.asin(sinDec));
        double cosH = (Math.cos(Math.toRadians(zenith)) - sinDec * sin(lat)) / (cosDec * Math.cos(Math.toRadians(lat)));
        if (cosH > 1 || cosH < -1) return Double.NaN;
        double h = Math.toDegrees(Math.acos(cosH));
        if (rising) h = 360 - h;
        h /= 15;
        double localT = h + ra - 0.06571 * t - 6.622;
        return localT - lngHour;
    }

    private static double sin(double deg) {
        return Math.sin(Math.toRadians(deg));
    }

    private static double norm(double deg) {
        return ((deg % 360) + 360) % 360;
    }

    /**
     * The sun's elevation above the horizon in degrees at {@code nowMs}, negative at night. NOAA's solar-position
     * method: good to a fraction of a degree, which is plenty for a UV estimate.
     */
    static double solarElevation(double lat, double lon, long nowMs, TimeZone zone) {
        Calendar cal = Calendar.getInstance(zone);
        cal.setTimeInMillis(nowMs);
        int n = cal.get(Calendar.DAY_OF_YEAR);
        double hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0 + cal.get(Calendar.SECOND) / 3600.0;
        double tzOffsetH = zone.getOffset(nowMs) / 3600000.0;
        double gamma = 2 * Math.PI / 365.0 * (n - 1 + (hour - 12) / 24.0);
        double eqtime = 229.18 * (0.000075 + 0.001868 * Math.cos(gamma) - 0.032077 * Math.sin(gamma)
                - 0.014615 * Math.cos(2 * gamma) - 0.040849 * Math.sin(2 * gamma));
        double decl = 0.006918 - 0.399912 * Math.cos(gamma) + 0.070257 * Math.sin(gamma)
                - 0.006758 * Math.cos(2 * gamma) + 0.000907 * Math.sin(2 * gamma)
                - 0.002697 * Math.cos(3 * gamma) + 0.00148 * Math.sin(3 * gamma);
        double timeOffset = eqtime + 4 * lon - 60 * tzOffsetH;
        double tst = hour * 60 + timeOffset;
        double ha = Math.toRadians(tst / 4.0 - 180.0);
        double latR = Math.toRadians(lat);
        double cosZenith = Math.sin(latR) * Math.sin(decl) + Math.cos(latR) * Math.cos(decl) * Math.cos(ha);
        cosZenith = Math.max(-1, Math.min(1, cosZenith));
        return 90 - Math.toDegrees(Math.acos(cosZenith));
    }

    /** Days since the last new moon, 0 to 29.53. */
    static double moonAge(long ms) {
        double days = (ms - NEW_MOON_MS) / 86400000.0;
        return ((days % SYNODIC) + SYNODIC) % SYNODIC;
    }

    /** The lit share of the moon's face, 0 to 1. */
    static double illumination(double age) {
        return (1 - Math.cos(2 * Math.PI * age / SYNODIC)) / 2;
    }

    static String phaseName(double age) {
        double f = age / SYNODIC;
        if (f < 0.0339 || f > 0.9661) return "NEW MOON";
        if (f < 0.2161) return "WAXING CRESCENT";
        if (f < 0.2839) return "FIRST QUARTER";
        if (f < 0.4661) return "WAXING GIBBOUS";
        if (f < 0.5339) return "FULL MOON";
        if (f < 0.7161) return "WANING GIBBOUS";
        if (f < 0.7839) return "LAST QUARTER";
        return "WANING CRESCENT";
    }

    /** When the next full moon comes, as epoch milliseconds. */
    static long nextFull(long ms) {
        return nextPhase(ms, 2);
    }

    /**
     * When the moon next reaches a quarter of its cycle, as epoch milliseconds: 0 new, 1 first quarter, 2 full, 3 last
     * quarter. A phase less than half a day away counts as today's, so the next one is a month on.
     */
    static long nextPhase(long ms, int quarter) {
        double wait = quarter * SYNODIC / 4 - moonAge(ms);
        while (wait <= 0.5) wait += SYNODIC;
        return ms + Math.round(wait * 86400000.0);
    }
}
