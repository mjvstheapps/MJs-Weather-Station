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
        /** When the hour starts and ends, epoch milliseconds, or 0 when not given. */
        long start, end;
        String shortText = "";
        double windMph = Double.NaN;
        String windDir = "";
        double tempF = Double.NaN;
        Sky sky = Sky.CLOUDY;
        boolean day = true;
        /** Chance of precipitation, 0-100, or -1 when the hour did not carry one. */
        int pop = -1;
    }

    /** The latest reading of another town, for the regional page. */
    static final class Town {
        String name = "";
        double miles;
        /** Which way it lies from the place, "NE". */
        String way = "";
        final Report now = new Report();
    }

    /** The place's own time zone, for the sun and the moon; null means the TV's. */
    java.util.TimeZone zone;
    /** True when no station had a fresh reading and the numbers now come from the hourly forecast. */
    boolean estimated;
    /** When the reading was taken, epoch milliseconds, or 0. */
    long observedAt;
    /** When the forecast and the hours were read, epoch milliseconds; older parts carry over a failed read. */
    long periodsAt, hoursAt;
    /** True when some part could not be read, so the next read comes sooner. */
    boolean partial;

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

    long fetchedAt;

    java.util.TimeZone zone() {
        return zone == null ? java.util.TimeZone.getDefault() : zone;
    }

    boolean hasNow() {
        return !Double.isNaN(tempF);
    }
}
