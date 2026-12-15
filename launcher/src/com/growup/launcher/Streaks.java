package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Day streaks for the TODAY shortcuts (workout, bible reading...): opened today = done. */
final class Streaks {
    private Streaks() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("streaks", Context.MODE_PRIVATE);
    }

    private static String day(int offset) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, offset);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
    }

    static void mark(Context c, String key) {
        SharedPreferences p = prefs(c);
        String last = p.getString(key + ".last", "");
        if (last.equals(day(0))) return;
        int count = last.equals(day(-1)) ? p.getInt(key + ".n", 0) + 1 : 1;
        String hist = p.getString(key + ".hist", "");
        hist = hist.isEmpty() ? day(0) : hist + "," + day(0);
        String[] h = hist.split(",");
        if (h.length > 60) hist = android.text.TextUtils.join(",", java.util.Arrays.copyOfRange(h, h.length - 60, h.length));
        p.edit().putString(key + ".last", day(0)).putInt(key + ".n", count).putString(key + ".hist", hist).apply();
    }

    static boolean doneToday(Context c, String key) {
        return day(0).equals(prefs(c).getString(key + ".last", ""));
    }

    /** Was it done on that day (yyyy-MM-dd)? Uses the history, plus the current streak's days. */
    static boolean doneOn(Context c, String key, String date) {
        SharedPreferences p = prefs(c);
        if (("," + p.getString(key + ".hist", "") + ",").contains("," + date + ",")) return true;
        String last = p.getString(key + ".last", "");
        int n = p.getInt(key + ".n", 0);
        if (last.isEmpty() || n <= 0) return false;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            long daysBack = (f.parse(last).getTime() - f.parse(date).getTime()) / 86400000L;
            return daysBack >= 0 && daysBack < n;
        } catch (Exception e) {
            return false;
        }
    }

    /** Current streak in days (still alive if you did it yesterday and not yet today). */
    static int count(Context c, String key) {
        SharedPreferences p = prefs(c);
        String last = p.getString(key + ".last", "");
        return last.equals(day(0)) || last.equals(day(-1)) ? p.getInt(key + ".n", 0) : 0;
    }
}
