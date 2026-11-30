package com.gathin.weatherstation;

import java.util.ArrayList;
import java.util.List;

/** One read of the National Weather Service for one place. Missing numbers are NaN. */
final class Report {

    /** The kind of sky a scene or an icon draws. */
    enum Sky { CLEAR, PARTLY, CLOUDY, RAIN, STORM, SNOW, FOG }

    /** A forecast period: "Tonight", "Sunday", ... */
    static final class Period {
        String name = "";
        boolean day = true;
        double tempF = Double.NaN;
        String wind = "";
        String windDir = "";
        double windMph = Double.NaN;
        String shortText = "";
        String detail = "";
        Sky sky = Sky.CLOUDY;
        int pop = -1;
        /** Day of the week the period starts, "SUN", or "" when the start time could not be read. */
        String weekday = "";
    }

    /** An hour of the hourly forecast. */
    static final class Hour {
        String label = "";
        double tempF = Double.NaN;
        Sky sky = Sky.CLOUDY;
        boolean day = true;
        /** Chance of precipitation, 0-100, or -1 when the hour did not carry one. */
        int pop = -1;
    }

    String place = "";
    String radarStation = "";
    String state = "";
    double lat = Double.NaN, lon = Double.NaN;

    // The latest observation.
    String condition = "";
    Sky sky = Sky.CLOUDY;
    boolean day = true;
    double tempF = Double.NaN;
    double feelsF = Double.NaN;
    double dewpointF = Double.NaN;
    double humidity = Double.NaN;
    String windDir = "";
    double windMph = Double.NaN;
    double gustMph = Double.NaN;
    double pressureIn = Double.NaN;
    double visibilityMi = Double.NaN;
    /** The 3-hour barometric tendency: -1 falling, 0 steady, +1 rising; NaN-ish when unknown (left 0). */
    int pressureTrend = 0;
    boolean pressureTrendKnown = false;

    final List<Period> periods = new ArrayList<>();
    final List<Hour> hours = new ArrayList<>();
    final List<String> alerts = new ArrayList<>();
    /** The first local alert's NWS headline, "Wind Advisory issued November 7 at 3:12PM EST until ...". */
    String alertHeadline = "";
    /** Alerts anywhere in the state, one ticker line each. */
    final List<String> regional = new ArrayList<>();

    long fetchedAt;
    /** Set once the alerts were dropped as too old: whether any are in effect is then unknown. */
    boolean alertsStale;

    boolean hasNow() {
        return !Double.isNaN(tempF);
    }
}
