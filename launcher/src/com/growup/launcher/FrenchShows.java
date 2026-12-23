package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * French podcasts without AntennaPod: a show is found by name in Apple's public podcast directory (which
 * gives its RSS feed), the feed is read for the latest episodes, and FrenchAudio streams them. Suggested
 * shows open up as the hours grow; any other show can be searched for and kept.
 */
final class FrenchShows {
    /** name, what to search for, a word its real name contains, from how many hours, what it is */
    static final String[][] SUGGESTED = {
            {"Coffee Break French", "coffee break french", "coffee break french", "0", "a teacher and a learner, with English · start here"},
            {"Easy French", "easy french podcast", "easy french", "50", "two French friends chatting about real life"},
            {"Journal en français facile", "journal en français facile", "facile", "80", "RFI's ten-minute news in simple French"},
            {"InnerFrench", "innerfrench", "innerfrench", "120", "all in French, slow and clear, interesting topics"},
            {"Français Authentique", "français authentique", "authentique", "150", "everyday spoken French, all in French"},
            {"Transfert", "transfert slate", "transfert", "400", "true stories at full speed · B1 and up"},
    };

    static final class Show {
        String name, feed, about;
        int from;
        boolean mine;
    }

    static final class Ep {
        String title, url, show, when, length;
        String key() { return Integer.toHexString(url.hashCode()); }
    }

    interface Got<T> { void got(T t, String problem); }

    private static final ExecutorService NET = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<String, List<Ep>> EPS = new HashMap<>();
    private static final Map<String, Long> EPS_AT = new HashMap<>();

    private static SharedPreferences prefs(Context c) { return FrenchActivity.prefs(c); }

    /** The suggested shows, then the ones you've added. */
    static List<Show> all(Context c) {
        List<Show> out = new ArrayList<>();
        for (String[] s : SUGGESTED) {
            Show sh = new Show();
            sh.name = s[0];
            sh.about = s[4];
            sh.from = Integer.parseInt(s[3]);
            sh.feed = prefs(c).getString("feed_" + s[0], null);
            out.add(sh);
        }
        try {
            JSONArray a = new JSONArray(prefs(c).getString("shows", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Show sh = new Show();
                sh.name = o.optString("name");
                sh.feed = o.optString("feed");
                sh.about = o.optString("by");
                sh.mine = true;
                out.add(sh);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static Show find(Context c, String name) {
        for (Show s : all(c)) if (s.name.equals(name)) return s;
        return null;
    }

    static void keep(Context c, String name, String feed, String by) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("shows", "[]")), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).optString("feed").equals(feed)) out.put(a.get(i));
            out.put(new JSONObject().put("name", name).put("feed", feed).put("by", by));
            prefs(c).edit().putString("shows", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void drop(Context c, String name) {
        try {
            JSONArray a = new JSONArray(prefs(c).getString("shows", "[]")), out = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).optString("name").equals(name)) out.put(a.get(i));
            prefs(c).edit().putString("shows", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- the directory
    /** Podcasts matching what was typed: {name, feed, by}. */
    static void search(final String q, final Got<List<String[]>> got) {
        NET.execute(() -> {
            List<String[]> out = new ArrayList<>();
            String problem = null;
            try {
                JSONObject r = new JSONObject(fetch("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=12&term="
                        + URLEncoder.encode(q, "UTF-8")));
                JSONArray a = r.optJSONArray("results");
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    if (o.optString("feedUrl").isEmpty()) continue;
                    out.add(new String[]{o.optString("collectionName"), o.optString("feedUrl"), o.optString("artistName")});
                }
            } catch (Exception e) { problem = "couldn't search: no internet?"; }
            final String p = problem;
            MAIN.post(() -> got.got(out, p));
        });
    }

    /** A suggested show's feed, looked up once and kept. */
    private static String feedFor(Context c, Show s) throws Exception {
        if (s.feed != null && !s.feed.isEmpty()) return s.feed;
        String[] def = null;
        for (String[] d : SUGGESTED) if (d[0].equals(s.name)) def = d;
        if (def == null) return null;
        JSONObject r = new JSONObject(fetch("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=10&term="
                + URLEncoder.encode(def[1], "UTF-8")));
        JSONArray a = r.optJSONArray("results");
        String best = null;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            String f = o.optString("feedUrl");
            if (f.isEmpty()) continue;
            if (best == null) best = f;
            if (o.optString("collectionName").toLowerCase(Locale.ROOT).contains(def[2])) { best = f; break; }
        }
        if (best != null) prefs(c).edit().putString("feed_" + s.name, best).apply();
        return best;
    }

    /** The latest episodes (newest first), kept for an hour. */
    static void episodes(final Context c, final Show s, final Got<List<Ep>> got) {
        final Context app = c.getApplicationContext();
        synchronized (EPS) {
            Long at = EPS_AT.get(s.name);
            if (at != null && System.currentTimeMillis() - at < 3600_000L) { got.got(EPS.get(s.name), null); return; }
        }
        NET.execute(() -> {
            List<Ep> out = new ArrayList<>();
            String problem = null;
            try {
                String feed = feedFor(app, s);
                if (feed == null) problem = "couldn't find that show";
                else out = parse(fetch(feed), s.name);
                if (problem == null && out.isEmpty()) problem = "no episodes in its feed";
            } catch (Exception e) { problem = "couldn't load it: no internet?"; }
            if (problem == null) synchronized (EPS) { EPS.put(s.name, out); EPS_AT.put(s.name, System.currentTimeMillis()); }
            final List<Ep> l = out;
            final String p = problem;
            MAIN.post(() -> got.got(l, p));
        });
    }

    static List<Ep> parse(String xml, String show) throws Exception {
        List<Ep> out = new ArrayList<>();
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
        x.setInput(new java.io.StringReader(xml));
        Ep cur = null;
        String tag = null;
        try {
        for (int ev = x.getEventType(); ev != XmlPullParser.END_DOCUMENT && out.size() < 20; ev = x.next()) {
            if (ev == XmlPullParser.START_TAG) {
                tag = x.getName();
                if (tag.equals("item")) { cur = new Ep(); cur.show = show; }
                else if (cur != null && tag.equals("enclosure")) {
                    String u = x.getAttributeValue(null, "url");
                    if (u != null && cur.url == null) cur.url = u.startsWith("http://") ? "https://" + u.substring(7) : u;   // Android won't play plain http
                }
            } else if (ev == XmlPullParser.TEXT && cur != null && tag != null) {
                String t = x.getText().trim();
                if (t.isEmpty()) continue;
                if (tag.equals("title") && cur.title == null) cur.title = t;
                else if (tag.equals("pubDate") && cur.when == null) cur.when = shortDate(t);
                else if (tag.equals("itunes:duration") && cur.length == null) cur.length = length(t);
            } else if (ev == XmlPullParser.END_TAG) {
                if (x.getName().equals("item") && cur != null) {
                    if (cur.url != null && cur.title != null) out.add(cur);
                    cur = null;
                }
                tag = null;
            }
        }
        } catch (Exception e) { if (out.isEmpty()) throw e; }   // a cut-off or messy feed: keep what was read
        return out;
    }

    /** "Tue, 03 Dec 2024 05:00:00 +0000" → "3 Dec". */
    private static String shortDate(String s) {
        String[] p = s.replace(",", "").split("\\s+");
        if (p.length >= 3 && p[1].matches("\\d+")) return Integer.parseInt(p[1]) + " " + p[2];
        return "";
    }

    /** "1:02:03", "23:10" or "1390" → "62 min", "23 min". */
    static String length(String s) {
        try {
            String[] p = s.split(":");
            int sec = 0;
            for (String q : p) sec = sec * 60 + Integer.parseInt(q.trim());
            return Math.max(1, Math.round(sec / 60f)) + " min";
        } catch (Exception e) { return ""; }
    }

    // ---------------------------------------------------------------- saved for offline
    // On Wi-Fi, the episode you're playing (and the newest one you haven't heard) are saved on the phone, so they
    // play with no signal and without the mobile radio running. Only the last few are kept.
    private static final ExecutorService SAVE = Executors.newSingleThreadExecutor();
    private static final int KEEP = 3;

    static java.io.File saved(Context c, String key) {
        return new java.io.File(new java.io.File(c.getFilesDir(), "french_eps"), key + ".mp3");
    }

    static boolean isSaved(Context c, String key) {
        java.io.File f = saved(c, key);
        return f.exists() && f.length() > 100_000;
    }

    static boolean onWifi(Context c) {
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        return cm != null && cm.getActiveNetwork() != null && !cm.isActiveNetworkMetered();
    }

    /** Saves an episode in the background, on Wi-Fi only. */
    static void save(Context c, final String url, final String key) {
        final Context app = c.getApplicationContext();
        if (url == null || url.isEmpty() || isSaved(app, key) || !onWifi(app)) return;
        SAVE.execute(() -> {
            if (isSaved(app, key) || !onWifi(app)) return;
            java.io.File f = saved(app, key), part = new java.io.File(f.getPath() + ".part");
            f.getParentFile().mkdirs();
            HttpURLConnection h = null;
            try {
                String u = url.startsWith("http://") ? "https://" + url.substring(7) : url;
                for (int hop = 0; ; hop++) {
                    h = (HttpURLConnection) new URL(u).openConnection();
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(30000);
                    h.setInstanceFollowRedirects(false);
                    h.setRequestProperty("User-Agent", "GrowUpLauncher (Android)");
                    int code = h.getResponseCode();
                    if (code >= 300 && code < 400 && h.getHeaderField("Location") != null && hop < 6) {
                        u = new URL(new URL(u), h.getHeaderField("Location")).toString();
                        if (u.startsWith("http://")) u = "https://" + u.substring(7);
                        h.disconnect();
                        continue;
                    }
                    if (code != 200) throw new Exception("HTTP " + code);
                    break;
                }
                long n = 0;
                try (InputStream in = h.getInputStream(); java.io.FileOutputStream o = new java.io.FileOutputStream(part)) {
                    byte[] b = new byte[65536];
                    for (int r; (r = in.read(b)) > 0; ) {
                        o.write(b, 0, r);
                        if ((n += r) > 400_000_000L) throw new Exception("too big");
                    }
                }
                if (!part.renameTo(f)) throw new Exception("couldn't save");
                trim(app);
            } catch (Exception e) {
                part.delete();
            } finally {
                if (h != null) h.disconnect();
            }
        });
    }

    /** Keeps the newest few; never the one playing. */
    private static void trim(Context c) {
        java.io.File[] all = saved(c, "x").getParentFile().listFiles((d, n) -> n.endsWith(".mp3"));
        if (all == null || all.length <= KEEP) return;
        java.util.Arrays.sort(all, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEEP; i < all.length; i++)
            if (!all[i].getName().equals(FrenchAudio.key + ".mp3")) all[i].delete();
    }

    // ---------------------------------------------------------------- the web
    static String fetch(String url) throws Exception {
        if (url.startsWith("http://")) url = "https://" + url.substring(7);   // Android blocks plain http; feeds nearly all have https
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(12000);
            h.setReadTimeout(20000);
            h.setInstanceFollowRedirects(false);
            h.setRequestProperty("User-Agent", "GrowUpLauncher (Android)");
            int code = h.getResponseCode();
            if (code >= 300 && code < 400 && h.getHeaderField("Location") != null) {
                url = new URL(new URL(url), h.getHeaderField("Location")).toString();       // feeds hop http → https
                if (url.startsWith("http://")) url = "https://" + url.substring(7);
                h.disconnect();
                continue;
            }
            if (code != 200) { h.disconnect(); throw new Exception("HTTP " + code); }
            try (InputStream in = h.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[16384];
                for (int n; (n = in.read(b)) > 0; ) {
                    o.write(b, 0, n);
                    if (o.size() > 6_000_000) break;
                }
                return o.toString("UTF-8");
            }
        }
        throw new Exception("too many redirects");
    }
}
