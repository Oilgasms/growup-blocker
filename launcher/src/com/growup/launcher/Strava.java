package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.util.Base64;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Strava with your own key: you make a free API app on strava.com/settings/api, type its Client ID and
 * Client Secret into setup on the phone, and sign in once. Then TODAY shows the week's distance, a bar
 * per day and your last few activities. Keys and tokens live in the phone's prefs, never in the code.
 */
final class Strava {
    private Strava() {}

    /** Strava sends the browser back here. Its "Authorization Callback Domain" must be: localhost */
    static final String REDIRECT = "growup://localhost";
    static final String PKG = "com.strava";
    private static final long FRESH = 20 * 60_000L;

    static final class Act {
        final String type, name;
        final double metres;
        final int seconds;
        final long at;                  // start, local wall-clock millis
        Act(String type, String name, double metres, int seconds, long at) {
            this.type = type; this.name = name; this.metres = metres; this.seconds = seconds; this.at = at;
        }
        boolean ride() { return type.contains("Ride"); }
        boolean run() { return type.contains("Run") || type.equals("Walk") || type.equals("Hike"); }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("strava", Context.MODE_PRIVATE); }

    static String clientId(Context c) { return prefs(c).getString("client_id", ""); }
    static String secret(Context c) { return prefs(c).getString("secret", ""); }

    static void setKeys(Context c, String id, String secret) {
        prefs(c).edit().putString("client_id", id.trim()).putString("secret", secret.trim())
                .remove("access").remove("refresh").apply();
    }

    static boolean connected(Context c) { return !prefs(c).getString("refresh", "").isEmpty(); }

    static void signOut(Context c) { prefs(c).edit().remove("access").remove("refresh").remove("acts").apply(); }

    // ---------------------------------------------------------------- sign in
    static Uri signInUri(Context c) {
        byte[] sr = new byte[12];
        new SecureRandom().nextBytes(sr);
        String state = Base64.encodeToString(sr, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        prefs(c).edit().putString("state", state).apply();
        return Uri.parse("https://www.strava.com/oauth/mobile/authorize").buildUpon()
                .appendQueryParameter("client_id", clientId(c))
                .appendQueryParameter("redirect_uri", REDIRECT)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("approval_prompt", "auto")
                .appendQueryParameter("scope", "activity:read_all")
                .appendQueryParameter("state", state)
                .build();
    }

    /** Strava sent the browser back with a code: trade it for tokens. Slow: off the main thread. */
    static String finishSignIn(Context c, Uri back) {
        try {
            String err = back.getQueryParameter("error");
            if (err != null) return "Strava said: " + err.replace('_', ' ');
            String code = back.getQueryParameter("code");
            if (code == null) return "Strava didn't send a code back";
            String st = back.getQueryParameter("state");
            if (st != null && !st.equals(prefs(c).getString("state", st))) return "That sign-in was for an older attempt; try again";
            String scope = back.getQueryParameter("scope");
            if (scope != null && !scope.contains("activity:read")) return "Tick \"View data about your activities\" when Strava asks";
            int r = token(c, "grant_type=authorization_code&code=" + enc(code));
            if (r != 200) return "Sign-in didn't take (" + r + "): check the Client ID and Secret";
            refresh(c, true);
            return null;
        } catch (Exception e) {
            return "Sign-in didn't take: " + e.getMessage();
        }
    }

    private static int token(Context c, String form) throws Exception {
        String[] r = http("POST", "https://www.strava.com/oauth/token", null,
                form + "&client_id=" + enc(clientId(c)) + "&client_secret=" + enc(secret(c)));
        int code = Integer.parseInt(r[0]);
        if (code == 200) {
            JSONObject o = new JSONObject(r[1]);
            SharedPreferences.Editor e = prefs(c).edit()
                    .putString("access", o.getString("access_token"))
                    .putLong("expires", o.optLong("expires_at", 0) * 1000L - 60_000L);
            if (o.has("refresh_token")) e.putString("refresh", o.getString("refresh_token"));
            e.apply();
        }
        return code;
    }

    private static String access(Context c) throws Exception {
        if (!connected(c)) return null;
        SharedPreferences p = prefs(c);
        if (System.currentTimeMillis() < p.getLong("expires", 0) && !p.getString("access", "").isEmpty())
            return p.getString("access", "");
        int r = token(c, "grant_type=refresh_token&refresh_token=" + enc(p.getString("refresh", "")));
        if (r == 400 || r == 401) { signOut(c); return null; }
        return r == 200 ? p.getString("access", "") : null;
    }

    // ---------------------------------------------------------------- activities
    /** Fetches the last two weeks (at most every 20 minutes unless forced). Slow: off the main thread. */
    static boolean refresh(Context c, boolean force) {
        SharedPreferences p = prefs(c);
        if (!connected(c)) return false;
        if (!force && System.currentTimeMillis() - p.getLong("at", 0) < FRESH) return false;
        p.edit().putLong("at", System.currentTimeMillis()).apply();
        try {
            String tok = access(c);
            if (tok == null) return false;
            long after = weekStart() / 1000L - 7 * 86400L;
            String[] r = http("GET", "https://www.strava.com/api/v3/athlete/activities?per_page=60&after=" + after, tok, null);
            if (!"200".equals(r[0])) return false;
            JSONArray in = new JSONArray(r[1]), out = new JSONArray();
            for (int i = 0; i < in.length(); i++) {
                JSONObject a = in.getJSONObject(i);
                String type = a.optString("sport_type", a.optString("type", ""));
                out.put(new JSONObject().put("t", type).put("n", a.optString("name"))
                        .put("m", a.optDouble("distance", 0)).put("s", a.optInt("moving_time", 0))
                        .put("at", localMillis(a.optString("start_date_local", ""))));
            }
            p.edit().putString("acts", out.toString()).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Cached activities, newest first. */
    static List<Act> acts(Context c) {
        List<Act> l = new ArrayList<Act>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("acts", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                l.add(new Act(o.optString("t"), o.optString("n"), o.optDouble("m"), o.optInt("s"), o.optLong("at")));
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(l, new java.util.Comparator<Act>() {
            public int compare(Act x, Act y) { return Long.compare(y.at, x.at); }
        });
        return l;
    }

    /** The raccoon rides a bike after a ride, and wears running shoes otherwise. */
    static boolean lastWasRide(Context c) {
        List<Act> l = acts(c);
        return !l.isEmpty() && l.get(0).ride();
    }

    /** Monday 00:00 of this week, local. */
    static long weekStart() {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        int dow = (k.get(Calendar.DAY_OF_WEEK) + 5) % 7;           // Monday 0 … Sunday 6
        k.add(Calendar.DAY_OF_MONTH, -dow);
        return k.getTimeInMillis();
    }

    /** Kilometres per day this week, Monday first. */
    static double[] week(Context c) {
        double[] km = new double[7];
        long ws = weekStart();
        for (Act a : acts(c)) {
            if (a.at < ws) continue;
            int day = (int) ((a.at - ws) / 86400_000L);
            if (day >= 0 && day < 7) km[day] += a.metres / 1000.0;
        }
        return km;
    }

    static String km(double k) {
        return k >= 100 ? String.format(Locale.US, "%.0fk", k) : String.format(Locale.US, "%.1fk", k);
    }

    static String time(int s) {
        int h = s / 3600, m = (s / 60) % 60, x = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, x) : String.format(Locale.US, "%d:%02d", m, x);
    }

    /** "5:01/k" for runs, "24 km/h" for rides, "" otherwise. */
    static String pace(Act a) {
        if (a.metres < 100 || a.seconds <= 0) return "";
        if (a.ride()) return String.format(Locale.US, "%.0f km/h", a.metres / a.seconds * 3.6);
        if (!a.run()) return "";
        int spk = (int) Math.round(a.seconds / (a.metres / 1000.0));
        return String.format(Locale.US, "%d:%02d/k", spk / 60, spk % 60);
    }

    /** "run", "ride", "swim", "walk", or Strava's own word, lower case. */
    static String word(Act a) {
        String t = a.type;
        if (t.contains("Ride")) return "ride";
        if (t.contains("Run")) return "run";
        if (t.contains("Ski")) return "ski";
        return t.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase(Locale.US);
    }

    private static long localMillis(String iso) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getDefault());                    // start_date_local is wall-clock time
            return f.parse(iso.replace("Z", "")).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- the week, as bars
    /** Seven bars, Monday to Sunday, ink for days with something, a faint stub for rest days. */
    static final class WeekBars extends View {
        private final double[] km;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG), faint = new Paint(), label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        WeekBars(Context c, double[] km) {
            super(c);
            this.km = km;
            d = c.getResources().getDisplayMetrics().density;
            ink.setColor(0xFF111111);
            faint.setColor(0xFFD8D8D8);
            label.setColor(0xFF7A7A7A);
            label.setTypeface(Fonts.mono(c));
            label.setTextSize(8.5f * c.getResources().getDisplayMetrics().scaledDensity);
            label.setTextAlign(Paint.Align.CENTER);
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(MeasureSpec.getSize(w), (int) (76 * d));
        }
        @Override protected void onDraw(Canvas c) {
            double max = 5;
            for (double k : km) max = Math.max(max, k);
            float side = 18 * d, bw = (getWidth() - 2 * side) / 7f, base = 56 * d, tall = 50 * d;
            String days = "MTWTFSS";
            int today = (int) ((System.currentTimeMillis() - weekStart()) / 86400_000L);
            for (int i = 0; i < 7; i++) {
                float x = side + i * bw;
                if (km[i] > 0) c.drawRect(x + 5 * d, base - (float) (km[i] / max) * tall, x + bw - 5 * d, base, ink);
                else c.drawRect(x + 5 * d, base - 1.5f * d, x + bw - 5 * d, base, faint);
                label.setColor(i == today ? 0xFF111111 : 0xFF7A7A7A);
                label.setFakeBoldText(i == today);
                c.drawText(days.substring(i, i + 1), x + bw / 2, base + 14 * d, label);
            }
        }
    }

    // ---------------------------------------------------------------- http
    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }

    private static String[] http(String method, String url, String bearer, String form) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        h.setRequestMethod(method);
        if (bearer != null) h.setRequestProperty("Authorization", "Bearer " + bearer);
        if (form != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            OutputStream o = h.getOutputStream();
            o.write(form.getBytes("UTF-8"));
            o.close();
        }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            in.close();
        }
        h.disconnect();
        return new String[]{String.valueOf(code), b.toString("UTF-8")};
    }
}
