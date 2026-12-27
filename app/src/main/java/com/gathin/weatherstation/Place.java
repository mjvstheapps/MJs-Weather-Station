package com.gathin.weatherstation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A place by name, kept in the settings: "Roanoke, VA" at 37.27, -79.94. Plain Java, tested on the JVM. */
final class Place {
    /** How many places the settings keep. */
    static final int MAX_SAVED = 6;

    final String name;
    final double lat, lon;

    Place(String name, double lat, double lon) {
        this.name = name.replace('|', ' ').replace('\n', ' ').trim();
        this.lat = lat;
        this.lon = lon;
    }

    boolean same(Place o) {
        return o != null && Math.abs(lat - o.lat) < 0.005 && Math.abs(lon - o.lon) < 0.005;
    }

    static String encode(List<Place> list) {
        StringBuilder b = new StringBuilder();
        for (Place p : list) {
            b.append(String.format(Locale.US, "%.5f|%.5f|%s\n", p.lat, p.lon, p.name));
        }
        return b.toString();
    }

    static List<Place> decode(String s) {
        List<Place> out = new ArrayList<>();
        for (String row : (s == null ? "" : s).split("\n")) {
            String[] f = row.split("\\|", 3);
            if (f.length < 3) continue;
            try {
                out.add(new Place(f[2], Double.parseDouble(f[0]), Double.parseDouble(f[1])));
            } catch (NumberFormatException ignored) {
                // A damaged row is dropped.
            }
        }
        return out;
    }

    /** The list with p at its end, the oldest one dropped when there are too many; unchanged if p is in it. */
    static List<Place> with(List<Place> list, Place p) {
        List<Place> out = new ArrayList<>(list);
        for (Place o : out) if (o.same(p)) return out;
        out.add(p);
        while (out.size() > MAX_SAVED) out.remove(0);
        return out;
    }

    static List<Place> without(List<Place> list, Place p) {
        List<Place> out = new ArrayList<>();
        for (Place o : list) if (!o.same(p)) out.add(o);
        return out;
    }

    private static final String STATES = "Alabama=AL,Alaska=AK,Arizona=AZ,Arkansas=AR,California=CA,Colorado=CO,"
            + "Connecticut=CT,Delaware=DE,District of Columbia=DC,Washington, D.C.=DC,Florida=FL,Georgia=GA,Hawaii=HI,"
            + "Idaho=ID,Illinois=IL,Indiana=IN,Iowa=IA,Kansas=KS,Kentucky=KY,Louisiana=LA,Maine=ME,Maryland=MD,"
            + "Massachusetts=MA,Michigan=MI,Minnesota=MN,Mississippi=MS,Missouri=MO,Montana=MT,Nebraska=NE,Nevada=NV,"
            + "New Hampshire=NH,New Jersey=NJ,New Mexico=NM,New York=NY,North Carolina=NC,North Dakota=ND,Ohio=OH,"
            + "Oklahoma=OK,Oregon=OR,Pennsylvania=PA,Rhode Island=RI,South Carolina=SC,South Dakota=SD,Tennessee=TN,"
            + "Texas=TX,Utah=UT,Vermont=VT,Virginia=VA,Washington=WA,West Virginia=WV,Wisconsin=WI,Wyoming=WY,";

    /** "Virginia" becomes "VA"; a name that is not a state stays as it is. */
    static String stateCode(String name) {
        int at = ("," + STATES).indexOf("," + name + "=");
        if (name.isEmpty() || at < 0) return name;
        int eq = at + name.length() + 1;
        return STATES.substring(eq, eq + 2);
    }
}
