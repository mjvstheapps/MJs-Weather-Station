package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The day planner's scale: what makes a day EXCELLENT, GOOD, FAIR or POOR, and the reason shown. */
public class DayScoreTest {
    private static Report.Period day(double tempF, Report.Sky sky, int pop, double windMph) {
        Report.Period p = new Report.Period();
        p.tempF = tempF;
        p.sky = sky;
        p.pop = pop;
        p.windMph = windMph;
        return p;
    }

    private static void check(String grade, String reason, Report.Period p) {
        DayScore s = DayScore.of(p);
        assertEquals("score " + s.score, grade, s.grade());
        assertEquals(reason, s.reason());
    }

    @Test
    public void thresholds() {
        assertEquals("EXCELLENT", DayScore.grade(85));
        assertEquals("GOOD", DayScore.grade(84));
        assertEquals("GOOD", DayScore.grade(70));
        assertEquals("FAIR", DayScore.grade(69));
        assertEquals("FAIR", DayScore.grade(50));
        assertEquals("POOR", DayScore.grade(49));
    }

    @Test
    public void aMildDryCalmDayIsExcellent() {
        assertEquals(100, DayScore.of(day(75, Report.Sky.CLEAR, 0, 5)).score);
        check("EXCELLENT", "GREAT FOR THE OUTDOORS", day(75, Report.Sky.CLEAR, 0, 5));
        check("EXCELLENT", "MILD, SOME CLOUDS", day(72, Report.Sky.CLOUDY, 0, 8));
        check("EXCELLENT", "A STRAY SHOWER", day(74, Report.Sky.PARTLY, 20, 5));
    }

    @Test
    public void heatCostsTwiceWhatColdDoes() {
        check("GOOD", "HOT", day(90, Report.Sky.CLEAR, 0, 5));
        check("FAIR", "VERY HOT", day(95, Report.Sky.CLEAR, 0, 5));
        check("POOR", "VERY HOT", day(100, Report.Sky.CLEAR, 0, 5));
        check("GOOD", "CHILLY", day(50, Report.Sky.CLEAR, 0, 5));
        check("FAIR", "COLD", day(35, Report.Sky.CLEAR, 0, 5));
        check("POOR", "COLD", day(20, Report.Sky.CLEAR, 0, 5));
    }

    @Test
    public void rainAndStorms() {
        check("GOOD", "SHOWERS POSSIBLE", day(75, Report.Sky.PARTLY, 30, 5));
        check("FAIR", "RAIN LIKELY", day(75, Report.Sky.RAIN, 50, 5));
        check("POOR", "RAIN LIKELY", day(75, Report.Sky.RAIN, 80, 5));
        check("POOR", "STORMS LIKELY", day(78, Report.Sky.STORM, 70, 5));
        check("FAIR", "STORMS POSSIBLE", day(78, Report.Sky.STORM, 30, 5));
        // Rain in the forecast without a chance still costs.
        check("FAIR", "RAIN LIKELY", day(75, Report.Sky.RAIN, -1, 5));
    }

    @Test
    public void wind() {
        check("GOOD", "WINDY", day(75, Report.Sky.CLEAR, 0, 25));
        // Wind alone never costs more than 30; with a chilly day it makes FAIR.
        check("FAIR", "WINDY", day(55, Report.Sky.CLEAR, 0, 40));
    }

    @Test
    public void unknownNumbersCostNothing() {
        check("EXCELLENT", "GREAT FOR THE OUTDOORS", day(Double.NaN, Report.Sky.CLEAR, -1, Double.NaN));
    }
}
