package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What to wear: the band by feels-like, and the extras for rain, wind, sun and a swing in temperature. */
public class OutfitTest {
    private static Report now(double tempF) {
        Report r = new Report();
        r.tempF = tempF;
        r.sky = Report.Sky.CLEAR;
        return r;
    }

    private static Report.Hour hour(String label, double tempF, Report.Sky sky, int pop) {
        Report.Hour h = new Report.Hour();
        h.label = label;
        h.tempF = tempF;
        h.sky = sky;
        h.pop = pop;
        return h;
    }

    @Test
    public void bands() {
        assertEquals(0, Outfit.band(10));
        assertEquals(0, Outfit.band(20));
        assertEquals(1, Outfit.band(21));
        assertEquals(2, Outfit.band(50));
        assertEquals(3, Outfit.band(60));
        assertEquals(4, Outfit.band(72));
        assertEquals(5, Outfit.band(85));
    }

    @Test
    public void theFeelsLikeWinsOverTheTemperature() {
        Report r = now(40);
        r.feelsF = 28;
        Outfit o = Outfit.of(r, -1);
        assertEquals(28, o.feelsF, 0);
        assertEquals("COLD: DRESS WARM", o.headline);
        assertEquals("WINTER COAT", o.items.get(0));
    }

    @Test
    public void noTemperatureNoOutfit() {
        assertNull(Outfit.of(null, -1));
        assertNull(Outfit.of(new Report(), -1));
    }

    @Test
    public void aSteadyMildDayHasOnlyClothes() {
        Report r = now(70);
        for (int i = 0; i < 12; i++) r.hours.add(hour(i + "P", 70, Report.Sky.CLEAR, 0));
        Outfit o = Outfit.of(r, 1);
        assertEquals("T-SHIRT WEATHER", o.headline);
        assertEquals(o.clothes, o.items.size());
        assertEquals("", o.later);
    }

    @Test
    public void rainAheadBringsAnUmbrella() {
        Report r = now(60);
        r.hours.add(hour("2P", 60, Report.Sky.CLOUDY, 10));
        r.hours.add(hour("3P", 59, Report.Sky.RAIN, 60));
        assertTrue(Outfit.of(r, -1).items.contains("UMBRELLA OR RAIN JACKET"));
        r.hours.get(1).sky = Report.Sky.STORM;
        assertTrue(Outfit.of(r, -1).items.contains("RAIN JACKET; STORMS POSSIBLE"));
    }

    @Test
    public void snowBringsBoots() {
        Report r = now(28);
        r.sky = Report.Sky.SNOW;
        assertTrue(Outfit.of(r, -1).items.contains("WATERPROOF BOOTS"));
    }

    @Test
    public void windAndSun() {
        Report r = now(45);
        r.windMph = 25;
        assertTrue(Outfit.of(r, -1).items.contains("WIND-PROOF OUTER LAYER"));
        r = now(80);
        r.gustMph = 30;
        Outfit o = Outfit.of(r, 7);
        assertTrue(o.items.contains("A WINDBREAKER"));
        assertTrue(o.items.contains("SUNSCREEN & SUNGLASSES"));
        assertTrue(Outfit.of(now(75), 4).items.contains("SUNGLASSES"));
        assertFalse(Outfit.of(now(50), 4).items.contains("SUNGLASSES"));
    }

    @Test
    public void aBigDropSaysDressInLayers() {
        Report r = now(70);
        r.hours.add(hour("6P", 62, Report.Sky.CLEAR, 0));
        r.hours.add(hour("9P", 52, Report.Sky.CLEAR, 0));
        Outfit o = Outfit.of(r, -1);
        assertEquals("TURNING COLDER: DOWN TO %s BY 9P", o.later);
        assertEquals(52, o.laterF, 0);
        assertTrue(o.items.contains("DRESS IN LAYERS"));
    }

    @Test
    public void aBigRiseSaysSo() {
        Report r = now(45);
        r.hours.add(hour("2P", 64, Report.Sky.CLEAR, 0));
        Outfit o = Outfit.of(r, -1);
        assertEquals("WARMING UP: UP TO %s BY 2P", o.later);
    }
}
