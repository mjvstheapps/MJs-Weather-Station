package com.gathin.weatherstation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class UnitsTest {
    @Test
    public void temperatures() {
        assertEquals("63°", Units.temp(63, false));
        assertEquals("17°", Units.temp(63, true));
        assertEquals("0°", Units.temp(32, true));
        assertEquals("--", Units.temp(Double.NaN, false));
        assertEquals("17", Units.tempNum(63, true));
    }

    @Test
    public void windPressureVisibility() {
        Report r = new Report();
        r.windMph = 18;
        r.gustMph = 29;
        r.windDir = "NW";
        assertEquals("NW 18 MPH G29", Units.wind(r, false));
        assertEquals("NW 29 KM/H G47", Units.wind(r, true));
        r.windMph = 0.4;
        assertEquals("CALM", Units.wind(r, false));

        assertEquals("29.80 IN", Units.pressure(29.80, false));
        assertEquals("1009 HPA", Units.pressure(29.80, true));
        assertEquals("10 MI", Units.visibility(10, false));
        assertEquals("16 KM", Units.visibility(10, true));
    }

    @Test
    public void uvCategories() {
        assertEquals("LOW", Uv.category(0));
        assertEquals("LOW", Uv.category(2));
        assertEquals("MODERATE", Uv.category(5));
        assertEquals("HIGH", Uv.category(7));
        assertEquals("VERY HIGH", Uv.category(9));
        assertEquals("EXTREME", Uv.category(12));
    }
}
