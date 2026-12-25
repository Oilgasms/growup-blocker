package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * "1 YEAR AGO TODAY · WATCHED PADDINGTON 2 ★★★★" for TODAY: the diary's same day one, two… five years
 * back (a month back when the diary is younger than a year). Looked up once a day, in the background.
 */
final class OnThisDay {
    private OnThisDay() {}

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("diary", Context.MODE_PRIVATE); }
    private static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    /** Today's line, or "" (nothing that day, or not looked up yet). */
    static String line(Context c) {
        SharedPreferences p = p(c);
        return today().equals(p.getString("otd_day", "")) ? p.getString("otd_line", "") : "";
    }

    static boolean stale(Context c) { return !today().equals(p(c).getString("otd_day", "")); }

    /** Looks back and keeps the best line; runs done (on its own thread) after. */
    static void refresh(final Context c, final Runnable done) {
        new Thread(() -> {
            String found = "";
            try {
                SimpleDateFormat dayF = new SimpleDateFormat("yyyy-MM-dd", Locale.US), monthF = new SimpleDateFormat("yyyy-MM", Locale.US);
                Object[][] backs = {{Calendar.YEAR, 1}, {Calendar.YEAR, 2}, {Calendar.YEAR, 3}, {Calendar.YEAR, 4}, {Calendar.YEAR, 5},
                        {Calendar.MONTH, 1}};
                for (Object[] b : backs) {
                    Calendar k = Calendar.getInstance();
                    k.add((Integer) b[0], -(Integer) b[1]);
                    JSONObject m = Diary.month(c, monthF.format(k.getTime()));
                    JSONArray a = m.optJSONObject("days") == null ? null : m.optJSONObject("days").optJSONArray(dayF.format(k.getTime()));
                    String what = best(a);
                    if (what.isEmpty()) continue;
                    int n = (Integer) b[1];
                    String ago = (Integer) b[0] == Calendar.YEAR ? (n == 1 ? "A YEAR AGO TODAY" : n + " YEARS AGO TODAY") : "A MONTH AGO TODAY";
                    found = ago + " · " + what;
                    break;
                }
            } catch (Exception ignored) {}
            p(c).edit().putString("otd_day", today()).putString("otd_line", found).apply();
            if (done != null) done.run();
        }, "on-this-day").start();
    }

    /** The most memorable thing that day: a film, a finished book, your own note, a book begun, the song. */
    static String best(JSONArray a) {
        if (a == null) return "";
        String[][] order = {{"film", "WATCHED "}, {"book", "FINISHED "}, {"note", "YOU WROTE: "}, {"essay", "READ "},
                {"read", "STARTED "}, {"song", "ON REPEAT: "}, {"spin", "PUT ON: "}, {"pod", "HEARD "}};
        for (String[] o : order)
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.optJSONObject(i);
                if (x == null || !o[0].equals(x.optString("k"))) continue;
                if (o[0].equals("read") && !x.optBoolean("first")) continue;          // only the day a book began
                String t = x.optString("t").trim();
                if (t.isEmpty()) t = x.optString("text").trim();
                if (t.isEmpty()) continue;
                if (t.length() > 60) t = t.substring(0, 57).trim() + "…";
                String stars = "";
                double r = x.optDouble("r", 0);
                if (r > 0) {
                    StringBuilder s = new StringBuilder(" ");
                    for (int j = 1; j <= (int) r; j++) s.append('★');
                    if (r - (int) r >= 0.5) s.append('½');
                    stars = s.toString();
                }
                boolean quote = o[0].equals("note");
                return o[1] + (quote ? "“" + t + "”" : t.toUpperCase(Locale.US)) + stars;
            }
        return "";
    }
}
