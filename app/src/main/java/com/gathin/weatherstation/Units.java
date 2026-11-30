package com.gathin.weatherstation;

import java.util.Locale;

/**
 * Formats the NWS numbers, which arrive in US units, as either US or metric. One flag, read from the settings, picks
 * the system; everything on screen goes through here so a single toggle changes the whole station.
 */
final class Units {
    private Units() { }

    /** A temperature with a degree sign: "63°" or "17°". */
    static String temp(double f, boolean metric) {
        if (Double.isNaN(f)) return "--";
        return Math.round(metric ? (f - 32) * 5 / 9 : f) + "°";
    }

    /** A temperature with no sign, for charts: "63" or "17". */
    static String tempNum(double f, boolean metric) {
        if (Double.isNaN(f)) return "--";
        return String.valueOf(Math.round(metric ? (f - 32) * 5 / 9 : f));
    }

    /** A wind line: "SE 12 MPH G20" or "SE 19 KM/H G32". */
    static String wind(Report r, boolean metric) {
        if (Double.isNaN(r.windMph)) return "--";
        if (r.windMph < 1) return "CALM";
        String unit = metric ? " KM/H" : " MPH";
        String s = (r.windDir + " " + Math.round(speed(r.windMph, metric))).trim() + unit;
        if (!Double.isNaN(r.gustMph) && r.gustMph > r.windMph + 5) s += " G" + Math.round(speed(r.gustMph, metric));
        return s;
    }

    static double speed(double mph, boolean metric) {
        return metric ? mph * 1.609344 : mph;
    }

    /** A pressure reading: "29.80 IN" or "1009 HPA". */
    static String pressure(double inHg, boolean metric) {
        if (Double.isNaN(inHg)) return "--";
        return metric ? Math.round(inHg * 33.8639) + " HPA" : String.format(Locale.US, "%.2f IN", inHg);
    }

    /** A visibility reading: "10 MI" or "16 KM". */
    static String visibility(double miles, boolean metric) {
        if (Double.isNaN(miles)) return "--";
        return metric ? Math.round(miles * 1.609344) + " KM" : Math.round(miles) + " MI";
    }
}
