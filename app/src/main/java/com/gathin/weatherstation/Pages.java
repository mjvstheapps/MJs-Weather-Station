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
    /** Alerts are dropped sooner: one that ended may still be listed, and an hour of that is too long. */
    static final long ALERTS_MAX_MS = 30 * 60_000L;
    /** The radar loop already covers one to six hours; it is dropped 30 minutes after it was read. */
    static final long RADAR_MAX_MS = 30 * 60_000L;

    private Pages() {
    }

    /** Whether page p has something to show. CONDITIONS is the fallback when no page has data. */
    static boolean has(Page p, Report r, boolean radar) {
        switch (p) {
            case INTRO: return true;
            case CONDITIONS: return (r != null && r.hasNow()) || !anyData(r, radar);
            case IDENT: return anyData(r, radar);
            default: return data(p, r, radar);
        }
    }

    /** Whether any page other than the intro and the station ident has real data. */
    static boolean anyData(Report r, boolean radar) {
        if (r != null && r.hasNow()) return true;
        for (Page p : Page.values()) if (data(p, r, radar)) return true;
        return false;
    }

    private static boolean data(Page p, Report r, boolean radar) {
        switch (p) {
            case RADAR: return radar;
            case ALERT: return r != null && (!r.alerts.isEmpty() || !r.regional.isEmpty());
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
    static int next(Page[] cycle, int from, int dir, Report r, boolean radar) {
        int n = cycle.length, i = from;
        for (int tries = 0; tries < n; tries++) {
            i = ((i + dir) % n + n) % n;
            if (has(cycle[i], r, radar)) return i;
        }
        for (int k = 0; k < n; k++) if (cycle[k] == Page.CONDITIONS) return k;
        return 0;
    }

    /**
     * The report as it may still be shown ageMs after it arrived: null once too old, and without its alerts once
     * those are too old (alertsStale then tells the crawl not to claim there are none).
     */
    static Report expire(Report r, long ageMs) {
        if (r == null || ageMs > REPORT_MAX_MS) return null;
        if (ageMs > ALERTS_MAX_MS && !r.alertsStale) {
            r.alerts.clear();
            r.regional.clear();
            r.alertHeadline = "";
            r.alertsStale = true;
        }
        return r;
    }
}
