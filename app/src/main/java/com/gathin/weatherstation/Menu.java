package com.gathin.weatherstation;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/**
 * The settings: a 1990s cable-box panel that slides in at the right while the running station shrinks to the left, so
 * every change shows, and sounds, at once. Sections run down its left column and their settings down the right; Left
 * and Right change a value. Drawn on the station's 1920x1080 stage and worked with the remote's arrows, OK and Back.
 */
final class Menu {
    /** What the panel needs done outside itself. */
    interface Host {
        void skipSong();
        String song();
        void speakNow();
        void testAlert();
        /** Finds places in the background; the answer comes on the main thread. */
        void search(String query, Found found);
        String[][] about();
    }

    interface Found {
        /** Matches, best first; null when the search did not work. */
        void found(List<Place> places);
    }

    /** What the panel asks of the picture beside it. */
    interface Screen {
        /** Shows a page while its setting is under the cursor, if it has data. */
        void preview(Page page);
        void menuClosed();
        String placeName();
        String stats();
    }

    /** One row: a setting with a value, or something to do. */
    private static class Item {
        final String label, help;
        Supplier<String> value = () -> "";
        /** Moves the value by -1 or +1; null for a row that only acts on OK. */
        IntConsumer change;
        Runnable ok;
        Page preview;
        /** A row to read, which does nothing. */
        boolean info;
        /** Drawn dimmed, as for a song or a page that is off. */
        Supplier<Boolean> dim = () -> false;

        Item(String label, String help) {
            this.label = label;
            this.help = help;
        }
    }

    static final String[] SECTIONS = {"LOCATION", "SOUND", "DISPLAY", "RADAR", "PAGES", "ALERTS", "ABOUT"};
    private static final String[] ABOUT = {
            "Pick the town the station is for. Keep a few and switch between them.",
            "The jukebox and the announcer.",
            "Colors, units and the look of the picture.",
            "How far back and how wide the radar loop looks.",
            "Choose which pages take a turn, and how long they stay.",
            "When a weather alert may break in, and how loudly.",
            "The version, when the weather was last read, and a fresh start.",
    };

    /** The panel, and the box the station shrinks into beside it. */
    private static final float PL = 1150, PT = 40, PR = 1880, PB = 1040, SPLIT = 1390;
    static final float BOX_L = 40, BOX_T = 60, BOX_W = 1070, BOX_H = 1070 * 1080 / 1920f;
    private static final float ROW = 82, ROWS_T = 150;
    private static final int VISIBLE = 10;
    private static final long SLIDE_MS = 280;

    private static final int LIST = 0, KEYBOARD = 1, WAIT = 2, RESULTS = 3;
    private static final String[] KEYS = {"1234567890", "QWERTYUIOP", "ASDFGHJKL.", "ZXCVBNM,'-"};
    private static final String[] ACTIONS = {"SPACE", "DELETE", "SEARCH"};

    private final Prefs prefs;
    private final Host host;
    private final Screen screen;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Typeface bold = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private final Typeface heavy = Typeface.create("sans-serif-black", Typeface.NORMAL);

    private boolean open;
    private long movedAt = -10_000;
    private int section, row, scroll;
    /** Whether the cursor is on the settings rather than on the sections. */
    private boolean inside;
    private int mode = LIST;
    private List<Item> items = new ArrayList<>();
    /** The row that waits for a second OK, or -1. */
    private int sure = -1;

    private final StringBuilder typed = new StringBuilder();
    private int keyRow, keyCol, pick, searches;
    private String message = "";
    private List<Place> places = new ArrayList<>();
    /** For each saved place, whether OK removes it rather than uses it. */
    private int removing = -1;

    Menu(Prefs prefs, Host host, Screen screen) {
        this.prefs = prefs;
        this.host = host;
        this.screen = screen;
        line.setStyle(Paint.Style.STROKE);
    }

    boolean isOpen() {
        return open;
    }

    void open() {
        if (open) return;
        open = true;
        movedAt = now();
        mode = LIST;
        inside = false;
        select(section);
    }

    void close() {
        if (!open) return;
        open = false;
        movedAt = now();
        searches++;
        screen.menuClosed();
    }

    /** How far the panel is out, 0 to 1. */
    float out() {
        float k = Math.min(1f, (now() - movedAt) / (float) SLIDE_MS);
        k = 1 - (1 - k) * (1 - k) * (1 - k);
        return open ? k : 1 - k;
    }

    private static long now() {
        return android.os.SystemClock.uptimeMillis();
    }

    // ---- the remote ----

    /** A key while the panel is open; false for one it has no use for, such as the volume. */
    boolean key(int code, int letter) {
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_SETTINGS) {
            close();
            return true;
        }
        if (mode == KEYBOARD) return keyboard(code, letter);
        if (mode != LIST) return places(code);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: move(1); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (!inside) return true;
                if (item().change == null) leave();
                else change(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (!inside) enter();
                else if (item().change != null) change(1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (!inside) enter();
                else if (item().ok != null) item().ok.run();
                else if (item().change != null) change(1);
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (inside) leave();
                else close();
                return true;
            default:
                return false;
        }
    }

    private Item item() {
        return items.get(Math.min(row, items.size() - 1));
    }

    private void change(int dir) {
        sure = -1;
        item().change.accept(dir);
    }

    private void move(int dir) {
        sure = -1;
        removing = -1;
        if (!inside) {
            select((section + dir + SECTIONS.length) % SECTIONS.length);
            return;
        }
        row = (row + dir + items.size()) % items.size();
        reveal();
        screen.preview(item().preview);
    }

    private void reveal() {
        if (row < scroll) scroll = row;
        if (row >= scroll + VISIBLE) scroll = row - VISIBLE + 1;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, items.size() - VISIBLE)));
    }

    private void enter() {
        inside = true;
        row = scroll = 0;
        screen.preview(item().preview);
    }

    private void leave() {
        inside = false;
        sure = removing = -1;
        row = scroll = 0;
        screen.preview(section == 3 ? Page.RADAR : null);
    }

    private void select(int s) {
        section = s;
        row = scroll = 0;
        rebuild();
        screen.preview(s == 3 ? Page.RADAR : null);
    }

    /** Makes the section's rows again, after something in them changed in number. */
    private void rebuild() {
        items = new ArrayList<>();
        switch (section) {
            case 0: location(); break;
            case 1: sound(); break;
            case 2: display(); break;
            case 3: radar(); break;
            case 4: pages(); break;
            case 5: alerts(); break;
            default: about(); break;
        }
        row = Math.min(row, items.size() - 1);
        reveal();
    }

    // ---- the sections ----

    private Item add(String label, String help) {
        Item i = new Item(label, help);
        items.add(i);
        return i;
    }

    private Item toggle(String label, String help, Supplier<Boolean> get, java.util.function.Consumer<Boolean> set) {
        Item i = add(label, help);
        i.value = () -> get.get() ? "ON" : "OFF";
        i.change = d -> set.accept(!get.get());
        return i;
    }

    /** A value picked from a row of names. It stops at either end, so holding an arrow finds the first or last. */
    private Item choice(String label, String help, String[] names, Supplier<Integer> get, IntConsumer set) {
        Item i = add(label, help);
        i.value = () -> names[Math.max(0, Math.min(names.length - 1, get.get()))];
        i.change = d -> {
            int at = get.get(), to = Math.max(0, Math.min(names.length - 1, at + d));
            if (to != at) set.accept(to);
        };
        // OK goes round.
        i.ok = () -> set.accept((get.get() + 1) % names.length);
        return i;
    }

    private void location() {
        Place now = prefs.place();
        Item find = add("ENTER A ZIP OR CITY", "Type a ZIP code or a town, such as 24011 or SALEM, VA. United States only.");
        find.ok = () -> {
            mode = KEYBOARD;
            typed.setLength(0);
            message = "";
            keyRow = keyCol = 0;
        };
        Item auto = add("FIND IT FOR ME", "Works the place out from your internet address. It can be a town or two off.");
        auto.value = () -> prefs.place() == null ? "IN USE" : "";
        auto.ok = () -> {
            if (prefs.place() != null) prefs.place(null);
            rebuild();
        };
        List<Place> saved = prefs.saved();
        for (int k = 0; k < saved.size(); k++) {
            Place p = saved.get(k);
            int me = items.size();
            Item i = add(p.name.toUpperCase(Locale.US), "A saved place. OK switches to it. To forget it, press Right, then OK.");
            i.value = () -> removing == me ? "REMOVE?" : p.same(prefs.place()) ? "IN USE" : "SAVED";
            i.change = d -> {
                if (d > 0) removing = me;
                else if (removing == me) removing = -1;
                else leave();
            };
            i.ok = () -> {
                if (removing == me) {
                    prefs.saved(Place.without(prefs.saved(), p));
                    removing = -1;
                } else if (!p.same(prefs.place())) {
                    prefs.place(p);
                }
                rebuild();
            };
        }
        if (now != null && now.name.isEmpty()) {
            Item i = add(String.format(Locale.US, "%.3f, %.3f", now.lat, now.lon), "Coordinates set over ADB.");
            i.value = () -> "IN USE";
            i.info = true;
        }
    }

    private void sound() {
        toggle("MUSIC", "Lo-fi jazz, made up by the TV as it plays.", prefs::music, prefs::music);
        String[] vol = new String[Prefs.VOLUMES.length];
        for (int i = 0; i < vol.length; i++) vol[i] = Prefs.VOLUMES[i] + "%";
        choice("MUSIC VOLUME", "Next to the TV's own volume. You hear the change at once.", vol,
                () -> nearest(Prefs.VOLUMES, prefs.volume()), i -> prefs.volume(Prefs.VOLUMES[i]));
        Item skip = add("SKIP THIS SONG", "Fades this one out and puts on the next.");
        skip.value = () -> host.song().toUpperCase(Locale.US);
        skip.ok = host::skipSong;
        choice("ANNOUNCER", "How often the voice reads the weather. Alerts have their own setting, under Alerts.",
                new String[] {"OFF", "AT START", "EVERY HOUR", "EVERY 30 MIN"}, prefs::announcer, prefs::announcer);
        add("READ IT NOW", "Hear the current conditions and forecast.").ok = host::speakNow;
        for (int k = 0; k < Jazz.SONGS.length; k++) {
            int bit = 1 << k;
            Item i = toggle(Jazz.SONGS[k].title.toUpperCase(Locale.US),
                    "Whether this song takes a turn. At least one always plays.",
                    () -> (prefs.songsOff() & bit) == 0, on -> {
                        int off = on ? prefs.songsOff() & ~bit : prefs.songsOff() | bit;
                        if (off != (1 << Jazz.SONGS.length) - 1) prefs.songsOff(off);
                    });
            i.dim = () -> (prefs.songsOff() & bit) != 0;
        }
    }

    private void display() {
        String[] names = new String[Theme.KEYS.length];
        for (int i = 0; i < names.length; i++) names[i] = Theme.of(Theme.KEYS[i]).label.toUpperCase(Locale.US);
        choice("THEME", "The colors of the background, the panel and the ticker.", names, () -> {
            for (int i = 0; i < Theme.KEYS.length; i++) if (Theme.KEYS[i].equals(prefs.theme())) return i;
            return 0;
        }, i -> prefs.theme(Theme.KEYS[i]));
        toggle("OLD TV LOOK", "A curved tube with scan lines and glare on the glass.", prefs::crt, prefs::crt);
        choice("UNITS", "US: °F, miles, inches. Metric: °C, kilometers, hectopascals.", new String[] {"US", "METRIC"},
                () -> prefs.metric() ? 1 : 0, i -> prefs.metric(i == 1));
        choice("CLOCK", "How the station writes the time.", new String[] {"12-HOUR", "24-HOUR"},
                () -> prefs.clock24() ? 1 : 0, i -> prefs.clock24(i == 1));
        toggle("HOLIDAY TOUCHES", "Garlands, greetings and fireworks on the big days.", prefs::holidays, prefs::holidays);
        toggle("SONG TITLES", "Shows the title when a new song starts.", prefs::titles, prefs::titles);
    }

    private void radar() {
        String[] hours = new String[Mesonet.HOURS.length];
        for (int i = 0; i < hours.length; i++) hours[i] = Mesonet.HOURS[i] + (Mesonet.HOURS[i] == 1 ? " HOUR" : " HOURS");
        choice("LOOP LENGTH", "How far back it starts. A new length takes a few seconds to load.", hours,
                () -> nearest(Mesonet.HOURS, prefs.radarHours()), i -> prefs.radarHours(Mesonet.HOURS[i])).preview = Page.RADAR;
        choice("RANGE", "Local is about 175 miles top to bottom, regional 345, wide 690. Lower 48 states only.",
                new String[] {"LOCAL", "REGIONAL", "WIDE"}, () -> Mesonet.rangeIndex(prefs.radarRange()),
                i -> prefs.radarRange(Mesonet.RANGES[i])).preview = Page.RADAR;
    }

    /** The pages in the order they run, by the names on the remote-control panel. */
    private static final Object[][] PAGES = {
            {Page.CONDITIONS, "CURRENT CONDITIONS"}, {Page.WEAR, "WHAT TO WEAR"}, {Page.HOURLY, "NEXT 12 HOURS"},
            {Page.PRECIP, "CHANCE OF RAIN"}, {Page.RADAR, "RADAR"}, {Page.REGION, "AROUND THE REGION"},
            {Page.LOCAL, "LOCAL FORECAST"}, {Page.EXTENDED, "EXTENDED FORECAST"}, {Page.PLANNER, "DAY PLANNER"},
            {Page.ALMANAC, "ALMANAC"}, {Page.IDENT, "STATION LOGO"}};

    private void pages() {
        choice("PACE", "How long each page stays. Alerts always get their full time.",
                new String[] {"SLOW", "NORMAL", "FAST"}, prefs::pace, prefs::pace);
        for (Object[] x : PAGES) {
            Page p = (Page) x[0];
            String help = p == Page.PRECIP ? "Only comes up when some hour ahead has a 20% chance or more."
                    : "Whether this page takes a turn. Weather alerts always show.";
            Item i = toggle((String) x[1], help, () -> !prefs.pagesOff().contains(p), on -> prefs.page(p, on));
            i.dim = () -> prefs.pagesOff().contains(p);
            i.preview = p;
        }
    }

    private void alerts() {
        choice("BREAK IN FOR", "New alerts that stop the show. Every alert still gets its page and the red ticker.",
                new String[] {"NONE", "WARNINGS", "+ WATCHES", "ALL ALERTS"}, prefs::cutIn, prefs::cutIn);
        toggle("ALERT TONE", "Three bells, twice, before the alert is read.", prefs::tone, prefs::tone);
        toggle("READ IT ALOUD", "The announcer says what is happening and what to do.", prefs::readAlerts, prefs::readAlerts);
        toggle("QUIET HOURS", "No break-ins and no announcer between these hours. Music plays on.", prefs::quiet, prefs::quiet);
        hour("QUIET FROM", prefs::quietFrom, prefs::quietFrom);
        hour("QUIET UNTIL", prefs::quietTo, prefs::quietTo);
        toggle("DANGER ANYWAY", "Tornado, flash flood and other act-now warnings break in during quiet hours too.",
                prefs::urgentAnyway, prefs::urgentAnyway);
        add("TRY A TEST ALERT", "See and hear one. It is marked as a test.").ok = host::testAlert;
    }

    private void hour(String label, Supplier<Integer> get, IntConsumer set) {
        Item i = add(label, "Used while quiet hours are on.");
        i.value = () -> {
            int h = get.get();
            return prefs.clock24() ? String.format(Locale.US, "%02d:00", h) : (h % 12 == 0 ? 12 : h % 12) + (h < 12 ? " AM" : " PM");
        };
        i.change = d -> set.accept((get.get() + d + 24) % 24);
        i.dim = () -> !prefs.quiet();
    }

    private void about() {
        for (int k = 0; k < host.about().length; k++) {
            int at = k;
            Item i = add(host.about()[k][0], "Weather and alerts: National Weather Service. Radar: Iowa State University."
                    + " Place search: Open-Meteo.com.");
            i.value = () -> host.about()[at][1];
            i.info = true;
        }
        Item draw = add("DRAWING", "How fast the picture is drawn, and the time each frame takes. 25 or more a second is smooth.");
        draw.value = screen::stats;
        draw.info = true;
        Item reset = add("RESET ALL SETTINGS", "Puts everything back as it came. Your place and saved places stay.");
        int me = items.size() - 1;
        reset.value = () -> sure == me ? "OK AGAIN" : "";
        reset.ok = () -> {
            if (sure == me) {
                sure = -1;
                prefs.reset();
            } else {
                sure = me;
            }
        };
    }

    static int nearest(int[] values, int v) {
        int best = 0;
        for (int i = 1; i < values.length; i++) if (Math.abs(values[i] - v) < Math.abs(values[best] - v)) best = i;
        return best;
    }

    // ---- finding a place ----

    private boolean keyboard(int code, int letter) {
        int rows = KEYS.length + 1;
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN: {
                boolean was = keyRow == KEYS.length;
                keyRow = (keyRow + (code == KeyEvent.KEYCODE_DPAD_UP ? rows - 1 : 1)) % rows;
                boolean is = keyRow == KEYS.length;
                // Three wide keys sit under ten narrow ones.
                if (is && !was) keyCol = keyCol < 3 ? 0 : keyCol < 6 ? 1 : 2;
                else if (was && !is) keyCol = keyCol == 0 ? 1 : keyCol == 1 ? 4 : 8;
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: {
                int n = keyRow == KEYS.length ? ACTIONS.length : KEYS[keyRow].length();
                keyCol = (keyCol + (code == KeyEvent.KEYCODE_DPAD_LEFT ? n - 1 : 1)) % n;
                return true;
            }
            case KeyEvent.KEYCODE_DPAD_CENTER:
                if (keyRow < KEYS.length) type(KEYS[keyRow].charAt(keyCol));
                else if (keyCol == 0) type(' ');
                else if (keyCol == 1) erase();
                else submit();
                return true;
            case KeyEvent.KEYCODE_ENTER:
                submit();
                return true;
            case KeyEvent.KEYCODE_DEL:
                erase();
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                mode = LIST;
                return true;
            default:
                // A real keyboard, or a remote with number keys.
                char ch = Character.toUpperCase((char) letter);
                if (letter > 0 && (Character.isLetterOrDigit(ch) || " .,'-".indexOf(ch) >= 0)) {
                    type(ch);
                    return true;
                }
                return false;
        }
    }

    private void type(char ch) {
        message = "";
        if (typed.length() < 28 && !(ch == ' ' && typed.length() == 0)) typed.append(ch);
        // Five digits are a whole ZIP code: go straight to the search key.
        if (typed.toString().matches("\\d{5}")) {
            keyRow = KEYS.length;
            keyCol = 2;
        }
    }

    private void erase() {
        message = "";
        if (typed.length() > 0) typed.setLength(typed.length() - 1);
    }

    private void submit() {
        String q = typed.toString().trim();
        if (q.length() < 2) {
            message = "TYPE A ZIP CODE OR A TOWN FIRST";
            return;
        }
        mode = WAIT;
        int mine = ++searches;
        host.search(q, found -> {
            // The panel was closed, or this search was given up, while it ran.
            if (mine != searches || mode != WAIT) return;
            if (found == null || found.isEmpty()) {
                mode = KEYBOARD;
                message = found == null ? "THE SEARCH DID NOT WORK. TRY AGAIN" : "NO US PLACE FOUND. CHECK THE SPELLING";
                return;
            }
            places = found;
            pick = 0;
            mode = RESULTS;
        });
    }

    private boolean places(int code) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            searches++;
            mode = KEYBOARD;
            return true;
        }
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        boolean arrow = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (mode == WAIT) return ok || arrow;
        if (code == KeyEvent.KEYCODE_DPAD_UP) pick = (pick + places.size() - 1) % places.size();
        if (code == KeyEvent.KEYCODE_DPAD_DOWN) pick = (pick + 1) % places.size();
        if (ok) {
            Place p = places.get(pick);
            prefs.saved(Place.with(prefs.saved(), p));
            prefs.place(p);
            mode = LIST;
            rebuild();
            for (int i = 0; i < items.size(); i++) if (items.get(i).label.equals(p.name.toUpperCase(Locale.US))) row = i;
            reveal();
        }
        return ok || arrow;
    }

    // ---- drawing ----

    private static final int INK = 0xFF140A26, TEAL = 0xFF19D3C5, MAGENTA = 0xFFFF2E9A, ZAP = 0xFFFFE03A,
            APRICOT = StationView.APRICOT, PALE = 0xFFBFD8FF;

    /** The help strip under the station's picture and the panel, slid out by k from 0 to 1. */
    void draw(Canvas c, float k) {
        if (k <= 0) return;
        float t = (now() % 100_000) / 1000f;
        // The picture's frame.
        line.setColor(TEAL);
        line.setStrokeWidth(5);
        rect.set(BOX_L - 4, BOX_T - 4, BOX_L + BOX_W + 4, BOX_T + BOX_H + 4);
        line.setAlpha((int) (255 * k));
        c.drawRect(rect, line);
        help(c, k);
        c.save();
        c.translate((1 - k) * (1920 - PL + 40), 0);
        fill.setShader(null);
        fill.setColor(MAGENTA);
        c.drawRoundRect(PL + 9, PT + 10, PR + 9, PB + 10, 16, 16, fill);
        fill.setShader(new LinearGradient(0, PT, 0, PB, 0xFF2E1660, 0xFF120829, Shader.TileMode.CLAMP));
        c.drawRoundRect(PL, PT, PR, PB, 16, 16, fill);
        fill.setShader(null);
        line.setAlpha(255);
        line.setStrokeWidth(4);
        c.drawRoundRect(PL, PT, PR, PB, 16, 16, line);
        text.setLetterSpacing(0.06f);
        say(c, mode == LIST ? "SETTINGS" : mode == RESULTS ? "PICK YOUR TOWN" : "FIND YOUR TOWN", PL + 30, PT + 66, 46,
                heavy, 0xFFFFFFFF, Paint.Align.LEFT, 640);
        text.setLetterSpacing(0f);
        fill.setColor(TEAL);
        c.drawRect(PL + 2, PT + 90, PR - 2, PT + 94, fill);
        if (mode == LIST) list(c, t);
        else if (mode == RESULTS) results(c);
        else keys(c, t);
        c.restore();
    }

    private void list(Canvas c, float t) {
        fill.setColor(0x33000000);
        c.drawRect(PL + 2, PT + 94, SPLIT, PB - 16, fill);
        for (int i = 0; i < SECTIONS.length; i++) {
            float y = ROWS_T + i * ROW;
            boolean at = i == section;
            if (at) bar(c, PL + 12, y, SPLIT + (inside ? -10 : -4), y + ROW - 10, !inside);
            say(c, SECTIONS[i], PL + 32, y + 48, 34, bold, at && !inside ? INK : at ? ZAP : PALE, Paint.Align.LEFT, 200);
        }
        float x = SPLIT + 14, r = PR - 14;
        for (int k = 0; k < VISIBLE && scroll + k < items.size(); k++) {
            int i = scroll + k;
            Item it = items.get(i);
            float y = ROWS_T + k * ROW;
            boolean at = inside && i == row;
            if (at) bar(c, x, y, r, y + ROW - 10, true);
            boolean dim = it.dim.get();
            String v = it.value.get();
            boolean arrows = at && it.change != null;
            int col = at ? INK : dim ? 0x80BFD8FF : 0xFFFFFFFF;
            // Names on the first line, values under them; a row with no value has its name in the middle.
            say(c, it.label, x + 18, v.isEmpty() ? y + 47 : y + 31, v.isEmpty() ? 32 : 27, bold, col, Paint.Align.LEFT, r - x - 36);
            if (!v.isEmpty()) {
                int vc = at ? 0xFF7A1450 : dim ? 0x80FFC98A : APRICOT;
                say(c, v, arrows ? x + 48 : x + 18, y + 63, 31, heavy, vc, Paint.Align.LEFT, r - x - (arrows ? 96 : 36));
                if (arrows) {
                    float bounce = (float) Math.sin(t * 6) * 2;
                    arrow(c, x + 28 - bounce, y + 52, -1);
                    arrow(c, r - 26 + bounce, y + 52, 1);
                }
            }
        }
        // Little arrows where the list goes on.
        if (scroll > 0) say(c, "▲", (x + r) / 2, ROWS_T - 1, 20, bold, TEAL, Paint.Align.CENTER, 60);
        if (scroll + VISIBLE < items.size()) say(c, "▼ MORE", (x + r) / 2, ROWS_T + VISIBLE * ROW + 16, 24, bold, TEAL, Paint.Align.CENTER, 160);
    }

    private void bar(Canvas c, float l, float top, float r, float b, boolean lit) {
        if (lit) {
            // The colour's opacity applies to the gradient too.
            fill.setColor(0xFF000000);
            fill.setShader(new LinearGradient(0, top, 0, b, 0xFFFFF3A0, 0xFFFFC21F, Shader.TileMode.CLAMP));
        } else {
            fill.setShader(null);
            fill.setColor(0x40FFE03A);
        }
        c.drawRoundRect(l, top, r, b, 8, 8, fill);
        fill.setShader(null);
        fill.setColor(0xFF000000);
    }

    private void arrow(Canvas c, float x, float y, int dir) {
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(x + dir * 9, y);
        p.lineTo(x - dir * 7, y - 12);
        p.lineTo(x - dir * 7, y + 12);
        p.close();
        fill.setShader(null);
        fill.setColor(INK);
        c.drawPath(p, fill);
    }

    private void keys(Canvas c, float t) {
        float l = PL + 34, r = PR - 34, y = 170;
        fill.setShader(null);
        fill.setColor(0xFF05020D);
        c.drawRoundRect(l, y, r, y + 90, 8, 8, fill);
        line.setColor(TEAL);
        line.setStrokeWidth(3);
        c.drawRoundRect(l, y, r, y + 90, 8, 8, line);
        boolean caret = mode == KEYBOARD && ((int) (t * 2)) % 2 == 0;
        if (typed.length() == 0 && !caret) say(c, "ZIP OR CITY, STATE", l + 24, y + 60, 40, bold, 0x66BFD8FF, Paint.Align.LEFT, 600);
        else say(c, typed + (caret ? "_" : ""), l + 24, y + 62, 46, heavy, ZAP, Paint.Align.LEFT, r - l - 48);
        String m = mode == WAIT ? "SEARCHING..." : message;
        say(c, m, (l + r) / 2, y + 138, 30, bold, mode == WAIT ? TEAL : APRICOT, Paint.Align.CENTER, r - l);
        float w = (r - l) / 10, top = 340, h = 92;
        for (int i = 0; i <= KEYS.length; i++) {
            boolean wide = i == KEYS.length;
            int n = wide ? ACTIONS.length : KEYS[i].length();
            float kw = wide ? (r - l) / n : w, ky = top + i * h + (wide ? 16 : 0);
            for (int j = 0; j < n; j++) {
                boolean at = mode == KEYBOARD && i == keyRow && j == keyCol;
                float kx = l + j * kw;
                if (at) bar(c, kx + 3, ky, kx + kw - 3, ky + h - 8, true);
                else {
                    fill.setShader(null);
                    fill.setColor(wide && j == 2 ? 0xFF0E6E72 : 0xFF3B2470);
                    c.drawRoundRect(kx + 3, ky, kx + kw - 3, ky + h - 8, 8, 8, fill);
                }
                String s = wide ? ACTIONS[j] : KEYS[i].substring(j, j + 1);
                say(c, s, kx + kw / 2, ky + (wide ? 54 : 58), wide ? 34 : 42, heavy, at ? INK : 0xFFFFFFFF, Paint.Align.CENTER, kw - 12);
            }
        }
    }

    private void results(Canvas c) {
        float l = PL + 34, r = PR - 34;
        for (int i = 0; i < places.size(); i++) {
            float y = 170 + i * 96;
            boolean at = i == pick;
            if (at) bar(c, l, y, r, y + 82, true);
            Place p = places.get(i);
            say(c, p.name.toUpperCase(Locale.US), l + 24, y + 54, 40, heavy, at ? INK : 0xFFFFFFFF, Paint.Align.LEFT, r - l - 260);
            say(c, String.format(Locale.US, "%.2f, %.2f", p.lat, p.lon), r - 20, y + 52, 26, bold, at ? 0xFF7A1450 : PALE,
                    Paint.Align.RIGHT, 220);
        }
    }

    /** Under the picture: what the row does, and which keys work. */
    private void help(Canvas c, float k) {
        float l = BOX_L, r = BOX_L + BOX_W, top = BOX_T + BOX_H + 44 + (1 - k) * 400, b = top + 292;
        fill.setShader(null);
        fill.setColor(0xF0140A26);
        c.drawRoundRect(l, top, r, b, 14, 14, fill);
        line.setColor(MAGENTA);
        line.setAlpha(255);
        line.setStrokeWidth(4);
        c.drawRoundRect(l, top, r, b, 14, 14, line);
        String title, body, foot;
        if (mode == KEYBOARD || mode == WAIT) {
            title = "TYPE IT IN";
            body = "Type a five-digit ZIP code, or a town and state such as SALEM, VA. Then choose SEARCH.";
            foot = "ARROWS MOVE  •  OK TYPES  •  BACK CANCELS";
        } else if (mode == RESULTS) {
            title = "WHICH ONE?";
            body = "OK switches the station to that town and saves it, so you can come back to it later.";
            foot = "▲ ▼ CHOOSE  •  OK USES IT  •  BACK TRIES AGAIN";
        } else if (!inside) {
            title = SECTIONS[section];
            body = ABOUT[section];
            foot = "▲ ▼ CHOOSE  •  OK OPENS  •  BACK CLOSES";
        } else {
            Item it = item();
            title = it.label;
            body = it.help;
            foot = it.info ? "▲ ▼ MOVE  •  BACK TO SECTIONS"
                    : (it.change != null ? "◄ ► CHANGE" : "OK DOES IT") + "  •  ▲ ▼ MOVE  •  BACK TO SECTIONS";
            if (section == 0 && it.change != null) foot = "OK USES IT  •  ► THEN OK REMOVES IT  •  BACK";
        }
        say(c, title, l + 34, top + 66, 42, heavy, ZAP, Paint.Align.LEFT, r - l - 68);
        text.setTypeface(bold);
        text.setTextSize(36);
        float y = top + 120;
        StringBuilder cur = new StringBuilder();
        for (String w : (body + " \n").split(" ")) {
            boolean end = w.equals("\n");
            if (!end && text.measureText(cur + " " + w) <= r - l - 68) {
                cur.append(cur.length() == 0 ? "" : " ").append(w);
                continue;
            }
            say(c, cur.toString(), l + 34, y, 36, bold, 0xFFFFFFFF, Paint.Align.LEFT, r - l - 60);
            y += 44;
            cur.setLength(0);
            if (!end) cur.append(w);
        }
        say(c, foot, l + 34, b - 28, 28, bold, TEAL, Paint.Align.LEFT, r - l - 68);
    }

    /** Text at a baseline, squeezed to fit {@code width}. */
    private void say(Canvas c, String s, float x, float y, float size, Typeface face, int color, Paint.Align align, float width) {
        text.setTypeface(face);
        text.setTextSize(size);
        text.setTextAlign(align);
        text.setColor(color);
        float w = text.measureText(s);
        if (w > width) text.setTextScaleX(width / w);
        c.drawText(s, x, y, text);
        text.setTextScaleX(1f);
    }
}
