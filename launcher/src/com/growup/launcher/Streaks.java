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
        p.edit().putString(key + ".last", day(0)).putInt(key + ".n", count).apply();
    }

    static boolean doneToday(Context c, String key) {
        return day(0).equals(prefs(c).getString(key + ".last", ""));
    }

    /** Current streak in days (still alive if you did it yesterday and not yet today). */
    static int count(Context c, String key) {
        SharedPreferences p = prefs(c);
        String last = p.getString(key + ".last", "");
        return last.equals(day(0)) || last.equals(day(-1)) ? p.getInt(key + ".n", 0) : 0;
    }
}
