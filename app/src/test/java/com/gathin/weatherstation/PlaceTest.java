package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Saved places, the towns around, the settings' small helpers and the holidays. */
public class PlaceTest {
    @Test
    public void savedPlacesSurviveARoundTrip() {
        List<Place> l = new ArrayList<>();
        l.add(new Place("Roanoke, VA", 37.27097, -79.94143));
        l.add(new Place("Odd|Name", 1, 2));
        List<Place> back = Place.decode(Place.encode(l));
        assertEquals(2, back.size());
        assertEquals("Roanoke, VA", back.get(0).name);
        assertEquals(-79.94143, back.get(0).lon, 1e-9);
        assertEquals("Odd Name", back.get(1).name);
        assertTrue(Place.decode("junk\nx|y|z").isEmpty());
        assertTrue(Place.decode("").isEmpty());
    }

    @Test
    public void theOldestPlaceMakesRoom() {
        List<Place> l = new ArrayList<>();
        for (int i = 0; i < Place.MAX_SAVED + 2; i++) l = Place.with(l, new Place("P" + i, i, i));
        assertEquals(Place.MAX_SAVED, l.size());
        assertEquals("P2", l.get(0).name);
        assertEquals(Place.MAX_SAVED, Place.with(l, new Place("Again", 3, 3)).size());
        assertEquals(Place.MAX_SAVED - 1, Place.without(l, new Place("", 3, 3)).size());
    }

    @Test
    public void statesAreShortened() {
        assertEquals("VA", Place.stateCode("Virginia"));
        assertEquals("WV", Place.stateCode("West Virginia"));
        assertEquals("WA", Place.stateCode("Washington"));
        assertEquals("KS", Place.stateCode("Kansas"));
        assertEquals("AR", Place.stateCode("Arkansas"));
        assertEquals("Elsewhere", Place.stateCode("Elsewhere"));
    }

    @Test
    public void townsFromStationNames() {
        assertEquals("Lynchburg", Nws.town("Lynchburg, Lynchburg Regional Airport"));
        assertEquals("Danville", Nws.town("Danville Regional Airport"));
        assertEquals("Dublin", Nws.town("Dublin / New River Valley"));
    }

    @Test
    public void howFarAndWhichWay() {
        assertEquals(41, Nws.miles(37.27, -79.94, 37.3267, -79.2004), 1);
        assertEquals("E", Nws.way(37.27, -79.94, 37.3267, -79.2004));
        assertEquals("S", Nws.way(37.27, -79.94, 36.63, -80.02));
    }

    @Test
    public void stationsTooNearOrTooFarAreLeftOut() {
        Nws.Point p = new Nws.Point(37.27, -79.94);
        p.stops.add(new Nws.Stop("KROA", "Roanoke, Airport", 37.32, -79.97));
        p.stops.add(new Nws.Stop("VA099", "Roadside", 37.3, -79.4));
        p.stops.add(new Nws.Stop("KLYH", "Lynchburg, Airport", 37.33, -79.2));
        p.stops.add(new Nws.Stop("KLYX", "Lynchburg, Heliport", 37.7, -79.2));
        p.stops.add(new Nws.Stop("KRIC", "Richmond, Airport", 37.5, -77.32));
        List<Nws.Stop> l = Nws.around(p);
        assertEquals(1, l.size());
        assertEquals("KLYH", l.get(0).id);
    }

    @Test
    public void theHourlyForecastStandsInForAReading() {
        Report r = new Report();
        Report.Period today = new Report.Period();
        today.tempF = 58;
        r.periods.add(today);
        Nws.estimate(r);
        assertTrue(Double.isNaN(r.tempF));
        Report.Hour h = new Report.Hour();
        h.tempF = 31;
        r.hours.add(h);
        Nws.estimate(r);
        assertEquals(31, r.tempF, 0);
        assertTrue(r.estimated);
    }

    @Test
    public void hoursOnA24HourClock() {
        assertEquals("15:00", Units.hour("3P", true));
        assertEquals("00:00", Units.hour("12A", true));
        assertEquals("12:00", Units.hour("12P", true));
        assertEquals("3P", Units.hour("3P", false));
        assertEquals("", Units.hour("", true));
    }

    @Test
    public void songsLeftOut() {
        assertEquals(Jazz.SONGS.length, Jazz.allowed(0).size());
        assertEquals(Jazz.SONGS.length - 2, Jazz.allowed(0b101).size());
        assertEquals(Jazz.SONGS.length, Jazz.allowed((1 << Jazz.SONGS.length) - 1).size());
    }

    @Test
    public void holidays() {
        assertEquals(Holiday.THANKSGIVING, Holiday.on(2026, 11, 26));
        assertNull(Holiday.on(2026, 11, 19));
        assertEquals(Holiday.THANKSGIVING, Holiday.on(2027, 11, 25));
        assertEquals(Holiday.NEW_YEAR, Holiday.on(2026, 12, 31));
        assertEquals(Holiday.CHRISTMAS, Holiday.on(2026, 12, 25));
        assertEquals(Holiday.WINTER, Holiday.on(2026, 12, 27));
        assertNull(Holiday.on(2027, 1, 2));
    }
}
