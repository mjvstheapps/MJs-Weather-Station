package com.gathin.weatherstation;

import java.util.Calendar;

/** The days the station dresses up for: a garland on the panel, a word in the ticker, and at times fireworks. */
enum Holiday {
    NEW_YEAR("HAPPY NEW YEAR", true),
    VALENTINE("HAPPY VALENTINE'S DAY", false),
    ST_PATRICK("HAPPY ST. PATRICK'S DAY", false),
    JULY_4("HAPPY FOURTH OF JULY", true),
    HALLOWEEN("HAPPY HALLOWEEN", false),
    THANKSGIVING("HAPPY THANKSGIVING", false),
    CHRISTMAS("MERRY CHRISTMAS", false),
    WINTER("HAPPY HOLIDAYS", false);

    final String greeting;
    /** Whether fireworks go up behind the sky cam's town after dark. */
    final boolean fireworks;

    Holiday(String greeting, boolean fireworks) {
        this.greeting = greeting;
        this.fireworks = fireworks;
    }

    /** The holiday on a date, month 1 to 12, or null on an ordinary day. */
    static Holiday on(int year, int month, int day) {
        switch (month) {
            case 1: return day == 1 ? NEW_YEAR : null;
            case 2: return day == 14 ? VALENTINE : null;
            case 3: return day == 17 ? ST_PATRICK : null;
            case 7: return day == 4 ? JULY_4 : null;
            case 10: return day >= 25 ? HALLOWEEN : null;
            case 11: {
                // The fourth Thursday.
                Calendar c = Calendar.getInstance();
                c.clear();
                c.set(year, Calendar.NOVEMBER, 1);
                int first = 1 + (Calendar.THURSDAY - c.get(Calendar.DAY_OF_WEEK) + 7) % 7;
                return day == first + 21 ? THANKSGIVING : null;
            }
            case 12: return day == 31 ? NEW_YEAR : day == 24 || day == 25 ? CHRISTMAS : WINTER;
            default: return null;
        }
    }

    static Holiday today() {
        Calendar c = Calendar.getInstance();
        return on(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
    }
}
