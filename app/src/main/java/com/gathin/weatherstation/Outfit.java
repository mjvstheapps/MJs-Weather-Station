package com.gathin.weatherstation;

import java.util.ArrayList;
import java.util.List;

/**
 * What to wear, from the feels-like temperature now and the next 12 hours. The clothes follow six feels-like bands;
 * the extras follow rain or snow ahead, the wind, the UV and a big swing in temperature. Plain Java, so the rules
 * are tested on the JVM.
 */
final class Outfit {
    /** The highest feels-like (°F) of each band but the last, coldest first. */
    static final int[] BANDS = {20, 40, 55, 65, 79};
    private static final String[] HEADLINES = {"BUNDLE UP", "COLD: DRESS WARM", "JACKET WEATHER", "LIGHT LAYERS",
            "T-SHIRT WEATHER", "HOT: DRESS LIGHT"};
    private static final String[][] CLOTHES = {
            {"HEAVY WINTER COAT", "HAT, GLOVES & SCARF", "WARM LAYERS UNDERNEATH"},
            {"WINTER COAT", "HAT & GLOVES", "LONG SLEEVES"},
            {"JACKET OR HEAVY SWEATER", "LONG PANTS"},
            {"LIGHT JACKET OR HOODIE", "LONG PANTS OR JEANS"},
            {"T-SHIRT", "SHORTS OR LIGHT PANTS"},
            {"LIGHT, LOOSE CLOTHES", "SHORTS", "WATER BOTTLE"},
    };
    /** A change in feels-like this large (°F) over the next 12 hours earns a note to dress in layers. */
    static final int SWING_F = 15;

    /** The feels-like now that the outfit is for, °F. */
    final double feelsF;
    final String headline;
    final List<String> items;
    /** How many of {@link #items} are the band's clothes; the rest are extras for rain, wind, sun or a swing. */
    final int clothes;
    /** A line about later, "TURNING COLDER: LOW 41° BY 9P", or "" when the day holds steady. */
    final String later;
    /** The temperature later, °F, behind {@link #later}, or NaN. */
    final double laterF;

    private Outfit(double feelsF, String headline, List<String> items, int clothes, String later, double laterF) {
        this.feelsF = feelsF;
        this.headline = headline;
        this.items = items;
        this.clothes = clothes;
        this.later = later;
        this.laterF = laterF;
    }

    static int band(double feelsF) {
        for (int i = 0; i < BANDS.length; i++) if (Math.round(feelsF) <= BANDS[i]) return i;
        return BANDS.length;
    }

    /** The feels-like now: the NWS wind chill or heat index, or the temperature when neither applies. */
    static double feels(Report r) {
        return r == null ? Double.NaN : !Double.isNaN(r.feelsF) ? r.feelsF : r.tempF;
    }

    /** The outfit for a report, or null without a temperature now. uv is the index now, or -1 when unknown. */
    static Outfit of(Report r, int uv) {
        double f = feels(r);
        if (Double.isNaN(f)) return null;
        int band = band(f);
        List<String> items = new ArrayList<>();
        for (String s : CLOTHES[band]) items.add(s);

        int pop = -1, n = Math.min(12, r.hours.size());
        boolean snow = r.sky == Report.Sky.SNOW, storm = r.sky == Report.Sky.STORM;
        boolean wet = r.sky == Report.Sky.RAIN || snow || storm;
        // The swing compares temperatures, not feels-like, as the hourly forecast has only temperatures.
        double base = Double.isNaN(r.tempF) ? f : r.tempF;
        double lo = base, hi = base, loT = Double.NaN, hiT = Double.NaN;
        String loAt = "", hiAt = "";
        for (int i = 0; i < n; i++) {
            Report.Hour h = r.hours.get(i);
            pop = Math.max(pop, h.pop);
            snow |= h.sky == Report.Sky.SNOW && h.pop >= 30;
            storm |= h.sky == Report.Sky.STORM && h.pop >= 30;
            if (Double.isNaN(h.tempF)) continue;
            if (h.tempF < lo) { lo = h.tempF; loT = h.tempF; loAt = h.label; }
            if (h.tempF > hi) { hi = h.tempF; hiT = h.tempF; hiAt = h.label; }
        }
        if (snow && (wet || pop >= 30)) items.add("WATERPROOF BOOTS");
        else if (wet || pop >= 40) items.add(storm ? "RAIN JACKET; STORMS POSSIBLE" : "UMBRELLA OR RAIN JACKET");
        double wind = Math.max(nz(r.windMph), nz(r.gustMph) * 0.8);
        if (wind >= 20 && band <= 3) items.add("WIND-PROOF OUTER LAYER");
        else if (wind >= 20) items.add("A WINDBREAKER");
        if (uv >= 6) items.add("SUNSCREEN & SUNGLASSES");
        else if (uv >= 3 && band >= 4) items.add("SUNGLASSES");

        String later = "";
        double laterF = Double.NaN;
        if (!Double.isNaN(loT) && base - loT >= SWING_F) {
            later = "TURNING COLDER: DOWN TO %s" + (loAt.isEmpty() ? "" : " BY " + loAt);
            laterF = loT;
        } else if (!Double.isNaN(hiT) && hiT - base >= SWING_F) {
            later = "WARMING UP: UP TO %s" + (hiAt.isEmpty() ? "" : " BY " + hiAt);
            laterF = hiT;
        }
        if (!later.isEmpty()) items.add("DRESS IN LAYERS");
        return new Outfit(f, HEADLINES[band], items, CLOTHES[band].length, later, laterF);
    }

    private static double nz(double v) {
        return Double.isNaN(v) ? 0 : v;
    }
}
