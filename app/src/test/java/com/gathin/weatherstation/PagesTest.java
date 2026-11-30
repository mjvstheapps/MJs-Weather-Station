package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Pages without data stay out of the cycle, and come back when their data arrives. */
public class PagesTest {
    private static final Page[] CYCLE = {Page.CONDITIONS, Page.ALERT, Page.LOCAL, Page.EXTENDED, Page.PLANNER,
            Page.HOURLY, Page.PRECIP, Page.ALMANAC, Page.RADAR, Page.IDENT, Page.WEAR};

    private static Report.Period period(boolean day) {
        Report.Period p = new Report.Period();
        p.day = day;
        return p;
    }

    private static Report.Hour hour(int pop) {
        Report.Hour h = new Report.Hour();
        h.pop = pop;
        return h;
    }

    private static Report full() {
        Report r = new Report();
        r.tempF = 50;
        r.lat = 40;
        r.lon = -75;
        r.periods.add(period(true));
        r.periods.add(period(false));
        r.periods.add(period(true));
        r.hours.add(hour(10));
        r.hours.add(hour(20));
        r.alerts.add("Wind Advisory");
        return r;
    }

    @Test
    public void withNothingOnlyConditionsShows() {
        for (Page p : CYCLE) assertEquals(p.name(), p == Page.CONDITIONS, Pages.has(p, null, false));
        assertEquals(0, Pages.next(CYCLE, 0, 1, null, false));
        assertEquals(0, Pages.next(CYCLE, 4, -1, null, false));
    }

    @Test
    public void withEverythingEveryPageShows() {
        for (Page p : CYCLE) assertTrue(p.name(), Pages.has(p, full(), true));
    }

    @Test
    public void conditionsWithoutAReadingIsSkippedWhenOtherPagesHaveData() {
        Report r = full();
        r.tempF = Double.NaN;
        assertFalse(Pages.has(Page.CONDITIONS, r, false));
        assertEquals(1, Pages.next(CYCLE, CYCLE.length - 1, 1, r, false));
    }

    @Test
    public void theRadarPageFollowsTheRadar() {
        Report r = full();
        assertFalse(Pages.has(Page.RADAR, r, false));
        assertEquals(9, Pages.next(CYCLE, 7, 1, r, false));
        assertEquals(8, Pages.next(CYCLE, 7, 1, r, true));
    }

    @Test
    public void quietWeatherSkipsTheAlertPage() {
        Report r = full();
        r.alerts.clear();
        assertFalse(Pages.has(Page.ALERT, r, true));
        assertEquals(2, Pages.next(CYCLE, 0, 1, r, true));
        r.regional.add("FLOOD WATCH: THE COAST");
        assertTrue(Pages.has(Page.ALERT, r, true));
    }

    @Test
    public void extendedAndPlannerNeedADayAfterToday() {
        Report r = full();
        r.periods.remove(2);
        assertFalse(Pages.has(Page.EXTENDED, r, true));
        assertFalse(Pages.has(Page.PLANNER, r, true));
        assertTrue(Pages.has(Page.LOCAL, r, true));
    }

    @Test
    public void precipNeedsARainChance() {
        Report r = full();
        r.hours.clear();
        r.hours.add(hour(-1));
        r.hours.add(hour(-1));
        assertTrue(Pages.has(Page.HOURLY, r, true));
        assertFalse(Pages.has(Page.PRECIP, r, true));
        r.hours.remove(1);
        assertFalse(Pages.has(Page.HOURLY, r, true));
    }

    @Test
    public void precipNeedsANotableChance() {
        Report r = full();
        r.hours.clear();
        r.hours.add(hour(3));
        r.hours.add(hour(15));
        assertFalse(Pages.has(Page.PRECIP, r, true));
        r.hours.add(hour(30));
        assertTrue(Pages.has(Page.PRECIP, r, true));
    }

    @Test
    public void whatToWearNeedsATemperature() {
        Report r = full();
        assertTrue(Pages.has(Page.WEAR, r, false));
        r.tempF = Double.NaN;
        assertFalse(Pages.has(Page.WEAR, r, false));
        r.feelsF = 30;
        assertTrue(Pages.has(Page.WEAR, r, false));
    }

    @Test
    public void theIdentIsSkippedWhenNoPageHasData() {
        assertFalse(Pages.has(Page.IDENT, null, false));
        assertTrue(Pages.has(Page.IDENT, null, true));
    }

    @Test
    public void oldAlertsAreDroppedAndMarkedUnknown() {
        Report r = full();
        r.regional.add("FLOOD WATCH: THE COAST");
        r.alertHeadline = "Wind Advisory issued";
        assertSame(r, Pages.expire(r, Pages.ALERTS_MAX_MS));
        assertFalse(r.alertsStale);
        assertSame(r, Pages.expire(r, Pages.ALERTS_MAX_MS + 1));
        assertTrue(r.alerts.isEmpty());
        assertTrue(r.regional.isEmpty());
        assertEquals("", r.alertHeadline);
        assertTrue(r.alertsStale);
        assertFalse(Pages.has(Page.ALERT, r, true));
        assertTrue(Pages.has(Page.LOCAL, r, true));
    }

    @Test
    public void anOldReportIsDropped() {
        assertSame(null, Pages.expire(null, 0));
        Report r = full();
        assertSame(r, Pages.expire(r, Pages.REPORT_MAX_MS));
        assertNull(Pages.expire(r, Pages.REPORT_MAX_MS + 1));
    }

    @Test
    public void fiveDaysPairedWithTheirNights() {
        Report r = new Report();
        // Today, tonight, then six more days and nights: fourteen periods, as the NWS sends.
        for (int i = 0; i < 14; i++) {
            Report.Period p = period(i % 2 == 0);
            p.name = "P" + i;
            r.periods.add(p);
        }
        java.util.List<Report.Period[]> planner = Pages.dayPairs(r, false, 5);
        assertEquals(5, planner.size());
        assertEquals("P0", planner.get(0)[0].name);
        assertEquals("P1", planner.get(0)[1].name);
        java.util.List<Report.Period[]> extended = Pages.dayPairs(r, true, 5);
        assertEquals(5, extended.size());
        assertEquals("P2", extended.get(0)[0].name);
        assertEquals("P10", extended.get(4)[0].name);
        // Starting at night, tomorrow is the first day and the last day has no night after it.
        r.periods.remove(0);
        r.periods.remove(r.periods.size() - 1);
        java.util.List<Report.Period[]> late = Pages.dayPairs(r, true, 7);
        assertEquals("P2", late.get(0)[0].name);
        assertNull(late.get(late.size() - 1)[1]);
    }
}
