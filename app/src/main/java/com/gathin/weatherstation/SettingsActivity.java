package com.gathin.weatherstation;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * Music on or off and its volume, the announcer, the radar loop, and the place. A place can be set over ADB:
 * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es latlon 40.71,-74.01}
 */
public class SettingsActivity extends Activity {
    private Prefs prefs;
    private Button music, volume, voice, units, theme, crt, radarHours, radarRange, place;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new Prefs(this);
        readExtras(getIntent());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(48);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFF0B1F5C);

        TextView title = new TextView(this);
        title.setText(R.string.settings_title);
        title.setTextColor(0xFFFFD84D);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        title.setPadding(0, 0, 0, dp(24));
        root.addView(title);

        music = button(root, v -> { prefs.music(!prefs.music()); refresh(); });
        volume = button(root, v -> {
            int cur = prefs.volume(), next = Prefs.VOLUMES[0];
            for (int i = 0; i < Prefs.VOLUMES.length; i++) {
                if (Prefs.VOLUMES[i] == cur) next = Prefs.VOLUMES[(i + 1) % Prefs.VOLUMES.length];
            }
            prefs.volume(next);
            refresh();
        });
        voice = button(root, v -> { prefs.voice(!prefs.voice()); refresh(); });
        units = button(root, v -> { prefs.metric(!prefs.metric()); refresh(); });
        theme = button(root, v -> {
            String cur = prefs.theme();
            int idx = 0;
            for (int i = 0; i < Theme.KEYS.length; i++) if (Theme.KEYS[i].equals(cur)) idx = i;
            prefs.theme(Theme.KEYS[(idx + 1) % Theme.KEYS.length]);
            refresh();
        });
        crt = button(root, v -> { prefs.crt(!prefs.crt()); refresh(); });
        radarHours = button(root, v -> {
            int cur = prefs.radarHours(), next = Mesonet.HOURS[0];
            for (int i = 0; i < Mesonet.HOURS.length; i++) {
                if (Mesonet.HOURS[i] == cur) next = Mesonet.HOURS[(i + 1) % Mesonet.HOURS.length];
            }
            prefs.radarHours(next);
            refresh();
        });
        radarRange = button(root, v -> {
            int idx = Mesonet.rangeIndex(prefs.radarRange());
            prefs.radarRange(Mesonet.RANGES[(idx + 1) % Mesonet.RANGES.length]);
            refresh();
        });
        place = button(root, v -> { prefs.autoPlace(); refresh(); });
        refresh();
        // Nine buttons do not fit a 720p screen at large text sizes; the D-pad scrolls to the focused one.
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B1F5C);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);
        music.requestFocus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        readExtras(intent);
        refresh();
    }

    /**
     * ADB can set the place, the theme, the units, the CRT tube and the radar loop's hours and range:
     * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es latlon 40.71,-74.01 --es theme teal --es units metric --es crt on}
     * {@code am start -n com.gathin.weatherstation/.SettingsActivity --es radar 3 --es range wide}
     */
    private void readExtras(Intent intent) {
        if (intent == null) return;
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
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) prefs.place(lat, lon);
        } catch (RuntimeException ignored) {
            // Not a place: leave the setting as it was.
        }
    }

    private void refresh() {
        music.setText("Music: " + (prefs.music() ? "On" : "Off"));
        volume.setText("Music volume: " + prefs.volume() + "%");
        voice.setText("Announcer: " + (prefs.voice() ? "On" : "Off"));
        units.setText("Units: " + (prefs.metric() ? "Metric (°C, km/h)" : "US (°F, mph)"));
        theme.setText("Theme: " + Theme.of(prefs.theme()).label);
        crt.setText("CRT tube: " + (prefs.crt() ? "On" : "Off"));
        int h = prefs.radarHours();
        radarHours.setText("Radar loop: " + h + (h == 1 ? " hour" : " hours"));
        String range = prefs.radarRange();
        radarRange.setText("Radar range: " + Character.toUpperCase(range.charAt(0)) + range.substring(1)
                + " (US only; elsewhere the nearest radar)");
        place.setText(prefs.hasPlace()
                ? String.format(Locale.US, "Place: %.3f, %.3f (OK for automatic)", prefs.lat(), prefs.lon())
                : "Place: automatic, from the internet address");
    }

    private Button button(LinearLayout root, android.view.View.OnClickListener l) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTextColor(Color.WHITE);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(640), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        root.addView(b, lp);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
