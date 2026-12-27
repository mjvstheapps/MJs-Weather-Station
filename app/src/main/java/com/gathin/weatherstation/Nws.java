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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The National Weather Service API (api.weather.gov, no key, US only) and its radar images (radar.weather.gov,
 * public domain), plus ipwho.is for a rough location when none is set and
 * Open-Meteo to find a place by ZIP code or name. Every call blocks: callers run them off the
 * UI thread. The NWS asks for a User-Agent that names the app; nothing about the viewer goes in it.
 */
final class Nws {
    private static final String AGENT = "MJsWeatherStation/1.1 (Android TV; github.com/mjvstheapps/MJs-Weather-Station)";
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_BYTES = 8 << 20;

    private Nws() { }

    /** Where a forecast is for: the point's forecast links, once read. */
    static final class Point {
        final double lat, lon;
        String place = "";
        String state = "";
        String forecast, hourly, stations, radar = "";
        java.util.TimeZone zone;
        /** Weather stations, nearest first. */
        final List<Stop> stops = new ArrayList<>();

        Point(double lat, double lon) {
            this.lat = lat;
            this.lon = lon;
        }
    }

    /** A weather station and where it stands. */
    static final class Stop {
        final String id, name;
        final double lat, lon;

        Stop(String id, String name, double lat, double lon) {
            this.id = id;
            this.name = name;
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
        String zone = props.optString("timeZone", "");
        if (!zone.isEmpty()) p.zone = java.util.TimeZone.getTimeZone(zone);
        JSONObject rel = props.optJSONObject("relativeLocation");
        JSONObject relProps = rel == null ? null : rel.optJSONObject("properties");
        if (relProps != null) {
            p.state = relProps.optString("state", "");
            p.place = relProps.optString("city", "") + ", " + p.state;
        }
        JSONArray st = json(p.stations).getJSONArray("features");
        for (int i = 0; i < st.length() && i < 80; i++) {
            JSONObject f = st.getJSONObject(i);
            JSONObject sp = f.getJSONObject("properties");
            JSONObject g = f.optJSONObject("geometry");
            JSONArray at = g == null ? null : g.optJSONArray("coordinates");
            p.stops.add(new Stop(sp.getString("stationIdentifier"), sp.optString("name", ""),
                    at == null ? Double.NaN : at.getDouble(1), at == null ? Double.NaN : at.getDouble(0)));
        }
        return p;
    }

    /** How long a part of the last report may stand in for one that failed to read. */
    private static final long CARRY_MS = 60 * 60_000L;
    /** A reading older than this is not "now". */
    static final long FRESH_MS = 2 * 60 * 60_000L;

    /**
     * The forecast, the hours and the reading now for one point. Each part is read on its own: one that fails is taken
     * from {@code last} while that is under an hour old, else left empty. Fails only when nothing at all was read.
     */
    static Report report(Point p, Report last) throws IOException, JSONException {
        long now = System.currentTimeMillis();
        Report r = new Report();
        r.place = p.place;
        r.radarStation = p.radar;
        r.lat = p.lat;
        r.lon = p.lon;
        r.state = p.state;
        r.zone = p.zone;
        Exception failed = null;
        try {
            readPeriods(json(p.forecast).getJSONObject("properties").getJSONArray("periods"), r);
            r.periodsAt = now;
        } catch (IOException | JSONException e) {
            failed = e;
            r.periods.clear();
            if (last != null && now - last.periodsAt < CARRY_MS) {
                r.periods.addAll(last.periods);
                r.periodsAt = last.periodsAt;
            }
        }
        try {
            readHours(json(p.hourly).getJSONObject("properties").getJSONArray("periods"), r, now);
            r.hoursAt = now;
        } catch (IOException | JSONException e) {
            failed = e;
            r.hours.clear();
            if (last != null && now - last.hoursAt < CARRY_MS) {
                for (Report.Hour h : last.hours) if (h.end == 0 || h.end > now) r.hours.add(h);
                r.hoursAt = last.hoursAt;
            }
        }
        observe(p, r, now);
        if (!r.hasNow()) estimate(r);
        if (r.periods.isEmpty() && r.hours.isEmpty() && !r.hasNow()) {
            throw failed == null ? new IOException("no weather for this place") : new IOException(failed);
        }
        r.partial = failed != null;
        r.fetchedAt = now;
        return r;
    }

    /** The reading now, from the nearest of the first few stations that has a fresh temperature. */
    private static void observe(Point p, Report r, long now) {
        for (int i = 0; i < p.stops.size() && i < 4; i++) {
            String id = p.stops.get(i).id;
            try {
                if (!observation(id, r, now)) continue;
            } catch (IOException | JSONException e) {
                continue;
            }
            if (Double.isNaN(r.pressureIn)) return;
            try {
                readPressureTrend(json("https://api.weather.gov/stations/" + id + "/observations?limit=24")
                        .getJSONArray("features"), r);
            } catch (IOException | JSONException ignored) {
                // No arrow shown.
            }
            return;
        }
    }

    /** Reads a station's latest observation into r; false, and r untouched, when it has no fresh temperature. */
    private static boolean observation(String id, Report r, long now) throws IOException, JSONException {
        JSONObject o = json("https://api.weather.gov/stations/" + id + "/observations/latest")
                .getJSONObject("properties");
        long at = isoMs(o.optString("timestamp", ""));
        if (at == Long.MIN_VALUE || now - at > FRESH_MS || Double.isNaN(value(o, "temperature"))) return false;
        readObservation(o, r);
        r.observedAt = at;
        return true;
    }

    /** With no reading, the hourly forecast's current hour stands in: never the day's high or the night's low. */
    static void estimate(Report r) {
        if (r.hours.isEmpty()) return;
        Report.Hour h = r.hours.get(0);
        if (Double.isNaN(h.tempF)) return;
        r.estimated = true;
        r.tempF = h.tempF;
        r.condition = h.shortText;
        r.sky = h.sky;
        r.day = h.day;
        r.windMph = h.windMph;
        r.windDir = h.windDir;
    }

    /** The alerts for the place itself, worst first. Throws when they could not be read: that is not "none". */
    static List<Alerts.Alert> alerts(Point p) throws IOException, JSONException {
        List<Alerts.Alert> out = readAlerts(json(String.format(Locale.US,
                "https://api.weather.gov/alerts/active?point=%.4f,%.4f", p.lat, p.lon)).getJSONArray("features"));
        Alerts.sort(out);
        return out;
    }

    static List<Alerts.Alert> readAlerts(JSONArray feats) throws JSONException {
        List<Alerts.Alert> out = new ArrayList<>();
        for (int i = 0; i < feats.length(); i++) {
            JSONObject o = feats.getJSONObject(i).getJSONObject("properties");
            // Tests and exercises go through the same feed as the real thing.
            if (!"Actual".equals(o.optString("status", "Actual"))) continue;
            if ("Cancel".equals(o.optString("messageType", ""))) continue;
            Alerts.Alert a = new Alerts.Alert();
            a.event = str(o, "event");
            if (a.event.isEmpty()) continue;
            a.severity = str(o, "severity");
            a.urgency = str(o, "urgency");
            a.headline = str(o, "headline");
            a.description = str(o, "description");
            a.instruction = str(o, "instruction");
            long ends = isoMs(str(o, "ends"));
            a.ends = ends == Long.MIN_VALUE ? -1 : ends;
            JSONObject params = o.optJSONObject("parameters");
            JSONArray vtec = params == null ? null : params.optJSONArray("VTEC");
            a.key = alertKey(vtec == null || vtec.length() == 0 ? "" : vtec.optString(0, ""), a.event);
            boolean twice = false;
            for (Alerts.Alert b : out) twice |= b.key.equals(a.key);
            if (!twice) out.add(a);
        }
        return out;
    }

    /** "/O.CON.KRNK.TO.W.0012.260427T..." names the event "KRNK.TO.W.0012", whatever update it is; else the event. */
    static String alertKey(String vtec, String event) {
        String[] f = vtec.replace("/", "").split("\\.");
        return f.length >= 6 ? f[2] + "." + f[3] + "." + f[4] + "." + f[5] : event;
    }

    /** Alerts that name the city ("Roanoke; City of Roanoke"), even when the point itself is just outside them. */
    static List<String> regional(Point p) throws IOException, JSONException {
        List<String> out = new ArrayList<>();
        String city = p.place.contains(",") ? p.place.substring(0, p.place.indexOf(',')).trim() : "";
        if (p.state.length() != 2 || city.isEmpty()) return out;
        JSONArray feats = json("https://api.weather.gov/alerts/active?area=" + p.state).getJSONArray("features");
        for (int i = 0; i < feats.length() && out.size() < 6; i++) {
            JSONObject a = feats.getJSONObject(i).getJSONObject("properties");
            if (!"Actual".equals(a.optString("status", "Actual"))) continue;
            String areas = a.optString("areaDesc", "");
            if (!names(areas, city)) continue;
            String line = regionalLine(a.optString("event", ""), areas);
            if (!line.isEmpty() && !out.contains(line)) out.add(line);
        }
        return out;
    }

    // ---- the towns around ----

    /** How many towns the regional page lists, how far apart they must be, and how far away they may lie, in miles. */
    private static final int TOWNS = 6;
    private static final double TOWN_GAP = 14, TOWN_FAR = 130;

    /** Airport stations around the place, one per area, nearest first: the candidates for the regional page. */
    static List<Stop> around(Point p) {
        List<Stop> out = new ArrayList<>();
        for (Stop s : p.stops) {
            if (!s.id.matches("[KPT][A-Z]{3}") || Double.isNaN(s.lat)) continue;
            double d = miles(p.lat, p.lon, s.lat, s.lon);
            boolean ok = d >= TOWN_GAP && d <= TOWN_FAR;
            for (Stop o : out) ok &= miles(o.lat, o.lon, s.lat, s.lon) >= TOWN_GAP && !town(o.name).equals(town(s.name));
            if (ok) out.add(s);
        }
        return out;
    }

    /** The latest readings of up to six towns around the place. One that has no fresh reading is passed over. */
    static List<Report.Town> towns(Point p) {
        List<Report.Town> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        int tries = 0;
        for (Stop s : around(p)) {
            if (out.size() == TOWNS || ++tries > TOWNS + 4) break;
            Report.Town t = new Report.Town();
            t.name = town(s.name);
            t.miles = miles(p.lat, p.lon, s.lat, s.lon);
            t.way = way(p.lat, p.lon, s.lat, s.lon);
            try {
                if (observation(s.id, t.now, now)) out.add(t);
            } catch (IOException | JSONException ignored) {
                // The next town takes its row.
            }
        }
        return out;
    }

    /** "Lynchburg, Lynchburg Regional Airport" becomes "Lynchburg". */
    static String town(String station) {
        String s = station.split("[,/]")[0].trim();
        s = s.replaceAll("(?i)\\s+(Regional|Municipal|International|County|Executive)?\\s*(Airport|Arpt|Airfield)$", "").trim();
        return s.isEmpty() ? station : s;
    }

    static double miles(double lat1, double lon1, double lat2, double lon2) {
        double a = Math.toRadians(lat1), b = Math.toRadians(lat2), d = Math.toRadians(lon2 - lon1);
        double h = Math.pow(Math.sin((b - a) / 2), 2) + Math.cos(a) * Math.cos(b) * Math.pow(Math.sin(d / 2), 2);
        return 2 * 3958.8 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** One of eight directions from the first place to the second. */
    static String way(double lat1, double lon1, double lat2, double lon2) {
        double dx = (lon2 - lon1) * Math.cos(Math.toRadians((lat1 + lat2) / 2)), dy = lat2 - lat1;
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        double deg = (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360;
        return names[(int) Math.round(deg / 45) % 8];
    }

    // ---- finding a place ----

    /**
     * Places in the United States by ZIP code or name ("24011", "Salem", "Salem, OR"), best match first, from
     * Open-Meteo's place search. The territories, which it lists as countries, are tried when the states have none.
     */
    static List<Place> search(String query) throws IOException, JSONException {
        String url = "https://geocoding-api.open-meteo.com/v1/search?language=en&format=json&name="
                + java.net.URLEncoder.encode(query.trim(), "UTF-8");
        List<Place> out = readPlaces(new JSONObject(text(url + "&count=8&countryCode=US", false)));
        return out.isEmpty() ? readPlaces(new JSONObject(text(url + "&count=50", false))) : out;
    }

    static List<Place> readPlaces(JSONObject reply) throws JSONException {
        List<Place> out = new ArrayList<>();
        JSONArray a = reply.optJSONArray("results");
        for (int i = 0; a != null && i < a.length() && out.size() < 8; i++) {
            JSONObject o = a.getJSONObject(i);
            String country = o.optString("country_code", "");
            if (!country.matches("US|PR|GU|VI|AS|MP")) continue;
            String state = country.equals("US") ? Place.stateCode(o.optString("admin1", "")) : country;
            Place p = new Place(o.optString("name", "") + (state.isEmpty() ? "" : ", " + state),
                    o.getDouble("latitude"), o.getDouble("longitude"));
            boolean twice = false;
            for (Place b : out) twice |= b.same(p);
            if (!twice) out.add(p);
        }
        return out;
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

    static void readHours(JSONArray arr, Report r, long now) throws JSONException {
        // The forecast is not reissued every hour, so its first hours may be over: start at the one that is on now.
        for (int i = 0; i < arr.length() && r.hours.size() < 12; i++) {
            JSONObject o = arr.getJSONObject(i);
            Report.Hour h = new Report.Hour();
            h.start = Math.max(0, isoMs(o.optString("startTime", "")));
            h.end = Math.max(0, isoMs(o.optString("endTime", "")));
            if (h.end > 0 && h.end <= now) continue;
            h.shortText = o.optString("shortForecast", "");
            h.windMph = lastNumber(o.optString("windSpeed", ""));
            h.windDir = o.optString("windDirection", "");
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

    /** A text field, "" when missing or null (optString would answer "null"). */
    private static String str(JSONObject o, String key) {
        return o.isNull(key) ? "" : o.optString(key, "");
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
