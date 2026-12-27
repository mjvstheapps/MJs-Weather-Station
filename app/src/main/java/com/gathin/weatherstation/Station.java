package com.gathin.weatherstation;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import android.graphics.Bitmap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs the station while it is on screen: reads the alerts every minute, the radar every 5, the weather every 10 and
 * the towns around every 20, plays the music, lets the announcer speak, and breaks in when a new alert comes out. The
 * alerts have a thread of their own, so a slow forecast or radar cannot hold them up. A setting takes effect as soon
 * as it changes. One instance per screen; {@link #stop} ends everything.
 */
final class Station implements StationView.PageListener, Menu.Host {
    private static final long WEATHER_MS = 10 * 60_000L, RADAR_MS = 5 * 60_000L, ALERTS_MS = 60_000L,
            REGIONAL_MS = 10 * 60_000L, TOWNS_MS = 20 * 60_000L, RETRY_MS = 60_000L;
    /** The welcome waits this long for the first report, then goes ahead without it. */
    private static final long WELCOME_MS = 20_000L;

    /**
     * The alerts that have broken in since the app started, so one that lasts for days does not do it again each time
     * the screensaver comes on. Only touched on the main thread.
     */
    private static final Set<String> SEEN = new HashSet<>();

    final StationView view;
    private final Context context;
    private final Prefs prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService quick = Executors.newSingleThreadExecutor();
    private final Jazz jazz = new Jazz();
    private Announcer announcer;
    private volatile boolean running;
    private boolean welcomed, bulletin;
    /** The reading that follows the tone, and when the tone last played. */
    private Runnable reader;
    private long chimedAt = -Chime.MS;
    /** The point the forecast is for. It is read again when {@link #generation} moves on, as the place changed. */
    private Nws.Point point;
    private int pointGeneration = -1;
    private volatile int generation;
    /** Main thread: the alerts as last read, and when the state's list was. */
    private final Alerts alerts = new Alerts();
    private long lastWeather, lastRadar, lastAlerts;
    private boolean alertsFailed;
    /** Composite frames already read, by time, for the place, range and loop length in {@link #framesKey}. */
    private final Map<Long, Bitmap> frames = new HashMap<>();
    private String framesKey = "";
    /** Held here, as the settings keep only a weak hold on it. */
    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> changed(key);

    Station(Context context) {
        this.context = context;
        prefs = new Prefs(context);
        view = new StationView(context, prefs, context.getString(R.string.station_name),
                context.getString(R.string.station_subtitle), this);
        view.setListener(this);
        view.setAlerts(alerts);
    }

    void start() {
        if (running) return;
        running = true;
        view.restart();
        prefs.listen(changes);
        jazz.setVolume(prefs.volume() / 100f);
        jazz.setOff(prefs.songsOff());
        if (prefs.music()) jazz.start();
        if (prefs.announcer() != Prefs.VOICE_OFF || prefs.readAlerts()) announcer();
        main.post(alertRead);
        main.post(weather);
        main.postDelayed(radar, 3000);
        main.postDelayed(towns, 8000);
        // The announcer speaks at the top, when the first report is in, or with the welcome alone when it is late.
        if (prefs.announcer() == Prefs.VOICE_OFF) welcomed = true;
        else main.postDelayed(this::welcome, WELCOME_MS);
        scheduleReading();
    }

    void stop() {
        running = false;
        prefs.unlisten(changes);
        main.removeCallbacksAndMessages(null);
        jazz.stop();
        if (announcer != null) announcer.shutdown();
        announcer = null;
        worker.shutdownNow();
        quick.shutdownNow();
    }

    private Announcer announcer() {
        if (announcer == null) announcer = new Announcer(context, jazz);
        return announcer;
    }

    /** Runs a job again after {@code ms}, once, however many times it was asked for. */
    private void again(Runnable job, long ms) {
        main.post(() -> {
            if (!running) return;
            main.removeCallbacks(job);
            main.postDelayed(job, ms);
        });
    }

    /** A setting changed, in the panel or over ADB. */
    private void changed(String key) {
        if (!running || key == null) return;
        switch (key) {
            case "music":
                if (prefs.music()) jazz.start();
                else jazz.stop();
                break;
            case "volume":
                jazz.setVolume(prefs.volume() / 100f);
                break;
            case "songsOff":
                jazz.setOff(prefs.songsOff());
                break;
            case "announcer":
                if (prefs.announcer() == Prefs.VOICE_OFF && announcer != null) announcer.hush();
                scheduleReading();
                break;
            case "radarHours":
            case "radarRange":
                again(radar, 600);
                break;
            case "cutIn":
            case "quiet":
            case "quietFrom":
            case "quietTo":
            case "urgentAnyway":
                again(alertRead, 3000);
                break;
            case "placeAt":
                generation++;
                alerts.local.clear();
                alerts.regional.clear();
                alerts.localAt = alerts.regionalAt = -1;
                alertsFailed = false;
                lastWeather = lastRadar = lastAlerts = 0;
                view.clearData();
                again(alertRead, 0);
                again(weather, 0);
                again(radar, 500);
                again(towns, 4000);
                break;
            default:
                break;
        }
    }

    private final Runnable weather = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int gen = generation;
            Report last = view.report();
            worker.execute(() -> {
                long next = WEATHER_MS;
                try {
                    Report r = Nws.report(point(gen), last);
                    if (r.partial) next = 2 * RETRY_MS;
                    main.post(() -> {
                        if (gen != generation || !running) return;
                        lastWeather = System.currentTimeMillis();
                        view.setReport(r);
                        welcome();
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        if (gen == generation) view.setStatus("WEATHER DATA TEMPORARILY UNAVAILABLE");
                    });
                    next = RETRY_MS;
                }
                if (gen == generation) again(this, next);
            });
        }
    };

    private final Runnable radar = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int gen = generation;
            worker.execute(() -> {
                long next = RADAR_MS;
                try {
                    Radar d = loadRadar(point(gen));
                    if (d != null) {
                        main.post(() -> {
                            if (gen != generation) return;
                            lastRadar = System.currentTimeMillis();
                            view.setRadar(d);
                        });
                    }
                } catch (Exception e) {
                    next = RETRY_MS;
                }
                if (gen == generation) again(this, next);
            });
        }
    };

    private final Runnable towns = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int gen = generation;
            worker.execute(() -> {
                long next = TOWNS_MS;
                try {
                    List<Report.Town> t = Nws.towns(point(gen));
                    if (t.isEmpty()) next = 5 * RETRY_MS;
                    else {
                        main.post(() -> {
                            if (gen == generation) view.setTowns(t);
                        });
                    }
                } catch (Exception e) {
                    next = RETRY_MS;
                }
                if (gen == generation) again(this, next);
            });
        }
    };

    private final Runnable alertRead = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            int gen = generation;
            long up = SystemClock.elapsedRealtime();
            boolean state = alerts.regionalAt < 0 || up - alerts.regionalAt >= REGIONAL_MS;
            quick.execute(() -> {
                List<Alerts.Alert> local = null;
                List<String> regional = null;
                try {
                    Nws.Point p = point(gen);
                    local = Nws.alerts(p);
                    if (state) regional = Nws.regional(p);
                } catch (Exception e) {
                    // Whatever was read is used; what was not stays as it was, and grows old.
                }
                List<Alerts.Alert> l = local;
                List<String> r = regional;
                main.post(() -> {
                    if (gen == generation && running) alertsIn(l, r);
                });
                if (gen == generation) again(this, l == null ? ALERTS_MS / 2 : ALERTS_MS);
            });
        }
    };

    /** Takes in what was read of the alerts; null for a list that was not. */
    private void alertsIn(List<Alerts.Alert> local, List<String> regional) {
        long up = SystemClock.elapsedRealtime();
        alertsFailed = local == null;
        if (local != null) {
            alerts.local.clear();
            alerts.local.addAll(local);
            alerts.localAt = up;
            lastAlerts = System.currentTimeMillis();
        }
        if (regional != null) {
            alerts.regional.clear();
            alerts.regional.addAll(regional);
            alerts.regionalAt = up;
        }
        breakIn();
    }

    /** Breaks in for alerts not seen before that the settings let through. The rest wait their turn in the cycle. */
    private void breakIn() {
        if (!running) return;
        boolean quiet = prefs.quietNow();
        Alerts.Alert top = null;
        for (Alerts.Alert a : alerts.local) {
            if (SEEN.contains(a.key) || !Alerts.breaksIn(a, prefs.cutIn(), quiet, prefs.urgentAnyway())) continue;
            if (top == null) top = a;
        }
        if (top == null) return;
        if (view.inIntro()) {
            // The logo's few seconds first; the next look is as soon as they are over.
            main.postDelayed(this::breakIn, 1000);
            return;
        }
        List<String> others = new ArrayList<>();
        for (Alerts.Alert a : alerts.local) {
            if (a != top) others.add(a.event);
            if (Alerts.breaksIn(a, prefs.cutIn(), quiet, prefs.urgentAnyway())) SEEN.add(a.key);
        }
        cutIn(top, others);
    }

    /** The alert page at once, the tone, then the announcer reading it. */
    private void cutIn(Alerts.Alert a, List<String> others) {
        bulletin = true;
        if (announcer != null) announcer.hush();
        view.cutIn(a);
        long wait = 300, up = SystemClock.elapsedRealtime();
        if (prefs.tone()) {
            jazz.duck(true);
            // One tone at a time, however fast the test is asked for.
            if (up - chimedAt >= Chime.MS) {
                chimedAt = up;
                Chime.play();
            }
            wait = Chime.MS;
        }
        if (reader != null) main.removeCallbacks(reader);
        reader = () -> {
            if (!running) return;
            jazz.duck(false);
            if (prefs.readAlerts()) announcer().say(bulletin(a, others, view.report(), prefs.clock24()), true);
        };
        main.postDelayed(reader, wait);
    }

    /** What the announcer says for a new alert: what it is, until when, what is happening and what to do. */
    static String bulletin(Alerts.Alert a, List<String> others, Report r, boolean h24) {
        StringBuilder b = new StringBuilder();
        if (a.test) b.append("This is a test of the station's alert. There is no danger. ");
        else b.append("Attention. The National Weather Service has issued ").append(Alerts.withArticle(a.event));
        if (!a.test) {
            b.append(" for your area");
            if (a.ends > 0) b.append(", in effect until ").append(until(a.ends, r == null ? null : r.zone, h24));
            b.append(". ");
        }
        b.append(Alerts.sentences(a.what(), 420)).append(" ");
        if (!a.advice().isEmpty()) b.append(Alerts.sentences(a.advice(), 320)).append(" ");
        if (!others.isEmpty()) b.append("Also in effect: ").append(String.join(", ", others)).append(".");
        return b.toString().replace("...", ", ").trim();
    }

    /** "7:00 PM", or with the day when it is not today: "7:00 AM Monday". */
    static String until(long ms, java.util.TimeZone zone, boolean h24) {
        java.util.TimeZone z = zone == null ? java.util.TimeZone.getDefault() : zone;
        java.text.SimpleDateFormat time = new java.text.SimpleDateFormat(h24 ? "HH:mm" : "h:mm a", Locale.US);
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("EEEE", Locale.US);
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("yyyyMMdd", Locale.US);
        time.setTimeZone(z);
        day.setTimeZone(z);
        date.setTimeZone(z);
        java.util.Date d = new java.util.Date(ms);
        boolean today = date.format(d).equals(date.format(new java.util.Date()));
        return time.format(d) + (today ? "" : " " + day.format(d));
    }

    /** The composite loop in the lower 48 states, else (or when it fails) the NWS loop of the nearest radar. */
    private Radar loadRadar(Nws.Point point) throws Exception {
        if (Mesonet.covers(point.lat, point.lon)) {
            try {
                Radar d = mesonet(point);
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
    private Radar mesonet(Nws.Point point) throws IOException {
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

    /** The point for the place as set in this generation. Both threads ask; the first one reads it for both. */
    private synchronized Nws.Point point(int gen) throws Exception {
        if (gen != generation) throw new IOException("the place changed");
        if (point != null && pointGeneration == gen) return point;
        Place set = prefs.place();
        String[] city = {""};
        double lat, lon;
        if (set == null) {
            double[] where = Nws.locate(city);
            lat = where[0];
            lon = where[1];
        } else {
            lat = set.lat;
            lon = set.lon;
        }
        Nws.Point p = Nws.point(lat, lon);
        // The name that was picked, rather than the nearest town in the Weather Service's own list.
        if (set != null && !set.name.isEmpty()) p.place = set.name;
        if (p.place.isEmpty()) p.place = city[0];
        point = p;
        pointGeneration = gen;
        return p;
    }

    @Override
    public void onPage(Page page) {
        // A station ident gets a short musical sting.
        if (page == Page.IDENT) jazz.sting();
    }

    // ---- the announcer ----

    /** The welcome, once: a greeting, any alert, the conditions and the next two forecast periods. */
    private void welcome() {
        if (!running || welcomed) return;
        welcomed = true;
        if (prefs.announcer() == Prefs.VOICE_OFF || prefs.quietNow()) return;
        // A bulletin just read the alert out; the welcome need not say it again.
        announcer().say(script(name(), view.report(), bulletin ? new Alerts() : alerts, hour(), prefs.metric(), true), false);
    }

    private final Runnable reading = this::read;

    private void read() {
        if (prefs.announcer() >= Prefs.VOICE_HOUR && !prefs.quietNow() && view.report() != null) speakNow();
        scheduleReading();
    }

    /** The next regular reading, on the hour or the half hour. */
    private void scheduleReading() {
        main.removeCallbacks(reading);
        int every = prefs.announcer();
        if (every < Prefs.VOICE_HOUR) return;
        long step = every == Prefs.VOICE_HALF ? 30 * 60_000L : 60 * 60_000L, now = System.currentTimeMillis();
        long local = now + java.util.TimeZone.getDefault().getOffset(now);
        main.postDelayed(reading, step - local % step + 1000);
    }

    private String name() {
        return spoken(context.getString(R.string.station_name));
    }

    private static int hour() {
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
    }

    // ---- what the settings panel asks for ----

    @Override
    public void skipSong() {
        jazz.skip();
    }

    @Override
    public String song() {
        return jazz.nowPlaying();
    }

    @Override
    public void speakNow() {
        announcer().say(script(name(), view.report(), alerts, hour(), prefs.metric(), false), false);
    }

    @Override
    public void testAlert() {
        Alerts.Alert a = new Alerts.Alert();
        a.test = true;
        a.event = "Test Alert";
        a.description = "This is only a test. A real alert would show here what is happening and where.";
        a.instruction = "Nothing to do. A real alert would show here how to stay safe.";
        a.ends = System.currentTimeMillis() + 30 * 60_000L;
        cutIn(a, new ArrayList<>());
    }

    @Override
    public void search(String query, Menu.Found found) {
        if (!running) return;
        quick.execute(() -> {
            List<Place> list = null;
            try {
                list = Nws.search(query);
            } catch (Exception e) {
                // Null says that the search itself did not work.
            }
            List<Place> l = list;
            main.post(() -> found.found(l));
        });
    }

    @Override
    public String[][] about() {
        String version = "";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // Never: it is this app.
        }
        return new String[][] {
                {"VERSION", version},
                {"WEATHER READ", ago(lastWeather)},
                {"RADAR READ", ago(lastRadar)},
                {"ALERTS CHECKED", ago(lastAlerts) + (alertsFailed ? " (RETRYING)" : "")},
        };
    }

    private static String ago(long ms) {
        if (ms == 0) return "NOT YET";
        long min = (System.currentTimeMillis() - ms) / 60_000;
        return min < 1 ? "JUST NOW" : min + " MIN AGO";
    }

    // ---- the script ----

    static String script(String name, Report r, Alerts alerts, int hour, boolean metric, boolean first) {
        String hello = hour < 5 ? "Good evening" : hour < 12 ? "Good morning" : hour < 17 ? "Good afternoon"
                : "Good evening";
        StringBuilder b = new StringBuilder(hello).append(first ? ", and welcome to " : ". This is ").append(name)
                .append(" Weather Station.");
        if (r == null) return b.append(" Your local forecast is coming right up.").toString();
        if (!alerts.local.isEmpty()) {
            b.append(" First, a weather alert: ").append(Alerts.withArticle(alerts.local.get(0).event))
                    .append(" is in effect for your area.");
        }
        if (r.hasNow()) {
            b.append(" Right now");
            if (!r.place.isEmpty()) b.append(" in ").append(r.place.split(",")[0]);
            b.append(", it's ").append(r.estimated ? "about " : "").append(sTemp(r.tempF, metric)).append(" degrees");
            if (!r.condition.isEmpty()) b.append(" and ").append(r.condition.toLowerCase(Locale.US));
            if (!Double.isNaN(r.windMph) && r.windMph >= 1) {
                b.append(", with ").append(windWords(r.windDir)).append(" wind at ")
                        .append(Math.round(Units.speed(r.windMph, metric)))
                        .append(metric ? " kilometers per hour" : " miles per hour");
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
