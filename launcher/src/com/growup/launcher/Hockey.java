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
 * NHL scores for yesterday and today, from the NHL's public score feed (no key).
 * Saved per day as lines: away|awayScore|home|homeScore|status|state ; ...
 *   state: F = final, L = live, U = upcoming.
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
        boolean live = p.getString(day(0), "").contains("|L");
        return age > (live ? 3 : 20) * 60 * 1000L;
    }

    static String day(int offset) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, offset);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.getTime());
    }

    static void refresh(final Context c, final Runnable onDone) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    SharedPreferences.Editor e = prefs(c).edit();
                    for (int off = -1; off <= 0; off++) {
                        String d = day(off);
                        String games = fetch(d);
                        if (games != null) e.putString(d, games);
                    }
                    e.putLong("at", System.currentTimeMillis()).apply();
                } catch (Exception ignored) {
                    // offline: keep the last scores
                } finally {
                    if (onDone != null) onDone.run();
                }
            }
        }).start();
    }

    private static String fetch(String date) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL("https://api-web.nhle.com/v1/score/" + date).openConnection();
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
        JSONObject root = new JSONObject(bos.toString("UTF-8"));
        JSONArray games = root.optJSONArray("games");
        StringBuilder out = new StringBuilder();
        if (games == null) return "";
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat local = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm a", Locale.US);
        for (int i = 0; i < games.length(); i++) {
            JSONObject g = games.getJSONObject(i);
            if (!date.equals(g.optString("gameDate", date))) continue;
            JSONObject away = g.optJSONObject("awayTeam"), home = g.optJSONObject("homeTeam");
            if (away == null || home == null) continue;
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
                String start = g.optString("startTimeUTC", "");
                try {
                    Date t = utc.parse(start.replace("Z", ""));
                    status = local.format(t).toLowerCase(Locale.US);
                } catch (Exception ex) {
                    status = state.toLowerCase(Locale.US);
                }
                if (state.equals("PPD")) status = "postponed";
            }
            if (out.length() > 0) out.append(';');
            out.append(away.optString("abbrev", "?")).append('|')
               .append(st.equals("U") ? "" : String.valueOf(away.optInt("score", 0))).append('|')
               .append(home.optString("abbrev", "?")).append('|')
               .append(st.equals("U") ? "" : String.valueOf(home.optInt("score", 0))).append('|')
               .append(status.trim()).append('|')
               .append(st);
        }
        return out.toString();
    }
}
