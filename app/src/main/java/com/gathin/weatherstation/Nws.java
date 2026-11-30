package com.gathin.weatherstation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.TextStyle;
import java.util.Locale;

/**
 * The National Weather Service API (api.weather.gov, no key, US only) and its radar images (radar.weather.gov,
 * public domain), plus ipwho.is for a rough location when none is set. Every call blocks: callers run them off the
 * UI thread. The NWS asks for a User-Agent that names the app; nothing about the viewer goes in it.
 */
final class Nws {
    private static final String AGENT = "WeatherStationScreensaver/1.0 (Android TV; cleanyourtv add-on)";
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_BYTES = 8 << 20;

    private Nws() { }

    /** Where a forecast is for: the point's forecast links, once read. */
    static final class Point {
        final double lat, lon;
        String place = "";
        String state = "";
        String forecast, hourly, stations, radar = "";
        String station;

        Point(double lat, double lon) {
            this.lat = lat;
            this.lon = lon;
        }
    }

    /** The TV's rough location from its internet address: {lat, lon} and the city in {@code name[0]}. */
    static double[] locate(String[] name) throws IOException, JSONException {
        JSONObject r = new JSONObject(text("https://ipwho.is/?fields=success,city,region_code,latitude,longitude", false));
        if (!r.optBoolean("success")) throw new IOException("no location for this address");
        name[0] = r.optString("city", "");
        return new double[] {r.getDouble("latitude"), r.getDouble("longitude")};
    }

    static Point point(double lat, double lon) throws IOException, JSONException {
        Point p = new Point(lat, lon);
        // Four decimals: the API redirects anything finer, and that is ~10 m anyway.
        JSONObject props = json(String.format(Locale.US, "https://api.weather.gov/points/%.4f,%.4f", lat, lon))
                .getJSONObject("properties");
        p.forecast = props.getString("forecast");
        p.hourly = props.getString("forecastHourly");
        p.stations = props.getString("observationStations");
        p.radar = props.optString("radarStation", "");
        JSONObject rel = props.optJSONObject("relativeLocation");
        JSONObject relProps = rel == null ? null : rel.optJSONObject("properties");
        if (relProps != null) {
            p.state = relProps.optString("state", "");
            p.place = relProps.optString("city", "") + ", " + p.state;
        }
        JSONArray st = json(p.stations).getJSONArray("features");
        if (st.length() > 0) {
            p.station = st.getJSONObject(0).getJSONObject("properties").getString("stationIdentifier");
        }
        return p;
    }

    /** Everything but the radar for one point. A part that fails is left empty rather than failing the rest. */
    static Report report(Point p) throws IOException, JSONException {
        Report r = new Report();
        r.place = p.place;
        r.radarStation = p.radar;
        r.lat = p.lat;
        r.lon = p.lon;
        r.state = p.state;
        JSONObject fc = json(p.forecast).getJSONObject("properties");
        readPeriods(fc.getJSONArray("periods"), r);
        try {
            readHours(json(p.hourly).getJSONObject("properties").getJSONArray("periods"), r);
        } catch (IOException | JSONException ignored) {
            // The hourly page just shows nothing.
        }
        if (p.station != null) {
            try {
                readObservation(json("https://api.weather.gov/stations/" + p.station + "/observations/latest")
                        .getJSONObject("properties"), r);
            } catch (IOException | JSONException ignored) {
                // Fall back to the forecast's first period below.
            }
            if (!Double.isNaN(r.pressureIn)) {
                try {
                    readPressureTrend(json("https://api.weather.gov/stations/" + p.station
                            + "/observations?limit=24").getJSONArray("features"), r);
                } catch (IOException | JSONException ignored) {
                    // No arrow shown.
                }
            }
        }
        if (Double.isNaN(r.windMph) && !r.periods.isEmpty()) {
            r.windMph = r.periods.get(0).windMph;
            r.windDir = r.periods.get(0).windDir;
        }
        if (!r.hasNow() && !r.periods.isEmpty()) {
            Report.Period first = r.periods.get(0);
            r.tempF = first.tempF;
            r.condition = first.shortText;
            r.sky = first.sky;
            r.day = first.day;
        }
        try {
            JSONArray feats = json(String.format(Locale.US,
                    "https://api.weather.gov/alerts/active?point=%.4f,%.4f", p.lat, p.lon)).getJSONArray("features");
            for (int i = 0; i < feats.length() && i < 3; i++) {
                JSONObject a = feats.getJSONObject(i).getJSONObject("properties");
                String event = a.optString("event", "");
                if (!event.isEmpty() && !r.alerts.contains(event)) r.alerts.add(event);
                if (r.alertHeadline.isEmpty()) r.alertHeadline = a.optString("headline", "");
            }
        } catch (IOException | JSONException ignored) {
            // No alerts shown.
        }
        // Alerts that name the city ("Roanoke; City of Roanoke"), even when the point itself is just outside them.
        String city = p.place.contains(",") ? p.place.substring(0, p.place.indexOf(',')).trim() : "";
        if (p.state.length() == 2 && !city.isEmpty()) {
            try {
                JSONArray feats = json("https://api.weather.gov/alerts/active?area=" + p.state)
                        .getJSONArray("features");
                for (int i = 0; i < feats.length() && r.regional.size() < 6; i++) {
                    JSONObject a = feats.getJSONObject(i).getJSONObject("properties");
                    String areas = a.optString("areaDesc", "");
                    if (!names(areas, city)) continue;
                    String line = regionalLine(a.optString("event", ""), areas);
                    if (!line.isEmpty() && !r.regional.contains(line)) r.regional.add(line);
                }
            } catch (IOException | JSONException ignored) {
                // The ticker just carries the forecast.
            }
        }
        r.fetchedAt = System.currentTimeMillis();
        return r;
    }

    /** The radar loop for a station, an animated GIF, or null when there is no station. */
    static byte[] radar(String station) throws IOException {
        if (station == null || station.isEmpty()) return null;
        return bytes("https://radar.weather.gov/ridge/standard/" + station + "_loop.gif", false);
    }

    static void readPeriods(JSONArray arr, Report r) throws JSONException {
        for (int i = 0; i < arr.length() && i < 14; i++) {
            JSONObject o = arr.getJSONObject(i);
            Report.Period p = new Report.Period();
            p.name = o.optString("name", "");
            p.day = o.optBoolean("isDaytime", true);
            p.tempF = o.isNull("temperature") ? Double.NaN : toF(o.getDouble("temperature"), o.optString("temperatureUnit", "F"));
            String speed = o.optString("windSpeed", "");
            p.windDir = o.optString("windDirection", "");
            p.windMph = lastNumber(speed);
            p.wind = (p.windDir + " " + speed).trim();
            p.shortText = o.optString("shortForecast", "");
            p.detail = o.optString("detailedForecast", "");
            p.sky = sky(o.optString("icon", ""), p.shortText);
            JSONObject pop = o.optJSONObject("probabilityOfPrecipitation");
            if (pop != null && !pop.isNull("value")) p.pop = pop.optInt("value", -1);
            p.weekday = weekday(o.optString("startTime", ""));
            r.periods.add(p);
        }
    }

    static void readHours(JSONArray arr, Report r) throws JSONException {
        for (int i = 0; i < arr.length() && i < 12; i++) {
            JSONObject o = arr.getJSONObject(i);
            Report.Hour h = new Report.Hour();
            h.tempF = o.isNull("temperature") ? Double.NaN : toF(o.getDouble("temperature"), o.optString("temperatureUnit", "F"));
            h.sky = sky(o.optString("icon", ""), o.optString("shortForecast", ""));
            h.day = o.optBoolean("isDaytime", true);
            h.label = hourLabel(o.optString("startTime", ""));
            JSONObject pop = o.optJSONObject("probabilityOfPrecipitation");
            if (pop != null && !pop.isNull("value")) h.pop = pop.optInt("value", -1);
            r.hours.add(h);
        }
    }

    static void readObservation(JSONObject o, Report r) {
        double c = value(o, "temperature");
        if (Double.isNaN(c)) return;
        r.tempF = cToF(c);
        r.dewpointF = cToF(value(o, "dewpoint"));
        r.humidity = value(o, "relativeHumidity");
        double chill = value(o, "windChill"), heat = value(o, "heatIndex");
        r.feelsF = !Double.isNaN(chill) ? cToF(chill) : !Double.isNaN(heat) ? cToF(heat) : Double.NaN;
        r.windMph = speedMph(o.optJSONObject("windSpeed"));
        r.gustMph = speedMph(o.optJSONObject("windGust"));
        double dir = value(o, "windDirection");
        r.windDir = Double.isNaN(dir) || r.windMph < 0.5 ? "" : compass(dir);
        double pa = value(o, "barometricPressure");
        if (Double.isNaN(pa)) pa = value(o, "seaLevelPressure");
        r.pressureIn = Double.isNaN(pa) ? Double.NaN : pa / 3386.389;
        double m = value(o, "visibility");
        r.visibilityMi = Double.isNaN(m) ? Double.NaN : m / 1609.344;
        r.condition = o.optString("textDescription", "");
        String icon = o.optString("icon", "");
        r.sky = sky(icon, r.condition);
        r.day = !icon.contains("/night/");
    }

    /**
     * The 3-hour barometric tendency from a station's recent observations (newest first): the latest pressure
     * against the reading closest to three hours earlier. A change under ~0.02 inHg reads as steady.
     */
    static void readPressureTrend(JSONArray features, Report r) throws JSONException {
        if (features.length() == 0) return;
        long newestMs = Long.MIN_VALUE;
        double newestP = Double.NaN;
        for (int i = 0; i < features.length(); i++) {
            JSONObject o = features.getJSONObject(i).optJSONObject("properties");
            if (o == null) continue;
            double p = pressureInHg(o);
            long ms = isoMs(o.optString("timestamp", ""));
            if (Double.isNaN(p) || ms == Long.MIN_VALUE) continue;
            newestMs = ms;
            newestP = p;
            break;
        }
        if (Double.isNaN(newestP)) return;
        long target = newestMs - 3 * 3600_000L;
        double thenP = Double.NaN;
        long bestGap = Long.MAX_VALUE;
        for (int i = 0; i < features.length(); i++) {
            JSONObject o = features.getJSONObject(i).optJSONObject("properties");
            if (o == null) continue;
            double p = pressureInHg(o);
            long ms = isoMs(o.optString("timestamp", ""));
            if (Double.isNaN(p) || ms == Long.MIN_VALUE || ms >= newestMs) continue;
            long gap = Math.abs(ms - target);
            if (gap < bestGap) {
                bestGap = gap;
                thenP = p;
            }
        }
        // Need a reading within 90 minutes of the three-hour mark for a trustworthy tendency.
        if (Double.isNaN(thenP) || bestGap > 90 * 60_000L) return;
        double delta = newestP - thenP;
        r.pressureTrend = delta > 0.02 ? 1 : delta < -0.02 ? -1 : 0;
        r.pressureTrendKnown = true;
    }

    private static double pressureInHg(JSONObject o) {
        double pa = value(o, "barometricPressure");
        if (Double.isNaN(pa)) pa = value(o, "seaLevelPressure");
        return Double.isNaN(pa) ? Double.NaN : pa / 3386.389;
    }

    private static long isoMs(String iso) {
        try {
            return OffsetDateTime.parse(iso).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return Long.MIN_VALUE;
        }
    }

    /** A sky from an NWS icon link (".../icons/land/day/tsra_sct,40?size=medium"), else from the words. */
    static Report.Sky sky(String icon, String words) {
        String key = "";
        if (icon != null) {
            int at = Math.max(icon.indexOf("/day/"), icon.indexOf("/night/"));
            if (at >= 0) {
                String rest = icon.substring(icon.indexOf('/', at + 1) + 1);
                key = rest.split("[,/?]")[0];
            }
        }
        switch (key) {
            case "skc": case "hot": case "cold": case "wind_skc":
                return Report.Sky.CLEAR;
            case "few": case "sct": case "wind_few": case "wind_sct":
                return Report.Sky.PARTLY;
            case "bkn": case "ovc": case "wind_bkn": case "wind_ovc":
                return Report.Sky.CLOUDY;
            case "rain": case "rain_showers": case "rain_showers_hi": case "rain_sleet": case "rain_fzra":
            case "fzra": case "sleet":
                return Report.Sky.RAIN;
            case "tsra": case "tsra_sct": case "tsra_hi": case "tornado": case "hurricane": case "tropical_storm":
                return Report.Sky.STORM;
            case "snow": case "rain_snow": case "snow_sleet": case "snow_fzra": case "blizzard":
                return Report.Sky.SNOW;
            case "fog": case "haze": case "smoke": case "dust":
                return Report.Sky.FOG;
            default:
                return skyFromWords(words);
        }
    }

    static Report.Sky skyFromWords(String words) {
        String w = words == null ? "" : words.toLowerCase(Locale.US);
        if (w.contains("thunder") || w.contains("storm")) return Report.Sky.STORM;
        if (w.contains("snow") || w.contains("flurr") || w.contains("blizzard")) return Report.Sky.SNOW;
        if (w.contains("rain") || w.contains("shower") || w.contains("drizzle") || w.contains("sleet")) return Report.Sky.RAIN;
        if (w.contains("fog") || w.contains("haze") || w.contains("mist") || w.contains("smoke")) return Report.Sky.FOG;
        if (w.contains("partly") || w.contains("mostly sunny") || w.contains("mostly clear")) return Report.Sky.PARTLY;
        if (w.contains("cloud") || w.contains("overcast")) return Report.Sky.CLOUDY;
        if (w.contains("sun") || w.contains("clear") || w.contains("fair")) return Report.Sky.CLEAR;
        return Report.Sky.CLOUDY;
    }

    static String compass(double degrees) {
        String[] names = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"};
        int i = (int) Math.round(((degrees % 360) + 360) % 360 / 22.5) % 16;
        return names[i];
    }

    static double cToF(double c) {
        return Double.isNaN(c) ? Double.NaN : c * 9 / 5 + 32;
    }

    static double toF(double t, String unit) {
        return "C".equalsIgnoreCase(unit) ? cToF(t) : t;
    }

    static double speedMph(JSONObject q) {
        if (q == null || q.isNull("value")) return Double.NaN;
        double v = q.optDouble("value", Double.NaN);
        String unit = q.optString("unitCode", "");
        if (unit.endsWith("m_s-1")) return v * 2.236936;
        if (unit.endsWith("km_h-1")) return v * 0.6213712;
        return v;
    }

    /** Whether an alert's "Floyd; Roanoke; City of Roanoke" names the city. */
    static boolean names(String areas, String city) {
        if (areas == null || city == null || city.isEmpty()) return false;
        for (String part : areas.split(";")) {
            if (part.trim().toLowerCase(Locale.US).contains(city.toLowerCase(Locale.US))) return true;
        }
        return false;
    }

    /** "Wind Advisory" and "Floyd; Patrick; Carroll; Grayson" become "WIND ADVISORY: FLOYD, PATRICK, CARROLL AND MORE". */
    static String regionalLine(String event, String areas) {
        if (event == null || event.trim().isEmpty()) return "";
        StringBuilder b = new StringBuilder(event.trim().toUpperCase(Locale.US));
        String[] parts = areas == null ? new String[0] : areas.split(";");
        int shown = 0;
        for (String part : parts) {
            String a = part.trim();
            if (a.isEmpty()) continue;
            if (shown == 3) {
                b.append(" AND MORE");
                break;
            }
            b.append(shown == 0 ? ": " : ", ").append(a.toUpperCase(Locale.US));
            shown++;
        }
        return b.toString();
    }

    /** The last number in "7 to 14 mph", or NaN. */
    static double lastNumber(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(s == null ? "" : s);
        double v = Double.NaN;
        while (m.find()) v = Double.parseDouble(m.group(1));
        return v;
    }

    static String weekday(String iso) {
        try {
            return OffsetDateTime.parse(iso).getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.US).toUpperCase(Locale.US);
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** "3P", "12A": the 1994 way to say an hour. */
    static String hourLabel(String iso) {
        try {
            int h = OffsetDateTime.parse(iso).getHour();
            int twelve = h % 12 == 0 ? 12 : h % 12;
            return twelve + (h < 12 ? "A" : "P");
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static double value(JSONObject o, String key) {
        JSONObject q = o.optJSONObject(key);
        if (q == null || q.isNull("value")) return Double.NaN;
        return q.optDouble("value", Double.NaN);
    }

    private static JSONObject json(String url) throws IOException, JSONException {
        return new JSONObject(text(url, true));
    }

    /** A plain GET for another service (the radar composite), with the same agent and limits. */
    static byte[] get(String url) throws IOException {
        return bytes(url, false);
    }

    private static String text(String url, boolean geoJson) throws IOException {
        return new String(bytes(url, geoJson), StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String url, boolean geoJson) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("User-Agent", AGENT);
        if (geoJson) c.setRequestProperty("Accept", "application/geo+json");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException(url + " answered " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BYTES) throw new IOException("reply too large");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
