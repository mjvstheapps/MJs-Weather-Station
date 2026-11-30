package com.gathin.weatherstation;

/**
 * How good a day is for being outside, 0 to 100, and the one thing that cost it most. Every day starts at 100 and
 * loses points for each factor, each with its own cap, so one bad thing cannot hide behind another:
 *
 * <ul>
 *   <li>Temperature, by the day's high: nothing from 68 to 80 °F, 1.5 a degree below (50 °F loses 27), 3 a degree
 *       above (90 °F loses 30), at most 60.</li>
 *   <li>Rain or snow: the larger of the rain chance and the sky's own rating, never both. Rain costs 0.65 a
 *       percent (30% loses 20, 80% loses 52), at least 35 when rain is forecast without a chance; storms at least
 *       40 and 0.8 a percent (70% loses 56); snow at least 30 and 0.6 a percent.</li>
 *   <li>Wind over 15 mph: 2 a mph (25 mph loses 20), at most 30.</li>
 *   <li>Sky, on a dry day only: fog 10, overcast 8, partly cloudy 2.</li>
 * </ul>
 *
 * Grades: EXCELLENT from 85 (a mild, dry, light-wind day), GOOD from 70 (one small drawback), FAIR from 50 (one real
 * drawback, or two small ones), POOR below 50 (rain or storms likely, or a hard cold or heat day).
 */
final class DayScore {
    static final int EXCELLENT = 85, GOOD = 70, FAIR = 50;

    enum Factor { NONE, COLD, HOT, RAIN, STORMS, SNOW, WIND, FOG, CLOUDS }

    final int score;
    /** What cost the most points, or NONE when nothing cost more than a couple. */
    final Factor worst;
    /** The rain chance or the high behind the reason, for its wording. */
    private final int pop;
    private final double tempF;

    private DayScore(int score, Factor worst, int pop, double tempF) {
        this.score = score;
        this.worst = worst;
        this.pop = pop;
        this.tempF = tempF;
    }

    static DayScore of(Report.Period p) {
        double temp = 0, wet = 0, wind = 0, sky = 0;
        Factor tempF = Factor.NONE, wetF = Factor.NONE, skyF = Factor.NONE;
        if (!Double.isNaN(p.tempF)) {
            if (p.tempF < 68) { temp = (68 - p.tempF) * 1.5; tempF = Factor.COLD; }
            else if (p.tempF > 80) { temp = (p.tempF - 80) * 3; tempF = Factor.HOT; }
            temp = Math.min(60, temp);
        }
        int pop = Math.max(0, p.pop);
        switch (p.sky) {
            case STORM: wet = Math.max(40, pop * 0.8); wetF = Factor.STORMS; break;
            case SNOW: wet = Math.max(30, pop * 0.6); wetF = Factor.SNOW; break;
            case RAIN: wet = Math.max(p.pop < 0 ? 35 : 0, pop * 0.65); wetF = Factor.RAIN; break;
            default: wet = pop * 0.65; wetF = Factor.RAIN; break;
        }
        if (!Double.isNaN(p.windMph)) wind = Math.min(30, Math.max(0, p.windMph - 15) * 2);
        if (wet < 10) {
            switch (p.sky) {
                case FOG: sky = 10; skyF = Factor.FOG; break;
                case CLOUDY: sky = 8; skyF = Factor.CLOUDS; break;
                case PARTLY: sky = 2; skyF = Factor.CLOUDS; break;
                default: break;
            }
        }
        int score = (int) Math.max(0, Math.min(100, Math.round(100 - temp - wet - wind - sky)));
        Factor worst = Factor.NONE;
        double most = 3;
        if (temp > most) { most = temp; worst = tempF; }
        if (wet > most) { most = wet; worst = wetF; }
        if (wind > most) { most = wind; worst = Factor.WIND; }
        if (sky > most) worst = skyF;
        return new DayScore(score, worst, p.pop, p.tempF);
    }

    static String grade(int score) {
        return score >= EXCELLENT ? "EXCELLENT" : score >= GOOD ? "GOOD" : score >= FAIR ? "FAIR" : "POOR";
    }

    String grade() {
        return grade(score);
    }

    /** The one-line reason: the factor that cost the most, or praise when none cost much. */
    String reason() {
        switch (worst) {
            case STORMS: return pop >= 50 ? "STORMS LIKELY" : "STORMS POSSIBLE";
            case SNOW: return pop >= 50 ? "SNOW LIKELY" : "SNOW POSSIBLE";
            case RAIN: return pop >= 50 || pop < 0 ? "RAIN LIKELY" : pop >= 25 ? "SHOWERS POSSIBLE" : "A STRAY SHOWER";
            case COLD: return tempF < 40 ? "COLD" : tempF < 55 ? "CHILLY" : "COOL";
            case HOT: return tempF >= 95 ? "VERY HOT" : tempF >= 88 ? "HOT" : "WARM";
            case WIND: return "WINDY";
            case FOG: return "FOG OR HAZE";
            case CLOUDS: return score >= EXCELLENT ? "MILD, SOME CLOUDS" : "GREY SKIES";
            default: return "GREAT FOR THE OUTDOORS";
        }
    }
}
