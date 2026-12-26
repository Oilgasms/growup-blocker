package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * The habit log, Atomic Habits style: what you said in the check-in and what the phone saw, day by day, for a year.
 * Each day of each habit is y (did it), n (didn't), r (a planned rest: doesn't break the chain), or blank (not known).
 * From it: the tracker (dots you get to fill in, the satisfying part), the run, the best run,
 * and "never miss twice": the day after a miss, a nudge with the two-minute version of the habit.
 */
final class Habits {
    private Habits() {}

    /** key, name, who it makes you, the two-minute version, its streak key. */
    static final String[][] ALL = {
            {"read", "READING", "a reader", "one page", "book"},
            {"workout", "TRAINING", "someone who trains", "ten push-ups, or a walk", "read:workout"},
            {"bible", "BIBLE", "someone in the Word daily", "one chapter", "read:bible"},
            {"french", "FRENCH", "a French speaker", "one lesson", "french"},
            {"draw", "DRAWING", "someone who draws", "a two-minute sketch", "draw"},
    };

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("habits", Context.MODE_PRIVATE); }

    private static final SimpleDateFormat F = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    static synchronized String iso(Calendar k) { return F.format(k.getTime()); }

    /** What the check-in said about one habit on a day: y, n, r, or p (some: Bible readings). */
    static void said(Context c, String d, String habit, String v) {
        try {
            JSONObject o = new JSONObject(p(c).getString("h_" + d, "{}"));
            o.put(habit, v);
            SharedPreferences.Editor e = p(c).edit().putString("h_" + d, o.toString());
            Calendar old = Calendar.getInstance();
            old.add(Calendar.DAY_OF_YEAR, -400);
            String cut = "h_" + iso(old);
            for (String k : p(c).getAll().keySet()) if (k.startsWith("h_") && k.compareTo(cut) < 0) e.remove(k);   // a year is plenty
            e.apply();
        } catch (Exception ignored) {}
    }

    /** One habit on one day, everything considered: done anywhere wins; then what the check-in said. */
    static char state(Context c, String key, String d) {
        String streak = null;
        for (String[] h : ALL) if (h[0].equals(key)) streak = h[4];
        if (streak != null && Streaks.doneOn(c, streak, d)) return 'y';
        if ("read".equals(key) && Books.readOn(c, d) != null) return 'y';
        String v = "";
        try { v = new JSONObject(p(c).getString("h_" + d, "{}")).optString(key); } catch (Exception ignored) {}
        if (v.equals("y") || v.equals("p")) return 'y';                   // some of it kept the habit: one chapter is its easy version
        if (v.equals("r")) return 'r';
        if (v.equals("n")) return 'n';
        if ("french".equals(key) && Checkin.answered(c, d) && everDone(c, "french")) return 'n';   // tracked by itself
        if ("workout".equals(key) && Sabbath.on(c) && sunday(d)) return 'r';     // the Sabbath is a rest, not a miss
        return ' ';
    }

    private static boolean sunday(String d) {
        try {
            Calendar k = Calendar.getInstance();
            synchronized (Habits.class) { k.setTime(F.parse(d)); }
            return k.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY;
        } catch (Exception e) { return false; }
    }

    private static boolean everDone(Context c, String streak) {
        return !c.getSharedPreferences("streaks", Context.MODE_PRIVATE).getString(streak + ".hist", "").isEmpty();
    }

    /** Is this habit one you keep? (Anything in the last two months.) */
    static boolean kept(Context c, String key) {
        Calendar k = Calendar.getInstance();
        for (int i = 0; i < 60; i++) {
            k.add(Calendar.DAY_OF_YEAR, -1);
            if (state(c, key, iso(k)) != ' ') return true;
        }
        return false;
    }

    /**
     * The tracker: for each habit you keep, the last `days` days (oldest first, to yesterday) as a string of y/n/r/space,
     * the run (planned rests don't break it), done in the last 30 days, the best run in the window, and whether
     * yesterday was a miss (and the day before too).
     */
    static JSONArray board(Context c, int days) {
        JSONArray out = new JSONArray();
        Calendar today = Calendar.getInstance();
        if (today.get(Calendar.HOUR_OF_DAY) < 4) today.add(Calendar.DAY_OF_YEAR, -1);
        String todayIso = iso(today);
        for (String[] h : ALL) {
            if (!kept(c, h[0])) continue;
            StringBuilder s = new StringBuilder();
            Calendar k = (Calendar) today.clone();
            k.add(Calendar.DAY_OF_YEAR, -days);
            String[] dates = new String[days];
            for (int i = 0; i < days; i++) { dates[i] = iso(k); s.append(state(c, h[0], dates[i])); k.add(Calendar.DAY_OF_YEAR, 1); }
            boolean doneToday = state(c, h[0], todayIso) == 'y';
            int run = doneToday ? 1 : 0, best = 0, cur = 0, month = doneToday ? 1 : 0;
            for (int i = days - 1; i >= 0; i--) { char x = s.charAt(i); if (x == 'y') run++; else if (x != 'r') break; }
            for (int i = 0; i < days; i++) {
                char x = s.charAt(i);
                if (x == 'y') best = Math.max(best, ++cur); else if (x != 'r') cur = 0;
                if (x == 'y' && i >= days - 30) month++;
            }
            Calendar back = (Calendar) today.clone();                 // the month is 30 days, whatever the window
            back.add(Calendar.DAY_OF_YEAR, -days - 1);
            for (int j = days; j < 30; j++, back.add(Calendar.DAY_OF_YEAR, -1)) if (state(c, h[0], iso(back)) == 'y') month++;
            int n = s.length();
            boolean missed = n > 0 && s.charAt(n - 1) == 'n' && !doneToday;
            try {
                out.put(new JSONObject().put("k", h[0]).put("name", h[1]).put("who", h[2]).put("easy", h[3])
                        .put("cells", s.toString()).put("from", dates.length > 0 ? dates[0] : todayIso).put("today", doneToday)
                        .put("run", run).put("best", Math.max(best, run)).put("month", month)
                        .put("missed", missed).put("twice", missed && n > 1 && s.charAt(n - 2) == 'n'));
            } catch (Exception ignored) {}
        }
        return out;
    }

    /** "never miss twice: one page today" for each habit missed yesterday and not yet done today. */
    static java.util.List<String> nudges(Context c) {
        java.util.List<String> out = new java.util.ArrayList<>();
        JSONArray b = board(c, 3);
        for (int i = 0; i < b.length(); i++) {
            JSONObject h = b.optJSONObject(i);
            if (h.optBoolean("missed")) out.add(h.optString("name").toLowerCase(Locale.US) + ": " + h.optString("easy") + " today keeps the chain");
        }
        return out;
    }

    /** ●○– dots for a string of states, a space between weeks, ending at the newest. */
    static String dots(String cells, String from) {
        StringBuilder s = new StringBuilder();
        Calendar k = Calendar.getInstance();
        try { synchronized (Habits.class) { k.setTime(F.parse(from)); } } catch (Exception ignored) {}
        for (int i = 0; i < cells.length(); i++) {
            if (i > 0 && k.get(Calendar.DAY_OF_WEEK) == Calendar.MONDAY) s.append(' ');
            char x = cells.charAt(i);
            s.append(x == 'y' ? '●' : x == 'n' ? '○' : x == 'r' ? '–' : '·');
            k.add(Calendar.DAY_OF_YEAR, 1);
        }
        return s.toString();
    }
}
