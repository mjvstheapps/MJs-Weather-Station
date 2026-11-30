package com.gathin.weatherstation;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import android.graphics.Bitmap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs the station while it is on screen: reads the weather every 10 minutes and the radar every 5, plays the music
 * and lets the announcer speak at the top of the forecast. One instance per screen; {@link #stop} ends everything.
 */
final class Station implements StationView.PageListener {
    private static final long WEATHER_MS = 10 * 60_000L, RADAR_MS = 5 * 60_000L, RETRY_MS = 60_000L;

    final StationView view;
    private final Context context;
    private final Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Jazz jazz = new Jazz();
    private Announcer announcer;
    private Nws.Point point;
    private String autoCity = "";
    private boolean running, welcomed;
    /** Composite frames already read, by time, for the place, range and loop length in {@link #framesKey}. */
    private final Map<Long, Bitmap> frames = new HashMap<>();
    private String framesKey = "";

    Station(Context context) {
        this.context = context;
        prefs = new Prefs(context);
        view = new StationView(context, prefs, context.getString(R.string.station_name),
                context.getString(R.string.station_subtitle));
        view.setListener(this);
    }

    void start() {
        if (running) return;
        running = true;
        view.restart();
        if (prefs.music()) {
            jazz.setVolume(prefs.volume() / 100f);
            jazz.start();
        }
        if (prefs.voice()) announcer = new Announcer(context, jazz);
        main.post(weather);
        main.postDelayed(radar, 3000);
        // The announcer speaks once, at the top, when the first report is in (or with the welcome alone after 8 s).
        main.postDelayed(() -> announce(view.report()), 8000);
    }

    void stop() {
        running = false;
        main.removeCallbacksAndMessages(null);
        jazz.stop();
        if (announcer != null) announcer.shutdown();
        announcer = null;
        worker.shutdownNow();
    }

    private final Runnable weather = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            worker.execute(() -> {
                long next = WEATHER_MS;
                try {
                    if (point == null) point = findPoint();
                    Report r = Nws.report(point);
                    if (r.place.isEmpty()) r.place = autoCity;
                    main.post(() -> {
                        view.setReport(r);
                        announce(r);
                    });
                } catch (Exception e) {
                    main.post(() -> view.setStatus("WEATHER DATA TEMPORARILY UNAVAILABLE"));
                    next = RETRY_MS;
                }
                if (running) main.postDelayed(weather, next);
            });
        }
    };

    private final Runnable radar = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            worker.execute(() -> {
                long next = RADAR_MS;
                try {
                    Radar d = loadRadar();
                    if (d != null) main.post(() -> view.setRadar(d));
                } catch (Exception e) {
                    next = RETRY_MS;
                }
                if (running) main.postDelayed(radar, next);
            });
        }
    };

    /** The composite loop in the lower 48 states, else (or when it fails) the NWS loop of the nearest radar. */
    private Radar loadRadar() throws Exception {
        if (point == null) point = findPoint();
        if (Mesonet.covers(point.lat, point.lon)) {
            try {
                Radar d = mesonet();
                if (d != null) return d;
            } catch (IOException e) {
                // Fall back to the NWS loop below.
            }
        }
        byte[] gif = Nws.radar(point.radar);
        return gif == null ? null : Radar.from(gif, point.radar, System.currentTimeMillis());
    }

    /**
     * The composite loop for the place: the newest composite's time, then each frame not read yet. A refresh
     * usually reads one new frame. A frame that fails ends the reading; the loop is made of what is in.
     */
    private Radar mesonet() throws IOException {
        int hours = prefs.radarHours();
        String range = prefs.radarRange();
        String key = range + "/" + hours + "/" + point.lat + "," + point.lon;
        if (!key.equals(framesKey)) {
            frames.clear();
            framesKey = key;
        }
        long latest = Mesonet.parseLatest(new String(Nws.get(Mesonet.LATEST), StandardCharsets.UTF_8));
        if (latest < 0) return null;
        long[] times = Mesonet.frameTimes(latest, Mesonet.stepMinutes(hours));
        Map<Long, Bitmap> keep = new HashMap<>();
        List<Bitmap> got = new ArrayList<>();
        List<Long> at = new ArrayList<>();
        boolean failed = false;
        for (long t : times) {
            Bitmap b = frames.get(t);
            if (b == null && !failed) {
                try {
                    b = Radar.mesonetFrame(Nws.get(Mesonet.url(point.lat, point.lon, range, t)));
                } catch (IOException e) {
                    failed = true;
                }
            }
            if (b == null) continue;
            keep.put(t, b);
            got.add(b);
            at.add(t);
        }
        frames.clear();
        frames.putAll(keep);
        if (got.size() < 2) return null;
        long[] when = new long[at.size()];
        for (int i = 0; i < when.length; i++) when[i] = at.get(i);
        return new Radar(got.toArray(new Bitmap[0]), when, "NEXRAD COMPOSITE, IOWA STATE MESONET",
                range.toUpperCase(Locale.US));
    }

    private Nws.Point findPoint() throws Exception {
        double lat = prefs.lat(), lon = prefs.lon();
        if (!prefs.hasPlace()) {
            String[] city = new String[1];
            double[] where = Nws.locate(city);
            lat = where[0];
            lon = where[1];
            autoCity = city[0];
        }
        return Nws.point(lat, lon);
    }

    @Override
    public void onPage(Page page) {
        // The announcer speaks only at the start; see announce(). A station ident gets a short musical sting.
        if (page == Page.IDENT) jazz.sting();
    }

    /** The one announcement: a greeting, the conditions, the next two forecast periods and any alert. */
    private void announce(Report r) {
        if (!running || announcer == null || welcomed) return;
        welcomed = true;
        announcer.say(script(spoken(context.getString(R.string.station_name)), r,
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), prefs.metric()));
    }

    static String script(String name, Report r, int hour, boolean metric) {
        String hello = hour < 5 ? "Good evening" : hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon"
                : "Good evening";
        StringBuilder b = new StringBuilder(hello).append(", and welcome to ").append(name).append(" Weather Station.");
        if (r == null) return b.append(" Your local forecast is coming right up.").toString();
        if (!r.alerts.isEmpty()) {
            b.append(" First, a weather alert: a ").append(r.alerts.get(0)).append(" is in effect for your area.");
        }
        if (r.hasNow()) {
            b.append(" Right now");
            if (!r.place.isEmpty()) b.append(" in ").append(r.place.split(",")[0]);
            b.append(", it's ").append(sTemp(r.tempF, metric)).append(" degrees");
            if (!r.condition.isEmpty()) b.append(" and ").append(r.condition.toLowerCase(Locale.US));
            if (!Double.isNaN(r.windMph) && r.windMph >= 1) {
                b.append(", with ").append(windWords(r.windDir)).append(" wind at ")
                        .append(Math.round(Units.speed(r.windMph, metric)))
                        .append(metric ? " kilometres per hour" : " miles per hour");
            }
            b.append(".");
        }
        for (int i = 0; i < r.periods.size() && i < 2; i++) {
            Report.Period p = r.periods.get(i);
            b.append(" ").append(p.name).append(", ").append(p.shortText.toLowerCase(Locale.US));
            if (!Double.isNaN(p.tempF)) {
                b.append(p.day ? ", with a high near " : ", with a low around ").append(sTemp(p.tempF, metric));
            }
            b.append(".");
        }
        return b.append(" Stay with us for your complete local forecast.").toString();
    }

    /** "NW" is read as "a northwest", "NNW" as "a north-northwest". */
    static String windWords(String dir) {
        String d = dir == null ? "" : dir.trim().toUpperCase(Locale.US);
        if (d.isEmpty()) return "a";
        String word;
        switch (d.length()) {
            case 1: word = name(d.charAt(0)); break;
            case 2: word = name(d.charAt(0)) + name(d.charAt(1)); break;
            default: word = name(d.charAt(0)) + "-" + name(d.charAt(1)) + name(d.charAt(2));
        }
        return ("aeiou".indexOf(word.charAt(0)) >= 0 ? "an " : "a ") + word;
    }

    private static String name(char c) {
        switch (c) {
            case 'N': return "north";
            case 'S': return "south";
            case 'E': return "east";
            case 'W': return "west";
            default: return "";
        }
    }

    private static long sTemp(double f, boolean metric) {
        return Math.round(metric ? (f - 32) * 5 / 9 : f);
    }

    /** "MJ's" reads better to the voice as "M J's". */
    private static String spoken(String name) {
        return name.replaceAll("^([A-Z])([A-Z])'s", "$1 $2's");
    }
}
