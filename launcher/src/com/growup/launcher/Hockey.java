package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Your team's NHL games (previous, today, next), standings and points leaders, from the NHL's
 * public feeds (no key).
 * Saved as "oil": see oilers().  state: F = final, L = live, U = upcoming.
 * For the previous game and today's (once started), also who got points and
 * both goalies' saves, saved as "det:<gameId>":
 *   EDM=mcdavid 1g 2a,draisaitl 2g \n CGY=kadri 1g \n SV=skinner 28/30,markstrom 31/35
 */
final class Hockey {
    private Hockey() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("hockey", Context.MODE_PRIVATE);
    }

    /** Re-fetch after 3 minutes if something is live, otherwise after 20. */
    static boolean isStale(Context c) {
        SharedPreferences p = prefs(c);
        long age = System.currentTimeMillis() - p.getLong("at", 0);
        boolean live = p.getString("oil", "").contains("|L|");
        return age > (live ? 3 : 20) * 60 * 1000L;
    }

    static String day(int offset) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, offset);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
    }

    static void refresh(final Context c, final Runnable onDone) {
        ctx = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try {
                    String oil = oilers();
                    SharedPreferences.Editor e = prefs(c).edit();
                    if (oil != null) e.putString("oil", oil);
                    e.putLong("at", System.currentTimeMillis()).apply();
                    // standings + leaders change slowly: every 2 hours
                    if (System.currentTimeMillis() - prefs(c).getLong("at3", 0) > 2 * 3600 * 1000L) {
                        SharedPreferences.Editor e2 = prefs(c).edit();
                        try {
                            JSONObject all = get("https://api-web.nhle.com/v1/standings/now");
                            for (String conf : new String[]{"W", "E"}) {
                                String st = standings(all, conf);
                                if (st != null) e2.putString("standings_" + conf, st);
                            }
                        } catch (Exception ignored) {}
                        try { String ld = leaders(); if (ld != null) e2.putString("leaders", ld); } catch (Exception ignored) {}
                        e2.putLong("at3", System.currentTimeMillis()).apply();
                    }
                } catch (Exception ignored) {
                    // offline: keep the last scores
                } finally {
                    if (onDone != null) onDone.run();
                }
            }
        }).start();
    }

    private static Context ctx;

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(12000);
        con.setReadTimeout(12000);
        con.setInstanceFollowRedirects(true);
        con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
        if (con.getResponseCode() != 200) return null;
        InputStream in = con.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return new JSONObject(bos.toString("UTF-8"));
    }

    /** "Connor" or {"default": "Connor"} -> "Connor". */
    private static String text(JSONObject o, String key) {
        if (o == null) return "";
        Object v = o.opt(key);
        if (v instanceof JSONObject) return ((JSONObject) v).optString("default", "");
        return v == null ? "" : String.valueOf(v);
    }

    private static String last(JSONObject p) {
        String l = text(p, "lastName");
        if (l.isEmpty()) {
            String n = text(p, "name");                       // "C. McDavid"
            int dot = n.indexOf(". ");
            l = dot >= 0 ? n.substring(dot + 2) : n;
        }
        return l.toLowerCase(Locale.US);
    }

    /** Points (from the scoring summary) and goalies' saves (from the box score). */
    private static String details(long id) throws Exception {
        java.util.LinkedHashMap<String, java.util.LinkedHashMap<String, int[]>> pts =
                new java.util.LinkedHashMap<String, java.util.LinkedHashMap<String, int[]>>();
        JSONObject landing = get("https://api-web.nhle.com/v1/gamecenter/" + id + "/landing");
        if (landing != null) {
            JSONObject sum = landing.optJSONObject("summary");
            JSONArray periods = sum == null ? null : sum.optJSONArray("scoring");
            for (int i = 0; periods != null && i < periods.length(); i++) {
                JSONArray goals = periods.getJSONObject(i).optJSONArray("goals");
                for (int k = 0; goals != null && k < goals.length(); k++) {
                    JSONObject gl = goals.getJSONObject(k);
                    String team = text(gl, "teamAbbrev");
                    if (!pts.containsKey(team)) pts.put(team, new java.util.LinkedHashMap<String, int[]>());
                    java.util.LinkedHashMap<String, int[]> tm = pts.get(team);
                    String scorer = last(gl);
                    if (!tm.containsKey(scorer)) tm.put(scorer, new int[2]);
                    tm.get(scorer)[0]++;
                    JSONArray as = gl.optJSONArray("assists");
                    for (int a = 0; as != null && a < as.length(); a++) {
                        String helper = last(as.getJSONObject(a));
                        if (!tm.containsKey(helper)) tm.put(helper, new int[2]);
                        tm.get(helper)[1]++;
                    }
                }
            }
        }
        StringBuilder out = new StringBuilder();
        for (java.util.Map.Entry<String, java.util.LinkedHashMap<String, int[]>> t : pts.entrySet()) {
            if (out.length() > 0) out.append('\n');
            out.append(t.getKey()).append('=');
            boolean first = true;
            for (java.util.Map.Entry<String, int[]> p : t.getValue().entrySet()) {
                if (!first) out.append(',');
                first = false;
                int g = p.getValue()[0], a = p.getValue()[1];
                out.append(p.getKey()).append(' ')
                   .append(g > 0 ? g + "g" : "").append(g > 0 && a > 0 ? " " : "").append(a > 0 ? a + "a" : "");
            }
        }

        JSONObject box = get("https://api-web.nhle.com/v1/gamecenter/" + id + "/boxscore");
        JSONObject by = box == null ? null : box.optJSONObject("playerByGameStats");
        StringBuilder sv = new StringBuilder();
        for (String side : new String[]{"awayTeam", "homeTeam"}) {
            JSONObject team = by == null ? null : by.optJSONObject(side);
            JSONArray goalies = team == null ? null : team.optJSONArray("goalies");
            for (int i = 0; goalies != null && i < goalies.length(); i++) {
                JSONObject gk = goalies.getJSONObject(i);
                String toi = gk.optString("toi", "");
                if (toi.isEmpty() || toi.equals("00:00")) continue;   // the backup who didn't play
                String ssa = gk.optString("saveShotsAgainst", "");
                if (ssa.isEmpty() && gk.has("saves")) ssa = gk.optInt("saves") + "/" + gk.optInt("shotsAgainst");
                if (sv.length() > 0) sv.append(',');
                sv.append(last(gk)).append(' ').append(ssa);
            }
        }
        if (sv.length() > 0) out.append(out.length() > 0 ? "\n" : "").append("SV=").append(sv);
        return out.length() == 0 ? null : out.toString();
    }

    /**
     * One conference ("W" / "E") in wild-card form: each division's top 3, then the
     * wild-card race. Lines: group|place|team|pts|gp|w-l-otl ; ...  (group = division name or "WILD CARD")
     */
    private static String standings(JSONObject root, String confAbbrev) throws Exception {
        JSONArray all = root == null ? null : root.optJSONArray("standings");
        if (all == null) return null;
        java.util.List<JSONObject> conf = new java.util.ArrayList<JSONObject>();
        for (int i = 0; i < all.length(); i++) {
            JSONObject t = all.getJSONObject(i);
            if (confAbbrev.equalsIgnoreCase(t.optString("conferenceAbbrev"))) conf.add(t);
        }
        java.util.LinkedHashMap<String, java.util.List<JSONObject>> divs = new java.util.LinkedHashMap<String, java.util.List<JSONObject>>();
        java.util.List<JSONObject> wild = new java.util.ArrayList<JSONObject>();
        java.util.Collections.sort(conf, new java.util.Comparator<JSONObject>() {
            public int compare(JSONObject a, JSONObject b) { return a.optInt("divisionSequence") - b.optInt("divisionSequence"); }
        });
        for (JSONObject t : conf) {
            String div = t.optString("divisionName", t.optString("divisionAbbrev", "?"));
            if (!divs.containsKey(div)) divs.put(div, new java.util.ArrayList<JSONObject>());
            if (divs.get(div).size() < 3) divs.get(div).add(t);
            else wild.add(t);
        }
        java.util.Collections.sort(wild, new java.util.Comparator<JSONObject>() {
            public int compare(JSONObject a, JSONObject b) {
                int wa = a.optInt("wildcardSequence", 0), wb = b.optInt("wildcardSequence", 0);
                if (wa > 0 && wb > 0) return wa - wb;
                return b.optInt("points") - a.optInt("points");
            }
        });
        StringBuilder out = new StringBuilder();
        java.util.List<String> names = new java.util.ArrayList<String>(divs.keySet());
        java.util.Collections.sort(names);
        for (String div : names) {
            int place = 1;
            for (JSONObject t : divs.get(div)) line(out, div.toUpperCase(Locale.US), place++, t);
        }
        int place = 1;
        for (JSONObject t : wild) line(out, "WILD CARD", place++, t);
        return out.toString();
    }

    private static void line(StringBuilder out, String group, int place, JSONObject t) {
        if (out.length() > 0) out.append(';');
        out.append(group).append('|').append(place).append('|').append(text(t, "teamAbbrev")).append('|')
           .append(t.optInt("points")).append('|').append(t.optInt("gamesPlayed")).append('|')
           .append(t.optInt("wins")).append('-').append(t.optInt("losses")).append('-').append(t.optInt("otLosses"));
    }

    /** Top 10 in points: name|team|points ; ... */
    private static String leaders() throws Exception {
        JSONObject root = get("https://api-web.nhle.com/v1/skater-stats-leaders/current?categories=points&limit=10");
        JSONArray pts = root == null ? null : root.optJSONArray("points");
        if (pts == null) return null;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pts.length() && i < 10; i++) {
            JSONObject p = pts.getJSONObject(i);
            if (out.length() > 0) out.append(';');
            out.append(last(p)).append('|').append(text(p, "teamAbbrev")).append('|').append(p.optInt("value"));
        }
        return out.toString();
    }

    /**
     * Your team's games only (Config.NHL_FAVS[0]): the previous one, today's, and the next one.
     * Lines (\n): PREV|TODAY|NEXT # away|awayScore|home|homeScore|status|state|gameId|date
     */
    private static String oilers() throws Exception {
        String team = Config.NHL_FAVS.length > 0 ? Config.NHL_FAVS[0] : "EDM";
        JSONObject sched = get("https://api-web.nhle.com/v1/club-schedule-season/" + team + "/now");
        JSONArray games = sched == null ? null : sched.optJSONArray("games");
        if (games == null) return null;
        String today = day(0);
        JSONObject prev = null, now = null, next = null;
        for (int i = 0; i < games.length(); i++) {
            JSONObject g = games.getJSONObject(i);
            String d = g.optString("gameDate", "");
            String state = g.optString("gameState", "FUT");
            boolean over = state.equals("FINAL") || state.equals("OFF");
            if (d.compareTo(today) < 0) { if (over) prev = g; }
            else if (d.equals(today)) now = g;
            else if (next == null) next = g;
        }
        // today's game: the live score feed has the clock
        if (now != null) {
            try {
                JSONObject sc = get("https://api-web.nhle.com/v1/score/" + today);
                JSONArray gs = sc == null ? null : sc.optJSONArray("games");
                for (int i = 0; gs != null && i < gs.length(); i++)
                    if (gs.getJSONObject(i).optLong("id") == now.optLong("id")) now = gs.getJSONObject(i);
            } catch (Exception ignored) {}
        }
        StringBuilder out = new StringBuilder();
        if (prev != null) out.append("PREV#").append(encode(prev)).append('\n');
        if (now != null) out.append("TODAY#").append(encode(now)).append('\n');
        if (next != null) out.append("NEXT#").append(encode(next)).append('\n');

        // points + saves for the previous game (once) and today's (while it's on)
        SharedPreferences.Editor det = null;
        for (JSONObject g : new JSONObject[]{prev, now}) {
            if (g == null || ctx == null) continue;
            long id = g.optLong("id", 0);
            String st = g.optString("gameState", "FUT");
            boolean started = !(st.equals("FUT") || st.equals("PRE") || st.equals("PPD"));
            boolean fin = st.equals("FINAL") || st.equals("OFF");
            if (id == 0 || !started) continue;
            if (prefs(ctx).getBoolean("detFinal:" + id, false)) continue;
            try {
                String dd = details(id);
                if (dd != null) {
                    if (det == null) det = prefs(ctx).edit();
                    det.putString("det:" + id, dd).putBoolean("detFinal:" + id, fin);
                }
            } catch (Exception ignored) {}
        }
        if (det != null) det.apply();
        return out.toString().trim();
    }

    /** One game as away|awayScore|home|homeScore|status|state|gameId|date (state F / L / U). */
    private static String encode(JSONObject g) {
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat local = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm a", Locale.US);
        JSONObject away = g.optJSONObject("awayTeam"), home = g.optJSONObject("homeTeam");
        String state = g.optString("gameState", "FUT");
        String st, status;
        if (state.equals("FINAL") || state.equals("OFF")) {
            st = "F";
            JSONObject outcome = g.optJSONObject("gameOutcome");
            String last = outcome == null ? "REG" : outcome.optString("lastPeriodType", "REG");
            status = last.equals("OT") ? "final/ot" : last.equals("SO") ? "final/so" : "final";
        } else if (state.equals("LIVE") || state.equals("CRIT")) {
            st = "L";
            JSONObject pd = g.optJSONObject("periodDescriptor");
            int per = pd == null ? g.optInt("period", 0) : pd.optInt("number", 0);
            String type = pd == null ? "REG" : pd.optString("periodType", "REG");
            String perName = type.equals("OT") ? "ot" : type.equals("SO") ? "so"
                    : per == 1 ? "1st" : per == 2 ? "2nd" : per == 3 ? "3rd" : per + "th";
            JSONObject clock = g.optJSONObject("clock");
            if (clock != null && clock.optBoolean("inIntermission", false)) status = perName + " int";
            else status = perName + (clock == null ? "" : " " + clock.optString("timeRemaining", ""));
        } else {
            st = "U";
            try {
                Date t = utc.parse(g.optString("startTimeUTC", "").replace("Z", ""));
                status = local.format(t).toLowerCase(Locale.US);
            } catch (Exception ex) {
                status = state.toLowerCase(Locale.US);
            }
            if (state.equals("PPD")) status = "postponed";
        }
        String a = away == null ? "?" : away.optString("abbrev", "?"), h = home == null ? "?" : home.optString("abbrev", "?");
        return a + "|" + (st.equals("U") || away == null ? "" : String.valueOf(away.optInt("score", 0))) + "|"
                + h + "|" + (st.equals("U") || home == null ? "" : String.valueOf(home.optInt("score", 0))) + "|"
                + status.trim() + "|" + st + "|" + g.optLong("id", 0) + "|" + g.optString("gameDate", "");
    }
}
