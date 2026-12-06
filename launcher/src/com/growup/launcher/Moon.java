package com.growup.launcher;

/**
 * Moon phase, worked out on the phone from the date (no network, always available).
 * Based on the mean synodic month since a known new moon (2000-01-06 18:14 UTC).
 */
final class Moon {
    private Moon() {}

    private static final double SYNODIC = 29.530588853;          // days, new moon to new moon
    private static final long KNOWN_NEW_MOON = 947182440000L;     // 2000-01-06 18:14 UTC, in ms

    /** Days since the last new moon, 0 .. 29.53. */
    static double age() {
        double days = (System.currentTimeMillis() - KNOWN_NEW_MOON) / 86400000.0;
        double age = days % SYNODIC;
        return age < 0 ? age + SYNODIC : age;
    }

    /** Lit fraction of the disc, 0 .. 100 (%). */
    static int illumination() {
        double phase = age() / SYNODIC;                           // 0 .. 1
        return (int) Math.round((1 - Math.cos(2 * Math.PI * phase)) / 2 * 100);
    }

    static String name() {
        double a = age();
        if (a < 1.0)  return "new";
        if (a < 6.4)  return "waxing crescent";
        if (a < 8.4)  return "first quarter";
        if (a < 13.8) return "waxing gibbous";
        if (a < 15.8) return "full";
        if (a < 21.1) return "waning gibbous";
        if (a < 23.1) return "last quarter";
        if (a < 28.5) return "waning crescent";
        return "new";
    }

    /** A little drawn-moon symbol for the receipt. */
    static String symbol() {
        double a = age();
        if (a < 1.0)  return "○";   // ○ new (empty)
        if (a < 6.4)  return "☽";   // ☽ waxing crescent
        if (a < 8.4)  return "◑";   // ◑ first quarter
        if (a < 13.8) return "☽";   // ☽ waxing gibbous
        if (a < 15.8) return "●";   // ● full
        if (a < 21.1) return "☾";   // ☾ waning gibbous
        if (a < 23.1) return "◐";   // ◐ last quarter
        if (a < 28.5) return "☾";   // ☾ waning crescent
        return "○";
    }

    /** Whole days until the next full moon. */
    static int daysToFull() {
        double a = age();
        double full = 14.77;                                      // half a synodic month
        double d = full - a;
        if (d < 0) d += SYNODIC;
        return (int) Math.round(d);
    }
}
