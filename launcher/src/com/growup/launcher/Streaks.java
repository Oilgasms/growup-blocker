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
        if (h.length > 400) hist = android.text.TextUtils.join(",", java.util.Arrays.copyOfRange(h, h.length - 400, h.length));
        p.edit().putString(key + ".last", day(0)).putInt(key + ".n", count).putString(key + ".hist", hist).apply();
    }

    /** Done on a past day (the check-in): added to the history, and the streak worked out again from it. */
    static void markOn(Context c, String key, String date) {
        SharedPreferences p = prefs(c);
        java.util.TreeSet<String> days = new java.util.TreeSet<>();
        for (String x : p.getString(key + ".hist", "").split(",")) if (x.length() == 10) days.add(x);
        String last = p.getString(key + ".last", "");
        int n = p.getInt(key + ".n", 0);
        try {                                                     // the current run, in case history is short
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            Calendar k = Calendar.getInstance();
            if (!last.isEmpty()) {
                k.setTime(f.parse(last));
                for (int i = 0; i < n && i < 400; i++) { days.add(f.format(k.getTime())); k.add(Calendar.DAY_OF_YEAR, -1); }
            }
            days.add(date);
            String newest = days.last();
            int run = 0;
            k.setTime(f.parse(newest));
            while (days.contains(f.format(k.getTime())) && run < 4000) { run++; k.add(Calendar.DAY_OF_YEAR, -1); }
            java.util.List<String> keep = new java.util.ArrayList<>(days);
            if (keep.size() > 400) keep = keep.subList(keep.size() - 400, keep.size());
            p.edit().putString(key + ".last", newest).putInt(key + ".n", run)
                    .putString(key + ".hist", android.text.TextUtils.join(",", keep)).apply();
        } catch (Exception ignored) {}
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
