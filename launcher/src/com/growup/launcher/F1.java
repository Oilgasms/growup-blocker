package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Formula 1 for the DESK page, from Jolpica (the free Ergast replacement, no key):
 *   "next"    raceName|locality|country|round|raceMillis|qualiMillis|sprintMillis|rounds
 *   "last"    raceName|round|dateMillis;pos|CODE|Family|Team|time;...   (the podium)
 *   "drivers" pos|Family|Team|points|wins;...   (top 10)
 */
final class F1 {
    private F1() {}

    private static final String API = "https://api.jolpi.ca/ergast/f1/";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("f1", Context.MODE_PRIVATE);
    }

    /** Every 30 minutes on a race weekend, otherwise every 6 hours. */
    static boolean isStale(Context c) {
        SharedPreferences p = prefs(c);
        long age = System.currentTimeMillis() - p.getLong("at", 0);
        String[] n = p.getString("next", "").split("\\|", -1);
        boolean weekend = n.length >= 5 && Math.abs(parse(n[4]) - System.currentTimeMillis()) < 3 * 86400_000L;
        return age > (weekend ? 30 : 360) * 60 * 1000L;
    }

    static void refresh(final Context c, final Runnable onDone) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    SharedPreferences.Editor e = prefs(c).edit();
                    String next = next();
                    if (next != null) e.putString("next", next);
                    try { String last = last(); if (last != null) e.putString("last", last); } catch (Exception ignored) {}
                    try { String dr = drivers(); if (dr != null) e.putString("drivers", dr); } catch (Exception ignored) {}
                    e.putLong("at", System.currentTimeMillis()).apply();
                } catch (Exception ignored) {
                    // offline: keep what we had
                } finally {
                    if (onDone != null) onDone.run();
                }
            }
        }).start();
    }

    /** The next race not yet finished (this season, else next season's calendar once it's out). "" if none. */
    private static String next() throws Exception {
        JSONObject t = table(API + "current.json", "RaceTable");
        if (t == null) return null;
        String found = pick(t.optJSONArray("Races"));
        if (found != null) return found;
        int season = t.optInt("season", Calendar.getInstance().get(Calendar.YEAR));
        JSONObject n = table(API + (season + 1) + ".json", "RaceTable");
        found = n == null ? null : pick(n.optJSONArray("Races"));
        return found != null ? found : "|||||||" + (season + 1);          // off-season: just next year
    }

    private static String pick(JSONArray races) {
        if (races == null) return null;
        long now = System.currentTimeMillis();
        for (int i = 0; i < races.length(); i++) {
            JSONObject r = races.optJSONObject(i);
            long race = when(r);
            if (race == 0 || race + 3 * 3600_000L < now) continue;          // over (races run ~2 hours)
            JSONObject loc = r.optJSONObject("Circuit") == null ? null : r.optJSONObject("Circuit").optJSONObject("Location");
            return r.optString("raceName") + "|" + (loc == null ? "" : loc.optString("locality")) + "|"
                    + (loc == null ? "" : loc.optString("country")) + "|" + r.optString("round") + "|" + race + "|"
                    + when(r.optJSONObject("Qualifying")) + "|" + when(r.optJSONObject("Sprint")) + "|" + races.length();
        }
        return null;
    }

    private static String last() throws Exception {
        JSONObject t = table(API + "current/last/results.json", "RaceTable");
        JSONArray races = t == null ? null : t.optJSONArray("Races");
        if (races == null || races.length() == 0) return null;
        JSONObject r = races.getJSONObject(0);
        StringBuilder b = new StringBuilder(r.optString("raceName") + "|" + r.optString("round") + "|" + when(r));
        JSONArray res = r.optJSONArray("Results");
        for (int i = 0; res != null && i < res.length() && i < 3; i++) {
            JSONObject x = res.getJSONObject(i), d = x.optJSONObject("Driver"), k = x.optJSONObject("Constructor");
            JSONObject tm = x.optJSONObject("Time");
            b.append(';').append(x.optString("position")).append('|').append(d == null ? "" : d.optString("code"))
                    .append('|').append(d == null ? "" : d.optString("familyName"))
                    .append('|').append(k == null ? "" : k.optString("name"))
                    .append('|').append(tm != null ? tm.optString("time") : x.optString("status"));
        }
        return b.toString();
    }

    private static String drivers() throws Exception {
        JSONObject t = table(API + "current/driverStandings.json", "StandingsTable");
        JSONArray lists = t == null ? null : t.optJSONArray("StandingsLists");
        if (lists == null || lists.length() == 0) return null;
        JSONArray ds = lists.getJSONObject(0).optJSONArray("DriverStandings");
        StringBuilder b = new StringBuilder();
        for (int i = 0; ds != null && i < ds.length() && i < 10; i++) {
            JSONObject x = ds.getJSONObject(i), d = x.optJSONObject("Driver");
            JSONArray ks = x.optJSONArray("Constructors");
            String team = ks != null && ks.length() > 0 ? ks.getJSONObject(ks.length() - 1).optString("name") : "";
            if (b.length() > 0) b.append(';');
            b.append(x.optString("positionText", x.optString("position"))).append('|')
                    .append(d == null ? "" : d.optString("familyName")).append('|').append(team).append('|')
                    .append(x.optString("points")).append('|').append(x.optString("wins"));
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ helpers
    private static JSONObject table(String url, String key) throws Exception {
        String body = Lookup.get(url);
        if (body == null) return null;
        JSONObject mr = new JSONObject(body).optJSONObject("MRData");
        return mr == null ? null : mr.optJSONObject(key);
    }

    /** A session's start ("date" + "time", UTC) in millis, or 0. */
    private static long when(JSONObject s) {
        if (s == null || s.optString("date").isEmpty()) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            String time = s.optString("time", "12:00:00Z").replace("Z", "");
            return f.parse(s.optString("date") + " " + (time.isEmpty() ? "12:00:00" : time)).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    static long parse(String s) {
        try { return s.isEmpty() ? 0 : Long.parseLong(s); } catch (Exception e) { return 0; }
    }

    /** "sun 8 mar · 9:00 pm" in the phone's time zone. */
    static String local(long ms) {
        if (ms <= 0) return "";
        String t = Config.CLOCK_24H ? "HH:mm" : "h:mm a";
        return new SimpleDateFormat("EEE d MMM · " + t, Locale.US).format(new Date(ms)).toLowerCase(Locale.US);
    }

    static String shortDay(long ms) {
        return new SimpleDateFormat("EEE d MMM", Locale.US).format(new Date(ms)).toLowerCase(Locale.US);
    }

    /** "Australian Grand Prix" -> "Australian GP". */
    static String gp(String name) {
        return name.replace("Grand Prix", "GP");
    }
}
