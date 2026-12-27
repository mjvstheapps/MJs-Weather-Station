package com.gathin.weatherstation;

import java.util.ArrayList;
import java.util.List;

/**
 * Which pages have something to show, and how old data may get before it stops being shown. A page without data
 * is left out of the cycle, and a page whose data goes away while it is on screen is left at once, so the station
 * never sits on an empty page. Plain Java, so the rules are tested on the JVM.
 */
final class Pages {
    /** The report is dropped after six missed 10-minute refreshes: the crawl then says the data is unavailable. */
    static final long REPORT_MAX_MS = 60 * 60_000L;
    /** The radar loop already covers one to six hours; it is dropped 30 minutes after it was read. */
    static final long RADAR_MAX_MS = 30 * 60_000L;
    /** The towns around are read every 20 minutes and dropped after 90. */
    static final long TOWNS_MAX_MS = 90 * 60_000L;

    private Pages() {
    }

    /** What there is to show right now, and which pages the settings leave out. */
    static final class Show {
        Report report;
        boolean radar;
        Alerts alerts = new Alerts();
        List<Report.Town> towns = new ArrayList<>();
        java.util.Set<Page> off = java.util.EnumSet.noneOf(Page.class);
    }

    /** Whether page p has something to show and is not turned off. CONDITIONS is the fallback when nothing is left. */
    static boolean has(Page p, Show s) {
        switch (p) {
            case INTRO: return true;
            // An alert cannot be turned off.
            case ALERT: return s.alerts.any();
            case CONDITIONS: return s.report != null && s.report.hasNow() && !s.off.contains(p) || !anyOn(s);
            case IDENT: return !s.off.contains(p) && anyOn(s);
            default: return !s.off.contains(p) && data(p, s);
        }
    }

    /** Whether any page other than the intro and the station ident has data and is on. */
    private static boolean anyOn(Show s) {
        for (Page p : Page.values()) if (!s.off.contains(p) && data(p, s)) return true;
        return s.alerts.any();
    }

    /** Whether page p has data, on or off. */
    static boolean data(Page p, Show s) {
        Report r = s.report;
        switch (p) {
            case CONDITIONS: return r != null && r.hasNow();
            case RADAR: return s.radar;
            case REGION: return s.towns.size() >= 2;
            case ALERT: return s.alerts.any();
            case WEAR: return !Double.isNaN(Outfit.feels(r));
            case LOCAL: return r != null && !r.periods.isEmpty();
            case EXTENDED:
            case PLANNER: return r != null && hasExtended(r);
            case HOURLY: return r != null && r.hours.size() >= 2;
            case PRECIP: return r != null && hasPop(r);
            case ALMANAC: return r != null && !Double.isNaN(r.lat);
            default: return false;
        }
    }

    /** The days ahead as day-and-night pairs (the night may be null), at most {@code max}, today left out if asked. */
    static List<Report.Period[]> dayPairs(Report r, boolean skipToday, int max) {
        List<Report.Period[]> out = new ArrayList<>();
        if (r == null) return out;
        for (int i = 0; i < r.periods.size() && out.size() < max; i++) {
            Report.Period p = r.periods.get(i);
            if (!p.day || skipToday && i == 0) continue;
            Report.Period night = i + 1 < r.periods.size() && !r.periods.get(i + 1).day ? r.periods.get(i + 1) : null;
            out.add(new Report.Period[] {p, night});
        }
        return out;
    }

    static boolean hasExtended(Report r) {
        for (int i = 1; i < r.periods.size(); i++) if (r.periods.get(i).day) return true;
        return false;
    }

    /** The lowest chance, in percent, that the Weather Service puts into words; below it the page is skipped. */
    static final int NOTABLE_POP = 20;

    /** Whether any hour ahead has a chance of rain worth a page of its own: 20% or more. */
    static boolean hasPop(Report r) {
        if (r.hours.size() < 2) return false;
        for (Report.Hour h : r.hours) if (h.pop >= NOTABLE_POP) return true;
        return false;
    }

    /**
     * The index in cycle of the next page with data, stepping dir (+1 or -1) from index from. Each page is tried
     * at most once; with none to show it is CONDITIONS, which then shows the waiting screen.
     */
    static int next(Page[] cycle, int from, int dir, Show s) {
        int n = cycle.length, i = from;
        for (int tries = 0; tries < n; tries++) {
            i = ((i + dir) % n + n) % n;
            if (has(cycle[i], s)) return i;
        }
        for (int k = 0; k < n; k++) if (cycle[k] == Page.CONDITIONS) return k;
        return 0;
    }

    /** The report as it may still be shown ageMs after it arrived: null once too old. */
    static Report expire(Report r, long ageMs) {
        return r == null || ageMs > REPORT_MAX_MS ? null : r;
    }
}
