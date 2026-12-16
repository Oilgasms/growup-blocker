package com.growup.launcher;

import java.util.Calendar;
import java.util.Locale;

/**
 * How long the day is, and how much light it gained or lost since yesterday, worked out on the phone
 * (no internet): "DAYLIGHT 5H 38M · −41S TODAY · SOLSTICE IN 5 DAYS".
 */
final class Daylight {
    private Daylight() {}

    /** Seconds of daylight on that calendar day at that latitude (sun's top edge over the horizon). */
    static double seconds(Calendar day, double lat) {
        // the sun's declination at local noon (NOAA's formulae: good to a few seconds of daylight)
        Calendar u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        u.clear();
        u.set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), 12, 0, 0);
        double jd = u.getTimeInMillis() / 86400000.0 + 2440587.5 - day.getTimeZone().getOffset(day.getTimeInMillis()) / 86400000.0;
        double T = (jd - 2451545) / 36525;
        double l0 = (280.46646 + T * (36000.76983 + T * 0.0003032)) % 360;
        double m = Math.toRadians(357.52911 + T * (35999.05029 - 0.0001537 * T));
        double cEq = Math.sin(m) * (1.914602 - T * (0.004817 + 0.000014 * T)) + Math.sin(2 * m) * (0.019993 - 0.000101 * T)
                + Math.sin(3 * m) * 0.000289;
        double app = Math.toRadians(l0 + cEq - 0.00569 - 0.00478 * Math.sin(Math.toRadians(125.04 - 1934.136 * T)));
        double eps = Math.toRadians(23 + (26 + (21.448 - T * (46.815 + T * (0.00059 - T * 0.001813))) / 60) / 60
                + 0.00256 * Math.cos(Math.toRadians(125.04 - 1934.136 * T)));
        double dec = Math.asin(Math.sin(eps) * Math.sin(app));
        double phi = Math.toRadians(lat);
        double cosH = (Math.sin(Math.toRadians(-0.833)) - Math.sin(phi) * Math.sin(dec)) / (Math.cos(phi) * Math.cos(dec));
        if (cosH >= 1) return 0;                    // polar night
        if (cosH <= -1) return 86400;               // midnight sun
        return 2 * Math.toDegrees(Math.acos(cosH)) / 15.0 * 3600;
    }

    static String line(Calendar now, double lat) {
        Calendar today = (Calendar) now.clone();
        Calendar yest = (Calendar) now.clone();
        yest.add(Calendar.DAY_OF_YEAR, -1);
        Calendar tom = (Calendar) now.clone();
        tom.add(Calendar.DAY_OF_YEAR, 1);
        double t = seconds(today, lat), y = seconds(yest, lat), n = seconds(tom, lat);
        int delta = (int) Math.round(t - y);
        StringBuilder b = new StringBuilder("DAYLIGHT ").append(hm(t));
        boolean turning = (t <= y && t <= n) || (t >= y && t >= n);
        if (turning) {
            boolean shortest = t <= y;
            b.append(shortest ? " · SHORTEST DAY · LIGHT COMES BACK TOMORROW" : " · LONGEST DAY OF THE YEAR");
            return b.toString();
        }
        b.append(" · ").append(delta >= 0 ? "+" : "−").append(ms(Math.abs(delta))).append(" TODAY");
        // the turn: either the next solstice is close, or say how much since the last one
        Calendar c = (Calendar) now.clone();
        boolean growing = delta >= 0;
        double prev = t;
        for (int i = 1; i <= 21; i++) {                          // a solstice within three weeks?
            c.add(Calendar.DAY_OF_YEAR, 1);
            double s = seconds(c, lat);
            if (growing ? s < prev : s > prev) {
                int days = i - 1;                                // that day was the turn
                b.append(" · SOLSTICE ").append(days == 1 ? "TOMORROW" : "IN " + days + " DAYS");
                return b.toString();
            }
            prev = s;
        }
        c = (Calendar) now.clone();
        prev = t;
        for (int i = 1; i <= 190; i++) {                         // since the last one
            c.add(Calendar.DAY_OF_YEAR, -1);
            double s = seconds(c, lat);
            if (growing ? s > prev : s < prev) {
                double since = t - prev;
                b.append(" · ").append(since >= 0 ? "+" : "−").append(Math.abs(since) < 3600 ? ms((int) Math.round(Math.abs(since))) : hm(Math.abs(since)))
                        .append(" SINCE SOLSTICE");
                return b.toString();
            }
            prev = s;
        }
        return b.toString();
    }

    private static String hm(double s) {
        long m = Math.round(s / 60);
        return m >= 60 ? (m / 60) + "H " + (m % 60) + "M" : m + "M";
    }

    private static String ms(int s) {
        return s >= 60 ? String.format(Locale.US, "%dM %02dS", s / 60, s % 60) : s + "S";
    }
}
