package com.gathin.weatherstation;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * The way into the settings from outside: the TV's screensaver menu opens it, and ADB can set things through it. It
 * takes what the intent carries, then opens the station with its settings panel out. A place can be set over ADB:
 * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es latlon 40.71,-74.01}
 */
public class SettingsActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        readExtras(getIntent());
        startActivity(new Intent(this, StationActivity.class).putExtra(StationActivity.SETTINGS, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    /**
     * ADB can set the place, the theme, the units, the CRT tube and the radar loop's hours and range:
     * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es latlon 40.71,-74.01 --es theme teal --es units metric --es crt on}
     * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es radar 3 --es range wide}
     */
    private void readExtras(Intent intent) {
        if (intent == null) return;
        Prefs prefs = new Prefs(this);
        String themeKey = intent.getStringExtra("theme");
        if (themeKey != null) {
            for (String k : Theme.KEYS) if (k.equalsIgnoreCase(themeKey)) prefs.theme(k);
        }
        String unit = intent.getStringExtra("units");
        if (unit != null) prefs.metric(unit.equalsIgnoreCase("metric") || unit.equalsIgnoreCase("c"));
        String crtx = intent.getStringExtra("crt");
        if (crtx != null) prefs.crt(crtx.equalsIgnoreCase("on") || crtx.equalsIgnoreCase("true"));
        String hours = intent.getStringExtra("radar");
        if (hours != null) {
            for (int h : Mesonet.HOURS) if (String.valueOf(h).equals(hours.trim())) prefs.radarHours(h);
        }
        String range = intent.getStringExtra("range");
        if (range != null) {
            for (String k : Mesonet.RANGES) if (k.equalsIgnoreCase(range.trim())) prefs.radarRange(k);
        }
        String latlon = intent.getStringExtra("latlon");
        if (latlon == null) return;
        String[] parts = latlon.split(",");
        try {
            double lat = Double.parseDouble(parts[0].trim()), lon = Double.parseDouble(parts[1].trim());
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) prefs.place(new Place("", lat, lon));
        } catch (RuntimeException ignored) {
            // Not a place: leave the setting as it was.
        }
    }
}
