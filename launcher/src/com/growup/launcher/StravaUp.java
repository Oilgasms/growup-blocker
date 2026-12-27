package com.growup.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Runs recorded in OpenTracks go up to Strava by themselves. OpenTracks saves a GPX file into a folder when a
 * run finishes ("Instant post-workout export"); the launcher looks in that folder when you come back to the
 * home screen and uploads anything new through Strava's own upload API, with your own API app (client id and
 * secret typed on the phone, kept on the phone). No signal: it waits, and tries again next time.
 */
final class StravaUp {
    private StravaUp() {}

    static final String REDIRECT = "growup://localhost/strava";     // Strava always allows localhost
    static final String OPENTRACKS = "de.dennisguse.opentracks";
    private static final String API = "https://www.strava.com/api/v3";

    static SharedPreferences p(Context c) { return c.getSharedPreferences("stravaup", Context.MODE_PRIVATE); }

    static boolean hasKeys(Context c) { return !p(c).getString("id", "").isEmpty() && !p(c).getString("secret", "").isEmpty(); }
    static boolean connected(Context c) { return !p(c).getString("refresh", "").isEmpty(); }
    static boolean hasFolder(Context c) { return !p(c).getString("folder", "").isEmpty(); }
    static boolean ready(Context c) { return hasKeys(c) && connected(c) && hasFolder(c); }

    // ---------------------------------------------------------------- signing in, once
    static Uri signInUrl(Context c) {
        byte[] b = new byte[12];
        new SecureRandom().nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format(Locale.US, "%02x", x));
        p(c).edit().putString("state", s.toString()).apply();
        return Uri.parse("https://www.strava.com/oauth/authorize").buildUpon()       // the website, not the Strava app
                .appendQueryParameter("client_id", p(c).getString("id", ""))
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", REDIRECT)
                .appendQueryParameter("approval_prompt", "auto")
                .appendQueryParameter("scope", "activity:write")
                .appendQueryParameter("state", s.toString())
                .build();
    }

    /** The browser came back with growup://localhost/strava?code=…: trade it for tokens. Null when it worked. */
    static String finishSignIn(Context c, Uri back) {
        if (back.getQueryParameter("error") != null) return "Strava said no (" + back.getQueryParameter("error") + "). Try signing in again.";
        String state = back.getQueryParameter("state");
        if (state == null || !state.equals(p(c).getString("state", ""))) return "That sign-in didn't start here. Press sign in again.";
        String scope = back.getQueryParameter("scope");
        if (scope == null || !scope.contains("activity:write")) return "Leave \"Upload your activities\" ticked on Strava's page, then sign in again.";
        String code = back.getQueryParameter("code");
        if (code == null) return "Strava didn't send a code back. Try again.";
        return token(c, "grant_type=authorization_code&code=" + enc(code));
    }

    private static String token(Context c, String grant) {
        try {
            String body = "client_id=" + enc(p(c).getString("id", "")) + "&client_secret=" + enc(p(c).getString("secret", "")) + "&" + grant;
            Res r = send("POST", "https://www.strava.com/oauth/token", "application/x-www-form-urlencoded", body.getBytes("UTF-8"), null);
            if (r.code == 0) return "No signal. Try again with Wi-Fi or data.";
            JSONObject j = new JSONObject(r.body.isEmpty() ? "{}" : r.body);
            if (r.code != 200 || j.optString("access_token").isEmpty())
                return r.code == 400 || r.code == 401 ? "Strava didn't accept the client ID or secret. Check them against strava.com/settings/api." : "Strava answered " + r.code + ".";
            SharedPreferences.Editor e = p(c).edit()
                    .putString("access", j.optString("access_token"))
                    .putLong("expires", j.optLong("expires_at") * 1000L);
            if (!j.optString("refresh_token").isEmpty()) e.putString("refresh", j.optString("refresh_token"));
            JSONObject who = j.optJSONObject("athlete");
            if (who != null) e.putString("who", (who.optString("firstname") + " " + who.optString("lastname")).trim());
            e.apply();
            return null;
        } catch (Exception ex) {
            return "Couldn't reach Strava (" + ex.getClass().getSimpleName() + ").";
        }
    }

    private static String access(Context c) {
        if (System.currentTimeMillis() > p(c).getLong("expires", 0) - 5 * 60_000L) {
            String err = token(c, "grant_type=refresh_token&refresh_token=" + enc(p(c).getString("refresh", "")));
            if (err != null) return null;
        }
        return p(c).getString("access", "");
    }

    static void forget(Context c) { p(c).edit().remove("access").remove("refresh").remove("expires").remove("who").apply(); }

    // ---------------------------------------------------------------- the folder OpenTracks writes into
    static final class Gpx { String id, name; long size, at; Uri uri; }

    static List<Gpx> files(Context c) {
        List<Gpx> out = new ArrayList<>();
        String f = p(c).getString("folder", "");
        if (f.isEmpty()) return out;
        Uri tree = Uri.parse(f);
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        try (Cursor cur = c.getContentResolver().query(kids, cols, null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                String name = cur.getString(1);
                if (name == null || !name.toLowerCase(Locale.US).endsWith(".gpx")) continue;
                Gpx g = new Gpx();
                g.id = cur.getString(0);
                g.name = name;
                g.size = cur.getLong(2);
                g.at = cur.getLong(3);
                g.uri = DocumentsContract.buildDocumentUriUsingTree(tree, g.id);
                out.add(g);
            }
        } catch (Exception ignored) {}                                   // folder gone, or the permission was taken back
        return out;
    }

    /** A new folder: what's in it already counts as done, so old runs aren't sent up again. */
    static int chose(Context c, Uri tree) {
        c.getContentResolver().takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        p(c).edit().putString("folder", tree.toString()).apply();
        JSONObject seen = seen(c);
        int n = 0;
        for (Gpx g : files(c)) if (!seen.has(g.name)) { put(seen, g.name, "old", "", 0, 0); n++; }
        save(c, seen);
        return n;
    }

    static JSONObject seen(Context c) {
        try { return new JSONObject(p(c).getString("seen", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    private static void save(Context c, JSONObject seen) {
        if (seen.length() > 300) {                                        // keep it small: forget the oldest
            List<String> keys = new ArrayList<>();
            for (Iterator<String> i = seen.keys(); i.hasNext(); ) keys.add(i.next());
            java.util.Collections.sort(keys, (a, b) -> Long.compare(seen.optJSONObject(a).optLong("at"), seen.optJSONObject(b).optLong("at")));
            for (int i = 0; i < keys.size() - 300; i++) seen.remove(keys.get(i));
        }
        p(c).edit().putString("seen", seen.toString()).apply();
    }

    private static void put(JSONObject seen, String name, String st, String msg, long upload, long act) {
        try {
            seen.put(name, new JSONObject().put("st", st).put("msg", msg).put("up", upload).put("act", act).put("at", System.currentTimeMillis()));
        } catch (Exception ignored) {}
    }

    /** Runs in the folder not yet on Strava (a refused one doesn't count: it won't go by trying again). */
    static int waiting(Context c) {
        if (!ready(c)) return 0;
        JSONObject seen = seen(c);
        int n = 0;
        for (Gpx g : files(c)) {
            JSONObject s = seen.optJSONObject(g.name);
            if (s == null || "up".equals(s.optString("st"))) n++;
        }
        return n;
    }

    /** For the home screen: "✓ on Strava · Sat", "1 run waiting for signal", "! …", or "" when there's nothing to say. */
    static String status(Context c) {
        if (hasFolder(c) && !connected(c)) {                         // the free way: uploaded by hand from the computer page
            JSONObject seen = seen(c);
            int n = 0;
            for (Gpx g : files(c)) if (!seen.has(g.name)) n++;
            return n == 0 ? "" : n + " run" + (n == 1 ? "" : "s") + " for Strava · on the computer";
        }
        if (!ready(c)) return "";
        int w = waiting(c);
        if (w > 0) return w + " run" + (w == 1 ? "" : "s") + " to upload";
        JSONObject seen = seen(c);
        String best = null;
        long at = 0;
        for (Iterator<String> i = seen.keys(); i.hasNext(); ) {
            JSONObject s = seen.optJSONObject(i.next());
            if (s != null && !"old".equals(s.optString("st")) && s.optLong("at") > at) { at = s.optLong("at"); best = s.optString("st"); }
        }
        if (best == null || System.currentTimeMillis() - at > 3 * 86400_000L) return "";
        if ("err".equals(best)) return "! Strava refused a run";
        return "✓ on Strava · " + new java.text.SimpleDateFormat("EEE", Locale.US).format(new java.util.Date(at));
    }

    // ---------------------------------------------------------------- the computer page: download, upload by hand
    /** GET /api/runs: the newest runs in the folder, with distance and time; POST {n, done}: marked as on Strava or not. */
    static JSONObject runs(Context c, JSONObject in, boolean post) throws Exception {
        JSONObject seen = seen(c);
        if (post) {
            String n = in.optString("n");
            if (in.optBoolean("done")) put(seen, n, "pc", "uploaded from the computer", 0, 0);
            else seen.remove(n);
            save(c, seen);
        }
        JSONObject out = new JSONObject().put("folder", hasFolder(c)).put("auto", connected(c)).put("ot", c.getPackageManager().getLaunchIntentForPackage(OPENTRACKS) != null);
        List<Gpx> fs = files(c);
        java.util.Collections.sort(fs, (a, b) -> Long.compare(b.at, a.at));
        JSONObject cache;
        try { cache = new JSONObject(p(c).getString("sum", "{}")); } catch (Exception e) { cache = new JSONObject(); }
        JSONObject keepCache = new JSONObject();
        JSONArray a = new JSONArray();
        for (int i = 0; i < Math.min(20, fs.size()); i++) {
            Gpx g = fs.get(i);
            String key = g.name + "|" + g.size;
            JSONObject sum = cache.optJSONObject(key);
            if (sum == null) sum = summary(read(c.getContentResolver(), g.uri));
            keepCache.put(key, sum);
            JSONObject st = seen.optJSONObject(g.name);
            a.put(new JSONObject(sum.toString()).put("n", g.name).put("at", g.at).put("size", g.size)
                    .put("done", st != null && !"up".equals(st.optString("st")) && !"err".equals(st.optString("st")))
                    .put("how", st == null ? "" : st.optString("st")));
        }
        p(c).edit().putString("sum", keepCache.toString()).apply();
        return out.put("runs", a);
    }

    /** The file itself, for GET /api/run?n=…: only a file that's in the folder. */
    static byte[] file(Context c, String name) {
        if (name == null) return null;
        for (Gpx g : files(c)) if (g.name.equals(name)) return read(c.getContentResolver(), g.uri);
        return null;
    }

    /** Distance, time, climb and start, worked out from the GPX points. */
    static JSONObject summary(byte[] gpx) {
        JSONObject o = new JSONObject();
        try {
            if (gpx == null) return o;
            String t = new String(gpx, java.nio.charset.StandardCharsets.UTF_8);
            String sp = sport(gpx);
            if (sp != null) o.put("sport", sp);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<trkpt[^>]*?lat=\"([-0-9.]+)\"[^>]*?lon=\"([-0-9.]+)\"[^>]*>(.*?)</trkpt>", java.util.regex.Pattern.DOTALL).matcher(t);
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("<trkpt[^>]*?lon=\"([-0-9.]+)\"[^>]*?lat=\"([-0-9.]+)\"[^>]*>(.*?)</trkpt>", java.util.regex.Pattern.DOTALL).matcher(t);
            boolean latFirst = t.indexOf("lat=") >= 0 && (t.indexOf("lon=") < 0 || t.indexOf("lat=", t.indexOf("<trkpt")) < t.indexOf("lon=", t.indexOf("<trkpt")));
            java.util.regex.Matcher mm = latFirst ? m : m2;
            double km = 0, climb = 0, lastLat = Double.NaN, lastLon = 0, lastEle = Double.NaN;
            String first = null, last = null;
            java.util.regex.Pattern ELE = java.util.regex.Pattern.compile("<ele>([-0-9.]+)</ele>"), TIME = java.util.regex.Pattern.compile("<time>([^<]+)</time>");
            while (mm.find()) {
                double lat = Double.parseDouble(latFirst ? mm.group(1) : mm.group(2)), lon = Double.parseDouble(latFirst ? mm.group(2) : mm.group(1));
                if (!Double.isNaN(lastLat)) km += dist(lastLat, lastLon, lat, lon);
                lastLat = lat; lastLon = lon;
                java.util.regex.Matcher e = ELE.matcher(mm.group(3));
                if (e.find()) {
                    double ele = Double.parseDouble(e.group(1));
                    if (!Double.isNaN(lastEle) && ele - lastEle > 0) climb += ele - lastEle;
                    lastEle = ele;
                }
                java.util.regex.Matcher tm = TIME.matcher(mm.group(3));
                if (tm.find()) { if (first == null) first = tm.group(1); last = tm.group(1); }
            }
            o.put("km", Math.round(km * 100) / 100.0).put("climb", Math.round(climb));
            if (first != null && last != null) {
                long a = iso(first), b = iso(last);
                if (a > 0 && b >= a) o.put("secs", (b - a) / 1000).put("start", a);
            }
        } catch (Exception ignored) {}
        return o;
    }

    // ---------------------------------------------------------------- the Yukon town: runs straight from the phone
    /**
     * One run in the shape the town reads from Strava (data/strava.json): name, sport_type, start_date_local
     * ("2026-12-27T09:12:00Z", local time), distance (m), total_elevation_gain (m), moving_time (s, pauses left
     * out), commute, and an elevation profile of 18 heights. No map points leave the phone.
     */
    static JSONObject townRun(byte[] gpx, String file) {
        try {
            if (gpx == null) return null;
            String t = new String(gpx, java.nio.charset.StandardCharsets.UTF_8);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("<trkpt([^>]*)>(.*?)</trkpt>", java.util.regex.Pattern.DOTALL).matcher(t);
            java.util.regex.Pattern LAT = java.util.regex.Pattern.compile("lat=\"([-0-9.]+)\""), LON = java.util.regex.Pattern.compile("lon=\"([-0-9.]+)\""),
                    ELE = java.util.regex.Pattern.compile("<ele>([-0-9.]+)</ele>"), TIME = java.util.regex.Pattern.compile("<time>([^<]+)</time>");
            List<double[]> pts = new ArrayList<>();                     // {km so far, ele or NaN, time ms}
            double km = 0, climb = 0, lastEle = Double.NaN, la0 = Double.NaN, lo0 = 0;
            long moving = 0, lastT = 0, first = 0;
            while (m.find()) {
                java.util.regex.Matcher a1 = LAT.matcher(m.group(1)), a2 = LON.matcher(m.group(1));
                if (!a1.find() || !a2.find()) continue;
                double la = Double.parseDouble(a1.group(1)), lo = Double.parseDouble(a2.group(1)), step = 0;
                if (!Double.isNaN(la0)) step = dist(la0, lo0, la, lo);
                java.util.regex.Matcher tm = TIME.matcher(m.group(2));
                long at = tm.find() ? iso(tm.group(1)) : 0;
                if (at > 0) {
                    if (first == 0) first = at;
                    long dt = lastT > 0 ? at - lastT : 0;
                    if (dt > 0 && dt <= 60_000 && step * 1000 / (dt / 1000.0) > 0.4) moving += dt;   // moving, not paused or stood
                    lastT = at;
                }
                km += step;
                la0 = la; lo0 = lo;
                java.util.regex.Matcher e = ELE.matcher(m.group(2));
                double ele = e.find() ? Double.parseDouble(e.group(1)) : Double.NaN;
                if (!Double.isNaN(ele)) {
                    if (!Double.isNaN(lastEle) && ele - lastEle > 0) climb += ele - lastEle;
                    lastEle = ele;
                }
                pts.add(new double[]{km, ele, at});
            }
            if (pts.size() < 2 || first == 0 || km < 0.05) return null;
            JSONArray prof = new JSONArray();                          // 18 heights, evenly along the way
            int j = 0;
            for (int i = 0; i < 18; i++) {
                double want = km * i / 17;
                while (j < pts.size() - 1 && pts.get(j)[0] < want) j++;
                double ele = pts.get(j)[1];
                for (int k = j; Double.isNaN(ele) && k >= 0; k--) ele = pts.get(k)[1];
                if (!Double.isNaN(ele)) prof.put(Math.round(ele));
            }
            String sport = sport(gpx);
            if ("".equals(sport)) return null;                         // a drive, a ferry, a flight: not for the town
            if (sport == null) sport = "Run";                            // no type chosen: most likely a run
            String head = t.substring(0, Math.min(t.length(), 4000));
            java.util.regex.Matcher nm = java.util.regex.Pattern.compile("<trk>\\s*<name>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</name>", java.util.regex.Pattern.DOTALL).matcher(head);
            String name = nm.find() ? nm.group(1).trim() : "";
            java.util.Calendar k = java.util.Calendar.getInstance();
            k.setTimeInMillis(first);
            int hr = k.get(java.util.Calendar.HOUR_OF_DAY);
            String part = hr < 5 ? "Night" : hr < 12 ? "Morning" : hr < 14 ? "Lunch" : hr < 18 ? "Afternoon" : hr < 22 ? "Evening" : "Night";
            String what = sport.replaceAll("([a-z])([A-Z])", "$1 $2");
            if (!name.matches(".*[A-Za-z]{3,}.*") || name.matches("(?i)^(track|run|ride|walk|hike)?[ 0-9:._T-]*$")) name = part + " " + what;
            boolean commute = (name + " " + head).toLowerCase(Locale.US).contains("commute");
            java.text.SimpleDateFormat local = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);   // Strava's "local, written with a Z"
            return new JSONObject().put("id", "phone-" + first).put("name", name).put("sport_type", sport)
                    .put("start_date_local", local.format(new java.util.Date(first)))
                    .put("distance", Math.round(km * 10000) / 10.0).put("total_elevation_gain", Math.round(climb * 10) / 10.0)
                    .put("moving_time", moving / 1000).put("commute", commute).put("profile", prof).put("source", "phone");
        } catch (Exception e) { return null; }
    }

    private static long townTry;

    /**
     * The relay link runs go through: the launcher's own (texts on computer), or one set on the Strava page only
     * for runs. The second is for a side phone that records runs: it sends runs and nothing else, and never
     * answers the computer page.
     */
    static String link(Context c) {
        String own = Relay.url(c);
        if (own != null) return own;
        String u = p(c).getString("link", "").trim();
        return Relay.looksLikeOne(u) ? u : null;
    }

    static boolean ownLink(Context c) { return Relay.url(c) == null && !p(c).getString("link", "").trim().isEmpty(); }

    /** From the home screen: new runs in the folder go to your relay for the town, at most every 10 minutes. */
    static void toTown(Context c) {
        final Context app = c.getApplicationContext();
        if (!hasFolder(app) || link(app) == null || busy || System.currentTimeMillis() - townTry < 10 * 60_000L) return;
        townTry = System.currentTimeMillis();
        new Thread(() -> sendTown(app), "town-runs").start();
    }

    /** Blocking. How many runs the relay took. */
    static synchronized int sendTown(Context c) {
        String u = link(c);
        if (u == null || !hasFolder(c)) return 0;
        JSONObject sent;
        try { sent = new JSONObject(p(c).getString("town", "{}")); } catch (Exception e) { sent = new JSONObject(); }
        JSONArray batch = new JSONArray();
        List<String> names = new ArrayList<>();
        for (Gpx g : files(c)) {
            if (sent.has(g.name) || batch.length() >= 15) continue;
            JSONObject r = townRun(read(c.getContentResolver(), g.uri), g.name);
            if (r == null) { try { sent.put(g.name, -1); } catch (Exception ignored) {} continue; }   // not a run we can read: skip it for good
            batch.put(r);
            names.add(g.name);
        }
        int took = 0;
        if (batch.length() > 0) try {
            String body = Relay.post(u.substring(0, u.indexOf('?')), new JSONObject().put("v", "runs").put("t", Relay.param(u, "t")).put("runs", batch).toString(), 30_000);
            JSONObject r = new JSONObject(body);
            if (r.optBoolean("ok")) { for (String n : names) sent.put(n, System.currentTimeMillis()); took = names.size(); }
            else if ("?".equals(r.optString("error"))) p(c).edit().putBoolean("townOld", true).apply();   // the relay script is too old for runs
            if (r.optBoolean("ok")) p(c).edit().putBoolean("townOld", false).putLong("townAt", System.currentTimeMillis()).apply();
        } catch (Exception ignored) {}                                   // no signal: next time
        p(c).edit().putString("town", sent.toString()).apply();
        return took;
    }

    /** "3 runs in the town · Sun", or the redeploy line, for the Strava page. */
    static String townLine(Context c) {
        if (link(c) == null) return "Add your relay link below, and runs go to the Yukon town by themselves.";
        if (p(c).getBoolean("townOld", false)) return "! Your relay script is too old for runs: redeploy relay.gs (Deploy ▸ Manage deployments ▸ edit ▸ New version).";
        int n = 0;
        try { JSONObject s = new JSONObject(p(c).getString("town", "{}")); for (Iterator<String> i = s.keys(); i.hasNext(); ) if (s.optLong(i.next()) > 0) n++; } catch (Exception ignored) {}
        long at = p(c).getLong("townAt", 0);
        return n == 0 ? "Runs go to the Yukon town by themselves through your relay." : n + " run" + (n == 1 ? "" : "s") + " sent to the Yukon town"
                + (at > 0 ? " · last " + new java.text.SimpleDateFormat("EEE", Locale.US).format(new java.util.Date(at)) : "") + ".";
    }

    private static double dist(double la1, double lo1, double la2, double lo2) {
        double r = 6371.0088, dLa = Math.toRadians(la2 - la1), dLo = Math.toRadians(lo2 - lo1);
        double h = Math.sin(dLa / 2) * Math.sin(dLa / 2) + Math.cos(Math.toRadians(la1)) * Math.cos(Math.toRadians(la2)) * Math.sin(dLo / 2) * Math.sin(dLo / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    private static long iso(String s) {
        String[] f = {"yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX"};
        for (String x : f) try { return new java.text.SimpleDateFormat(x, Locale.US).parse(s.trim()).getTime(); } catch (Exception ignored) {}
        return 0;
    }

    // ---------------------------------------------------------------- uploading
    private static long lastTry;
    private static volatile boolean busy;

    /** From the home screen: look for new runs at most once a minute, off the main thread. */
    static void soon(Context c, final Runnable after) {
        final Context app = c.getApplicationContext();
        if (!ready(app) || busy || System.currentTimeMillis() - lastTry < 60_000L) return;
        lastTry = System.currentTimeMillis();
        busy = true;
        new Thread(() -> {
            try { if (upload(app) > 0 && after != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(after); }
            finally { busy = false; }
        }, "strava-up").start();
    }

    /** Sends up whatever's new; returns how many runs changed state. Blocking. */
    static synchronized int upload(Context c) {
        if (!ready(c)) return 0;
        JSONObject seen = seen(c);
        int changed = 0;
        String token = null;
        for (Gpx g : files(c)) {
            JSONObject s = seen.optJSONObject(g.name);
            if (s != null && !"up".equals(s.optString("st"))) continue;         // done, old or refused
            if (token == null) token = access(c);
            if (token == null || token.isEmpty()) break;                         // no signal, or signed out
            try {
                long id = s != null ? s.optLong("up") : 0;
                byte[] data = read(c.getContentResolver(), g.uri);
                if (id == 0) {
                    if (data == null || data.length < 200) continue;              // still being written
                    Res r = multipart(token, g.name, data);
                    if (r.code == 0) break;                                       // no signal: next time
                    JSONObject j = new JSONObject(r.body.isEmpty() ? "{}" : r.body);
                    if (r.code == 201 || r.code == 200) id = j.optLong("id");
                    else {
                        put(seen, g.name, "err", j.optString("message", "Strava answered " + r.code), 0, 0);
                        changed++;
                        continue;
                    }
                    put(seen, g.name, "up", "processing", id, 0);
                    changed++;
                }
                // Strava takes a few seconds to turn the file into a run
                for (int k = 0; k < 6; k++) {
                    Thread.sleep(2500);
                    Res r = send("GET", API + "/uploads/" + id, null, null, token);
                    if (r.code == 0) break;
                    JSONObject j = new JSONObject(r.body.isEmpty() ? "{}" : r.body);
                    String err = j.optString("error", "");
                    if (!err.isEmpty() && !"null".equals(err)) {
                        boolean dup = err.toLowerCase(Locale.US).contains("duplicate");
                        put(seen, g.name, dup ? "ok" : "err", dup ? "already on Strava" : err, id, 0);
                        break;
                    }
                    long act = j.optLong("activity_id");
                    if (act > 0) {
                        String sport = sport(data);
                        if (sport != null && !sport.isEmpty()) send("PUT", API + "/activities/" + act, "application/json",
                                ("{\"sport_type\":\"" + sport + "\"}").getBytes("UTF-8"), token);
                        put(seen, g.name, "ok", sport == null ? "uploaded" : sport, id, act);
                        break;
                    }
                }
            } catch (Exception ignored) {}
            save(c, seen);
        }
        save(c, seen);
        return changed;
    }

    /** OpenTracks' activity types (ActivityType ids) to Strava's sport types; anything with a motor gets "" (not a workout). */
    private static final String[][] SPORTS = {
            {"trail running", "TrailRun"}, {"running", "Run"}, {"street running", "Run"}, {"track running", "Run"},
            {"mountain biking", "MountainBikeRide"}, {"biking", "Ride"}, {"cycling", "Ride"}, {"road biking", "Ride"}, {"track cycling", "Ride"},
            {"hiking", "Hike"}, {"trail hiking", "Hike"}, {"off trail hiking", "Hike"}, {"walking", "Walk"}, {"speed walking", "Walk"},
            {"snow shoeing", "Snowshoe"}, {"cross-country skiing", "NordicSki"}, {"skiing", "AlpineSki"}, {"snowboarding", "Snowboard"},
            {"roller skiing", "RollerSki"}, {"kayaking", "Kayaking"}, {"paddling", "Canoeing"}, {"rowing", "Rowing"},
            {"inline skating", "InlineSkate"}, {"skating", "IceSkate"}, {"skateboarding", "Skateboard"}, {"climbing", "RockClimbing"},
            {"swimming", "Swim"}, {"swimming in open water", "Swim"}, {"surfing", "Surfing"}, {"kite surfing", "Kitesurf"},
            {"wind surfing", "Windsurf"}, {"sailing", "Sail"}, {"ice sailing", "Sail"}, {"workout", "Workout"},
            {"airplane", ""}, {"atv", ""}, {"blimp", ""}, {"boat", ""}, {"commercial airplane", ""}, {"dirt bike", ""}, {"driving", ""},
            {"driving bus", ""}, {"driving car", ""}, {"escooter", ""}, {"ferry", ""}, {"helicopter", ""}, {"hot air balloon", ""},
            {"motor bike", ""}, {"motor boating", ""}, {"rc airplane", ""}, {"rc boat", ""}, {"rc helicopter", ""}, {"seaplane", ""},
            {"train", ""}, {"riding", ""}, {"sled", ""},
    };

    /**
     * The track's activity, from the <type> OpenTracks writes inside <trk> (markers have a <type> too, earlier on:
     * those are skipped). "Run", "Ride", "MountainBikeRide"…; "" for a drive or a flight; null when it doesn't say
     * (no type, "unknown", "other", "mixed type").
     */
    static String sport(byte[] gpx) {
        if (gpx == null) return null;
        String t = new String(gpx, 0, Math.min(gpx.length, 200_000), java.nio.charset.StandardCharsets.UTF_8);
        int trk = t.indexOf("<trk>");
        if (trk < 0) trk = t.indexOf("<trk ");
        if (trk < 0) return null;
        int a = t.indexOf("<type>", trk), seg = t.indexOf("<trkseg", trk), b = a < 0 ? -1 : t.indexOf("</type>", a);
        if (a < 0 || b < a || (seg >= 0 && a > seg)) return null;
        String v = t.substring(a + 6, b).replace("<![CDATA[", "").replace("]]>", "").trim().toLowerCase(Locale.US);
        for (String[] s : SPORTS) if (s[0].equals(v)) return s[1];
        return null;
    }

    // ---------------------------------------------------------------- http
    static final class Res { int code; String body = ""; }

    private static byte[] read(ContentResolver cr, Uri u) {
        try (InputStream in = cr.openInputStream(u)) {
            if (in == null) return null;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); if (o.size() > 25_000_000) return null; }
            return o.toByteArray();
        } catch (Exception e) { return null; }
    }

    private static Res multipart(String token, String name, byte[] file) throws Exception {
        String b = "----growup" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        String safe = name.replaceAll("[\"\\r\\n]", "_");
        o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"data_type\"\r\n\r\ngpx\r\n").getBytes("UTF-8"));
        o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"external_id\"\r\n\r\n" + safe + "\r\n").getBytes("UTF-8"));
        o.write(("--" + b + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + safe + "\"\r\nContent-Type: application/gpx+xml\r\n\r\n").getBytes("UTF-8"));
        o.write(file);
        o.write(("\r\n--" + b + "--\r\n").getBytes("UTF-8"));
        return send("POST", API + "/uploads", "multipart/form-data; boundary=" + b, o.toByteArray(), token);
    }

    private static Res send(String method, String url, String type, byte[] body, String token) {
        Res r = new Res();
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setRequestMethod(method);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setInstanceFollowRedirects(false);
            if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", type);
                h.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = h.getOutputStream()) { o.write(body); }
            }
            r.code = h.getResponseCode();
            InputStream in = r.code >= 400 ? h.getErrorStream() : h.getInputStream();
            if (in != null) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && o.size() < 200_000) o.write(buf, 0, n);
                in.close();
                r.body = o.toString("UTF-8");
            }
        } catch (Exception e) {
            r.code = 0;                                                         // no signal
        } finally {
            if (h != null) h.disconnect();
        }
        return r;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }
}
