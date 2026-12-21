package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Your Letterboxd watchlist, read from its public page (letterboxd.com/you/watchlist/), newest added first.
 * Kept on the phone so it reads with no signal; brought up to date when you ask.
 * Each film: n "Title (Year)", s its Letterboxd slug.
 */
final class Letterboxd {
    private Letterboxd() {}

    static final int MAX_PAGES = 12;                        // 28 a page: the latest 336

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("watch", Context.MODE_PRIVATE); }

    static String user(Context c) { return prefs(c).getString("lb_user", ""); }

    static void setUser(Context c, String u) {
        u = u.trim().replaceAll("^.*letterboxd\\.com/", "").replaceAll("[/?#].*$", "").replace("@", "").toLowerCase(java.util.Locale.ROOT);
        prefs(c).edit().putString("lb_user", u).remove("lb_list").remove("lb_at").remove("lb_total").apply();
    }

    static JSONArray films(Context c) {
        try { return new JSONArray(prefs(c).getString("lb_list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static long fetched(Context c) { return prefs(c).getLong("lb_at", 0); }

    static int total(Context c) { return prefs(c).getInt("lb_total", films(c).length()); }

    /** Fetches the watchlist again. Null when it worked, else why not. */
    static String refresh(Context c) {
        String u = user(c);
        if (u.isEmpty()) return "Add your Letterboxd name first.";
        JSONArray out = new JSONArray();
        int total = -1;
        try {
            for (int page = 1; page <= MAX_PAGES; page++) {
                String html = Lookup.get("https://letterboxd.com/" + u + "/watchlist/" + (page > 1 ? "page/" + page + "/" : ""));
                if (html == null) {
                    if (page == 1) return "Couldn't open " + u + "'s watchlist. Is the name right, and the watchlist public?";
                    break;
                }
                if (total < 0) {
                    Matcher t = Pattern.compile("watchlist-count\">([0-9,]+)").matcher(html);
                    if (t.find()) total = Integer.parseInt(t.group(1).replace(",", ""));
                }
                Matcher m = Pattern.compile("data-item-name=\"([^\"]+)\"[^>]*?data-item-slug=\"([^\"]+)\"").matcher(html);
                int n = 0;
                while (m.find()) {
                    out.put(new JSONObject().put("n", unhtml(m.group(1))).put("s", m.group(2)));
                    n++;
                }
                if (n < 28) break;                           // the last page
            }
        } catch (Exception e) {
            if (out.length() == 0) return "Couldn't reach Letterboxd. Is there signal?";
        }
        prefs(c).edit().putString("lb_list", out.toString()).putLong("lb_at", System.currentTimeMillis())
                .putInt("lb_total", Math.max(total, out.length())).apply();
        return null;
    }

    /** "Past Lives (2023)" → "Past Lives". */
    static String title(String n) { return n.replaceAll("\\s*\\(\\d{4}\\)$", ""); }

    static String year(String n) {
        Matcher m = Pattern.compile("\\((\\d{4})\\)$").matcher(n);
        return m.find() ? m.group(1) : "";
    }

    private static String unhtml(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">");
    }
}
