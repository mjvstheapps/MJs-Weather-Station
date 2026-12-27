package com.gathin.weatherstation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The weather alerts for the place, read on their own every minute so a failing forecast cannot hide them. The list
 * runs from the most dangerous to the least. An alert read that fails is not the same as no alerts: {@link #clear}
 * only says so after a good read. Plain Java, so the rules are tested on the JVM.
 */
final class Alerts {
    /** Alerts are shown this long after the last good read. */
    static final long MAX_MS = 30 * 60_000L;
    /** "No alerts" is only claimed this long after the last good read. */
    static final long CLEAR_MS = 10 * 60_000L;

    /** Which alerts may break into the programme: none, warnings, warnings and watches, or all. */
    static final int OFF = 0, WARNINGS = 1, WATCHES = 2, ALL = 3;

    static final class Alert {
        /** The same for every update of one alert, so an update does not break in again. */
        String key = "";
        String event = "";
        String severity = "";
        String urgency = "";
        String headline = "";
        String description = "";
        String instruction = "";
        /** When the weather itself ends, epoch milliseconds, or -1 for "until further notice". */
        long ends = -1;
        /** A made-up alert from the settings, to try the sound and the picture. */
        boolean test;

        /** 3 for a warning, 2 a watch, 1 an advisory, 0 a statement or anything else. */
        int kind() {
            String e = event.toLowerCase(Locale.US);
            if (e.contains("warning") || e.contains("emergency")) return 3;
            if (e.contains("watch")) return 2;
            return e.contains("advisory") ? 1 : 0;
        }

        private int severityRank() {
            switch (severity) {
                case "Extreme": return 4;
                case "Severe": return 3;
                case "Moderate": return 2;
                case "Minor": return 1;
                default: return 0;
            }
        }

        boolean immediate() {
            return "Immediate".equals(urgency);
        }

        /** Worse is higher: the kind first, then the severity, then whether it is happening now. */
        int rank() {
            return kind() * 100 + severityRank() * 10 + (immediate() ? 1 : 0);
        }

        /** Act-now danger, such as a tornado or flash flood warning: it breaks through quiet hours. */
        boolean urgent() {
            return kind() == 3 && severityRank() >= 3 && (immediate() || severityRank() == 4);
        }

        /** Whether a cut-in level lets this alert break in. */
        boolean passes(int level) {
            return level == ALL || level == WATCHES && kind() >= 2 || level == WARNINGS && kind() == 3;
        }

        /**
         * What is happening, in one paragraph: the WHAT part of the Weather Service's text, or for a storm warning the
         * part that starts "At 4:30 PM", or else the first paragraph.
         */
        String what() {
            String[] parts = paragraphs(description);
            for (String p : parts) if (p.toUpperCase(Locale.US).startsWith("WHAT...")) return p.substring(7).trim();
            for (String p : parts) if (p.startsWith("At ")) return p;
            return parts.length == 0 ? headline : parts[0];
        }

        /** What to do about it, or "" when the Weather Service gave no advice. */
        String advice() {
            StringBuilder b = new StringBuilder();
            for (String p : paragraphs(instruction)) b.append(b.length() > 0 ? " " : "").append(p);
            return b.toString();
        }
    }

    /** For the place itself, worst first. */
    final List<Alert> local = new ArrayList<>();
    /** Alerts in the state that name the city, one line each. */
    final List<String> regional = new ArrayList<>();
    /** When each list was last read well, on the uptime clock, or -1 for never. */
    long localAt = -1, regionalAt = -1;

    boolean any() {
        return !local.isEmpty() || !regional.isEmpty();
    }

    /** Whether it is safe to say that no alerts are in effect: both lists read well lately, and both empty. */
    boolean clear(long now) {
        return !any() && localAt >= 0 && regionalAt >= 0 && now - localAt <= CLEAR_MS
                && now - regionalAt <= CLEAR_MS + 10 * 60_000L;
    }

    /** Whether the alerts could not be read lately, so the station must say it does not know. */
    boolean unknown(long now) {
        return localAt < 0 || now - localAt > CLEAR_MS;
    }

    /** Drops alerts that are over, and whole lists that were read too long ago. {@code wall} is the time of day. */
    void expire(long now, long wall) {
        if (localAt >= 0 && now - localAt > MAX_MS) local.clear();
        if (regionalAt >= 0 && now - regionalAt > MAX_MS) regional.clear();
        for (int i = local.size() - 1; i >= 0; i--) {
            if (local.get(i).ends > 0 && local.get(i).ends < wall) local.remove(i);
        }
    }

    static void sort(List<Alert> list) {
        Collections.sort(list, (a, b) -> b.rank() - a.rank());
    }

    /** Whether an hour of the day lies in the quiet hours, which may run past midnight. */
    static boolean quiet(boolean on, int from, int to, int hour) {
        if (!on || from == to) return false;
        return from < to ? hour >= from && hour < to : hour >= from || hour < to;
    }

    /** Whether an alert may break in now. */
    static boolean breaksIn(Alert a, int level, boolean quietNow, boolean urgentAnyway) {
        return a.passes(level) && (!quietNow || urgentAnyway && a.urgent());
    }

    /** The Weather Service wraps its lines by hand and stars its bullets: joined up, one string a paragraph. */
    static String[] paragraphs(String s) {
        List<String> out = new ArrayList<>();
        for (String p : (s == null ? "" : s).replace("\r", "").split("\n\\s*\n|\n(?=\\* )")) {
            String t = p.replace('\n', ' ').replaceAll("\\s+", " ").trim();
            if (t.startsWith("* ")) t = t.substring(2).trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    /** "a Wind Advisory", "an Ice Storm Warning". */
    static String withArticle(String event) {
        return (event.isEmpty() || "AEIOU".indexOf(Character.toUpperCase(event.charAt(0))) < 0 ? "a " : "an ") + event;
    }

    /** At most {@code max} characters of s, cut at the end of a sentence where there is one. */
    static String sentences(String s, int max) {
        if (s.length() <= max) return s;
        int cut = s.lastIndexOf(". ", max - 1);
        return cut > 40 ? s.substring(0, cut + 1) : s.substring(0, Math.max(1, s.lastIndexOf(' ', max))) + ".";
    }
}
