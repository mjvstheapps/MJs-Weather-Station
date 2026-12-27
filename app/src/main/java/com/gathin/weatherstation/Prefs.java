package com.gathin.weatherstation;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** The station's settings, kept on the TV only. */
final class Prefs {
    static final int[] VOLUMES = {10, 15, 20, 30, 45, 60, 80, 100};
    /** How often the announcer reads the forecast. */
    static final int VOICE_OFF = 0, VOICE_START = 1, VOICE_HOUR = 2, VOICE_HALF = 3;
    /** How long pages stay: slow, normal, fast. */
    static final float[] PACES = {1.6f, 1f, 0.65f};

    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("station", Context.MODE_PRIVATE);
    }

    void listen(SharedPreferences.OnSharedPreferenceChangeListener l) { p.registerOnSharedPreferenceChangeListener(l); }
    void unlisten(SharedPreferences.OnSharedPreferenceChangeListener l) { p.unregisterOnSharedPreferenceChangeListener(l); }

    private boolean on(String key, boolean def) { return p.getBoolean(key, def); }
    private void set(String key, boolean v) { p.edit().putBoolean(key, v).apply(); }
    private void put(String key, int v) { p.edit().putInt(key, v).apply(); }

    // ---- sound ----

    boolean music() { return on("music", true); }
    void music(boolean v) { set("music", v); }

    /** Music volume in %, of the TV's media volume. */
    int volume() { return p.getInt("volume", 30); }
    void volume(int v) { put("volume", v); }

    /** The songs left out of the shuffle, one bit each, in the order of {@link Jazz#SONGS}. */
    int songsOff() { return p.getInt("songsOff", 0); }
    void songsOff(int bits) { put("songsOff", bits); }

    /** One of the VOICE values. Up to 1.0 this was an on/off switch, whose choice carries over. */
    int announcer() { return p.getInt("announcer", on("voice", true) ? VOICE_START : VOICE_OFF); }
    void announcer(int v) { put("announcer", v); }

    // ---- display ----

    /** The colour theme key, one of {@link Theme#KEYS}. */
    String theme() { return p.getString("theme", Theme.KEYS[0]); }
    void theme(String key) { p.edit().putString("theme", key).apply(); }

    /** True for metric units (°C, km/h, hPa, km); false for the US units the NWS reports. */
    boolean metric() { return on("metric", false); }
    void metric(boolean v) { set("metric", v); }

    /** The CRT tube overlay: a rounded bezel, scanlines and glass glare over the whole picture. */
    boolean crt() { return on("crt", false); }
    void crt(boolean v) { set("crt", v); }

    boolean clock24() { return on("clock24", false); }
    void clock24(boolean v) { set("clock24", v); }

    /** Garlands, greetings and fireworks on holidays. */
    boolean holidays() { return on("holidays", true); }
    void holidays(boolean v) { set("holidays", v); }

    /** The song's title on screen when a new one starts. */
    boolean titles() { return on("titles", true); }
    void titles(boolean v) { set("titles", v); }

    // ---- radar ----

    /** The radar loop's length in hours, one of {@link Mesonet#HOURS}. */
    int radarHours() { return p.getInt("radarHours", 2); }
    void radarHours(int h) { put("radarHours", h); }

    /** The radar map's size, one of {@link Mesonet#RANGES}. */
    String radarRange() { return p.getString("radarRange", "regional"); }
    void radarRange(String key) { p.edit().putString("radarRange", key).apply(); }

    // ---- pages ----

    /** An index into {@link #PACES}. */
    int pace() { return Math.max(0, Math.min(PACES.length - 1, p.getInt("pace", 1))); }
    void pace(int i) { put("pace", i); }

    Set<Page> pagesOff() {
        Set<Page> out = EnumSet.noneOf(Page.class);
        String s = "," + p.getString("pagesOff", "") + ",";
        for (Page x : Page.values()) if (s.contains("," + x.name() + ",")) out.add(x);
        return out;
    }

    void page(Page page, boolean show) {
        Set<Page> off = pagesOff();
        if (show) off.remove(page);
        else off.add(page);
        StringBuilder b = new StringBuilder();
        for (Page x : off) b.append(b.length() > 0 ? "," : "").append(x.name());
        p.edit().putString("pagesOff", b.toString()).apply();
    }

    // ---- alerts ----

    /** Which alerts break in, one of the levels in {@link Alerts}. */
    int cutIn() { return p.getInt("cutIn", Alerts.WARNINGS); }
    void cutIn(int level) { put("cutIn", level); }

    boolean tone() { return on("tone", true); }
    void tone(boolean v) { set("tone", v); }

    boolean readAlerts() { return on("readAlerts", true); }
    void readAlerts(boolean v) { set("readAlerts", v); }

    boolean quiet() { return on("quiet", false); }
    void quiet(boolean v) { set("quiet", v); }
    int quietFrom() { return p.getInt("quietFrom", 22); }
    void quietFrom(int h) { put("quietFrom", h); }
    int quietTo() { return p.getInt("quietTo", 7); }
    void quietTo(int h) { put("quietTo", h); }

    /** Whether act-now warnings break through the quiet hours. */
    boolean urgentAnyway() { return on("urgentAnyway", true); }
    void urgentAnyway(boolean v) { set("urgentAnyway", v); }

    /** Whether the quiet hours are on at this moment. */
    boolean quietNow() {
        return Alerts.quiet(quiet(), quietFrom(), quietTo(),
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY));
    }

    // ---- place ----

    /** The place set by hand, or null for the automatic one. Its name is "" when only coordinates were given. */
    Place place() {
        if (!p.contains("lat") || !p.contains("lon")) return null;
        double lat = Double.longBitsToDouble(p.getLong("lat", 0)), lon = Double.longBitsToDouble(p.getLong("lon", 0));
        return Double.isNaN(lat) || Double.isNaN(lon) ? null : new Place(p.getString("placeName", ""), lat, lon);
    }

    /** Sets the place, or goes back to the automatic one with null. "placeAt" changes last and once per choice. */
    void place(Place place) {
        SharedPreferences.Editor e = p.edit();
        if (place == null) {
            e.remove("lat").remove("lon").remove("placeName");
        } else {
            e.putLong("lat", Double.doubleToLongBits(place.lat)).putLong("lon", Double.doubleToLongBits(place.lon))
                    .putString("placeName", place.name);
        }
        e.putLong("placeAt", System.currentTimeMillis()).apply();
    }

    List<Place> saved() { return Place.decode(p.getString("saved", "")); }
    void saved(List<Place> list) { p.edit().putString("saved", Place.encode(list)).apply(); }

    /** Every setting back to its default, but for the place and the saved places. */
    void reset() {
        SharedPreferences.Editor e = p.edit();
        for (String key : p.getAll().keySet()) {
            if (!key.equals("lat") && !key.equals("lon") && !key.startsWith("place") && !key.equals("saved")) e.remove(key);
        }
        e.apply();
    }
}
