package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

/** Which alerts come first, which break in, and when the station may say that there are none. */
public class AlertsTest {
    private static Alerts.Alert alert(String event, String severity, String urgency) {
        Alerts.Alert a = new Alerts.Alert();
        a.event = a.key = event;
        a.severity = severity;
        a.urgency = urgency;
        return a;
    }

    private static final Alerts.Alert TORNADO = alert("Tornado Warning", "Extreme", "Immediate"),
            FLASH = alert("Flash Flood Warning", "Severe", "Immediate"),
            WINTER = alert("Winter Storm Warning", "Severe", "Expected"),
            WATCH = alert("Tornado Watch", "Extreme", "Future"),
            WIND = alert("Wind Advisory", "Moderate", "Expected"),
            NOTE = alert("Special Weather Statement", "Moderate", "Expected");

    @Test
    public void theWorstComesFirst() {
        List<Alerts.Alert> l = new ArrayList<>(Arrays.asList(WIND, NOTE, WATCH, WINTER, TORNADO, FLASH));
        Alerts.sort(l);
        assertEquals(Arrays.asList(TORNADO, FLASH, WINTER, WATCH, WIND, NOTE), l);
    }

    @Test
    public void levelsLetTheRightAlertsIn() {
        assertTrue(WINTER.passes(Alerts.WARNINGS));
        assertFalse(WATCH.passes(Alerts.WARNINGS));
        assertTrue(WATCH.passes(Alerts.WATCHES));
        assertFalse(WIND.passes(Alerts.WATCHES));
        assertTrue(NOTE.passes(Alerts.ALL));
        assertFalse(TORNADO.passes(Alerts.OFF));
    }

    @Test
    public void quietHoursLetOnlyDangerThrough() {
        assertTrue(Alerts.breaksIn(TORNADO, Alerts.WARNINGS, true, true));
        assertTrue(Alerts.breaksIn(FLASH, Alerts.WARNINGS, true, true));
        assertFalse(Alerts.breaksIn(WINTER, Alerts.WARNINGS, true, true));
        assertFalse(Alerts.breaksIn(TORNADO, Alerts.WARNINGS, true, false));
        assertTrue(Alerts.breaksIn(WINTER, Alerts.WARNINGS, false, true));
    }

    @Test
    public void quietHoursRunPastMidnight() {
        assertTrue(Alerts.quiet(true, 22, 7, 23));
        assertTrue(Alerts.quiet(true, 22, 7, 6));
        assertFalse(Alerts.quiet(true, 22, 7, 7));
        assertFalse(Alerts.quiet(true, 22, 7, 12));
        assertTrue(Alerts.quiet(true, 13, 15, 14));
        assertFalse(Alerts.quiet(false, 22, 7, 23));
    }

    @Test
    public void noAlertsIsOnlySaidAfterAGoodRead() {
        Alerts a = new Alerts();
        assertFalse(a.clear(1000));
        assertTrue(a.unknown(1000));
        a.localAt = a.regionalAt = 1000;
        assertTrue(a.clear(2000));
        assertFalse(a.clear(1000 + Alerts.CLEAR_MS + 1));
        assertTrue(a.unknown(1000 + Alerts.CLEAR_MS + 1));
        a.local.add(WIND);
        assertFalse(a.clear(2000));
    }

    @Test
    public void oldAndFinishedAlertsGo() {
        Alerts a = new Alerts();
        Alerts.Alert ends = alert("Wind Advisory", "Moderate", "Expected");
        ends.ends = 5000;
        a.local.add(ends);
        a.local.add(TORNADO);
        a.localAt = 0;
        a.expire(10, 4000);
        assertEquals(2, a.local.size());
        a.expire(10, 6000);
        assertEquals(1, a.local.size());
        a.expire(Alerts.MAX_MS + 1, 6000);
        assertTrue(a.local.isEmpty());
    }

    @Test
    public void whatIsHappeningIsPickedOut() {
        Alerts.Alert a = new Alerts.Alert();
        a.description = "* WHAT...Snow expected. Up to\nsix inches.\n\n* WHERE...Roanoke.";
        assertEquals("Snow expected. Up to six inches.", a.what());
        a.description = "The National Weather Service has issued a\n\n* Tornado Warning for...\n\n* At 430 PM EST, a tornado\n"
                + "was near Salem.\n\nHAZARD...Tornado.";
        assertEquals("At 430 PM EST, a tornado was near Salem.", a.what());
        a.instruction = "Take cover now!\n\nStay away from\nwindows.";
        assertEquals("Take cover now! Stay away from windows.", a.advice());
    }

    @Test
    public void updatesOfOneAlertShareAKey() {
        assertEquals("KRNK.TO.W.0012", Nws.alertKey("/O.NEW.KRNK.TO.W.0012.260427T2030Z-260427T2100Z/", "Tornado Warning"));
        assertEquals("KRNK.TO.W.0012", Nws.alertKey("/O.CON.KRNK.TO.W.0012.000000T0000Z-260427T2100Z/", "Tornado Warning"));
        assertEquals("Special Weather Statement", Nws.alertKey("", "Special Weather Statement"));
    }

    @Test
    public void theBulletinReadsWell() {
        Alerts.Alert a = alert("Ice Storm Warning", "Severe", "Expected");
        a.description = "* WHAT...Ice up to a half inch.";
        a.instruction = "Stay home.";
        String s = Station.bulletin(a, Arrays.asList("Wind Advisory"), null, false);
        assertEquals("Attention. The National Weather Service has issued an Ice Storm Warning for your area. "
                + "Ice up to a half inch. Stay home. Also in effect: Wind Advisory.", s);
        assertEquals("One. Two.", Alerts.sentences("One. Two.", 50));
    }

    @Test
    public void theEndNamesTheDayUnlessItIsToday() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        // 2001-01-01 07:00 UTC, a Monday.
        assertEquals("7:00 AM Monday", Station.until(978332400000L, utc, false));
        assertEquals("07:00 Monday", Station.until(978332400000L, utc, true));
    }
}
