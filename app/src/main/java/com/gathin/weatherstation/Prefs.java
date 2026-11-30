package com.gathin.weatherstation;

import android.content.Context;
import android.content.SharedPreferences;

/** The station's few settings, kept on the TV only. */
final class Prefs {
    static final int[] VOLUMES = {15, 30, 45, 60, 80};

    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("station", Context.MODE_PRIVATE);
    }

    boolean music() { return p.getBoolean("music", true); }
    void music(boolean on) { p.edit().putBoolean("music", on).apply(); }

    /** Music volume in %, of the TV's media volume. */
    int volume() { return p.getInt("volume", 30); }
    void volume(int v) { p.edit().putInt("volume", v).apply(); }

    boolean voice() { return p.getBoolean("voice", true); }
    void voice(boolean on) { p.edit().putBoolean("voice", on).apply(); }

    /** The colour theme key, one of {@link Theme#KEYS}. */
    String theme() { return p.getString("theme", Theme.KEYS[0]); }
    void theme(String key) { p.edit().putString("theme", key).apply(); }

    /** True for metric units (°C, km/h, hPa, km); false for the US units the NWS reports. */
    boolean metric() { return p.getBoolean("metric", false); }
    void metric(boolean on) { p.edit().putBoolean("metric", on).apply(); }

    /** The CRT tube overlay: a rounded bezel, scanlines and glass glare over the whole picture. */
    boolean crt() { return p.getBoolean("crt", false); }
    void crt(boolean on) { p.edit().putBoolean("crt", on).apply(); }

    /** The radar loop's length in hours, one of {@link Mesonet#HOURS}. */
    int radarHours() { return p.getInt("radarHours", 2); }
    void radarHours(int h) { p.edit().putInt("radarHours", h).apply(); }

    /** The radar map's size, one of {@link Mesonet#RANGES}. */
    String radarRange() { return p.getString("radarRange", "regional"); }
    void radarRange(String key) { p.edit().putString("radarRange", key).apply(); }

    /** A place set by hand, or NaN for the automatic one. */
    double lat() { return Double.longBitsToDouble(p.getLong("lat", Double.doubleToLongBits(Double.NaN))); }
    double lon() { return Double.longBitsToDouble(p.getLong("lon", Double.doubleToLongBits(Double.NaN))); }

    void place(double lat, double lon) {
        p.edit().putLong("lat", Double.doubleToLongBits(lat)).putLong("lon", Double.doubleToLongBits(lon)).apply();
    }

    void autoPlace() {
        p.edit().remove("lat").remove("lon").apply();
    }

    boolean hasPlace() {
        return !Double.isNaN(lat()) && !Double.isNaN(lon());
    }
}
