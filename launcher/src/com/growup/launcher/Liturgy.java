package com.growup.launcher;

import java.util.Calendar;

/**
 * The church year (the Western calendar most churches keep, with the Revised Common Lectionary's names):
 * Advent, Christmas, Epiphany, Lent, Holy Week, Easter, Pentecost, and the long green season after it.
 * Worked out from the date alone, no network: Easter by the Gregorian computus, everything else from it and
 * from Christmas. Gives the season, the week or the day ("3RD SUNDAY OF ADVENT", "EASTER · DAY 12 OF 50"),
 * its colour, and the great days by name.
 */
final class Liturgy {
    private Liturgy() {}

    static final int VIOLET = 0xFF6A3FA0, WHITE = 0xFFB8A46A, GREEN = 0xFF3C8D4F, RED = 0xFFC62828, BLACK = 0xFF111111;

    static final class Day {
        final String season, line, colourName;   // "ADVENT", "3RD SUNDAY OF ADVENT", "violet"
        final int colour;
        final boolean feast;                     // a great day, worth a bold line
        Day(String season, String line, String colourName, int colour, boolean feast) {
            this.season = season; this.line = line; this.colourName = colourName; this.colour = colour; this.feast = feast;
        }
    }

    /** Easter Sunday of the year (anonymous Gregorian algorithm). */
    static Calendar easter(int y) {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451, month = (h + l - 7 * m + 114) / 31, day = ((h + l - 7 * m + 114) % 31) + 1;
        return mid(y, month - 1, day);
    }

    /** The first Sunday of Advent: the fourth Sunday before Christmas. */
    static Calendar advent(int y) {
        Calendar x = mid(y, Calendar.DECEMBER, 25);
        int back = (x.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY);
        if (back == 0) back = 7;
        x.add(Calendar.DAY_OF_YEAR, -back - 21);
        return x;
    }

    private static Calendar mid(int y, int m, int d) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(y, m, d, 12, 0, 0);
        return c;
    }

    private static int days(Calendar from, Calendar to) {
        return (int) Math.round((to.getTimeInMillis() - from.getTimeInMillis()) / 86400_000.0);
    }

    private static String nth(int n) {
        int t = n % 100;
        String s = t >= 11 && t <= 13 ? "TH" : n % 10 == 1 ? "ST" : n % 10 == 2 ? "ND" : n % 10 == 3 ? "RD" : "TH";
        return n + s;
    }

    static Day on(Calendar when) {
        int y = when.get(Calendar.YEAR);
        Calendar t = mid(y, when.get(Calendar.MONTH), when.get(Calendar.DAY_OF_MONTH));
        boolean sunday = t.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY;
        Calendar adv = advent(y), xmas = mid(y, Calendar.DECEMBER, 25), epiph = mid(y, Calendar.JANUARY, 6);
        Calendar eas = easter(y);
        int fromEaster = days(eas, t);

        // Christmas: the twelve days, 25 Dec to 5 Jan
        if (!t.before(xmas)) return christmas(days(xmas, t) + 1);
        if (t.before(epiph)) return christmas(days(mid(y - 1, Calendar.DECEMBER, 25), t) + 1);
        // Advent
        if (!t.before(adv)) {
            int week = days(adv, t) / 7 + 1;
            if (t.get(Calendar.MONTH) == Calendar.DECEMBER && t.get(Calendar.DAY_OF_MONTH) == 24)
                return new Day("ADVENT", "CHRISTMAS EVE", "violet", VIOLET, true);
            return new Day("ADVENT", sunday ? nth(week) + " SUNDAY OF ADVENT" : "ADVENT · WEEK " + week, "violet", VIOLET, sunday);
        }
        if (days(epiph, t) == 0) return new Day("EPIPHANY", "THE EPIPHANY", "white", WHITE, true);
        // Lent and Holy Week: Ash Wednesday is 46 days before Easter
        if (fromEaster >= -46 && fromEaster < 0) {
            switch (fromEaster) {
                case -46: return new Day("LENT", "ASH WEDNESDAY", "violet", VIOLET, true);
                case -7: return new Day("HOLY WEEK", "PALM SUNDAY", "red", RED, true);
                case -3: return new Day("HOLY WEEK", "MAUNDY THURSDAY", "white", WHITE, true);
                case -2: return new Day("HOLY WEEK", "GOOD FRIDAY", "black", BLACK, true);
                case -1: return new Day("HOLY WEEK", "HOLY SATURDAY", "black", BLACK, true);
            }
            if (fromEaster > -7) return new Day("HOLY WEEK", "HOLY WEEK", "violet", VIOLET, false);
            int lentDay = fromEaster + 47;                        // Ash Wednesday = day 1 (Sundays not counted below)
            int sundays = (fromEaster + 46 + 4) / 7;              // Sundays since Ash Wednesday
            int counted = lentDay - sundays;
            return new Day("LENT", sunday ? nth(sundays) + " SUNDAY IN LENT" : "LENT · DAY " + counted + " OF 40", "violet", VIOLET, sunday);
        }
        // Easter: fifty days, to Pentecost
        if (fromEaster >= 0 && fromEaster <= 49) {
            if (fromEaster == 0) return new Day("EASTER", "EASTER DAY · HE IS RISEN", "white", WHITE, true);
            if (fromEaster == 39) return new Day("EASTER", "ASCENSION DAY", "white", WHITE, true);
            if (fromEaster == 49) return new Day("PENTECOST", "PENTECOST", "red", RED, true);
            return new Day("EASTER", sunday ? nth(fromEaster / 7 + 1) + " SUNDAY OF EASTER" : "EASTER · DAY " + (fromEaster + 1) + " OF 50",
                    "white", WHITE, sunday);
        }
        // the season after Epiphany: green, ending with the Transfiguration (the Sunday before Lent)
        if (fromEaster < -46) {
            if (fromEaster == -49) return new Day("AFTER EPIPHANY", "TRANSFIGURATION SUNDAY", "white", WHITE, true);
            if (fromEaster == -47) return new Day("AFTER EPIPHANY", "SHROVE TUESDAY · LENT TOMORROW", "green", GREEN, false);
            Calendar firstSun = (Calendar) epiph.clone();
            firstSun.add(Calendar.DAY_OF_YEAR, 1);                // the Sunday after Epiphany, even when Epiphany is a Sunday
            while (firstSun.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) firstSun.add(Calendar.DAY_OF_YEAR, 1);
            if (days(firstSun, t) == 0) return new Day("AFTER EPIPHANY", "BAPTISM OF THE LORD", "white", WHITE, true);
            int week = Math.max(1, days(firstSun, t) / 7 + 1);
            return new Day("AFTER EPIPHANY", sunday ? nth(week) + " SUNDAY AFTER EPIPHANY" : "SEASON AFTER EPIPHANY · WEEK " + week,
                    "green", GREEN, false);
        }
        // the season after Pentecost: Trinity, Reformation Day, All Saints, Reign of Christ
        if (fromEaster == 56) return new Day("AFTER PENTECOST", "TRINITY SUNDAY", "white", WHITE, true);
        int m = t.get(Calendar.MONTH), dm = t.get(Calendar.DAY_OF_MONTH);
        if (m == Calendar.OCTOBER && dm == 31) return new Day("AFTER PENTECOST", "REFORMATION DAY", "red", RED, true);
        if (m == Calendar.NOVEMBER && dm == 1) return new Day("AFTER PENTECOST", "ALL SAINTS' DAY", "white", WHITE, true);
        Calendar reign = (Calendar) adv.clone();
        reign.add(Calendar.DAY_OF_YEAR, -7);
        if (days(reign, t) == 0) return new Day("AFTER PENTECOST", "REIGN OF CHRIST · CHRIST THE KING", "white", WHITE, true);
        int week = (fromEaster - 49) / 7;
        return new Day("AFTER PENTECOST", sunday ? nth(week) + " SUNDAY AFTER PENTECOST" : "ORDINARY TIME · AFTER PENTECOST, WEEK " + Math.max(1, week),
                "green", GREEN, false);
    }

    private static Day christmas(int n) {
        if (n == 1) return new Day("CHRISTMAS", "CHRISTMAS DAY · CHRIST IS BORN", "white", WHITE, true);
        if (n == 8) return new Day("CHRISTMAS", "THE NAMING OF JESUS · DAY 8", "white", WHITE, true);
        return new Day("CHRISTMAS", "CHRISTMAS · DAY " + n + " OF 12", "white", WHITE, false);
    }

    static Day today() { return on(Calendar.getInstance()); }
}
