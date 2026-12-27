package com.gathin.weatherstation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The station on screen, drawn on a 1920x1080 stage that is scaled to the view: the logo and clock, a title
 * bar, one page at a time in the blue panel (current conditions with the sky cam, the local forecast, the extended
 * forecast, the next twelve hours, the radar), and the crawl along the bottom. It redraws about 30 times a second
 * while attached.
 */
final class StationView extends View implements Menu.Screen {
    static final float W = 1920, H = 1080;

    /**
     * The order of the pages: what matters now first (any alert, the conditions and what to wear), then the next
     * hours, the radar and the towns around, then the days ahead, and the almanac last.
     */
    private static final Page[] CYCLE = {Page.ALERT, Page.CONDITIONS, Page.WEAR, Page.HOURLY, Page.PRECIP,
            Page.RADAR, Page.REGION, Page.LOCAL, Page.EXTENDED, Page.PLANNER, Page.ALMANAC, Page.IDENT};
    private static final long INTRO_MS = 6000;

    interface PageListener {
        void onPage(Page page);
    }

    private final String stationName, subtitle;
    private final Prefs prefs;
    private Theme theme;
    private boolean metric;
    private boolean crt;
    private boolean clock24;
    private Holiday holiday;
    private final Menu menu;
    private final Menu.Host host;
    private final SkyCam skyCam = new SkyCam();
    private final Icons icons = new Icons();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** Arms and legs of the figure on the what-to-wear page: thick lines with round ends. */
    private final Paint limb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint outline = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private final Typeface bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface heavy = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private final Typeface italic = Typeface.create("sans-serif-black", Typeface.ITALIC);
    private final SimpleDateFormat clock = new SimpleDateFormat("h:mm:ss a", Locale.US);
    private final SimpleDateFormat date = new SimpleDateFormat("EEE MMM d", Locale.US);
    private final SimpleDateFormat updated = new SimpleDateFormat("h:mm a", Locale.US);

    private Report report;
    private Radar radar;
    /** The alerts, shared with the {@link Station}, which fills them in on this thread. */
    private Alerts alerts = new Alerts();
    private List<Report.Town> towns = new ArrayList<>();
    /** When the report, the radar and the towns arrived, on the uptime clock, which a network time fix cannot move. */
    private long reportIn, radarIn, townsIn;
    /** What the pages may show, handed to {@link Pages}. */
    private final Pages.Show show = new Pages.Show();
    private String status = "TUNING IN...";
    private PageListener listener;

    private long startedAt;
    private Page page = Page.INTRO;
    private long pageAt;
    private int cycleIndex = -1;
    private boolean manual;
    private long lastNavAt = -10000;
    private StaticLayout[] localFill, localStroke;
    private Report.Period[] localPeriods;

    /** The alert that broke in, on screen until {@link #cutUntil}, or null. */
    private Alerts.Alert cut;
    private long cutUntil;
    private static final long CUT_MS = 40_000, ALERT_EACH_MS = 15_000;
    /** The page the settings panel covered, to come back to. */
    private int pageBefore;
    private boolean previewed;

    /** The background and the empty panel, drawn once for a theme and a size: they are the same in every frame. */
    private Bitmap backdropBitmap;
    private String backdropKey = "";
    private final Paint copy = new Paint(Paint.FILTER_BITMAP_FLAG);

    /** The ticker's words, fixed for one pass so that a fresh report cannot make them jump. */
    private String crawlWords = "", crawlKey = "";
    private float crawlFrom, crawlWidth;

    /** The song on show, and when its title came up. */
    private String song = "";
    private long songAt = -100_000;

    /** Frames in the last full second, and a running mean of the time one takes, for the settings. */
    private int frames, framesLast;
    private long framesFrom;
    private float frameMs;

    StationView(Context context, Prefs prefs, String stationName, String subtitle, Menu.Host host) {
        super(context);
        this.prefs = prefs;
        this.stationName = stationName;
        this.subtitle = subtitle;
        this.theme = Theme.of(prefs.theme());
        this.metric = prefs.metric();
        this.host = host;
        menu = new Menu(prefs, host, this);
        setKeepScreenOn(true);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeJoin(Paint.Join.ROUND);
        outline.setColor(0xFF000000);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        limb.setStyle(Paint.Style.STROKE);
        limb.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    void setListener(PageListener l) {
        listener = l;
    }

    void setReport(Report r) {
        report = r;
        reportIn = SystemClock.elapsedRealtime();
        localFill = null;
        invalidate();
    }

    Report report() {
        return report;
    }

    void setStatus(String s) {
        status = s;
    }

    void setRadar(Radar d) {
        radar = d;
        radarIn = SystemClock.elapsedRealtime();
    }

    void setAlerts(Alerts a) {
        alerts = a;
    }

    void setTowns(List<Report.Town> list) {
        towns = list;
        townsIn = SystemClock.elapsedRealtime();
    }

    /** Lets go of everything that was about the old place. */
    void clearData() {
        report = null;
        radar = null;
        towns = new ArrayList<>();
        localFill = null;
        cut = null;
        status = "TUNING IN...";
    }

    Menu menu() {
        return menu;
    }

    Page pageNow() {
        return page;
    }

    boolean inIntro() {
        return page == Page.INTRO;
    }

    /** Puts an alert on screen now, over whatever is on. */
    void cutIn(Alerts.Alert a) {
        long now = SystemClock.uptimeMillis();
        cut = a;
        cutUntil = now + CUT_MS;
        page = Page.ALERT;
        for (int i = 0; i < CYCLE.length; i++) if (CYCLE[i] == Page.ALERT) cycleIndex = i;
        pageAt = now;
        invalidate();
    }

    @Override
    public void preview(Page p) {
        if (page == Page.INTRO || cut != null || p == null || p == page) return;
        fillShow();
        if (!Pages.data(p, show) && p != Page.IDENT) return;
        previewed = true;
        page = p;
        pageAt = SystemClock.uptimeMillis();
        if (p == Page.IDENT && listener != null) listener.onPage(p);
    }

    /** Back to the page the panel came out over, from its start. */
    @Override
    public void menuClosed() {
        if (page == Page.INTRO || cut != null) return;
        pageAt = SystemClock.uptimeMillis();
        if (previewed && pageBefore >= 0) {
            cycleIndex = pageBefore;
            page = CYCLE[cycleIndex];
        }
        previewed = false;
    }

    @Override
    public String placeName() {
        return report == null ? "" : report.place;
    }

    @Override
    public String stats() {
        return framesLast == 0 ? "..." : String.format(Locale.US, "%d A SECOND, %.1f MS", framesLast, frameMs);
    }

    private void fillShow() {
        show.report = report;
        show.radar = radar != null;
        show.alerts = alerts;
        show.towns = towns;
        show.off = off;
    }

    /** The pages turned off, read again when the setting changes. */
    private java.util.Set<Page> off = java.util.EnumSet.noneOf(Page.class);

    private boolean has(Page p) {
        fillShow();
        return Pages.has(p, show);
    }

    private int nextIndex(int dir) {
        fillShow();
        return Pages.next(CYCLE, cycleIndex, dir, show);
    }

    void restart() {
        startedAt = SystemClock.uptimeMillis();
        page = Page.INTRO;
        pageAt = startedAt;
        cycleIndex = -1;
        manual = false;
    }

    /** D-pad browsing: Left/Right step pages and pause the auto-advance; Up resumes it. */
    void nextPage() { cut = null; manual = true; lastNavAt = SystemClock.uptimeMillis(); step(1); }

    void prevPage() { cut = null; manual = true; lastNavAt = SystemClock.uptimeMillis(); step(-1); }

    void resumeAuto() {
        manual = false;
        long now = SystemClock.uptimeMillis();
        lastNavAt = now;
        pageAt = now;
    }

    private void step(int dir) {
        expire();
        cycleIndex = nextIndex(dir);
        page = CYCLE[cycleIndex];
        pageAt = SystemClock.uptimeMillis();
        if (listener != null) listener.onPage(page);
        invalidate();
    }

    /** Lets go of a report or a radar loop that is too old to show, so its pages leave the cycle. */
    private void expire() {
        long now = SystemClock.elapsedRealtime();
        Report r = Pages.expire(report, now - reportIn);
        if (r != report) {
            report = null;
            localFill = null;
        }
        if (radar != null && now - radarIn > Pages.RADAR_MAX_MS) radar = null;
        if (!towns.isEmpty() && now - townsIn > Pages.TOWNS_MAX_MS) towns = new ArrayList<>();
        alerts.expire(now, System.currentTimeMillis());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (startedAt == 0) restart();
    }

    private long pageLength(Page p) {
        switch (p) {
            case INTRO: return INTRO_MS;
            case IDENT: return 3800;
            // Up to three alerts take turns, each for its full time whatever the pace.
            case ALERT: return cut != null ? CUT_MS : ALERT_EACH_MS * Math.max(1, Math.min(3, alerts.local.size()));
            case LOCAL: return paced(20000);
            case RADAR: return paced(15000);
            default: return paced(12000);
        }
    }

    private long paced(long ms) {
        return (long) (ms * Prefs.PACES[prefs.pace()]);
    }

    @Override
    protected void onDraw(Canvas c) {
        long began = System.nanoTime();
        long now = SystemClock.uptimeMillis();
        float t = (now - startedAt) / 1000f;
        // Pick up a change made in the settings at once.
        String tk = prefs.theme();
        if (theme == null || !theme.key.equals(tk)) theme = Theme.of(tk);
        metric = prefs.metric();
        crt = prefs.crt();
        off = prefs.pagesOff();
        holiday = prefs.holidays() ? Holiday.today() : null;
        if (clock24 != prefs.clock24()) {
            clock24 = !clock24;
            clock.applyPattern(clock24 ? "HH:mm:ss" : "h:mm:ss a");
            updated.applyPattern(clock24 ? "HH:mm" : "h:mm a");
        }
        expire();
        boolean held = menu.isOpen();
        if (!held && !previewed) pageBefore = cycleIndex;
        if (cut != null && now > cutUntil) {
            cut = null;
            if (held && pageBefore >= 0) {
                page = CYCLE[pageBefore];
                cycleIndex = pageBefore;
                pageAt = now;
            }
        }
        // Move on when the page's time is up, or at once, paused or not, when its data has gone. While the settings
        // are out the page stays, even one that was just turned off, so that the change can be seen and undone.
        boolean over = now - pageAt > pageLength(page);
        boolean gone = page != Page.INTRO && cut == null && !has(page);
        if (page == Page.INTRO ? over : cut == null && (held ? gone && !stays(page) : gone || !manual && over)) {
            cycleIndex = nextIndex(1);
            page = CYCLE[cycleIndex];
            pageAt = now;
            if (listener != null) listener.onPage(page);
        }
        if (held && page == Page.IDENT && over) pageAt = now;
        float pageT = (now - pageAt) / 1000f;

        c.save();
        c.scale(getWidth() / W, getHeight() / H);
        float out = menu.out();
        if (out > 0) {
            // The picture shrinks into its box beside the panel, over a plain dark set.
            c.drawColor(0xFF07030F);
            c.save();
            float k = 1 + (Menu.BOX_W / W - 1) * out;
            c.translate(Menu.BOX_L * out, Menu.BOX_T * out);
            c.scale(k, k);
            c.clipRect(0, 0, W, H);
            stage(c, now, t, pageT);
            c.restore();
            menu.draw(c, out);
        } else {
            stage(c, now, t, pageT);
        }
        c.restore();
        frameMs += ((System.nanoTime() - began) / 1e6f - frameMs) * 0.05f;
        frames++;
        if (now - framesFrom >= 1000) {
            framesLast = framesFrom == 0 ? 0 : Math.round(frames * 1000f / (now - framesFrom));
            frames = 0;
            framesFrom = now;
        }
        postInvalidateDelayed(33);
    }

    /** Whether a page can stay up under the settings: it has data, though it may be turned off. */
    private boolean stays(Page p) {
        fillShow();
        return p == Page.IDENT || p == Page.CONDITIONS || Pages.data(p, show);
    }

    /** The whole station: the frame, the page and the ticker. */
    private void stage(Canvas c, long now, float t, float pageT) {
        c.save();
        // A slow drift of a few pixels, so nothing sits on the same spot for hours.
        c.translate((float) Math.sin(t / 97) * 6, (float) Math.cos(t / 131) * 4);

        boolean splash = page == Page.INTRO || page == Page.IDENT;
        if (splash) backdrop(c, t);
        else still(c);
        header(c, t);
        if (page == Page.INTRO) {
            intro(c, t, pageT);
        } else if (page == Page.IDENT) {
            ident(c, t, pageT);
        } else {
            titleBar(c, title(page), pageT);
            switch (page) {
                case CONDITIONS: conditions(c, t); break;
                case WEAR: wear(c, pageT); break;
                case LOCAL: local(c, t, pageT); break;
                case EXTENDED: extended(c, t, pageT); break;
                case PLANNER: planner(c, t, pageT); break;
                case HOURLY: hourly(c, t, pageT); break;
                case PRECIP: precip(c, t, pageT); break;
                case RADAR: radarPage(c); break;
                case REGION: region(c, t, pageT); break;
                case ALERT: alertPage(c, t, pageT); break;
                case ALMANAC: almanac(c, t); break;
                default: break;
            }
            // Fade the page in from the panel colour.
            if (pageT < 0.5f) {
                fill.setShader(null);
                fill.setColor(theme.fade);
                fill.setAlpha((int) ((1 - pageT / 0.5f) * 255));
                rect.set(84, 294, 1836, 936);
                c.drawRoundRect(rect, 16, 16, fill);
                fill.setAlpha(255);
            }
            if (holiday != null && page != Page.ALERT) garland(c, holiday, t);
        }
        crawl(c, t);
        if (!splash) songTitle(c, now);
        if (!menu.isOpen()) {
            if (manual) navPill(c, true);
            else if (now - lastNavAt < 2500) navPill(c, false);
        }
        glitch(c, pageT);
        if (crt) drawCrt(c);
        c.restore();
    }

    /** The background with the empty panel on it, from a picture made once for each theme and size. */
    private void still(Canvas c) {
        int w = getWidth(), h = getHeight();
        String key = theme.key + w + "x" + h;
        if (backdropBitmap == null || !key.equals(backdropKey)) {
            try {
                Bitmap b = Bitmap.createBitmap(Math.max(1, w), Math.max(1, h), Bitmap.Config.ARGB_8888);
                Canvas on = new Canvas(b);
                on.scale(w / W, h / H);
                background(on);
                panel(on);
                backdropBitmap = b;
                backdropKey = key;
            } catch (OutOfMemoryError e) {
                // Too little memory for the picture: draw it every time, as before.
                background(c);
                panel(c);
                return;
            }
        }
        rect.set(0, 0, W, H);
        c.drawBitmap(backdropBitmap, null, rect, copy);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        backdropBitmap = null;
    }

    private String title(Page p) {
        switch (p) {
            case CONDITIONS: return "CURRENT CONDITIONS";
            case WEAR: return "WHAT TO WEAR";
            case LOCAL: return "LOCAL FORECAST";
            case EXTENDED: return "EXTENDED FORECAST";
            case PLANNER: return "DAY PLANNER";
            case HOURLY: return "THE NEXT 12 HOURS";
            case PRECIP: return "CHANCE OF PRECIPITATION";
            case RADAR: {
                Radar d = radar;
                if (d == null || d.source.equals(Radar.NWS) || d.label.equals("LOCAL")) return "LOCAL RADAR";
                return d.label.equals("WIDE") ? "WIDE-AREA RADAR" : "REGIONAL RADAR";
            }
            case REGION: return "AROUND THE REGION";
            case ALERT: return cut == null ? "WEATHER ALERT" : cut.test ? "TEST: NOT A REAL ALERT" : "WEATHER BULLETIN";
            case ALMANAC: return "ALMANAC";
            default: return "";
        }
    }

    // ---- frame ----

    private void background(Canvas c) {
        shade(new LinearGradient(0, 0, 0, H, new int[] {theme.bgTop, theme.bgMid, theme.bgBot},
                new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, fill);
        fill.setShader(null);
        // Faint diagonal stripes, the kind every 1994 graphics package had.
        line.setColor(theme.stripe);
        line.setStrokeWidth(18);
        for (float x = -H; x < W; x += 64) c.drawLine(x, H, x + H, 0, line);
        // A soft vignette so the corners sit back and the panel reads forward.
        shade(new RadialGradient(W / 2, H / 2, W * 0.72f, 0x00000000, 0x4A000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, fill);
        fill.setShader(null);
    }

    private void header(Canvas c, float t) {
        // The splash and the ident show the full logo, so the corner one stands down while they are on.
        if (page != Page.INTRO && page != Page.IDENT) {
            badge(c, 128, 100, 54, t, 1);
            text.setTypeface(italic);
            text.setTextSize(80);
            text.setLetterSpacing(0f);
            text.setTextAlign(Paint.Align.LEFT);
            name3d(c, stationName, 214, 102, 6, 44, 104, 8);
            sparkle(c, 214 + text.measureText(stationName) - 4, 46, 16, t);
            text.setTypeface(bold);
            text.setTextSize(30);
            text.setLetterSpacing(0.24f);
            float sw = text.measureText(subtitle);
            tagBar(c, 222, 117, 222 + sw + 40, 159);
            text.setColor(0xFFFFFFFF);
            outlined(c, subtitle, 240, 148, 5);
            text.setLetterSpacing(0f);
        }

        Date now = new Date();
        text.setTypeface(heavy);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(66);
        text.setColor(0xFFFFFFFF);
        outlined(c, clock.format(now).toUpperCase(Locale.US), 1840, 104, 7);
        text.setTypeface(bold);
        text.setTextSize(40);
        text.setColor(SKY);
        outlined(c, date.format(now).toUpperCase(Locale.US), 1840, 156, 6);
        text.setTextAlign(Paint.Align.LEFT);
    }

    /** The 1990s palette of the logo, the splash and the ident: ink, teal, hot magenta, grape and zap yellow. */
    private static final int INK = 0xFF140A26, TEAL = 0xFF19D3C5, MAGENTA = 0xFFFF2E9A, GRAPE = 0xFF5B2BBF,
            ZAP = 0xFFFFE03A;
    /** The pages' accents, picked from the logo: the sky at the top of its chrome and the apricot at its foot. */
    static final int SKY = 0xFF8CF6FF, APRICOT = 0xFFFFC98A;
    private final Path cloud = new Path();

    /**
     * The station's badge: a tilted tile, teal into grape with a hard magenta shadow, and a cool sun in sunglasses
     * breaking out of its top corner, a cloud, and a lightning bolt striking out of the bottom as {@code bolt} runs
     * from 0 to 1. Black edges on everything, the way a Saturday-morning cartoon drew it.
     */
    private void badge(Canvas c, float cx, float cy, float r, float t, float bolt) {
        c.save();
        c.rotate(-8 + (float) Math.sin(t * 0.9) * 2.5f, cx, cy);
        float cr = r * 0.32f, o = r * 0.14f, edge = r * 0.07f;
        fill.setShader(null);
        fill.setColor(MAGENTA);
        rect.set(cx - r + o, cy - r + o, cx + r + o, cy + r + o);
        c.drawRoundRect(rect, cr, cr, fill);
        rect.set(cx - r, cy - r, cx + r, cy + r);
        shade(new LinearGradient(cx - r, cy - r, cx + r, cy + r, new int[] {TEAL, 0xFF2C7BE0, GRAPE}, null,
                Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, cr, cr, fill);
        fill.setShader(null);
        c.save();
        path.reset();
        path.addRoundRect(rect, cr, cr, Path.Direction.CW);
        c.clipPath(path);
        line.setShader(null);
        line.setColor(0x1FFFFFFF);
        line.setStrokeWidth(r * 0.09f);
        for (float k = -2.4f; k <= 2.4f; k += 0.45f) c.drawLine(cx + (k - 1) * r, cy + r, cx + (k + 1) * r, cy - r, line);
        fill.setColor(0x26FFFFFF);
        c.drawOval(cx - r * 0.95f, cy - r * 1.1f, cx + r * 0.6f, cy - r * 0.2f, fill);
        c.restore();
        line.setColor(INK);
        line.setStrokeWidth(edge);
        c.drawRoundRect(rect, cr, cr, line);

        // The sun, turning its spiky rays behind a face in shades.
        float sx = cx + r * 0.5f, sy = cy - r * 0.48f, sr = r * 0.42f;
        c.save();
        c.rotate(t * 25, sx, sy);
        path.reset();
        for (int k = 0; k < 10; k++) {
            double a0 = k * Math.PI / 5, ah = Math.PI / 13;
            path.moveTo(sx + (float) Math.cos(a0 - ah) * sr, sy + (float) Math.sin(a0 - ah) * sr);
            path.lineTo(sx + (float) Math.cos(a0) * sr * 1.7f, sy + (float) Math.sin(a0) * sr * 1.7f);
            path.lineTo(sx + (float) Math.cos(a0 + ah) * sr, sy + (float) Math.sin(a0 + ah) * sr);
            path.close();
        }
        fill.setColor(0xFFFF9A1F);
        c.drawPath(path, fill);
        line.setStrokeWidth(edge * 0.7f);
        c.drawPath(path, line);
        c.restore();
        shade(new RadialGradient(sx - sr * 0.35f, sy - sr * 0.35f, sr * 1.4f, 0xFFFFF7B0, 0xFFFFB81F,
                Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr, fill);
        fill.setShader(null);
        line.setStrokeWidth(edge);
        c.drawCircle(sx, sy, sr, line);
        fill.setColor(INK);
        for (int side = -1; side <= 1; side += 2) {
            float lx = sx + side * sr * 0.36f;
            c.drawRoundRect(lx - sr * 0.32f, sy - sr * 0.3f, lx + sr * 0.32f, sy + sr * 0.08f, sr * 0.16f,
                    sr * 0.16f, fill);
        }
        line.setStrokeWidth(edge * 0.8f);
        c.drawLine(sx - sr * 0.7f, sy - sr * 0.24f, sx + sr * 0.7f, sy - sr * 0.24f, line);
        line.setColor(0xCCFFFFFF);
        line.setStrokeWidth(edge * 0.5f);
        c.drawLine(sx - sr * 0.58f, sy - sr * 0.16f, sx - sr * 0.48f, sy - sr * 0.05f, line);
        c.drawLine(sx + sr * 0.14f, sy - sr * 0.16f, sx + sr * 0.24f, sy - sr * 0.05f, line);
        line.setColor(INK);
        line.setStrokeWidth(edge * 0.7f);
        rect.set(sx - sr * 0.38f, sy - sr * 0.1f, sx + sr * 0.42f, sy + sr * 0.55f);
        c.drawArc(rect, 25, 120, false, line);

        // The lightning bolt, striking down out of the cloud and past the tile's edge.
        if (bolt > 0) {
            boolean flick = (t % 2.7f) < 0.08f;
            c.save();
            c.scale(1, bolt, cx, cy + r * 0.3f);
            float[] p = {0.02f, 0.3f, -0.26f, 0.8f, -0.06f, 0.77f, -0.22f, 1.2f, 0.24f, 0.62f, 0.04f, 0.65f, 0.2f, 0.3f};
            path.reset();
            for (int k = 0; k < p.length; k += 2) {
                float px = cx + p[k] * r, py = cy + p[k + 1] * r;
                if (k == 0) path.moveTo(px, py);
                else path.lineTo(px, py);
            }
            path.close();
            fill.setColor(flick ? 0xFFFFFFFF : ZAP);
            c.drawPath(path, fill);
            line.setStrokeWidth(edge);
            c.drawPath(path, line);
            c.restore();
        }

        // The cloud: drawn edge first and filled over, so only its outside edge shows.
        float dx = (float) Math.sin(t * 0.7) * r * 0.04f;
        cloud.reset();
        cloud.addCircle(cx - r * 0.38f + dx, cy + r * 0.2f, r * 0.3f, Path.Direction.CW);
        cloud.addCircle(cx - r * 0.04f + dx, cy + r * 0.04f, r * 0.4f, Path.Direction.CW);
        cloud.addCircle(cx + r * 0.33f + dx, cy + r * 0.22f, r * 0.28f, Path.Direction.CW);
        cloud.addRoundRect(cx - r * 0.66f + dx, cy + r * 0.2f, cx + r * 0.6f + dx, cy + r * 0.5f, r * 0.15f,
                r * 0.15f, Path.Direction.CW);
        line.setStrokeWidth(edge * 2);
        c.drawPath(cloud, line);
        shade(new LinearGradient(0, cy - r * 0.36f, 0, cy + r * 0.5f, 0xFFFFFFFF, 0xFFB9E4FF, Shader.TileMode.CLAMP));
        c.drawPath(cloud, fill);
        fill.setShader(null);
        c.restore();
    }

    /**
     * The station name in 1990s chrome: extruded {@code depth} pixels down and to the right in grape fading to
     * magenta, then an airbrushed face (sky above a hard horizon, sunset below) inside a black edge. Uses the text
     * paint's typeface, size and alignment; the face's gradient runs from {@code top} to {@code bottom}.
     */
    private void name3d(Canvas c, String s, float x, float y, float depth, float top, float bottom, float edge) {
        outline.setTypeface(text.getTypeface());
        outline.setTextSize(text.getTextSize());
        outline.setTextAlign(text.getTextAlign());
        outline.setLetterSpacing(text.getLetterSpacing());
        outline.setStrokeWidth(edge);
        text.setShader(null);
        if (depth > 0) {
            c.drawText(s, x + depth, y + depth, outline);
            int steps = (int) Math.ceil(depth);
            for (int k = steps; k >= 1; k--) {
                float f = (k - 1) / (float) Math.max(1, steps - 1);
                text.setColor(mix(0xFFC2288E, 0xFF2A0F5C, f));
                c.drawText(s, x + depth * k / steps, y + depth * k / steps, text);
            }
        }
        c.drawText(s, x, y, outline);
        text.setShader(new LinearGradient(0, top, 0, bottom,
                new int[] {0xFFFFFFFF, 0xFF8CF6FF, 0xFF2F6BFF, 0xFF1A1046, 0xFFFF5FB8, 0xFFFFD27A},
                new float[] {0, 0.3f, 0.53f, 0.54f, 0.74f, 1}, Shader.TileMode.CLAMP));
        c.drawText(s, x, y, text);
        text.setShader(null);
    }

    private static int mix(int a, int b, float f) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - f) + ((b >> 16) & 0xFF) * f);
        int g = (int) (((a >> 8) & 0xFF) * (1 - f) + ((b >> 8) & 0xFF) * f);
        int bl = (int) ((a & 0xFF) * (1 - f) + (b & 0xFF) * f);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** Sets {@link #path} to a bar slanted like italic type. */
    private void skew(float l, float top, float r, float bottom) {
        float k = (bottom - top) * 0.3f;
        path.reset();
        path.moveTo(l + k, top);
        path.lineTo(r + k, top);
        path.lineTo(r - k, bottom);
        path.lineTo(l - k, bottom);
        path.close();
    }

    /** The slanted black bar the subtitle and the splash's messages sit on, over a hard magenta shadow. */
    private void tagBar(Canvas c, float l, float top, float r, float bottom) {
        float o = (bottom - top) * 0.14f;
        skew(l + o, top + o, r + o, bottom + o);
        fill.setShader(null);
        fill.setColor(MAGENTA);
        c.drawPath(path, fill);
        skew(l, top, r, bottom);
        shade(new LinearGradient(0, top, 0, bottom, 0xFF33195F, INK, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        line.setShader(null);
        line.setColor(TEAL);
        line.setStrokeWidth(Math.max(2f, (bottom - top) * 0.06f));
        c.drawPath(path, line);
    }

    /** Memphis-style confetti for the splash: where each piece settles, its kind, size, turn and spin, and delay. */
    private static final int CONFETTI = 22;
    private static final float[] CX = new float[CONFETTI], CY = new float[CONFETTI], CS = new float[CONFETTI],
            CR = new float[CONFETTI], CW = new float[CONFETTI], CD = new float[CONFETTI];
    private static final int[] CK = new int[CONFETTI];

    static {
        // Scattered down both sides, clear of the logo in the middle and the clock at the top right.
        java.util.Random r = new java.util.Random(1994);
        int i = 0;
        while (i < CONFETTI) {
            float x = 60 + r.nextFloat() * (W - 120), y = 50 + r.nextFloat() * 860;
            boolean ok = Math.abs(x - W / 2) > 600 && !(x > 1380 && y < 210);
            for (int j = 0; j < i && ok; j++) ok = Math.hypot(x - CX[j], y - CY[j]) > 130;
            if (!ok) continue;
            CX[i] = x;
            CY[i] = y;
            CK[i] = i % 6;
            CS[i] = 24 + r.nextFloat() * 28;
            CR[i] = r.nextFloat() * 360;
            CW[i] = (r.nextFloat() - 0.5f) * 50;
            CD[i] = r.nextFloat() * 0.35f;
            i++;
        }
    }

    /** One piece of confetti at the origin, in {@code color}. */
    private void memphis(Canvas c, int kind, float s, int color) {
        line.setShader(null);
        line.setColor(color);
        line.setStrokeWidth(s * 0.22f);
        fill.setShader(null);
        fill.setColor(color);
        path.reset();
        switch (kind) {
            case 0: // an open triangle
                path.moveTo(0, -s);
                path.lineTo(s * 0.87f, s * 0.5f);
                path.lineTo(-s * 0.87f, s * 0.5f);
                path.close();
                c.drawPath(path, line);
                break;
            case 1: // a squiggle
            case 4: // a zigzag
                for (int k = 0; k <= (kind == 1 ? 24 : 6); k++) {
                    float u = -1.2f + 2.4f * k / (kind == 1 ? 24 : 6);
                    float v = kind == 1 ? (float) Math.sin(u * Math.PI * 1.6) * 0.35f : (k % 2 == 0 ? 0.3f : -0.3f);
                    if (k == 0) path.moveTo(u * s, v * s);
                    else path.lineTo(u * s, v * s);
                }
                c.drawPath(path, line);
                break;
            case 2: // a dot
                c.drawCircle(0, 0, s * 0.6f, fill);
                break;
            case 3: // a ring
                c.drawCircle(0, 0, s * 0.6f, line);
                break;
            default: // a plus
                c.drawLine(-s * 0.6f, 0, s * 0.6f, 0, line);
                c.drawLine(0, -s * 0.6f, 0, s * 0.6f, line);
                break;
        }
    }

    private static final int[] CONFETTI_COLORS = {ZAP, TEAL, MAGENTA, ZAP, MAGENTA, 0xFFFFFFFF};

    /** The confetti bursting out from behind the logo as {@code a} runs from 0, then bobbing and turning slowly. */
    private void confetti(Canvas c, float t, float a, float fromY) {
        for (int i = 0; i < CONFETTI; i++) {
            float k = ease(clamp01((a - CD[i]) / 0.7f));
            if (k <= 0) continue;
            float x = W / 2 + (CX[i] - W / 2) * k;
            float y = fromY + (CY[i] - fromY) * k + (float) Math.sin(t * 1.1 + i) * 8 * k;
            float rot = CR[i] + t * CW[i] + (1 - k) * 360, size = CS[i] * (0.4f + 0.6f * k);
            for (int pass = 0; pass < 2; pass++) {
                c.save();
                c.translate(x + (pass == 0 ? 5 : 0), y + (pass == 0 ? 6 : 0));
                c.rotate(rot);
                memphis(c, CK[i], size, pass == 0 ? INK : CONFETTI_COLORS[CK[i]]);
                c.restore();
            }
        }
    }

    /**
     * The splash's and ident's backdrop: a deep grape-to-teal sky with a magenta glow behind the logo, and a neon
     * grid floor rolling toward the viewer under a teal horizon.
     */
    private void backdrop(Canvas c, float t) {
        shade(new LinearGradient(0, 0, W, H, new int[] {0xFF12062E, 0xFF34105F, 0xFF0A3E57}, null,
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, fill);
        shade(new RadialGradient(W / 2, 340, 700, 0x55FF2E9A, 0x00FF2E9A, Shader.TileMode.CLAMP));
        c.drawCircle(W / 2, 340, 700, fill);
        float hz = 790, fl = 966;
        shade(new LinearGradient(0, hz, 0, fl, 0xFF0E0526, 0xFF2A0A4A, Shader.TileMode.CLAMP));
        c.drawRect(0, hz, W, fl, fill);
        fill.setShader(null);
        c.save();
        c.clipRect(0, hz, W, fl);
        line.setShader(new LinearGradient(0, hz, 0, fl, 0x10FF2E9A, 0xC0FF2E9A, Shader.TileMode.CLAMP));
        line.setStrokeWidth(3);
        for (int j = -16; j <= 16; j++) c.drawLine(W / 2 + j * 44, hz, W / 2 + j * 330, fl + 120, line);
        float roll = (t * 0.6f) % 1f;
        for (int i = 0; i < 8; i++) {
            float z = (i + roll) / 8f, y = hz + (fl - hz) * z * z;
            c.drawLine(0, y, W, y, line);
        }
        line.setShader(null);
        c.restore();
        shade(new LinearGradient(0, hz - 14, 0, hz + 14, new int[] {0x0019D3C5, 0x9919D3C5, 0x0019D3C5}, null,
                Shader.TileMode.CLAMP));
        c.drawRect(0, hz - 14, W, hz + 14, fill);
        fill.setShader(null);
        line.setColor(TEAL);
        line.setStrokeWidth(3);
        c.drawLine(0, hz, W, hz, line);
    }

    /**
     * The full logo, centred on the badge at (0, 0), building as a runs up from 0: the badge spins and boings in,
     * its bolt strikes, the name slams down and extrudes, the bar wipes across and its letters pop on, and a glint
     * crosses the name. From a = 3 on it stands complete.
     */
    private void lockup(Canvas c, float t, float a) {
        float e = clamp01(a / 0.7f);
        if (e > 0) {
            float s = back(e);
            c.save();
            c.scale(s, s);
            c.rotate((1 - e) * -270);
            badge(c, 0, 0, 150, t, clamp01((a - 0.7f) / 0.15f));
            c.restore();
        }
        text.setTypeface(italic);
        text.setTextSize(180);
        text.setLetterSpacing(0f);
        text.setTextAlign(Paint.Align.CENTER);
        float n = clamp01((a - 0.8f) / 0.3f);
        if (n > 0) {
            float sc = 1 + (1 - n) * (1 - n) * 2.4f;
            c.save();
            c.scale(sc, sc, 0, 290);
            name3d(c, stationName, 0, 345, 20 * clamp01((a - 1.1f) / 0.3f), 215, 350, 12);
            float glint = (a - 2.2f) / 0.8f;
            if (glint > 0 && glint < 1) {
                float gx = -520 + 1040 * glint;
                text.setShader(new LinearGradient(gx - 80, 200, gx + 80, 260,
                        new int[] {0x00FFFFFF, 0xEEFFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
                c.drawText(stationName, 0, 345, text);
                text.setShader(null);
            }
            c.restore();
            if (a > 1.4f) sparkle(c, text.measureText(stationName) / 2 - 6, 226, 34, t);
        }
        // The bar wipes across from the left, then its letters pop on one by one.
        float w = ease(clamp01((a - 1.35f) / 0.35f));
        if (w > 0) {
            text.setTypeface(bold);
            text.setTextSize(58);
            text.setTextAlign(Paint.Align.LEFT);
            float gap = 58 * 0.3f, total = -gap;
            for (int i = 0; i < subtitle.length(); i++) total += text.measureText(subtitle, i, i + 1) + gap;
            float hw = total / 2 + 52;
            tagBar(c, -hw, 384, -hw + 2 * hw * w, 460);
            float x = -total / 2;
            text.setColor(0xFFFFFFFF);
            for (int i = 0; i < subtitle.length(); i++) {
                String ch = subtitle.substring(i, i + 1);
                float cw = text.measureText(ch);
                float q = clamp01((a - 1.55f - i * 0.04f) / 0.22f);
                if (q > 0 && !ch.equals(" ")) {
                    float sc = 1 + (1 - ease(q)) * 1.2f;
                    c.save();
                    c.scale(sc, sc, x + cw / 2, 420);
                    outlined(c, ch, x, 442, 6);
                    c.restore();
                }
                x += cw + gap;
            }
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    /** A message on a slanted bar, centred at x on baseline y, as the splash's strip and the ident's tagline. */
    private void banner(Canvas c, String msg, float x, float y) {
        text.setTypeface(bold);
        text.setTextSize(40);
        text.setLetterSpacing(0.04f);
        text.setTextAlign(Paint.Align.CENTER);
        float tw = text.measureText(msg);
        tagBar(c, x - tw / 2 - 44, y - 44, x + tw / 2 + 44, y + 14);
        text.setColor(ZAP);
        outlined(c, msg, x, y, 5);
        text.setLetterSpacing(0f);
        text.setTextAlign(Paint.Align.LEFT);
    }

    /** A four-pointed glint that blooms on the logo every five seconds. */
    private void sparkle(Canvas c, float x, float y, float size, float t) {
        float k = (t % 5f) / 0.9f;
        if (k > 1) return;
        float s = size * (float) Math.sin(k * Math.PI);
        fill.setShader(null);
        fill.setColor(0xFFFFFFFF);
        path.reset();
        path.moveTo(x, y - s);
        path.quadTo(x, y, x + s, y);
        path.quadTo(x, y, x, y + s);
        path.quadTo(x, y, x - s, y);
        path.quadTo(x, y, x, y - s);
        c.drawPath(path, fill);
    }

    private void titleBar(Canvas c, String title, float pageT) {
        float slide = Math.min(1f, pageT / 0.35f);
        float right = 80 + (1760) * (0.15f + 0.85f * ease(slide));
        boolean red = page == Page.ALERT;
        if (!red) {
            fill.setShader(null);
            fill.setColor(MAGENTA);
            rect.set(86, 203, right + 6, 273);
            c.drawRoundRect(rect, 10, 10, fill);
        }
        shade(new LinearGradient(0, 196, 0, 266, red ? new int[] {0xFFFF8A80, 0xFFE01010, 0xFF900000}
                : new int[] {0xFF46247F, 0xFF2E1660, 0xFF1C0D42}, new float[] {0, 0.5f, 1}, Shader.TileMode.CLAMP));
        rect.set(80, 196, right, 266);
        c.drawRoundRect(rect, 10, 10, fill);
        fill.setShader(null);
        line.setColor(red ? 0xFF4A0000 : TEAL);
        line.setStrokeWidth(3);
        c.drawRoundRect(rect, 10, 10, line);
        text.setTypeface(heavy);
        text.setTextSize(46);
        text.setLetterSpacing(0.06f);
        text.setColor(0xFFFFFFFF);
        c.save();
        c.clipRect(rect);
        c.drawText(title, 112, 248, text);
        if (report != null && !report.place.isEmpty()) {
            text.setTextAlign(Paint.Align.RIGHT);
            text.setTextSize(38);
            if (!red) text.setColor(SKY);
            c.drawText(report.place.toUpperCase(Locale.US), 1810, 246, text);
            text.setTextAlign(Paint.Align.LEFT);
        }
        c.restore();
        text.setLetterSpacing(0f);
    }

    private void panel(Canvas c) {
        // A soft drop shadow under the panel, for depth.
        fill.setShader(null);
        fill.setColor(0x33000000);
        rect.set(84, 300, 1844, 950);
        c.drawRoundRect(rect, 20, 20, fill);
        rect.set(80, 290, 1840, 940);
        shade(new LinearGradient(0, 290, 0, 940, theme.panelTop, theme.panelBot, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, 18, 18, fill);
        shade(new LinearGradient(0, 290, 0, 520, 0x22FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, 18, 18, fill);
        fill.setShader(null);
        line.setStrokeWidth(5);
        line.setColor(theme.panelBorder);
        c.drawRoundRect(rect, 18, 18, line);
        line.setStrokeWidth(2);
        line.setColor(theme.panelInner);
        rect.inset(8, 8);
        c.drawRoundRect(rect, 12, 12, line);
    }

    private void crawl(Canvas c, float t) {
        boolean alert = alerts.any();
        shade(new LinearGradient(0, 965, 0, 1060, theme.crawlTop, theme.crawlBot, Shader.TileMode.CLAMP));
        c.drawRect(-20, 965, W + 20, 1060, fill);
        fill.setShader(null);
        line.setColor(MAGENTA);
        line.setStrokeWidth(4);
        c.drawLine(-20, 965, W + 20, 965, line);

        text.setTypeface(bold);
        text.setTextSize(44);
        text.setColor(alert ? 0xFFFFE0E0 : 0xFFFFFFFF);
        float x = W - (t - crawlFrom) * 150;
        // New words at the end of a pass, or at once when the alerts, the place or the units change.
        StringBuilder key = new StringBuilder().append(metric).append(clock24).append(report == null ? status : report.place);
        for (Alerts.Alert a : alerts.local) key.append(a.key);
        if (x < -crawlWidth || t < crawlFrom || !key.toString().equals(crawlKey)) {
            crawlKey = key.toString();
            crawlWords = crawlText();
            crawlWidth = text.measureText(crawlWords);
            crawlFrom = t;
            x = W;
        }
        c.save();
        c.clipRect(380, 965, W + 20, 1060);
        outlined(c, crawlWords, x, 1028, 5);
        c.restore();

        // The label box on the left, red while an alert is out.
        rect.set(0, 965, 370, 1060);
        shade(new LinearGradient(0, 965, 0, 1060, alert ? 0xFFFF4040 : 0xFF3FE6D6,
                alert ? 0xFFA00000 : 0xFF1592A8, Shader.TileMode.CLAMP));
        c.drawRect(rect, fill);
        fill.setShader(null);
        text.setTypeface(heavy);
        text.setTextSize(36);
        text.setColor(alert ? 0xFFFFFFFF : INK);
        text.setTextAlign(Paint.Align.CENTER);
        boolean blink = alert && ((int) (t * 2)) % 2 == 0;
        if (!blink) c.drawText(alert ? "WEATHER ALERT" : "LOCAL UPDATE", 185, 1026, text);
        text.setTextAlign(Paint.Align.LEFT);
    }

    /** Seconds since the station came on. */
    private float t0() {
        return (SystemClock.uptimeMillis() - startedAt) / 1000f;
    }

    /** "7:00 PM", or "7:00 AM MONDAY" when that is not today. */
    private String until(Alerts.Alert a) {
        return Station.until(a.ends, report == null ? null : report.zone, clock24).toUpperCase(Locale.US);
    }

    private String crawlText() {
        StringBuilder b = new StringBuilder();
        Report r = report;
        if (r == null) return stationName + " " + subtitle + "  •  " + status;
        String city = r.place.contains(",") ? r.place.substring(0, r.place.indexOf(',')).toUpperCase(Locale.US) : "";
        for (Alerts.Alert a : alerts.local) {
            b.append(a.event.toUpperCase(Locale.US)).append(a.ends > 0 ? " UNTIL " + until(a) : " IN EFFECT").append("  •  ");
        }
        for (String a : nearby()) b.append("ALERT: ").append(a).append("  •  ");
        if (holiday != null) b.append(holiday.greeting).append(" FROM ").append(stationName.toUpperCase(Locale.US)).append("  •  ");
        if (r.hasNow()) {
            b.append("CURRENTLY ").append(deg(r.tempF));
            if (!r.condition.isEmpty()) b.append(" AND ").append(r.condition.toUpperCase(Locale.US));
            if (!r.place.isEmpty()) b.append(" IN ").append(r.place.toUpperCase(Locale.US));
            b.append("  •  ");
        }
        for (int i = 0; i < r.periods.size() && i < 3; i++) {
            Report.Period p = r.periods.get(i);
            b.append(p.name.toUpperCase(Locale.US)).append(": ").append(p.shortText.toUpperCase(Locale.US));
            if (!Double.isNaN(p.tempF)) b.append(p.day ? ", HIGH " : ", LOW ").append(num(p.tempF));
            b.append("  •  ");
        }
        long up = SystemClock.elapsedRealtime();
        if (alerts.clear(up)) {
            b.append("NO WEATHER ALERTS IN EFFECT").append(city.isEmpty() ? "" : " FOR " + city).append("  •  ");
        } else if (!alerts.any() && alerts.unknown(up) && t0() > 60) {
            b.append("WEATHER ALERTS CANNOT BE CHECKED RIGHT NOW  •  ");
        }
        b.append("YOU'RE WATCHING ").append(stationName.toUpperCase(Locale.US)).append(" ").append(subtitle);
        return b.toString();
    }

    // ---- pages ----

    /**
     * The splash when the station comes on: the badge spins in, its bolt strikes with a flash, confetti bursts out,
     * the name slams down with a shake, then a strip says what comes next, with a bar that fills until the first page.
     */
    private void intro(Canvas c, float t, float pageT) {
        confetti(c, t, pageT - 0.85f, 320);
        float shake = pageT > 1.1f && pageT < 1.35f ? (1.35f - pageT) * 60 : 0;
        c.save();
        c.translate(W / 2 + (float) Math.sin(pageT * 90) * shake, 320 + (float) Math.cos(pageT * 77) * shake);
        lockup(c, t, pageT);
        c.restore();
        float f = pageT - 0.7f;
        if (f > 0 && f < 0.35f) {
            fill.setShader(null);
            fill.setColor(((int) ((1 - f / 0.35f) * 150) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, W, H, fill);
        }
        float strip = ease(clamp01((pageT - 2.4f) / 0.5f));
        if (strip > 0) {
            String place = report != null && !report.place.isEmpty() ? report.place.toUpperCase(Locale.US) : "";
            String msg = report == null ? status
                    : place.isEmpty() ? "YOUR LOCAL FORECAST IS NEXT" : "YOUR FORECAST FOR " + place + " IS NEXT";
            float y = 868 + (1 - strip) * 40;
            banner(c, msg, W / 2, y);
            if (report != null) {
                int segs = 24, on = (int) (segs * clamp01(pageT / (INTRO_MS / 1000f)));
                float bw = 640, sx = W / 2 - bw / 2, sw = bw / segs;
                for (int i = 0; i < segs; i++) {
                    fill.setColor(i < on ? (i % 2 == 0 ? TEAL : MAGENTA) : 0x33FFFFFF);
                    c.drawRect(sx + i * sw + 2, y + 32, sx + (i + 1) * sw - 2, y + 44, fill);
                }
            }
        }
    }

    private static final String[] TAGLINES = {
            "YOUR LOCAL FORECAST, AROUND THE CLOCK",
            "WEATHER YOU CAN COUNT ON",
            "LIVE FROM THE SKY CAM",
            "ALWAYS ON, ALWAYS ACCURATE",
    };

    /** A short channel bumper between page cycles: the logo rebuilds quickly with its confetti, and a tagline. */
    private void ident(Canvas c, float t, float pageT) {
        float out = pageT > 3.2f ? ease(clamp01((pageT - 3.2f) / 0.6f)) : 0f;
        float a = pageT * 1.5f + 0.2f;
        confetti(c, t, a - 0.85f, 360);
        c.save();
        c.translate(W / 2, 360);
        float sc = 0.8f * (1f - 0.1f * out);
        c.scale(sc, sc);
        lockup(c, t, a);
        c.restore();
        int ti = (int) ((SystemClock.uptimeMillis() - startedAt) / 60000L) % TAGLINES.length;
        float tag = ease(clamp01((pageT - 1.4f) / 0.4f));
        if (tag > 0) banner(c, TAGLINES[ti], W / 2, 880 + (1 - tag) * 30);
    }

    private boolean dataError() {
        return report == null && status != null && status.contains("UNAVAIL");
    }

    /** A 1990s SMPTE colour-bar test pattern, shown in place of a page when the weather feed is down. */
    private void testPattern(Canvas c) {
        float L = 100, R = 1820, T = 306, B = 924, w = R - L, h = B - T;
        fill.setShader(null);
        int[] top = {0xFFC0C0C0, 0xFFC0C000, 0xFF00C0C0, 0xFF00C000, 0xFFC000C0, 0xFFC00000, 0xFF0000C0};
        float th = h * 0.68f;
        for (int i = 0; i < 7; i++) {
            fill.setColor(top[i]);
            c.drawRect(L + w * i / 7f, T, L + w * (i + 1) / 7f, T + th, fill);
        }
        int[] rev = {0xFF0000C0, 0xFF131313, 0xFFC000C0, 0xFF131313, 0xFF00C0C0, 0xFF131313, 0xFFC0C0C0};
        float ry = T + th, rh = h * 0.08f;
        for (int i = 0; i < 7; i++) {
            fill.setColor(rev[i]);
            c.drawRect(L + w * i / 7f, ry, L + w * (i + 1) / 7f, ry + rh, fill);
        }
        float by = ry + rh;
        int[] bot = {0xFF00214C, 0xFFFFFFFF, 0xFF32006A, 0xFF131313};
        for (int i = 0; i < 4; i++) {
            fill.setColor(bot[i]);
            c.drawRect(L + w * i / 6f, by, L + w * (i + 1) / 6f, B, fill);
        }
        int[] pluge = {0xFF0A0A0A, 0xFF131313, 0xFF1C1C1C};
        float px = L + w * 4 / 6f, pw = w * 2 / 6f;
        for (int i = 0; i < 3; i++) {
            fill.setColor(pluge[i]);
            c.drawRect(px + pw * i / 3f, by, px + pw * (i + 1) / 3f, B, fill);
        }
        rect.set(W / 2 - 480, 536, W / 2 + 480, 702);
        fill.setColor(0xF2000000);
        c.drawRoundRect(rect, 10, 10, fill);
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(3);
        c.drawRoundRect(rect, 10, 10, line);
        text.setTypeface(heavy);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(66);
        text.setColor(0xFFFFFFFF);
        outlined(c, "PLEASE STAND BY", W / 2, 612, 6);
        text.setTypeface(bold);
        text.setTextSize(38);
        text.setColor(APRICOT);
        outlined(c, status, W / 2, 668, 5);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void conditions(Canvas c, float t) {
        Report r = report;
        if (dataError()) {
            testPattern(c);
            return;
        }
        rect.set(120, 330, 900, 900);
        if (r != null) {
            skyCam.show(r.zone(), holiday != null && holiday.fireworks);
            skyCam.place(r.lat, r.lon, r.place.toUpperCase(Locale.US),
                    r.hasNow() ? deg(r.tempF) + (metric ? "C" : "F") : "");
        }
        skyCam.draw(c, rect, r == null ? Report.Sky.PARTLY : r.sky, r == null || r.day, t,
                r == null || Double.isNaN(r.windMph) ? 5 : (float) Math.max(r.windMph, Double.isNaN(r.gustMph) ? 0 : r.gustMph * 0.8));
        line.setStrokeWidth(6);
        line.setColor(0xFF0A1440);
        c.drawRect(rect, line);
        line.setStrokeWidth(3);
        line.setColor(0xFF9EC4FF);
        rect.inset(-6, -6);
        c.drawRect(rect, line);

        if (r == null || !r.hasNow()) {
            waiting(c, 1360, 620);
            return;
        }
        text.setTypeface(heavy);
        text.setTextSize(230);
        text.setColor(0xFFFFFFFF);
        outlined(c, deg(r.tempF), 960, 540, 12);
        if (!Double.isNaN(r.feelsF) && Math.abs(r.feelsF - r.tempF) >= 2) {
            text.setTypeface(bold);
            text.setTextSize(40);
            text.setColor(APRICOT);
            outlined(c, "FEELS LIKE", 1460, 430, 5);
            text.setTextSize(64);
            outlined(c, deg(r.feelsF), 1460, 500, 6);
        }
        text.setTypeface(bold);
        text.setTextSize(56);
        text.setColor(APRICOT);
        outlined(c, fit(r.condition.toUpperCase(Locale.US), 840), 964, 604, 6);

        if (r.estimated) {
            // No wind chill comes with the hourly forecast, so the feels-like's corner is free.
            text.setTextSize(34);
            text.setColor(SKY);
            outlined(c, "FROM THE", 1460, 430, 4);
            outlined(c, "HOURLY FORECAST", 1460, 472, 4);
        }

        int uv = Uv.index(r.lat, r.lon, System.currentTimeMillis(), r.zone(), r.sky);
        String[][] rows = {
                {"HUMIDITY", Double.isNaN(r.humidity) ? "--" : Math.round(r.humidity) + "%"},
                {"DEWPOINT", Double.isNaN(r.dewpointF) ? "--" : deg(r.dewpointF)},
                {"WIND", windText(r)},
                {"UV INDEX", uv < 0 ? "--" : uv + " " + Uv.category(uv)},
                {"PRESSURE", Units.pressure(r.pressureIn, metric)},
                {"VISIBILITY", Units.visibility(r.visibilityMi, metric)},
        };
        // A hairline between the sky cam and the read-out, and faint banding behind the rows.
        line.setColor(0x22FFFFFF);
        line.setStrokeWidth(2);
        c.drawLine(924, 636, 924, 900, line);
        text.setTypeface(bold);
        text.setTextSize(40);
        for (int i = 0; i < rows.length; i++) {
            float y = 658 + i * 46;
            if (i % 2 == 1) {
                fill.setShader(null);
                fill.setColor(0x12FFFFFF);
                c.drawRoundRect(946, y - 34, 1808, y + 9, 8, 8, fill);
            }
            text.setColor(0xFFBFD8FF);
            text.setTextAlign(Paint.Align.LEFT);
            outlined(c, rows[i][0], 964, y, 5);
            boolean isUv = rows[i][0].equals("UV INDEX") && uv >= 0;
            text.setColor(isUv ? Uv.color(uv) : 0xFFFFFFFF);
            text.setTextAlign(Paint.Align.RIGHT);
            outlined(c, rows[i][1], 1790, y, 5);
            if (rows[i][0].equals("PRESSURE") && r.pressureTrendKnown && r.pressureTrend != 0) {
                trendArrow(c, 1790 - text.measureText(rows[i][1]), y, r.pressureTrend);
            }
            text.setTextAlign(Paint.Align.LEFT);
        }
    }

    /** A small triangle by the pressure: gold-green rising, blue falling, the 3-hour tendency. */
    private void trendArrow(Canvas c, float valueLeft, float y, int dir) {
        float s = 17, ax = valueLeft - 30, ay = y - 13;
        fill.setShader(null);
        fill.setColor(dir > 0 ? 0xFF6DE26B : 0xFF7FB7FF);
        path.reset();
        if (dir > 0) {
            path.moveTo(ax, ay - s);
            path.lineTo(ax - s * 0.7f, ay + s * 0.5f);
            path.lineTo(ax + s * 0.7f, ay + s * 0.5f);
        } else {
            path.moveTo(ax, ay + s);
            path.lineTo(ax - s * 0.7f, ay - s * 0.5f);
            path.lineTo(ax + s * 0.7f, ay - s * 0.5f);
        }
        path.close();
        c.drawPath(path, fill);
    }

    private String windText(Report r) {
        return Units.wind(r, metric);
    }

    /**
     * What to wear: the feels-like on the left, a figure dressed for it in the middle, the list on the right, and under
     * the list the temperature every three hours through the next twelve, coloured by the outfit it would need.
     */
    private void wear(Canvas c, float pageT) {
        Report r = report;
        int uv = r == null || Double.isNaN(r.lat) ? -1
                : Uv.index(r.lat, r.lon, System.currentTimeMillis(), r.zone(), r.sky);
        Outfit o = Outfit.of(r, uv);
        if (o == null) {
            waiting(c, W / 2, 620);
            return;
        }
        int band = Outfit.band(o.feelsF);
        rect.set(120, 330, 620, 900);
        fill.setShader(null);
        fill.setColor(0x33000000);
        c.drawRoundRect(rect, 14, 14, fill);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(bold);
        text.setTextSize(44);
        text.setColor(APRICOT);
        outlined(c, "FEELS LIKE", 370, 400, 5);
        text.setTypeface(heavy);
        text.setTextSize(200);
        text.setColor(BAND_COLORS[band]);
        outlined(c, deg(o.feelsF), 370, 590, 12);
        if (!Double.isNaN(r.tempF) && Math.abs(r.tempF - o.feelsF) >= 2) {
            text.setTypeface(bold);
            text.setTextSize(34);
            text.setColor(0xFFBFD8FF);
            outlined(c, "ACTUAL " + deg(r.tempF), 370, 648, 4);
        }
        text.setTypeface(heavy);
        text.setTextSize(50);
        text.setColor(0xFFFFFFFF);
        outlined(c, fit(o.headline, 460), 370, 730, 6);
        if (!o.later.isEmpty()) {
            text.setTypeface(bold);
            text.setTextSize(28);
            text.setColor(APRICOT);
            String later = String.format(Locale.US, o.later, deg(o.laterF));
            int by = later.lastIndexOf(" BY ");
            if (by > 0) later = later.substring(0, by + 4) + Units.hour(later.substring(by + 4), clock24);
            String[] ls = wrap(later, 450, 2);
            for (int k = 0; k < ls.length; k++) outlined(c, ls[k], 370, 790 + k * 36, 4);
        }

        boolean rain = false, sun = false, boots = false;
        boolean windy = r.gustMph >= 25 || r.windMph >= 18;
        for (String it : o.items) {
            rain |= it.contains("RAIN") || it.contains("UMBRELLA");
            sun |= it.contains("SUNGLASSES");
            boots |= it.contains("BOOTS");
        }
        float appear = ease(Math.max(0, Math.min(1, pageT / 0.6f)));
        c.save();
        c.translate(0, (1 - appear) * 40);
        figure(c, 845, band, rain, sun, boots, r.sky, windy, r.day, pageT);
        c.restore();
        text.setTextAlign(Paint.Align.LEFT);

        // The list, one item a line, sliding in one after another: apricot for clothes, green for the extras. Each line
        // is centred in the space right of the figure, and the block is centred above the hour chips.
        int n = Math.min(o.items.size(), 7);
        float rowH = n > 6 ? 56 : 62, mid = 1440, top = 330 + (780 - 330 - n * rowH) / 2 + 42;
        text.setTypeface(heavy);
        text.setTextSize(40);
        // One left-aligned block, centred as a whole in the space beside the figure.
        float widest = 0;
        for (int i = 0; i < n; i++) widest = Math.max(widest, text.measureText(fit(o.items.get(i), 680)));
        float left = mid - (widest + 38) / 2;
        for (int i = 0; i < n; i++) {
            float in = ease(Math.max(0, Math.min(1, (pageT - 0.3f - i * 0.15f) / 0.4f)));
            if (in <= 0) break;
            String item = fit(o.items.get(i), 680);
            float y = top + i * rowH, dx = (1 - in) * 60;
            fill.setShader(null);
            fill.setColor(i < o.clothes ? APRICOT : 0xFF6DE26B);
            c.drawRoundRect(left + dx, y - 27, left + 20 + dx, y - 7, 4, 4, fill);
            text.setColor(0xFFFFFFFF);
            outlined(c, item, left + 38 + dx, y, 5);
        }
        hourChips(c, r, pageT);
    }

    /** Now and every three hours to twelve: the hour and its temperature, in the colour of the outfit it needs. */
    private void hourChips(Canvas c, Report r, float pageT) {
        List<Report.Hour> hs = new java.util.ArrayList<>();
        int last = Math.min(12, r.hours.size() - 1);
        for (int k = 0; k <= last; k = k + 3 > last && k < last ? last : k + 3) {
            if (!Double.isNaN(r.hours.get(k).tempF)) hs.add(r.hours.get(k));
        }
        if (hs.size() < 2) return;
        float alpha = Math.max(0, Math.min(1, (pageT - 1.2f) / 0.5f));
        if (alpha <= 0) return;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(bold);
        text.setTextSize(26);
        text.setColor(APRICOT);
        text.setTextAlign(Paint.Align.CENTER);
        outlined(c, "NEXT 12 HOURS", 1440, 808, 4);
        float w = 720f / hs.size();
        for (int k = 0; k < hs.size(); k++) {
            Report.Hour h = hs.get(k);
            float x = 1080 + k * w, cx = x + w / 2;
            rect.set(x + 4, 822, x + w - 4, 912);
            fill.setShader(null);
            fill.setColor((int) (0x40 * alpha) << 24);
            c.drawRoundRect(rect, 10, 10, fill);
            int col = BAND_COLORS[Outfit.band(h.tempF)];
            fill.setColor(col);
            fill.setAlpha((int) (255 * alpha));
            c.drawRoundRect(x + 4, 906, x + w - 4, 912, 3, 3, fill);
            fill.setAlpha(255);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(bold);
            text.setTextSize(24);
            text.setColor(0xFFBFD8FF);
            outlined(c, k == 0 ? "NOW" : Units.hour(h.label, clock24), cx, 852, 4);
            text.setTypeface(heavy);
            text.setTextSize(36);
            text.setColor(col);
            outlined(c, deg(h.tempF), cx, 894, 5);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    private static final int SKIN = 0xFF5C3A22, SKIN_SHADE = 0xFF4A2E1A, BEARD = 0xFF181210, LIP = 0xFF9A5A48,
            MOUTH = 0xFF3A1010, EYE_WHITE = 0xFFF4EFE8, PUPIL = 0xFF140C08;
    /** Top, bottom and hat colours by outfit band, coldest first. */
    private static final int[] TOPS = {0xFF2F4F8F, 0xFF8A4B2A, 0xFF4C7A4C, 0xFF7C8796, 0xFFE0533F, 0xFFFFB347};
    private static final int[] BOTTOMS = {0xFF2B2F3A, 0xFF2E4A7A, 0xFF3A3F4C, 0xFF2E4A7A, 0xFF3D6FB0, 0xFF5BA8D6};
    private static final int EYES_OPEN = 0, EYES_SQUINT = 1, EYES_HAPPY = 2, EYES_SHUT = 3, EYES_WIDE = 4,
            EYES_BLINK = 5;
    private final android.graphics.Matrix bodyM = new android.graphics.Matrix();
    private final float[] pt = new float[2];

    /**
     * A bald, bearded man dressed for the band, his feet on the line at y 880: a long coat, hat, scarf and gloves at
     * the cold end, through a hoodie and jeans, to a vest and shorts with a water bottle. An umbrella when rain is in
     * the list, sunglasses when the sun is, boots for snow. The weather acts on him and he shows it:
     *
     * <ul>
     *   <li>freezing: hunched, shivering, stamping his feet, hugging and rubbing his arms, teeth chattering, red nose
     *       and cheeks, his breath showing;</li>
     *   <li>cold: shoulders up, hands in his pockets, a worried brow;</li>
     *   <li>snow: flakes settle on his hat, shoulders, umbrella and the ground; he looks up wide-eyed and catches them;
     *       </li>
     *   <li>rain under the umbrella: a puddle with ripples, drops bouncing off the canopy and dripping from its rim, a
     *       frown; caught without one he holds a soggy newspaper over his head, squints and grimaces, his clothes
     *       go dark and his beard drips;</li>
     *   <li>storm: every few seconds lightning flashes, he flinches with his eyes shut and slowly settles;</li>
     *   <li>wind: he leans into it, holds his hat on, his coat and scarf stream, leaves blow past, the umbrella
     *       tilts and shakes;</li>
     *   <li>fog: he peers out from under his hand;</li>
     *   <li>fine: a happy bounce, a grin, a hand on his hip and a wave, now and then a whistle;</li>
     *   <li>hot: the sun beats down and the air shimmers; he droops, sweats, flushes, fans himself, wipes his brow and
     *       drinks from his bottle.</li>
     * </ul>
     */
    private void figure(Canvas c, float cx, int band, boolean umbrella, boolean shades, boolean boots,
            Report.Sky sky, boolean windy, boolean daylight, float t) {
        boolean storm = sky == Report.Sky.STORM, wet = storm || sky == Report.Sky.RAIN;
        boolean snow = sky == Report.Sky.SNOW, fog = sky == Report.Sky.FOG, grey = sky == Report.Sky.CLOUDY;
        boolean freezing = band == 0, cold = band <= 1, hot = band == 5, beanie = cold;
        boolean exposed = wet && !umbrella;
        boolean fine = (sky == Report.Sky.CLEAR || sky == Report.Sky.PARTLY) && band >= 2 && band <= 4 && !windy;
        boolean sunny = daylight && (sky == Report.Sky.CLEAR || sky == Report.Sky.PARTLY) && (hot || fine);
        // Lightning every five seconds in a storm: a flash, then he flinches and slowly settles.
        float bolt = t % 5f, flinch = storm && bolt < 1.4f ? 1 - bolt / 1.4f : 0;
        float snowed = snow ? Math.min(1, t / 8f) : 0;

        // How he holds himself: hunched against cold, rain and lightning, drooping in the heat, bouncing when fine.
        float hunch = Math.max(flinch, freezing ? 1f : cold ? 0.55f : exposed ? 0.8f : 0f);
        float shoulder = 500 + hunch * 4, headY = 440 + hunch * 16 + (hot ? 8 : 0);
        float bob = fine ? -Math.abs((float) Math.sin(t * 2.4f)) * 7 : 0;
        float lean = (float) Math.sin(t * 1.3f) * 1.8f - flinch * 4
                + (windy ? -6 - (float) Math.sin(t * 2.3f) * 2 : 0);
        float jitter = (freezing ? (float) Math.sin(t * 38) * 2.2f : 0) + flinch * (float) Math.sin(t * 60) * 4;
        float tilt = fine ? (float) Math.sin(t * 1.7f) * 6 : hot ? 8 : exposed ? -5 : snow && !freezing ? -6 : 0;

        // Behind him: the sky that is doing it, and the ground he stands on.
        c.save();
        c.clipRect(640, 300, 1070, 905);
        fill.setShader(null);
        if (sunny) {
            float sx = cx + 150, sy = 370, pulse = hot ? 1 + (float) Math.sin(t * 3) * 0.08f : 1;
            fill.setShader(new RadialGradient(sx, sy, 120 * pulse, hot ? 0x77FF8A00 : 0x44FFE680, 0x00FFD84D,
                    Shader.TileMode.CLAMP));
            c.drawCircle(sx, sy, 120 * pulse, fill);
            fill.setShader(null);
            line.setStrokeWidth(6);
            line.setColor(hot ? 0xFFFF9F1C : APRICOT);
            for (int k = 0; k < 10; k++) {
                double a = t * 0.4 + k * Math.PI / 5;
                float r0 = 48 * pulse, r1 = (k % 2 == 0 ? 78 : 66) * pulse;
                c.drawLine(sx + r0 * (float) Math.cos(a), sy + r0 * (float) Math.sin(a),
                        sx + r1 * (float) Math.cos(a), sy + r1 * (float) Math.sin(a), line);
            }
            fill.setColor(hot ? 0xFFFF9F1C : APRICOT);
            c.drawCircle(sx, sy, 40 * pulse, fill);
        }
        if (hot) {
            // Heat shimmering up off the ground.
            line.setStrokeWidth(3);
            for (int k = 0; k < 5; k++) {
                float ph = (t * 0.5f + k * 0.2f) % 1f, x0 = cx - 170 + k * 85, y0 = 872 - ph * 170;
                line.setColor(((int) (0x66 * Math.sin(ph * Math.PI)) << 24) | 0xFFE0B0);
                path.reset();
                path.moveTo(x0, y0);
                for (int j = 1; j <= 4; j++) path.quadTo(x0 + (j % 2 == 0 ? -9 : 9), y0 - j * 12 + 6, x0, y0 - j * 12);
                c.drawPath(path, line);
            }
        }
        if (grey || wet) {
            // The cloud it is coming from, drifting.
            float kx = cx - 150 + (float) Math.sin(t * 0.3f) * 14, ky = 352;
            fill.setColor(storm ? 0xFF3A4150 : wet ? 0xFF5E6878 : 0xFF8A94A6);
            c.drawCircle(kx - 34, ky + 8, 26, fill);
            c.drawCircle(kx, ky - 6, 34, fill);
            c.drawCircle(kx + 36, ky + 6, 26, fill);
            c.drawRoundRect(kx - 60, ky + 4, kx + 62, ky + 34, 15, 15, fill);
        }
        if (storm && bolt < 0.3f) {
            float bx = cx - 150;
            path.reset();
            path.moveTo(bx + 4, 382);
            path.lineTo(bx - 22, 450);
            path.lineTo(bx + 6, 450);
            path.lineTo(bx - 26, 540);
            line.setStrokeWidth(7);
            line.setStrokeJoin(Paint.Join.ROUND);
            line.setColor(0xFFFFF6B0);
            c.drawPath(path, line);
            line.setStrokeJoin(Paint.Join.MITER);
        }
        if (wet) {
            // A puddle at his feet, rippling.
            fill.setColor(0x553C78C8);
            c.drawOval(cx - 190, 864, cx + 190, 900, fill);
            line.setStrokeWidth(2);
            for (int k = 0; k < 3; k++) {
                float ph = (t * 0.8f + k / 3f) % 1f, rx = cx - 140 + k * 140;
                line.setColor(((int) (0x99 * (1 - ph)) << 24) | 0xBFD8FF);
                rect.set(rx - 8 - ph * 30, 877 - ph * 7, rx + 8 + ph * 30, 883 + ph * 7);
                c.drawOval(rect, line);
            }
        }
        c.restore();
        fill.setColor(0x44000000);
        c.drawOval(cx - 110, 866, cx + 110, 894, fill);

        bodyM.reset();
        bodyM.postRotate(lean, cx, 880);
        bodyM.postTranslate(jitter, bob);
        c.save();
        c.concat(bodyM);

        boolean shortsOn = band >= 4, coat = band <= 1, longSleeves = band <= 3;
        int top = TOPS[band], bottom = BOTTOMS[band];
        // Legs: skin below the shorts, trouser colour all the way down otherwise; stamping when freezing.
        limb.setStrokeWidth(38);
        float hip = 668, foot = 852;
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            float lx = cx + sgn * 30;
            float fy = foot - (freezing ? Math.max(0, (float) Math.sin(t * 7 + (sgn > 0 ? Math.PI : 0))) * 16 : 0);
            limb.setColor(shortsOn ? SKIN : bottom);
            c.drawLine(lx, hip, lx + sgn * 6, fy, limb);
            if (shortsOn) {
                limb.setColor(bottom);
                c.drawLine(lx, hip, lx + sgn * 2, 728, limb);
            }
            // Shoes, or tall boots for snow and the cold.
            fill.setColor(boots || band == 0 ? 0xFF5A3A22 : band >= 4 ? 0xFFF2F2F2 : 0xFF1E1E24);
            if (boots || band == 0) c.drawRoundRect(lx + sgn * 6 - 24, fy - 50, lx + sgn * 6 + 24, fy + 12, 10, 10, fill);
            c.drawRoundRect(lx + sgn * 6 - 26 + sgn * 10, fy - 4, lx + sgn * 6 + 26 + sgn * 10, fy + 20, 12, 12, fill);
        }
        // The body: a long coat, a jacket or hoodie, or a shirt, its hem blown downwind; dark when soaked.
        float hem = coat ? 760 : band <= 3 ? 684 : 676, flap = windy ? 8 + (float) Math.sin(t * 7) * 7 : 0;
        float half = coat ? 82 : 66;
        fill.setColor(top);
        path.reset();
        path.moveTo(cx - 62, shoulder);
        path.lineTo(cx + 62, shoulder);
        path.lineTo(cx + half + flap, hem - flap * 0.6f);
        path.lineTo(cx - half + flap * 0.5f, hem);
        path.close();
        c.drawPath(path, fill);
        c.drawCircle(cx - 52, shoulder + 12, 22, fill);
        c.drawCircle(cx + 52, shoulder + 12, 22, fill);
        if (exposed) {
            fill.setColor(0x44001030);
            c.drawPath(path, fill);
        }
        line.setStrokeWidth(3);
        line.setColor(0x55000000);
        if (band <= 2) c.drawLine(cx, shoulder + 8, cx, hem - 4, line);
        if (band == 3) {
            // The hoodie's pocket and strings.
            c.drawRoundRect(cx - 40, 610, cx + 40, 660, 10, 10, line);
            c.drawLine(cx - 14, shoulder + 4, cx - 14, 548, line);
            c.drawLine(cx + 14, shoulder + 4, cx + 14, 548, line);
        }
        if (band == 4) {
            // A stripe across the t-shirt.
            fill.setColor(0x33FFFFFF);
            c.drawRect(cx - 64, 576, cx + 64, 594, fill);
        }
        if (snowed > 0) {
            // Snow piling up on his shoulders.
            fill.setColor(0xF2FFFFFF);
            float s = 4 + snowed * 9;
            c.drawOval(cx - 76, shoulder - s, cx - 28, shoulder + 8, fill);
            c.drawOval(cx + 28, shoulder - s, cx + 76, shoulder + 8, fill);
        }

        // The neck, then the head, tilted with his mood.
        fill.setColor(SKIN);
        c.drawRect(cx - 14, headY + 34, cx + 14, shoulder + 4, fill);
        c.save();
        c.rotate(tilt, cx, headY + 40);
        head(c, cx, headY, band, beanie, shades, hot, freezing, cold, exposed, windy, fog, snow, storm, grey, fine,
                flinch, snowed, t);
        c.restore();
        if (freezing) {
            // A scarf, its tail streaming out downwind.
            fill.setColor(0xFFE8C547);
            c.drawRoundRect(cx - 40, headY + 50, cx + 40, headY + 74, 12, 12, fill);
            c.save();
            c.rotate(windy ? -75 + (float) Math.sin(t * 9) * 10 : (float) Math.sin(t * 1.3f) * 4, cx + 22, headY + 66);
            c.drawRoundRect(cx + 10, headY + 62, cx + 34, headY + 140, 8, 8, fill);
            c.restore();
        }

        // Arms: shoulder, elbow, hand, picked by what the weather is doing to him.
        float swing = (float) Math.sin(t * 1.3f + 1) * 6, rub = (float) Math.sin(t * 8) * 8, sy = shoulder + 16;
        float hotPhase = t % 6f;
        boolean paper = exposed && flinch < 0.3f;
        boolean wipe = hot && hotPhase < 1.6f, drink = hot && hotPhase > 3f && hotPhase < 4.6f;
        boolean wave = fine && t % 8f < 3f;
        float lex, ley, lhx, lhy, rex, rey, rhx, rhy;
        boolean lHand = true, rHand = true;
        if (flinch > 0.3f) { // guarding his face
            lex = cx - 96; ley = headY + 70; lhx = cx - 34; lhy = headY + 8;
        } else if (windy && beanie) { // holding his hat on
            lex = cx - 104; ley = headY + 30; lhx = cx - 30; lhy = headY - 48;
        } else if (paper) {
            lex = cx - 112; ley = headY + 10; lhx = cx - 64; lhy = headY - 66;
        } else if (freezing) { // hugging himself, rubbing his arm
            lex = cx - 84; ley = 596; lhx = cx + 30; lhy = 572 + rub;
        } else if (wipe) { // wiping his brow
            lex = cx - 100; ley = headY + 50; lhx = cx - 14 + (float) Math.sin(t * 6) * 16; lhy = headY - 24;
        } else if (drink) {
            lex = cx - 98; ley = headY + 84; lhx = cx - 30; lhy = headY + 34;
        } else if (snow) { // palm out, catching flakes
            lex = cx - 110; ley = 600; lhx = cx - 150; lhy = 566;
        } else if (fine) { // hand on his hip
            lex = cx - 116; ley = 600; lhx = cx - 70; lhy = 650;
        } else if (band == 1) { // in his pocket
            lex = cx - 92; ley = 596; lhx = cx - 52; lhy = 642; lHand = false;
        } else {
            lex = cx - 84 + swing * 0.5f; ley = 590; lhx = cx - 98 + swing; lhy = 660;
        }
        if (umbrella) {
            rex = cx + 112; rey = 600; rhx = cx + 96; rhy = 556;
        } else if (paper) {
            rex = cx + 112; rey = headY + 10; rhx = cx + 64; rhy = headY - 66;
        } else if (flinch > 0.3f) {
            rex = cx + 96; rey = headY + 70; rhx = cx + 34; rhy = headY + 8;
        } else if (hot) { // fanning himself
            rex = cx + 116; rey = 590; rhx = cx + 92 + (float) Math.sin(t * 9) * 10; rhy = headY + 34;
        } else if (freezing) {
            rex = cx + 84; rey = 606; rhx = cx - 30; rhy = 604 - rub;
        } else if (fog) { // shading his eyes to peer into it
            rex = cx + 104; rey = headY + 56; rhx = cx + 26; rhy = headY - 26;
        } else if (wave) {
            rex = cx + 116; rey = 520; rhx = cx + 128 + (float) Math.sin(t * 7) * 16; rhy = 418;
        } else if (fine) {
            rex = cx + 116; rey = 600; rhx = cx + 70; rhy = 650;
        } else if (band == 1) {
            rex = cx + 92; rey = 596; rhx = cx + 52; rhy = 642; rHand = false;
        } else {
            rex = cx + 84 - swing * 0.5f; rey = 590; rhx = cx + 98 - swing; rhy = 660;
        }
        int sleeve = longSleeves ? top : SKIN, glove = coat ? 0xFFC0392B : SKIN;
        arm(c, cx - 62, sy, lex, ley, lhx, lhy, sleeve, band == 4 ? top : 0, lHand ? glove : 0);
        arm(c, cx + 62, sy, rex, rey, rhx, rhy, sleeve, band == 4 ? top : 0, rHand ? glove : 0);
        if (!lHand || !rHand) {
            // The pocket edges over his hands.
            line.setStrokeWidth(4);
            line.setColor(0x66000000);
            if (!lHand) c.drawLine(lhx - 20, lhy - 14, lhx + 18, lhy - 18, line);
            if (!rHand) c.drawLine(rhx - 18, rhy - 18, rhx + 20, rhy - 14, line);
        }

        // What he holds.
        if (hot && !wipe) {
            // The water bottle, tipped up to his mouth when he drinks.
            c.save();
            c.rotate(drink ? 115 : 0, lhx, lhy);
            fill.setColor(0xFF4FA8FF);
            c.drawRoundRect(lhx - 13, lhy - 6, lhx + 13, lhy + 60, 7, 7, fill);
            fill.setColor(0xFFFFFFFF);
            c.drawRect(lhx - 8, lhy - 16, lhx + 8, lhy - 6, fill);
            c.restore();
            fill.setColor(glove);
            c.drawCircle(lhx, lhy, 17, fill);
        }
        if (hot && !umbrella) {
            // A paper fan, flapping.
            c.save();
            c.rotate((float) Math.sin(t * 9) * 14, rhx, rhy);
            fill.setColor(0xFFFF6F61);
            rect.set(rhx - 40, rhy - 62, rhx + 40, rhy + 18);
            c.drawArc(rect, 225, 90, true, fill);
            line.setStrokeWidth(2);
            line.setColor(0x66FFFFFF);
            for (int k = -1; k <= 1; k++) c.drawLine(rhx, rhy, rhx + k * 16, rhy - 54, line);
            c.restore();
            fill.setColor(glove);
            c.drawCircle(rhx, rhy, 17, fill);
        }
        if (paper) {
            // A newspaper over his head, sagging in the middle and going grey with the rain.
            path.reset();
            path.moveTo(lhx - 20, lhy - 8);
            path.quadTo(cx, lhy + 14, rhx + 20, rhy - 8);
            path.lineTo(rhx + 20, rhy + 6);
            path.quadTo(cx, lhy + 30, lhx - 20, lhy + 6);
            path.close();
            fill.setColor(0xFFD8D4C8);
            c.drawPath(path, fill);
            fill.setColor(0x334A5878);
            c.drawPath(path, fill);
            line.setStrokeWidth(2);
            line.setColor(0x88505050);
            for (int k = 0; k < 3; k++) c.drawLine(lhx + 8 + k * 30, lhy + 2 + k * 3, lhx + 30 + k * 30, lhy + 4 + k * 3, line);
            fill.setColor(glove);
            c.drawCircle(lhx, lhy, 17, fill);
            c.drawCircle(rhx, rhy, 17, fill);
            // Drips off its edges.
            fill.setColor(0xCC9EC4FF);
            for (int k = 0; k < 2; k++) {
                float ph = (t * 1.4f + k * 0.5f) % 1f, dx = k == 0 ? lhx - 22 : rhx + 22;
                c.drawCircle(dx, lhy + 4 + ph * ph * 120, 4, fill);
            }
        }
        float ux = Float.NaN, uy = 0;
        if (umbrella) {
            // The umbrella tilts into the wind and shakes in gusts and storms.
            float utilt = (windy ? -14 + (float) Math.sin(t * 5) * 5 : 0) + (storm ? (float) Math.sin(t * 13) * 3 : 0);
            c.save();
            c.rotate(utilt, rhx, rhy);
            float lx = rhx - 40, ly = rhy - 184;
            limb.setStrokeWidth(6);
            limb.setColor(0xFF333333);
            c.drawLine(rhx, rhy + 30, lx, ly, limb);
            rect.set(lx - 170, ly - 100, lx + 170, ly + 100);
            fill.setColor(0xFF2F80ED);
            c.drawArc(rect, 180, 180, true, fill);
            fill.setColor(0xFF1F5FBF);
            for (int k = 0; k < 4; k++) {
                rect.set(lx - 170 + k * 85, ly - 18, lx - 85 + k * 85, ly + 18);
                c.drawArc(rect, 0, 180, true, fill);
            }
            fill.setColor(0xFF333333);
            c.drawCircle(lx, ly - 100, 6, fill);
            if (snowed > 0) {
                line.setStrokeWidth(4 + snowed * 10);
                line.setColor(0xF2FFFFFF);
                rect.set(lx - 168, ly - 98, lx + 168, ly + 98);
                c.drawArc(rect, 200, 140, false, line);
            }
            if (wet) {
                // Water running off the rim.
                fill.setColor(0xCC9EC4FF);
                for (int k = 0; k < 4; k++) {
                    float ph = (t * 1.5f + k * 0.37f) % 1f, dx = k < 2 ? lx - 166 + k * 8 : lx + 158 + (k - 2) * 8;
                    c.drawCircle(dx, ly + 14 + ph * ph * 140, 4, fill);
                }
            }
            c.restore();
            // Where the canopy is on screen, so the rain stops at it.
            double a = Math.toRadians(utilt);
            float vx = lx - rhx, vy = ly - rhy;
            pt[0] = rhx + vx * (float) Math.cos(a) - vy * (float) Math.sin(a);
            pt[1] = rhy + vx * (float) Math.sin(a) + vy * (float) Math.cos(a);
            bodyM.mapPoints(pt);
            ux = pt[0];
            uy = pt[1];
            fill.setColor(glove);
            c.drawCircle(rhx, rhy, 17, fill);
        }
        if (freezing) {
            // Shivers.
            line.setStrokeWidth(3);
            line.setColor((((t * 6) % 1f) < 0.5f ? 0x88 : 0x44) << 24 | 0xFFFFFF);
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                for (int k = 0; k < 2; k++) {
                    float ax = cx + sgn * (124 + k * 14);
                    rect.set(ax - 10, 540 + k * 10, ax + 10, 620 - k * 10);
                    c.drawArc(rect, sgn > 0 ? -50 : 130, 100, false, line);
                }
            }
        }
        if (exposed) {
            // Water dripping off his beard and elbows.
            fill.setColor(0xCC9EC4FF);
            for (int k = 0; k < 3; k++) {
                float ph = (t * 1.2f + k / 3f) % 1f;
                float dx = k == 0 ? cx : k == 1 ? lex : rex, dy = (k == 0 ? headY + 66 : k == 1 ? ley : rey) + 10;
                c.drawCircle(dx, dy + ph * ph * 90, 4, fill);
            }
        }
        c.restore();

        // In front of him: whatever is falling or blowing.
        c.save();
        c.clipRect(640, 300, 1070, 905);
        if (snowed > 0) {
            // A drift building up around his boots.
            fill.setColor(0xF2FFFFFF);
            c.drawOval(cx - 200, 880 - 6 - snowed * 14, cx + 200, 905, fill);
        }
        if (wet) {
            float slant = windy ? 0.35f : 0.12f;
            int n = storm ? 44 : 30;
            line.setStrokeWidth(3);
            line.setColor(0xAA9EC4FF);
            for (int k = 0; k < n; k++) {
                float ph = (t * 1.7f + k * 0.137f) % 1f, fy = 300 + ph * 600;
                float fx = 630 + ((k * 53) % 440) + ph * 600 * slant - 60;
                if (!Float.isNaN(ux) && Math.abs(fx - ux) < 175 && fy > uy - 10) continue;
                c.drawLine(fx, fy, fx - slant * 26, fy - 26, line);
            }
            // Splashes: on the canopy and on the ground.
            line.setStrokeWidth(2);
            for (int k = 0; k < 5; k++) {
                float ph = (t * 2.3f + k * 0.29f) % 1f;
                line.setColor(((int) (0xCC * (1 - ph)) << 24) | 0xBFD8FF);
                float gx = cx - 170 + ((k * 89) % 340), gy = 884;
                c.drawLine(gx, gy, gx - 6 - ph * 8, gy - 6 - ph * 10, line);
                c.drawLine(gx, gy, gx + 6 + ph * 8, gy - 6 - ph * 10, line);
                if (!Float.isNaN(ux) && k < 4) {
                    float dx = -120 + k * 80, cy = uy - 100 * (float) Math.sqrt(1 - (dx / 172) * (dx / 172)) - 2;
                    c.drawLine(ux + dx, cy, ux + dx - 5 - ph * 6, cy - 5 - ph * 8, line);
                    c.drawLine(ux + dx, cy, ux + dx + 5 + ph * 6, cy - 5 - ph * 8, line);
                }
            }
        }
        if (snow) {
            fill.setColor(0xEEFFFFFF);
            for (int k = 0; k < 22; k++) {
                float ph = (t * 0.12f + k * 0.618f) % 1f;
                float fx = 650 + ((k * 97) % 420) + (float) Math.sin(t + k) * 12 + (windy ? ph * 140 - 70 : 0);
                c.drawCircle(fx, 300 + ph * 600, 3 + k % 3, fill);
            }
        }
        if (fog) {
            // Wisps drifting across.
            for (int k = 0; k < 4; k++) {
                float ph = (t * 0.05f + k * 0.27f) % 1f, wx = 560 + ph * 600, wy = 480 + k * 110;
                fill.setColor(0x38D8DEE8);
                c.drawOval(wx - 130, wy - 16, wx + 130, wy + 16, fill);
                c.drawOval(wx - 60, wy - 26, wx + 80, wy + 10, fill);
            }
        }
        if (windy) {
            // Streaks, and leaves tumbling past.
            line.setStrokeWidth(4);
            for (int k = 0; k < 4; k++) {
                float ph = (t * 0.9f + k * 0.27f) % 1f;
                float lx = cx - 260 + ph * 520, ly = 470 + k * 95;
                line.setColor(((int) (0x70 * Math.sin(ph * Math.PI)) << 24) | 0xFFFFFF);
                c.drawLine(lx, ly, lx + 90, ly, line);
            }
            if (!snow) {
                for (int k = 0; k < 3; k++) {
                    float ph = (t * 0.45f + k * 0.33f) % 1f;
                    float lx = 620 + ph * 480, ly = 520 + k * 120 + (float) Math.sin(t * 3 + k) * 30;
                    c.save();
                    c.rotate(t * 200 + k * 90, lx, ly);
                    fill.setColor(k == 1 ? 0xFFC0662B : 0xFFD9A034);
                    c.drawOval(lx - 12, ly - 6, lx + 12, ly + 6, fill);
                    c.restore();
                }
            }
        }
        if (storm && bolt < 0.25f) {
            fill.setColor(((int) (0x66 * (1 - bolt / 0.25f)) << 24) | 0xFFFFFF);
            c.drawRect(640, 300, 1070, 905, fill);
        }
        c.restore();
    }

    /** An arm from the shoulder through the elbow to the hand; a short sleeve over a bare arm when given, no hand when 0. */
    private void arm(Canvas c, float sx, float sy, float ex, float ey, float hx, float hy, int sleeve, int shortSleeve,
            int hand) {
        limb.setStrokeWidth(28);
        limb.setColor(sleeve);
        c.drawLine(sx, sy, ex, ey, limb);
        c.drawLine(ex, ey, hx, hy, limb);
        if (shortSleeve != 0) {
            limb.setColor(shortSleeve);
            c.drawLine(sx, sy, sx + (ex - sx) * 0.4f, sy + (ey - sy) * 0.4f, limb);
        }
        if (hand != 0) {
            fill.setColor(hand);
            c.drawCircle(hx, hy, 17, fill);
        }
    }

    /** His head and face: the beard, the hat, and eyes, brows and mouth that show how the weather is treating him. */
    private void head(Canvas c, float cx, float headY, int band, boolean beanie, boolean shades, boolean hot,
            boolean freezing, boolean cold, boolean exposed, boolean windy, boolean fog, boolean snow, boolean storm,
            boolean grey, boolean fine, float flinch, float snowed, float t) {
        if (band == 3) {
            fill.setColor(TOPS[3]);
            c.drawCircle(cx, headY + 6, 54, fill);
        }
        fill.setColor(SKIN_SHADE);
        c.drawCircle(cx - 44, headY + 4, 10, fill);
        c.drawCircle(cx + 44, headY + 4, 10, fill);
        fill.setColor(SKIN);
        c.drawCircle(cx, headY, 44, fill);
        if (!beanie) {
            fill.setColor(0x38FFFFFF);
            c.drawOval(cx - 26, headY - 38, cx - 2, headY - 26, fill);
        }
        if (freezing || hot) {
            // Cheeks red with the cold, or flushed in the heat.
            fill.setColor(freezing ? 0x77E04050 : 0x66FF5030);
            c.drawCircle(cx - 27, headY + 8, 9, fill);
            c.drawCircle(cx + 27, headY + 8, 9, fill);
        }
        fill.setColor(freezing ? 0xFFA0403A : SKIN_SHADE);
        c.drawOval(cx - 7, headY + 3, cx + 7, headY + 16, fill);
        // A full beard: sideburns, cheeks and chin, and a moustache.
        fill.setColor(BEARD);
        c.drawRect(cx - 45, headY - 6, cx - 35, headY + 20, fill);
        c.drawRect(cx + 35, headY - 6, cx + 45, headY + 20, fill);
        rect.set(cx - 45, headY - 36, cx + 45, headY + 66);
        c.drawArc(rect, 0, 180, true, fill);
        c.drawRoundRect(cx - 22, headY + 14, cx + 22, headY + 24, 6, 6, fill);
        if (beanie) {
            // A beanie with a bobble, snow settling on it.
            fill.setColor(0xFFC0392B);
            rect.set(cx - 48, headY - 62, cx + 48, headY + 2);
            c.drawArc(rect, 180, 180, true, fill);
            fill.setColor(0xFFF2F2F2);
            c.drawRoundRect(cx - 50, headY - 34, cx + 50, headY - 20, 8, 8, fill);
            c.drawCircle(cx, headY - 64, 12, fill);
            if (snowed > 0) {
                line.setStrokeWidth(3 + snowed * 8);
                line.setColor(0xF2FFFFFF);
                rect.set(cx - 46, headY - 60, cx + 46, headY);
                c.drawArc(rect, 205, 130, false, line);
            }
        }

        // Eyes.
        int eyes = flinch > 0.3f ? EYES_SHUT
                : t % 3.7f < 0.13f ? EYES_BLINK
                : fine && t % 7f <= 4.5f ? EYES_HAPPY
                : exposed || windy || fog || hot ? EYES_SQUINT
                : snow || storm || grey ? EYES_WIDE
                : EYES_OPEN;
        float lookX = (windy ? -2 : 0) + (float) Math.sin(t * 0.6f) * 1.5f;
        float lookY = snow || grey || storm ? -3 : hot ? 2 : 0;
        if (shades && eyes != EYES_SHUT) {
            fill.setColor(0xFF111111);
            c.drawRoundRect(cx - 34, headY - 10, cx - 4, headY + 8, 6, 6, fill);
            c.drawRoundRect(cx + 4, headY - 10, cx + 34, headY + 8, 6, 6, fill);
            line.setStrokeWidth(4);
            line.setColor(0xFF111111);
            c.drawLine(cx - 4, headY - 4, cx + 4, headY - 4, line);
            fill.setColor(0x55FFFFFF);
            c.drawRect(cx - 28, headY - 7, cx - 20, headY - 3, fill);
            c.drawRect(cx + 10, headY - 7, cx + 18, headY - 3, fill);
        } else {
            line.setStrokeWidth(4);
            line.setColor(PUPIL);
            for (int sgn = -1; sgn <= 1; sgn += 2) {
                float ex = cx + sgn * 15;
                switch (eyes) {
                    case EYES_SHUT: // squeezed shut, > <
                        path.reset();
                        path.moveTo(ex - sgn * 7, headY - 6);
                        path.lineTo(ex + sgn * 7, headY);
                        path.lineTo(ex - sgn * 7, headY + 6);
                        c.drawPath(path, line);
                        break;
                    case EYES_BLINK:
                        c.drawLine(ex - 8, headY + 1, ex + 8, headY + 1, line);
                        break;
                    case EYES_HAPPY: // smiling eyes
                        rect.set(ex - 9, headY - 5, ex + 9, headY + 9);
                        c.drawArc(rect, 200, 140, false, line);
                        break;
                    case EYES_SQUINT:
                        fill.setColor(EYE_WHITE);
                        c.drawOval(ex - 9, headY - 2, ex + 9, headY + 4, fill);
                        fill.setColor(PUPIL);
                        c.drawCircle(ex + lookX, headY + 1, 3, fill);
                        line.setColor(BEARD);
                        c.drawLine(ex - 10, headY - 3, ex + 10, headY - 3, line);
                        line.setColor(PUPIL);
                        break;
                    default: {
                        float w = eyes == EYES_WIDE ? 10 : 8;
                        fill.setColor(EYE_WHITE);
                        c.drawOval(ex - w, headY - w + 2, ex + w, headY + w - 2, fill);
                        fill.setColor(PUPIL);
                        c.drawCircle(ex + lookX, headY + lookY, eyes == EYES_WIDE ? 4 : 4.5f, fill);
                        break;
                    }
                }
            }
        }
        // Brows: raised when happy or amazed, worried in the cold and the wet, knitted in the glare, wind and fog.
        float browY = headY - 15;
        float inner, outer;
        if (fine || snow && !freezing) { inner = -5; outer = -4; }
        else if (cold || exposed || flinch > 0.3f || storm) { inner = -6; outer = 2; }
        else if (hot || windy || fog) { inner = 5; outer = -1; }
        else { inner = 0; outer = 0; }
        line.setStrokeWidth(5);
        line.setColor(BEARD);
        for (int sgn = -1; sgn <= 1; sgn += 2) {
            c.drawLine(cx + sgn * 26, browY + outer, cx + sgn * 7, browY + inner, line);
        }

        // The mouth, over the beard so it shows.
        float my = headY + 30;
        boolean whistle = fine && t % 7f > 4.5f, drink = hot && t % 6f > 3f && t % 6f < 4.6f;
        if (freezing && flinch < 0.3f) {
            // Teeth chattering.
            fill.setColor(MOUTH);
            c.drawRoundRect(cx - 16, my - 5, cx + 16, my + 9, 5, 5, fill);
            path.reset();
            float jit = (float) Math.sin(t * 30) * 2;
            path.moveTo(cx - 14, my + jit);
            for (int k = 1; k <= 4; k++) path.lineTo(cx - 14 + k * 7, my + (k % 2 == 0 ? jit : 4 - jit));
            line.setStrokeWidth(4);
            line.setColor(EYE_WHITE);
            c.drawPath(path, line);
        } else if (flinch > 0.3f || exposed || windy) {
            // Gritted teeth.
            fill.setColor(EYE_WHITE);
            c.drawRoundRect(cx - 16, my - 5, cx + 16, my + 8, 4, 4, fill);
            line.setStrokeWidth(2);
            line.setColor(0xFF7A6A60);
            c.drawLine(cx - 15, my + 1.5f, cx + 15, my + 1.5f, line);
            for (int k = -1; k <= 1; k++) c.drawLine(cx + k * 7, my - 4, cx + k * 7, my + 7, line);
            line.setStrokeWidth(3);
            line.setColor(LIP);
            c.drawRoundRect(cx - 16, my - 5, cx + 16, my + 8, 4, 4, line);
        } else if (drink || snow) {
            // An O: drinking, or amazed at the snow.
            fill.setColor(MOUTH);
            c.drawOval(cx - 7, my - 5, cx + 7, my + 11, fill);
        } else if (hot) {
            // Panting, tongue out.
            fill.setColor(MOUTH);
            float open = (float) Math.sin(t * 6) * 3;
            c.drawOval(cx - 11, my - 4, cx + 11, my + 15 + open, fill);
            fill.setColor(0xFFD9667A);
            c.drawOval(cx - 7, my + 6 + open, cx + 7, my + 18 + open, fill);
        } else if (whistle) {
            fill.setColor(LIP);
            c.drawCircle(cx + 3, my + 3, 7, fill);
            fill.setColor(MOUTH);
            c.drawCircle(cx + 3, my + 3, 3.5f, fill);
            // Notes drifting off.
            float ph = (t % 7f - 4.5f) / 2.5f;
            for (int k = 0; k < 2; k++) {
                float q = ph - k * 0.3f;
                if (q < 0) continue;
                float nx = cx + 40 + q * 70 + k * 20, ny = my - 10 - q * 70;
                int a = (int) (255 * Math.max(0, 1 - q));
                fill.setColor(a << 24 | 0xFFD84D);
                c.drawOval(nx - 7, ny - 5, nx + 5, ny + 5, fill);
                line.setStrokeWidth(3);
                line.setColor(a << 24 | 0xFFD84D);
                c.drawLine(nx + 4, ny, nx + 4, ny - 24, line);
                c.drawLine(nx + 4, ny - 24, nx + 13, ny - 16, line);
            }
        } else if (fine) {
            // A big grin.
            fill.setColor(MOUTH);
            rect.set(cx - 18, my - 12, cx + 18, my + 15);
            c.drawArc(rect, 0, 180, true, fill);
            fill.setColor(EYE_WHITE);
            c.drawRect(cx - 14, my + 1, cx + 14, my + 5, fill);
        } else if (cold || grey || fog || storm || band <= 2) {
            // A frown.
            line.setStrokeWidth(4);
            line.setColor(LIP);
            rect.set(cx - 13, my, cx + 13, my + 16);
            c.drawArc(rect, 200, 140, false, line);
        } else {
            line.setStrokeWidth(4);
            line.setColor(LIP);
            rect.set(cx - 14, my - 12, cx + 14, my + 8);
            c.drawArc(rect, 20, 140, false, line);
        }
        if (cold) {
            // His breath, showing in the cold air, blown away in the wind.
            for (int k = 0; k < 3; k++) {
                float ph = (t * (windy ? 1.2f : 0.7f) + k / 3f) % 1f;
                fill.setColor(((int) (0x99 * (1 - ph)) << 24) | 0xF2F6FF);
                c.drawCircle(cx + 30 + ph * (windy ? 140 : 90), my - ph * (windy ? 10 : 34), 6 + ph * 16, fill);
            }
        }
        if (hot) {
            // Sweat running off his head.
            fill.setColor(0xDD9FD8FF);
            for (int k = 0; k < 3; k++) {
                float ph = (t * 0.9f + k / 3f) % 1f;
                float dx = cx + (k == 1 ? 40 : -42 + k * 4), dy = headY - 20 + ph * 60;
                path.reset();
                path.moveTo(dx, dy - 10);
                path.lineTo(dx - 5, dy);
                path.lineTo(dx + 5, dy);
                path.close();
                c.drawPath(path, fill);
                c.drawCircle(dx, dy + 1, 5, fill);
            }
        }
    }

    /** The feels-like colour by outfit band, coldest first: ice blue through to orange. */
    private static final int[] BAND_COLORS = {0xFFBFE6FF, 0xFF7FB7FF, 0xFF9EC4FF, 0xFFC6E04A, APRICOT, 0xFFFD9500};

    /** Phrases picked out of the forecast's wording: the high, the low, the chance of rain, and the wind. */
    private static final java.util.regex.Pattern HIGH = java.util.regex.Pattern.compile(
            "(?<!AS )\\bHIGHS?\\b[^.,;]*?\\d+(\\s*TO\\s*\\d+)?"),
            LOW = java.util.regex.Pattern.compile("(?<!AS )\\bLOWS?\\b[^.,;]*?\\d+(\\s*TO\\s*\\d+)?"),
            CHANCE = java.util.regex.Pattern.compile(
                    "CHANCE OF PRECIPITATION IS \\d+%|\\d+ PERCENT CHANCE[A-Z ]*|NEW [A-Z ]*ACCUMULATION[^.]*"),
            WIND = java.util.regex.Pattern.compile(
                    "\\b(NORTH|SOUTH|EAST|WEST|CALM|LIGHT|VARIABLE|BREEZY|WINDY)[A-Z ]*\\bWINDS?\\b[^.]*");

    private static void tint(android.text.SpannableString s, java.util.regex.Pattern p, int color) {
        java.util.regex.Matcher m = p.matcher(s);
        while (m.find()) {
            s.setSpan(new android.text.style.ForegroundColorSpan(color), m.start(), m.end(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    /**
     * The local forecast: the next three periods, each with its icon and its name, apricot for a day and blue for a
     * night, then the Weather Service's wording with the high in apricot, the low in blue, the chance of rain in cyan and
     * the wind dimmed. It scrolls when it runs longer than the panel.
     */
    private void local(Canvas c, float t, float pageT) {
        Report r = report;
        if (r == null || r.periods.isEmpty()) {
            waiting(c, W / 2, 620);
            return;
        }
        if (localFill == null) {
            int n = Math.min(3, r.periods.size());
            localFill = new StaticLayout[n];
            localStroke = new StaticLayout[n];
            localPeriods = new Report.Period[n];
            TextPaint f = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            f.setTypeface(bold);
            f.setTextSize(42);
            f.setColor(0xFFFFFFFF);
            TextPaint s = new TextPaint(f);
            s.setStyle(Paint.Style.STROKE);
            s.setStrokeWidth(6);
            s.setStrokeJoin(Paint.Join.ROUND);
            s.setColor(0xFF000000);
            for (int i = 0; i < n; i++) {
                Report.Period p = r.periods.get(i);
                localPeriods[i] = p;
                String body = p.detail.toUpperCase(Locale.US);
                android.text.SpannableString sp = new android.text.SpannableString(body);
                tint(sp, WIND, 0xFFAFC6E6);
                tint(sp, HIGH, APRICOT);
                tint(sp, LOW, 0xFF7FB7FF);
                tint(sp, CHANCE, 0xFF5FE3FF);
                localFill[i] = layout(sp, f, 1500);
                localStroke[i] = layout(body, s, 1500);
            }
        }
        float total = 0;
        for (StaticLayout l : localFill) total += 70 + l.getHeight() + 40;
        float box = 600;
        float overflow = Math.max(0, total - 40 - box);
        // Hold, scroll through, hold.
        float progress = Math.max(0, Math.min(1, (pageT - 3f) / 14f));
        c.save();
        c.clipRect(110, 320, 1810, 920);
        float y = 330 - overflow * progress;
        for (int i = 0; i < localFill.length; i++) {
            Report.Period p = localPeriods[i];
            float in = ease(Math.max(0, Math.min(1, (pageT - i * 0.2f) / 0.5f))), dx = (1 - in) * 60;
            if (i > 0) {
                line.setStrokeWidth(2);
                line.setColor(0x26FFFFFF);
                c.drawLine(150, y - 22, 1770, y - 22, line);
            }
            icons.draw(c, p.sky, p.day, 196 + dx, y + 30, 70, t);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(heavy);
            text.setTextSize(46);
            text.setColor(p.day ? APRICOT : 0xFF9CC9FF);
            outlined(c, fit(p.name.toUpperCase(Locale.US), 1000), 250 + dx, y + 47, 6);
            // The period's own temperature and chance of rain at the right, for a glance.
            text.setTextAlign(Paint.Align.RIGHT);
            float rx = 1770 + dx;
            if (p.pop >= Pages.NOTABLE_POP) {
                text.setTypeface(bold);
                text.setTextSize(34);
                text.setColor(0xFF5FE3FF);
                String rain = "RAIN " + p.pop + "%";
                outlined(c, rain, rx, y + 45, 5);
                rx -= text.measureText(rain) + 36;
            }
            if (!Double.isNaN(p.tempF)) {
                text.setTypeface(heavy);
                text.setTextSize(40);
                text.setColor(p.day ? APRICOT : 0xFF7FB7FF);
                outlined(c, (p.day ? "HIGH " : "LOW ") + deg(p.tempF), rx, y + 46, 5);
            }
            text.setTextAlign(Paint.Align.LEFT);
            c.save();
            c.translate(250 + dx, y + 70);
            localStroke[i].draw(c);
            localFill[i].draw(c);
            c.restore();
            y += 70 + localFill[i].getHeight() + 40;
        }
        c.restore();
    }

    @SuppressWarnings("deprecation")
    private static StaticLayout layout(CharSequence s, TextPaint p, int width) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(8, 1f).build();
    }

    /** A card behind one day, sliding up into place. */
    private void dayCard(Canvas c, float cx, float colW, float top, float bottom) {
        rect.set(cx - colW / 2 + 10, top, cx + colW / 2 - 10, bottom);
        shade(new LinearGradient(0, top, 0, bottom, 0x40000000, 0x22000000, Shader.TileMode.CLAMP));
        c.drawRoundRect(rect, 14, 14, fill);
        fill.setShader(null);
        line.setStrokeWidth(2);
        line.setColor(0x1FFFFFFF);
        c.drawRoundRect(rect, 14, 14, line);
    }

    /** "54° / 32°": the high in apricot, the low in blue, either side of the middle. */
    private void hiLo(Canvas c, float cx, float y, double hi, double lo, float size) {
        text.setTypeface(heavy);
        text.setTextSize(size);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(APRICOT);
        outlined(c, deg(hi), cx - size * 0.3f, y, 6);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0x88FFFFFF);
        outlined(c, "/", cx, y, 5);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFF9CC9FF);
        outlined(c, Double.isNaN(lo) ? "--" : deg(lo), cx + size * 0.3f, y, 6);
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** A wind line for a forecast period: "SW 15 MPH", "CALM", or "" when the forecast gave none. */
    private String periodWind(Report.Period p) {
        if (Double.isNaN(p.windMph)) return "";
        if (p.windMph < 1) return "CALM";
        return (p.windDir + " " + Math.round(Units.speed(p.windMph, metric))).trim() + (metric ? " KM/H" : " MPH");
    }

    /** A rain drop and the chance, then the wind, centred as one line. */
    private void detailRow(Canvas c, float cx, float y, int pop, String wind) {
        text.setTypeface(bold);
        text.setTextSize(28);
        String rain = pop < 0 ? "--" : pop + "%";
        float drop = 20, gap = wind.isEmpty() ? 0 : 26;
        float total = drop + 8 + text.measureText(rain) + gap + (wind.isEmpty() ? 0 : text.measureText(wind));
        float x = cx - total / 2;
        fill.setShader(null);
        fill.setColor(pop >= 50 ? 0xFF4FA8FF : 0xFF9EC4FF);
        path.reset();
        path.moveTo(x + drop / 2, y - 28);
        path.lineTo(x + drop, y - 8);
        path.lineTo(x, y - 8);
        path.close();
        c.drawPath(path, fill);
        c.drawCircle(x + drop / 2, y - 7, drop / 2, fill);
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(0xFFFFFFFF);
        x += drop + 8;
        outlined(c, rain, x, y, 4);
        if (!wind.isEmpty()) {
            x += text.measureText(rain) + gap;
            text.setColor(0xFFBFD8FF);
            outlined(c, wind, x, y, 4);
        }
        text.setTextAlign(Paint.Align.CENTER);
    }

    /** The forecast's few words for a period, on up to two centred lines. */
    private void blurb(Canvas c, String s, float cx, float y, float width, float size, int color) {
        text.setTypeface(bold);
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(Paint.Align.CENTER);
        String[] ls = wrap(s.toUpperCase(Locale.US), width, 2);
        float step = size * 1.2f;
        float y0 = ls.length == 1 ? y + step / 2 : y;
        for (int k = 0; k < ls.length; k++) outlined(c, ls[k], cx, y0 + k * step, 4);
    }

    private void extended(Canvas c, float t, float pageT) {
        List<Report.Period[]> days = Pages.dayPairs(report, true, 5);
        if (days.isEmpty()) {
            waiting(c, W / 2, 620);
            return;
        }
        // One temperature scale for the whole week, so the range bars line up against each other.
        double lowest = Double.NaN, highest = Double.NaN;
        for (Report.Period[] d : days) {
            for (Report.Period p : d) {
                if (p == null || Double.isNaN(p.tempF)) continue;
                lowest = Double.isNaN(lowest) ? p.tempF : Math.min(lowest, p.tempF);
                highest = Double.isNaN(highest) ? p.tempF : Math.max(highest, p.tempF);
            }
        }
        float colW = 1680f / days.size(), top = 320, bottom = 900;
        for (int i = 0; i < days.size(); i++) {
            float appear = ease(Math.max(0, Math.min(1, (pageT - i * 0.15f) / 0.5f)));
            float cx = 120 + colW * i + colW / 2;
            float dy = (1 - appear) * 60;
            Report.Period d = days.get(i)[0], n = days.get(i)[1];
            dayCard(c, cx, colW, top + dy, bottom + dy);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(heavy);
            text.setTextSize(52);
            text.setColor(APRICOT);
            outlined(c, d.weekday.isEmpty() ? fit(d.name.toUpperCase(Locale.US), colW - 40) : d.weekday, cx, 390 + dy, 6);
            icons.draw(c, d.sky, true, cx, 478 + dy, 116, t);
            blurb(c, d.shortText, cx, 584 + dy, colW - 40, 30, 0xFFFFFFFF);
            if (n != null && !n.shortText.isEmpty()) {
                text.setTypeface(bold);
                text.setTextSize(24);
                text.setColor(0xFF9CC9FF);
                outlined(c, fit("NIGHT: " + n.shortText.toUpperCase(Locale.US), colW - 40), cx, 674 + dy, 4);
            }
            // The day's range on the week's scale: blue at the low end, warm at the high.
            double lo = n == null ? Double.NaN : n.tempF;
            float bw = colW - 90, bx = cx - bw / 2, by = 716 + dy;
            fill.setShader(null);
            fill.setColor(0x44000000);
            c.drawRoundRect(bx, by - 7, bx + bw, by + 7, 7, 7, fill);
            if (!Double.isNaN(d.tempF) && highest > lowest) {
                double from = Double.isNaN(lo) ? d.tempF : Math.min(lo, d.tempF);
                float l = bx + bw * (float) ((from - lowest) / (highest - lowest));
                float rr = bx + bw * (float) ((d.tempF - lowest) / (highest - lowest));
                if (rr - l < 14) l = Math.max(bx, rr - 14);
                shade(new LinearGradient(bx, 0, bx + bw, 0, 0xFF7FB7FF, 0xFFFFB347, Shader.TileMode.CLAMP));
                c.drawRoundRect(l, by - 7, rr, by + 7, 7, 7, fill);
                fill.setShader(null);
            }
            hiLo(c, cx, 790 + dy, d.tempF, lo, 50);
            int pop = Math.max(d.pop, n == null ? -1 : n.pop);
            detailRow(c, cx, 850 + dy, pop, periodWind(d));
            text.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void planner(Canvas c, float t, float pageT) {
        List<Report.Period[]> days = Pages.dayPairs(report, false, 5);
        if (days.isEmpty()) {
            waiting(c, W / 2, 620);
            return;
        }
        DayScore[] score = new DayScore[days.size()];
        int best = 0;
        for (int i = 0; i < days.size(); i++) {
            score[i] = DayScore.of(days.get(i)[0]);
            if (score[i].score > score[best].score) best = i;
        }
        float colW = 1680f / days.size(), top = 320, bottom = 876;
        for (int i = 0; i < days.size(); i++) {
            float appear = ease(Math.max(0, Math.min(1, (pageT - i * 0.15f) / 0.5f)));
            float cx = 120 + colW * i + colW / 2;
            float dy = (1 - appear) * 60;
            Report.Period d = days.get(i)[0], n = days.get(i)[1];
            int sc = score[i].score, gc = gradeColor(sc);
            dayCard(c, cx, colW, top + dy, bottom + dy);
            text.setTextAlign(Paint.Align.CENTER);
            // The best day gets a ribbon and an outline in its grade's colour.
            if (i == best) {
                rect.set(cx - colW / 2 + 10, top + dy, cx + colW / 2 - 10, top + 36 + dy);
                fill.setShader(null);
                fill.setColor(0xFF1C9E4B);
                c.drawRoundRect(rect, 14, 14, fill);
                c.drawRect(rect.left, rect.bottom - 14, rect.right, rect.bottom, fill);
                line.setStrokeWidth(3);
                line.setColor(0xFF1C9E4B);
                rect.set(cx - colW / 2 + 10, top + dy, cx + colW / 2 - 10, bottom + dy);
                c.drawRoundRect(rect, 14, 14, line);
                text.setTypeface(heavy);
                text.setTextSize(26);
                text.setColor(0xFFFFFFFF);
                outlined(c, "★ BEST DAY", cx, top + 28 + dy, 4);
            }
            text.setTypeface(heavy);
            text.setTextSize(44);
            text.setColor(APRICOT);
            outlined(c, d.weekday.isEmpty() ? fit(d.name.toUpperCase(Locale.US), colW - 40) : d.weekday, cx, 402 + dy, 6);
            text.setTextSize(38);
            text.setColor(gc);
            outlined(c, fit(score[i].grade(), colW - 40), cx, 448 + dy, 5);
            // The score meter, with ticks where FAIR, GOOD and EXCELLENT begin.
            float mw = colW - 70;
            fill.setShader(null);
            fill.setColor(0x44000000);
            c.drawRoundRect(cx - mw / 2, 462 + dy, cx + mw / 2, 480 + dy, 9, 9, fill);
            fill.setColor(gc);
            c.drawRoundRect(cx - mw / 2, 462 + dy, cx - mw / 2 + mw * sc / 100f * appear, 480 + dy, 9, 9, fill);
            line.setColor(0xAAFFFFFF);
            line.setStrokeWidth(3);
            for (int g : new int[] {DayScore.FAIR, DayScore.GOOD, DayScore.EXCELLENT}) {
                float gx = cx - mw / 2 + mw * g / 100f;
                c.drawLine(gx, 456 + dy, gx, 486 + dy, line);
            }
            text.setTypeface(bold);
            text.setTextSize(24);
            text.setColor(0xFFBFD8FF);
            outlined(c, "SCORE " + sc + " / 100", cx, 514 + dy, 4);
            icons.draw(c, d.sky, true, cx, 580 + dy, 84, t);
            blurb(c, d.shortText, cx, 664 + dy, colW - 40, 28, 0xFFFFFFFF);
            hiLo(c, cx, 770 + dy, d.tempF, n == null ? Double.NaN : n.tempF, 42);
            detailRow(c, cx, 832 + dy, d.pop, periodWind(d));
            text.setTextAlign(Paint.Align.LEFT);
        }
        legend(c, pageT, 914);
    }

    /** The grading scale under the planner's cards: a dot in each grade's colour and where it starts. */
    private void legend(Canvas c, float pageT, float y) {
        String[] label = {"EXCELLENT 85+", "GOOD 70-84", "FAIR 50-69", "POOR UNDER 50"};
        int[] at = {DayScore.EXCELLENT, DayScore.GOOD, DayScore.FAIR, 0};
        text.setTypeface(bold);
        text.setTextSize(26);
        text.setTextAlign(Paint.Align.LEFT);
        float gap = 50, total = 0;
        for (String s : label) total += 26 + text.measureText(s);
        total += gap * (label.length - 1);
        float x = W / 2f - total / 2;
        int alpha = (int) (255 * Math.max(0, Math.min(1, (pageT - 0.8f) / 0.5f)));
        for (int k = 0; k < label.length; k++) {
            fill.setShader(null);
            fill.setColor(gradeColor(at[k]));
            fill.setAlpha(alpha);
            c.drawCircle(x + 9, y - 9, 9, fill);
            fill.setAlpha(255);
            text.setColor(0xFFBFD8FF);
            text.setAlpha(alpha);
            c.drawText(label[k], x + 26, y, text);
            text.setAlpha(255);
            x += 26 + text.measureText(label[k]) + gap;
        }
    }

    private static int gradeColor(int s) {
        return s >= DayScore.EXCELLENT ? 0xFF55C933 : s >= DayScore.GOOD ? 0xFFC6E04A
                : s >= DayScore.FAIR ? 0xFFFD9500 : 0xFFFD4A4A;
    }

    private void hourly(Canvas c, float t, float pageT) {
        Report r = report;
        if (r == null || r.hours.size() < 2) {
            waiting(c, W / 2, 620);
            return;
        }
        int n = r.hours.size();
        double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
        for (Report.Hour h : r.hours) {
            if (Double.isNaN(h.tempF)) continue;
            lo = Math.min(lo, h.tempF);
            hi = Math.max(hi, h.tempF);
        }
        if (hi - lo < 6) {
            double mid = (hi + lo) / 2;
            hi = mid + 3;
            lo = mid - 3;
        }
        float left = 200, right = 1720, top = 420, bottom = 690;
        line.setColor(0x33FFFFFF);
        line.setStrokeWidth(2);
        for (int g = 0; g <= 3; g++) {
            float y = top + (bottom - top) * g / 3f;
            c.drawLine(left - 40, y, right + 40, y, line);
        }
        float reveal = Math.min(1f, pageT / 2f);
        int shown = Math.max(1, (int) Math.ceil(n * reveal));
        float[] xs = new float[n], ys = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = left + (right - left) * i / (n - 1f);
            double v = Double.isNaN(r.hours.get(i).tempF) ? lo : r.hours.get(i).tempF;
            ys[i] = (float) (bottom - (v - lo) / (hi - lo) * (bottom - top));
        }
        path.reset();
        path.moveTo(xs[0], bottom + 20);
        for (int i = 0; i < shown; i++) path.lineTo(xs[i], ys[i]);
        path.lineTo(xs[shown - 1], bottom + 20);
        path.close();
        shade(new LinearGradient(0, top, 0, bottom + 20, 0x6688D0FF, 0x0088D0FF, Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        path.reset();
        path.moveTo(xs[0], ys[0]);
        for (int i = 1; i < shown; i++) path.lineTo(xs[i], ys[i]);
        line.setColor(0xFF000000);
        line.setStrokeWidth(14);
        c.drawPath(path, line);
        line.setColor(APRICOT);
        line.setStrokeWidth(8);
        c.drawPath(path, line);
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < shown; i++) {
            Report.Hour h = r.hours.get(i);
            fill.setColor(0xFF000000);
            c.drawCircle(xs[i], ys[i], 14, fill);
            fill.setColor(0xFFFFFFFF);
            c.drawCircle(xs[i], ys[i], 9, fill);
            text.setTypeface(heavy);
            text.setTextSize(40);
            text.setColor(0xFFFFFFFF);
            outlined(c, num(h.tempF), xs[i], ys[i] - 30, 5);
            text.setTypeface(bold);
            text.setTextSize(36);
            text.setColor(0xFFBFD8FF);
            outlined(c, Units.hour(h.label, clock24), xs[i], 760, 4);
            if (i % 2 == 0) icons.draw(c, h.sky, h.day, xs[i], 840, 100, t);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void precip(Canvas c, float t, float pageT) {
        Report r = report;
        if (r == null || r.hours.size() < 2) {
            waiting(c, W / 2, 620);
            return;
        }
        int n = r.hours.size();
        float left = 230, right = 1720, top = 420, bottom = 712;
        line.setColor(0x33FFFFFF);
        line.setStrokeWidth(2);
        text.setTypeface(bold);
        text.setTextSize(30);
        text.setColor(0xFF9FC0F5);
        text.setTextAlign(Paint.Align.RIGHT);
        for (int g = 0; g <= 4; g++) {
            float y = top + (bottom - top) * g / 4f;
            c.drawLine(left - 12, y, right + 20, y, line);
            outlined(c, (100 - g * 25) + "%", left - 28, y + 10, 3);
        }
        text.setTextAlign(Paint.Align.LEFT);

        float reveal = Math.min(1f, pageT / 2f);
        int shown = Math.max(1, (int) Math.ceil(n * reveal));
        float slot = (right - left) / n;
        float barW = slot * 0.52f;
        int peak = -1, peakAt = 0;
        for (int i = 0; i < n; i++) {
            int p = Math.max(0, r.hours.get(i).pop);
            if (p > peak) { peak = p; peakAt = i; }
        }
        for (int i = 0; i < shown; i++) {
            Report.Hour h = r.hours.get(i);
            int p = Math.max(0, h.pop);
            float cx = left + slot * i + slot / 2;
            float bt = bottom - (bottom - top) * (p / 100f);
            boolean snow = h.sky == Report.Sky.SNOW;
            // The empty track behind the bar.
            fill.setShader(null);
            fill.setColor(0x22000000);
            c.drawRoundRect(cx - barW / 2, top, cx + barW / 2, bottom, 8, 8, fill);
            if (p > 0) {
                rect.set(cx - barW / 2, bt, cx + barW / 2, bottom);
                shade(new LinearGradient(0, bt, 0, bottom, snow ? 0xFFEAF6FF : 0xFF86D2FF,
                        snow ? 0xFFBFE6FF : 0xFF1E78E6, Shader.TileMode.CLAMP));
                c.drawRoundRect(rect, 8, 8, fill);
                fill.setShader(null);
                line.setColor(0xFF0A1440);
                line.setStrokeWidth(3);
                c.drawRoundRect(rect, 8, 8, line);
            }
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(heavy);
            text.setTextSize(36);
            text.setColor(p >= 50 ? 0xFFFFFFFF : 0xFFBFD8FF);
            outlined(c, p + "%", cx, bt - 16, 4);
            text.setTypeface(bold);
            text.setTextSize(34);
            text.setColor(0xFFBFD8FF);
            outlined(c, Units.hour(h.label, clock24), cx, bottom + 48, 4);
            if (i % 2 == 0) icons.draw(c, h.sky, h.day, cx, 832, 72, t);
            text.setTextAlign(Paint.Align.LEFT);
        }
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(heavy);
        text.setTextSize(44);
        if (peak <= 0) {
            text.setColor(0xFF9CE08C);
            outlined(c, "NO PRECIPITATION EXPECTED IN THE NEXT 12 HOURS", W / 2, 912, 5);
        } else {
            text.setColor(APRICOT);
            String word = r.hours.get(peakAt).sky == Report.Sky.SNOW ? "SNOW" : "RAIN";
            outlined(c, "PEAK " + word + " CHANCE " + peak + "% AT " + Units.hour(r.hours.get(peakAt).label, clock24), W / 2, 912, 5);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void radarPage(Canvas c) {
        Radar d = radar;
        if (d == null) {
            waiting(c, W / 2, 620);
            return;
        }
        Bitmap frame = d.frameAt(SystemClock.uptimeMillis() - pageAt);
        float h = 600, w = h * frame.getWidth() / frame.getHeight();
        float left = 130, top = 315;
        rect.set(left, top, left + w, top + h);
        fill.setColor(0xFF000000);
        fill.setFilterBitmap(true);
        c.drawBitmap(frame, null, rect, fill);
        float cx = left + w / 2, cy = top + h / 2;
        c.save();
        c.clipRect(rect);
        // Range rings: in round miles on the composite, whose scale is known; evenly spaced on the NWS loop.
        double deg = d.source.equals(Radar.NWS) ? Double.NaN : Mesonet.rangeDeg(d.label);
        float pxPerMile = Double.isNaN(deg) ? 0 : (float) (h / (deg * Mesonet.MI_PER_DEG));
        int ringMi = pxPerMile > 0 ? Mesonet.ringMiles(h / 2 / pxPerMile) : 0;
        line.setStrokeWidth(2);
        line.setColor(0x4477FFAA);
        for (int k = 1; k <= 4; k++) {
            float rr = ringMi > 0 ? ringMi * k * pxPerMile : h * 0.16f * k;
            if (ringMi == 0 && k == 4) break;
            c.drawCircle(cx, cy, rr, line);
        }
        float angle = ((SystemClock.uptimeMillis() - pageAt) / 1000f * 72f) % 360f;
        c.save();
        c.rotate(angle, cx, cy);
        fill.setColor(0xFF000000);
        fill.setShader(new SweepGradient(cx, cy, new int[] {0x0000FF88, 0x0000FF88, 0x5500FF88},
                new float[] {0, 0.82f, 1}));
        c.drawCircle(cx, cy, h, fill);
        fill.setShader(null);
        line.setColor(0xCC9DFFC8);
        line.setStrokeWidth(3);
        c.drawLine(cx, cy, cx + h, cy, line);
        c.restore();
        if (ringMi > 0) {
            text.setTypeface(bold);
            text.setTextSize(22);
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(0xCC9DFFC8);
            for (int k = 1; k <= 4; k++) {
                float rr = ringMi * k * pxPerMile;
                float lx = cx + rr * 0.7071f + 6, ly = cy - rr * 0.7071f - 6;
                if (ly > top + 24 && lx < left + w - 60) outlined(c, ringMi * k + " MI", lx, ly, 3);
            }
        }
        placeMarker(c, cx, cy, (SystemClock.uptimeMillis() - pageAt) / 1000f);
        c.restore();
        // Scan lines over the map, as on a 1994 monitor.
        line.setStrokeWidth(1);
        line.setColor(0x26000000);
        for (float y = top; y < top + h; y += 4) c.drawLine(left, y, left + w, y, line);
        line.setStrokeWidth(6);
        line.setColor(0xFF9EC4FF);
        c.drawRect(left - 3, top - 3, left + w + 3, top + h + 3, line);

        float x = left + w + 70;
        text.setTypeface(heavy);
        text.setTextSize(64);
        text.setColor(0xFFFFFFFF);
        outlined(c, "DOPPLER", x, 420, 7);
        outlined(c, fit(d.source.equals(Radar.NWS) ? "RADAR " + d.label : "COMPOSITE", 1790 - x), x, 495, 7);
        text.setTypeface(bold);
        text.setTextSize(40);
        text.setColor(APRICOT);
        outlined(c, "UPDATED " + updated.format(new Date(d.newest())).toUpperCase(Locale.US), x, 570, 5);
        // A precipitation key, light to heavy.
        int[] colors = {0xFF04E9E7, 0xFF019FF4, 0xFF02FD02, 0xFF01C501, 0xFFFDF802, 0xFFFD9500, 0xFFFD0000, 0xFFBC0000};
        float kw = Math.min(110, (1790 - x) / colors.length);
        for (int i = 0; i < colors.length; i++) {
            fill.setColor(colors[i]);
            c.drawRect(x + i * kw, 640, x + (i + 1) * kw - 6, 690, fill);
        }
        text.setTextSize(34);
        text.setColor(0xFFFFFFFF);
        outlined(c, "LIGHT", x, 740, 4);
        text.setTextAlign(Paint.Align.RIGHT);
        outlined(c, "HEAVY", x + colors.length * kw - 6, 740, 4);
        text.setTextAlign(Paint.Align.LEFT);

        // A timeline of the loop: the oldest frame's time sweeping to NOW, with the frame on screen marked and timed.
        int count = d.count();
        int idx = d.frameIndexAt(SystemClock.uptimeMillis() - pageAt);
        float tlLeft = x, tlRight = 1790, tlY = 806;
        line.setColor(0x55FFFFFF);
        line.setStrokeWidth(4);
        c.drawLine(tlLeft, tlY, tlRight, tlY, line);
        for (int i = 0; i < count; i++) {
            float fx = tlLeft + (tlRight - tlLeft) * i / (count - 1f);
            boolean on = i <= idx;
            line.setColor(on ? APRICOT : 0x55FFFFFF);
            line.setStrokeWidth(on ? 6 : 4);
            c.drawLine(fx, tlY - 10, fx, tlY + 10, line);
        }
        float mx = tlLeft + (tlRight - tlLeft) * idx / (count - 1f);
        long frameMs = d.times[idx];
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(heavy);
        text.setTextSize(42);
        text.setColor(0xFFFFFFFF);
        String at = updated.format(new Date(frameMs)).toUpperCase(Locale.US);
        float half = text.measureText(at) / 2;
        outlined(c, at, Math.max(tlLeft + half, Math.min(tlRight - half, mx)), tlY - 26, 5);
        fill.setShader(null);
        fill.setColor(0xFF000000);
        c.drawCircle(mx, tlY, 14, fill);
        fill.setColor(APRICOT);
        c.drawCircle(mx, tlY, 9, fill);
        text.setTypeface(bold);
        text.setTextSize(28);
        text.setColor(0xFFBFD8FF);
        text.setTextAlign(Paint.Align.LEFT);
        outlined(c, updated.format(new Date(d.times[0])).toUpperCase(Locale.US), tlLeft, tlY + 46, 3);
        text.setTextAlign(Paint.Align.RIGHT);
        outlined(c, "NOW", tlRight, tlY + 46, 3);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(26);
        text.setColor(0xFFBFD8FF);
        String[] src = wrap("SOURCE: " + d.source, 1790 - x, 2);
        for (int k = 0; k < src.length; k++) outlined(c, src[k], x, 896 + k * 30, 4);
    }

    /** The place on the radar: a pulsing ring, an apricot pin and its name on a dark tag. */
    private void placeMarker(Canvas c, float cx, float cy, float t) {
        float pulse = (t % 1.6f) / 1.6f;
        line.setStrokeWidth(3);
        line.setColor(((int) (200 * (1 - pulse)) << 24) | 0xFFD84D);
        c.drawCircle(cx, cy, 10 + 34 * pulse, line);
        fill.setShader(null);
        fill.setColor(0xFF000000);
        c.drawCircle(cx, cy, 11, fill);
        fill.setColor(APRICOT);
        c.drawCircle(cx, cy, 8, fill);
        Report r = report;
        if (r == null || r.place.isEmpty()) return;
        int comma = r.place.indexOf(',');
        String name = (comma > 0 ? r.place.substring(0, comma) : r.place).toUpperCase(Locale.US);
        text.setTypeface(heavy);
        text.setTextSize(30);
        text.setTextAlign(Paint.Align.LEFT);
        float tw = text.measureText(name);
        rect.set(cx + 18, cy - 50, cx + 18 + tw + 24, cy - 12);
        fill.setColor(0xCC05101E);
        c.drawRoundRect(rect, 8, 8, fill);
        line.setStrokeWidth(2);
        line.setColor(APRICOT);
        c.drawRoundRect(rect, 8, 8, line);
        text.setColor(APRICOT);
        c.drawText(name, cx + 30, cy - 20, text);
    }

    /** Alerts from the state's list that name the city and are not already among the place's own. */
    private List<String> nearby() {
        List<String> out = new ArrayList<>();
        for (String a : alerts.regional) {
            boolean dup = false;
            for (Alerts.Alert l : alerts.local) dup |= a.startsWith(l.event.toUpperCase(Locale.US) + ":");
            if (!dup) out.add(a);
        }
        return out;
    }

    /**
     * One alert at a time, worst first, up to three in turn: its name, when it ends, what is happening and what to do.
     * With only alerts nearby, their lines instead.
     */
    private void alertPage(Canvas c, float t, float pageT) {
        // A slow red throb behind the text.
        float throb = 0.5f + 0.5f * (float) Math.sin(t * 3);
        rect.set(92, 302, 1828, 928);
        fill.setShader(null);
        fill.setColor(((int) (40 + throb * 40) << 24) | 0xFF0000);
        c.drawRoundRect(rect, 12, 12, fill);
        List<String> near = nearby();
        int n = Math.min(3, alerts.local.size());
        if (cut == null && n == 0) {
            text.setTypeface(heavy);
            text.setTextSize(54);
            text.setColor(0xFFFFFFFF);
            float y = 400;
            for (int i = 0; i < near.size() && y < 780; i++) {
                for (String l : wrap(near.get(i), 1600, 2)) {
                    outlined(c, l, 150, y, 7);
                    y += 66;
                }
                y += 20;
            }
            alertFoot(c, "NEARBY, NOT FOR YOUR EXACT SPOT  •  NATIONAL WEATHER SERVICE", "");
            return;
        }
        int at = cut != null ? 0 : (int) (pageT * 1000 / ALERT_EACH_MS) % n;
        Alerts.Alert a = cut != null ? cut : alerts.local.get(at);
        text.setTypeface(heavy);
        text.setTextSize(80);
        text.setColor(0xFFFFFFFF);
        outlined(c, fit(a.event.toUpperCase(Locale.US), 1620), 150, 396, 8);
        text.setTypeface(bold);
        text.setTextSize(46);
        text.setColor(ZAP);
        outlined(c, a.ends > 0 ? "UNTIL " + until(a) : "UNTIL FURTHER NOTICE", 150, 460, 5);
        String advice = a.advice();
        // As large as lets every word fit, for reading from the sofa; at the smallest size a long text is cut.
        float size = 56;
        text.setTypeface(bold);
        for (; size > 41; size -= 5) {
            text.setTextSize(size);
            int n1 = wrap(a.what(), 1610, 99).length, n2 = advice.isEmpty() ? 0 : wrap(advice, 1610, 99).length;
            if ((n1 + n2) * size * 1.17f <= 285) break;
        }
        float y = alertText(c, "WHAT'S HAPPENING", a.what(), 530, advice.isEmpty() ? 6 : 3, size);
        if (!advice.isEmpty()) alertText(c, "WHAT TO DO", advice, y + 22, 3, size);
        StringBuilder also = new StringBuilder();
        for (Alerts.Alert o : alerts.local) {
            if (o != a && !(cut != null && o.key.equals(cut.key))) {
                also.append(also.length() == 0 ? "ALSO: " : ", ").append(o.event.toUpperCase(Locale.US));
            }
        }
        alertFoot(c, also.length() > 0 ? also.toString() : a.test ? "THIS IS ONLY A TEST" : "FROM THE NATIONAL WEATHER SERVICE",
                cut == null && n > 1 ? (at + 1) + " OF " + n : "");
    }

    /** A heading and up to {@code lines} lines under it, starting at y; returns the baseline after the last. */
    private float alertText(Canvas c, String head, String body, float y, int lines, float size) {
        text.setTypeface(heavy);
        text.setTextSize(30);
        text.setColor(APRICOT);
        outlined(c, head, 150, y, 4);
        text.setTypeface(bold);
        text.setTextSize(size);
        text.setColor(0xFFFFFFFF);
        for (String l : wrap(body.replace("...", ", "), 1610, lines)) {
            y += size * 1.17f;
            outlined(c, l, 150, y, 5);
        }
        return y + 32;
    }

    private void alertFoot(Canvas c, String left, String right) {
        text.setTypeface(bold);
        text.setTextSize(32);
        text.setColor(0xFFBFD8FF);
        outlined(c, fit(left, 1400), 150, 908, 4);
        text.setTextAlign(Paint.Align.RIGHT);
        outlined(c, right, 1770, 908, 4);
        text.setTextAlign(Paint.Align.LEFT);
    }

    /** The towns around: a row each with its sky, its reading, its wind, and how far away it is and which way. */
    private void region(Canvas c, float t, float pageT) {
        float[] cols = {150, 930, 1190, 1460, 1770};
        text.setTypeface(bold);
        text.setTextSize(28);
        text.setColor(APRICOT);
        outlined(c, "TOWN", cols[0], 360, 4);
        text.setTextAlign(Paint.Align.CENTER);
        outlined(c, "TEMP", cols[1], 360, 4);
        text.setTextAlign(Paint.Align.LEFT);
        outlined(c, "SKY", cols[2] - 110, 360, 4);
        text.setTextAlign(Paint.Align.RIGHT);
        outlined(c, "WIND", cols[4], 360, 4);
        float h = 540f / Math.max(5, towns.size());
        for (int i = 0; i < towns.size(); i++) {
            Report.Town town = towns.get(i);
            float a = ease(clamp01((pageT - i * 0.12f) / 0.45f)), y = 374 + i * h, mid = y + h / 2, dx = (1 - a) * 120;
            fill.setShader(null);
            fill.setColor(i % 2 == 0 ? 0x33000000 : 0x14FFFFFF);
            c.drawRoundRect(112, y + 3, 1808, y + h - 3, 10, 10, fill);
            if (a <= 0) continue;
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(heavy);
            text.setTextSize(46);
            text.setColor(0xFFFFFFFF);
            outlined(c, fit(town.name.toUpperCase(Locale.US), 660), cols[0] + dx, mid + 4, 6);
            text.setTypeface(bold);
            text.setTextSize(27);
            text.setColor(0xFF9CC9FF);
            outlined(c, Units.distance(town.miles, metric) + " " + town.way, cols[0] + dx, mid + 36, 4);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTypeface(heavy);
            text.setTextSize(58);
            text.setColor(BAND_COLORS[Outfit.band(town.now.tempF)]);
            outlined(c, deg(town.now.tempF), cols[1] + dx, mid + 20, 7);
            icons.draw(c, town.now.sky, town.now.day, cols[2] - 70 + dx, mid, Math.min(84, h - 10), t);
            text.setTextAlign(Paint.Align.LEFT);
            text.setTypeface(bold);
            text.setTextSize(36);
            text.setColor(0xFFFFFFFF);
            outlined(c, fit(town.now.condition.toUpperCase(Locale.US), 330), cols[2] + dx, mid + 13, 5);
            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(0xFFBFD8FF);
            outlined(c, windText(town.now), cols[4] + dx, mid + 13, 5);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    // ---- holidays and songs ----

    private static final int[] BULBS = {0xFFFF3B3B, 0xFF39D353, 0xFFFFD23B, 0xFF3B9BFF, 0xFFFF5FD0};

    /** A string along the top of the panel, hung with what the day calls for. */
    private void garland(Canvas c, Holiday h, float t) {
        int swags = 11, per = 3;
        float l = 88, w = (1832 - l) / swags, y0 = 288, dip = 17;
        line.setShader(null);
        line.setColor(h == Holiday.CHRISTMAS || h == Holiday.WINTER ? 0xFF1E6B34 : 0xFFE8E0F0);
        line.setStrokeWidth(4);
        for (int i = 0; i < swags; i++) {
            path.reset();
            path.moveTo(l + i * w, y0);
            path.quadTo(l + (i + 0.5f) * w, y0 + dip * 2, l + (i + 1) * w, y0);
            c.drawPath(path, line);
        }
        for (int i = 0; i < swags * per; i++) {
            float u = (i % per + 0.5f) / per, x = l + (i / per + u) * w, y = y0 + dip * 4 * u * (1 - u);
            c.save();
            c.translate(x, y);
            c.rotate((float) Math.sin(t * 1.7 + i) * 7);
            charm(c, h, i, t);
            c.restore();
        }
    }

    /** One thing hanging on the garland, from the string at (0, 0) down. */
    private void charm(Canvas c, Holiday h, int i, float t) {
        fill.setShader(null);
        switch (h) {
            case CHRISTMAS:
            case WINTER: {
                boolean lit = ((int) (t * 1.6f) + i) % 3 != 0;
                int col = BULBS[i % BULBS.length];
                if (lit) {
                    fill.setColor(col & 0x00FFFFFF | 0x44000000);
                    c.drawCircle(0, 15, 20, fill);
                }
                fill.setColor(0xFF2A2A2A);
                c.drawRect(-4, 0, 4, 7, fill);
                fill.setColor(lit ? col : mix(col, 0xFF101010, 0.6f));
                c.drawOval(-8, 5, 8, 27, fill);
                break;
            }
            case VALENTINE:
                heart(0, 6, 11);
                fill.setColor(i % 2 == 0 ? 0xFFFF3B6B : 0xFFFF9CC4);
                c.drawPath(path, fill);
                break;
            case ST_PATRICK:
                fill.setColor(0xFF2FC45A);
                for (int k = 0; k < 3; k++) {
                    double a = -Math.PI / 2 + k * Math.PI * 2 / 3;
                    c.drawCircle((float) Math.cos(a) * 7, 13 + (float) Math.sin(a) * 7, 7.5f, fill);
                }
                c.drawRect(-1.5f, 14, 1.5f, 30, fill);
                break;
            case HALLOWEEN:
                fill.setColor(0xFF3E8B2E);
                c.drawRect(-2, 0, 2, 7, fill);
                fill.setColor(0xFFFF8A1F);
                c.drawOval(-14, 5, 14, 28, fill);
                fill.setColor(0xFF2A1200);
                c.drawCircle(-5, 14, 2.6f, fill);
                c.drawCircle(5, 14, 2.6f, fill);
                c.drawRect(-6, 20, 6, 23, fill);
                break;
            case THANKSGIVING:
                path.reset();
                path.moveTo(0, 0);
                path.quadTo(14, 10, 0, 30);
                path.quadTo(-14, 10, 0, 0);
                fill.setColor(new int[] {0xFFE07A1F, 0xFFB23A1E, 0xFFE8B02A}[i % 3]);
                c.drawPath(path, fill);
                break;
            default: {
                // Stars: red, white and blue in July, gold and silver at New Year.
                int[] cols = h == Holiday.JULY_4 ? new int[] {0xFFFF4040, 0xFFFFFFFF, 0xFF4C8DFF}
                        : new int[] {0xFFFFD94A, 0xFFF4F4FF, 0xFFFFD94A};
                path.reset();
                for (int k = 0; k < 10; k++) {
                    double a = -Math.PI / 2 + k * Math.PI / 5;
                    float r = k % 2 == 0 ? 14 : 6;
                    if (k == 0) path.moveTo((float) Math.cos(a) * r, 14 + (float) Math.sin(a) * r);
                    else path.lineTo((float) Math.cos(a) * r, 14 + (float) Math.sin(a) * r);
                }
                path.close();
                fill.setColor(cols[i % 3]);
                c.drawPath(path, fill);
                break;
            }
        }
    }

    /** Sets {@link #path} to a heart whose dip is at (x, y), r across each lobe. */
    private void heart(float x, float y, float r) {
        path.reset();
        path.moveTo(x, y + r * 0.4f);
        path.cubicTo(x - r * 0.6f, y - r * 0.7f, x - r * 1.7f, y + r * 0.2f, x, y + r * 1.9f);
        path.cubicTo(x + r * 1.7f, y + r * 0.2f, x + r * 0.6f, y - r * 0.7f, x, y + r * 0.4f);
        path.close();
    }

    private static final long SONG_MS = 7000;

    /** The song's title under the clock's left for a few seconds when a new one starts, as a music channel would. */
    private void songTitle(Canvas c, long now) {
        String playing = host.song();
        if (!playing.equals(song)) {
            song = playing;
            songAt = now;
        }
        long age = now - songAt;
        if (song.isEmpty() || age > SONG_MS || !prefs.titles()) return;
        float k = ease(clamp01(Math.min(age, SONG_MS - age) / 450f));
        c.save();
        c.clipRect(690, 100, 1390, 190);
        c.translate((1 - k) * -720, 0);
        text.setTypeface(bold);
        text.setTextSize(24);
        String name = song.toUpperCase(Locale.US);
        text.setTypeface(heavy);
        text.setTextSize(36);
        float w = Math.max(200, text.measureText(name));
        tagBar(c, 720, 108, 800 + w, 180);
        // A note.
        fill.setColor(ZAP);
        c.drawOval(740, 152, 758, 166, fill);
        c.drawRect(754, 122, 758, 160, fill);
        c.drawRect(754, 122, 772, 129, fill);
        text.setColor(0xFFFFFFFF);
        c.drawText(name, 788, 168, text);
        text.setTypeface(bold);
        text.setTextSize(22);
        text.setColor(SKY);
        c.drawText("NOW PLAYING", 788, 133, text);
        c.restore();
    }

    private static final String[] PHASES = {"NEW MOON", "FIRST QUARTER", "FULL MOON", "LAST QUARTER"};

    /**
     * The sun's road across today's sky on the left, with first light, sunrise, solar noon, sunset and last light, and
     * how much the day has grown or shrunk since yesterday; tonight's moon on the right, with the next four phases.
     */
    private void almanac(Canvas c, float t) {
        Report r = report;
        if (r == null) return;
        long now = System.currentTimeMillis();
        // The sun keeps the place's own time, not the TV's.
        java.util.TimeZone zone = r.zone();
        long[] sun = Almanac.sun(r.lat, r.lon, now, zone);
        sunPath(c, sun, Almanac.twilight(r.lat, r.lon, now, zone), now, t);
        text.setTextAlign(Paint.Align.CENTER);
        if (sun != null) {
            long len = (sun[1] - sun[0]) / 60000;
            text.setTypeface(heavy);
            text.setTextSize(40);
            text.setColor(APRICOT);
            outlined(c, "DAYLIGHT " + (len / 60) + " HR " + (len % 60) + " MIN", 530, 872, 5);
            long[] y = Almanac.sun(r.lat, r.lon, now - 86400000L, zone);
            if (y != null) {
                long d = Math.round(((sun[1] - sun[0]) - (y[1] - y[0])) / 1000.0), m = Math.abs(d) / 60;
                String change = d == 0 ? "THE SAME AS YESTERDAY"
                        : (m > 0 ? m + " MIN " : "") + Math.abs(d) % 60 + " SEC "
                                + (d > 0 ? "LONGER" : "SHORTER") + " THAN YESTERDAY";
                text.setTypeface(bold);
                text.setTextSize(26);
                text.setColor(0xFFBFD8FF);
                outlined(c, change, 530, 914, 4);
            }
        }
        line.setStrokeWidth(2);
        line.setColor(0x22FFFFFF);
        c.drawLine(975, 330, 975, 900, line);
        // The moon, as it looks tonight.
        double age = Almanac.moonAge(now);
        moon(c, 1150, 500, 115, age);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(heavy);
        text.setTextSize(48);
        text.setColor(0xFFFFFFFF);
        outlined(c, fit(Almanac.phaseName(age), 500), 1310, 462, 6);
        text.setTypeface(bold);
        text.setTextSize(34);
        text.setColor(0xFFBFD8FF);
        outlined(c, Math.round(Almanac.illumination(age) * 100) + "% ILLUMINATED", 1310, 514, 5);
        text.setTextSize(28);
        text.setColor(0xFF9CC9FF);
        outlined(c, "MOON AGE " + Math.round(age) + " DAYS", 1310, 560, 4);
        // The next four phases, soonest first.
        long[] when = new long[4];
        Integer[] order = {0, 1, 2, 3};
        for (int q = 0; q < 4; q++) when[q] = Almanac.nextPhase(now, q);
        java.util.Arrays.sort(order, (p, q) -> Long.compare(when[p], when[q]));
        SimpleDateFormat md = new SimpleDateFormat("MMM d", Locale.US);
        text.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 4; i++) {
            int q = order[i];
            float x = 1100 + i * 200;
            moon(c, x, 762, 32, q * 29.530588853 / 4);
            text.setTypeface(bold);
            text.setTextSize(22);
            text.setColor(0xFFBFD8FF);
            outlined(c, fit(PHASES[q], 190), x, 832, 4);
            text.setTypeface(heavy);
            text.setTextSize(34);
            text.setColor(APRICOT);
            outlined(c, md.format(new Date(when[q])).toUpperCase(Locale.US), x, 876, 5);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    private String clock(long ms) {
        SimpleDateFormat f = new SimpleDateFormat(updated.toPattern(), Locale.US);
        if (report != null) f.setTimeZone(report.zone());
        return f.format(new Date(ms)).toUpperCase(Locale.US);
    }

    /**
     * Today's sun path: a half oval from sunrise at the left to sunset at the right, noon at the top, apricot as far as
     * the sun has come, and the sun where it is now; at night it waits half under the horizon at one end.
     */
    private void sunPath(Canvas c, long[] sun, long[] tw, long now, float t) {
        float x0 = 230, x1 = 830, hy = 650, top = 420;
        float cx = (x0 + x1) / 2, rx = (x1 - x0) / 2, ry = hy - top;
        text.setTextAlign(Paint.Align.CENTER);
        line.setStrokeWidth(4);
        line.setColor(0x66FFFFFF);
        c.drawLine(x0 - 110, hy, x1 + 110, hy, line);
        rect.set(x0, top, x1, hy + ry);
        limb.setStrokeWidth(5);
        limb.setColor(0x44FFFFFF);
        c.drawArc(rect, 180, 180, false, limb);
        if (sun == null) {
            text.setTypeface(bold);
            text.setTextSize(34);
            text.setColor(0xFFBFD8FF);
            outlined(c, "NO SUNRISE OR SUNSET TODAY", cx, hy - 90, 5);
            return;
        }
        double f = (now - sun[0]) / (double) (sun[1] - sun[0]);
        float ff = (float) Math.max(0, Math.min(1, f));
        if (ff > 0) {
            limb.setStrokeWidth(7);
            limb.setColor(APRICOT);
            c.drawArc(rect, 180, 180 * ff, false, limb);
        }
        // Solar noon at the top of the road.
        line.setStrokeWidth(3);
        line.setColor(0x99FFFFFF);
        c.drawLine(cx, top - 14, cx, top + 14, line);
        text.setTypeface(bold);
        text.setTextSize(26);
        text.setColor(0xFFBFD8FF);
        outlined(c, "SOLAR NOON " + clock((sun[0] + sun[1]) / 2), cx, top - 26, 4);
        fill.setShader(null);
        fill.setColor(APRICOT);
        c.drawCircle(x0, hy, 7, fill);
        c.drawCircle(x1, hy, 7, fill);
        // The sun itself, pulsing a little.
        double a = Math.PI * ff;
        float sx = cx - rx * (float) Math.cos(a), sy = hy - ry * (float) Math.sin(a);
        boolean up = f > 0 && f < 1;
        float sr = 30 + (float) Math.sin(t * 2) * 2;
        c.save();
        if (!up) c.clipRect(sx - 120, sy - 120, sx + 120, hy);
        shade(new RadialGradient(sx, sy, sr * 2.6f, up ? 0x88FFB347 : 0x44FF7A30, 0x00FFB347,
                Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr * 2.6f, fill);
        shade(new LinearGradient(0, sy - sr, 0, sy + sr, 0xFFFFF0A0, up ? 0xFFFFA000 : 0xFFFF5A1F,
                Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, sr, fill);
        fill.setShader(null);
        c.restore();
        if (!up) {
            text.setTypeface(bold);
            text.setTextSize(30);
            text.setColor(0xFFBFD8FF);
            outlined(c, f >= 1 ? "THE SUN HAS SET" : "THE SUN IS NOT UP YET", cx, hy - 80, 5);
        }
        String[] names = {"SUNRISE", "SUNSET"}, light = {"FIRST LIGHT ", "LAST LIGHT "};
        for (int i = 0; i < 2; i++) {
            float x = i == 0 ? x0 : x1;
            text.setTypeface(bold);
            text.setTextSize(28);
            text.setColor(0xFFBFD8FF);
            outlined(c, names[i], x, hy + 46, 4);
            text.setTypeface(heavy);
            text.setTextSize(56);
            text.setColor(0xFFFFFFFF);
            outlined(c, clock(sun[i]), x, hy + 106, 6);
            if (tw != null) {
                text.setTypeface(bold);
                text.setTextSize(22);
                text.setColor(0xFF9CC9FF);
                outlined(c, light[i] + clock(tw[i]), x, hy + 142, 4);
            }
        }
    }

    /** The moon's face for its age: the lit part is a half circle and a half ellipse. */
    private void moon(Canvas c, float cx, float cy, float r, double age) {
        shade(new RadialGradient(cx, cy, r * 1.8f, 0x44C8D8FF, 0x00C8D8FF, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.8f, fill);
        fill.setShader(null);
        fill.setColor(0xFF1C2642);
        c.drawCircle(cx, cy, r, fill);
        double f = age / 29.530588853;
        boolean waxing = f < 0.5;
        // k runs 1 (new) through 0 (quarter) to -1 (full): the terminator ellipse's half-width is |k| r.
        float k = (float) Math.cos(2 * Math.PI * f);
        path.reset();
        rect.set(cx - r, cy - r, cx + r, cy + r);
        // The lit limb, top to bottom: the right half while waxing, the left while waning.
        path.addArc(rect, waxing ? -90 : 90, 180);
        rect.set(cx - Math.abs(k) * r, cy - r, cx + Math.abs(k) * r, cy + r);
        // Back up the terminator: a crescent's bulges toward the lit limb, a gibbous moon's away from it.
        boolean crescent = k > 0;
        path.arcTo(rect, waxing ? 90 : -90, crescent ? -180 : 180);
        path.close();
        shade(new RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.5f, 0xFFFFFFFF, 0xFFC9CFDF,
                Shader.TileMode.CLAMP));
        c.drawPath(path, fill);
        fill.setShader(null);
        fill.setColor(0x22404A66);
        c.drawCircle(cx - r * 0.3f, cy + r * 0.15f, r * 0.2f, fill);
        c.drawCircle(cx + r * 0.25f, cy - r * 0.35f, r * 0.14f, fill);
        c.drawCircle(cx + r * 0.05f, cy + r * 0.5f, r * 0.11f, fill);
        line.setStrokeWidth(3);
        line.setColor(0x66FFFFFF);
        c.drawCircle(cx, cy, r, line);
    }

    /** The CRT tube overlay: scanlines, a rounded black bezel, a curvature vignette and a soft glass glare. */
    private void drawCrt(Canvas c) {
        line.setStrokeWidth(1.5f);
        line.setColor(0x2A000000);
        for (float y = 0; y < H; y += 3) c.drawLine(0, y, W, y, line);
        float inset = 10, rad = 72;
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        path.addRect(-40, -40, W + 40, H + 40, Path.Direction.CW);
        path.addRoundRect(inset, inset, W - inset, H - inset, rad, rad, Path.Direction.CW);
        fill.setShader(null);
        fill.setColor(0xFF0A0A0A);
        c.drawPath(path, fill);
        line.setColor(0xFF2C2C2C);
        line.setStrokeWidth(6);
        rect.set(inset, inset, W - inset, H - inset);
        c.drawRoundRect(rect, rad, rad, line);
        shade(new RadialGradient(W / 2, H / 2, W * 0.62f, 0x00000000, 0x66000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, H, fill);
        shade(new LinearGradient(0, 0, W * 0.55f, H * 0.55f, 0x1AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        rect.set(inset, inset, W - inset, H - inset);
        c.drawRoundRect(rect, rad, rad, fill);
        fill.setShader(null);
    }

    /** A quick VHS channel-change tear at the top of each page: torn slices, a tracking band and RGB fringing. */
    private void glitch(Canvas c, float pageT) {
        float k = pageT / 0.30f;
        if (k >= 1f) return;
        float env = 1f - k;
        java.util.Random r = new java.util.Random((long) (pageAt + (long) (pageT * 120)));
        fill.setShader(null);
        for (int i = 0; i < 11; i++) {
            float y = r.nextFloat() * H;
            float hh = 6 + r.nextFloat() * 42;
            float shift = (r.nextFloat() - 0.5f) * 90 * env;
            int a = (int) (env * 60);
            fill.setColor((a << 24) | (r.nextBoolean() ? 0xFFFFFF : 0x000000));
            c.drawRect(shift, y, W + shift, y + hh, fill);
        }
        // A bright tracking band sweeping down.
        float by = k * H * 1.25f - H * 0.12f;
        fill.setColor(((int) (env * 120) << 24) | 0xFFFFFF);
        c.drawRect(0, by, W, by + 26, fill);
        for (int i = 0; i < 4; i++) {
            float y = r.nextFloat() * H;
            fill.setColor(((int) (env * 110) << 24) | (i % 2 == 0 ? 0x00E0FF : 0xFF00E0));
            c.drawRect(0, y, W, y + 3, fill);
        }
    }

    /** The little banner at the top that says the auto-advance is paused, or just resumed. */
    private void navPill(Canvas c, boolean paused) {
        String msg = paused ? "PAUSED   ◄ ► BROWSE   ▲ RESUMES AUTO" : "AUTO ADVANCE ON";
        text.setTypeface(bold);
        text.setTextSize(34);
        text.setLetterSpacing(0.04f);
        text.setTextAlign(Paint.Align.CENTER);
        float wmsg = text.measureText(msg);
        rect.set(W / 2 - wmsg / 2 - 32, 42, W / 2 + wmsg / 2 + 32, 98);
        fill.setShader(null);
        fill.setColor(0xDD0A1F5C);
        c.drawRoundRect(rect, 28, 28, fill);
        line.setColor(paused ? APRICOT : 0xFF6DE26B);
        line.setStrokeWidth(3);
        c.drawRoundRect(rect, 28, 28, line);
        text.setColor(paused ? APRICOT : 0xFF9CE08C);
        c.drawText(msg, W / 2, 84, text);
        text.setLetterSpacing(0f);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void waiting(Canvas c, float x, float y) {
        text.setTypeface(bold);
        text.setTextSize(52);
        text.setColor(APRICOT);
        text.setTextAlign(Paint.Align.CENTER);
        outlined(c, status, x, y, 6);
        text.setTextAlign(Paint.Align.LEFT);
    }

    // ---- helpers ----

    /** Text with the thick black edge every 1994 character generator gave it. */
    private void outlined(Canvas c, String s, float x, float y, float edge) {
        outline.setTypeface(text.getTypeface());
        outline.setTextSize(text.getTextSize());
        outline.setTextAlign(text.getTextAlign());
        outline.setLetterSpacing(text.getLetterSpacing());
        outline.setStrokeWidth(edge);
        c.drawText(s, x + 3, y + 4, outline);
        c.drawText(s, x, y, outline);
        c.drawText(s, x, y, text);
    }

    private String fit(String s, float width) {
        if (text.measureText(s) <= width) return s;
        while (s.length() > 3 && text.measureText(s + "...") > width) s = s.substring(0, s.length() - 1);
        return s + "...";
    }

    private String[] wrap(String s, float width, int maxLines) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : s.split(" ")) {
            String trial = cur.length() == 0 ? word : cur + " " + word;
            if (text.measureText(trial) <= width || cur.length() == 0) {
                cur.setLength(0);
                cur.append(trial);
            } else {
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(word);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        if (out.size() > maxLines) {
            List<String> cut = new ArrayList<>(out.subList(0, maxLines));
            cut.set(maxLines - 1, fit(cut.get(maxLines - 1) + "...", width));
            return cut.toArray(new String[0]);
        }
        return out.toArray(new String[0]);
    }

    private void shade(Shader s) {
        fill.setColor(0xFF000000);
        fill.setShader(s);
    }

    private String deg(double f) {
        return Units.temp(f, metric);
    }

    private String num(double f) {
        return Units.tempNum(f, metric);
    }

    private static float ease(float x) {
        return 1 - (1 - x) * (1 - x) * (1 - x);
    }

    /** An ease that overshoots a little and settles, for things that pop on. */
    private static float back(float x) {
        float k = x - 1;
        return 1 + 2.7f * k * k * k + 1.7f * k * k;
    }

    private static float clamp01(float x) {
        return Math.max(0, Math.min(1, x));
    }
}
