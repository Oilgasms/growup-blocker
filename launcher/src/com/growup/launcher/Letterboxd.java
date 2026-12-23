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
 *
 * Also your friends' activity, from each one's public RSS feed (letterboxd.com/name/rss/), merged newest first:
 * u who, t title, y year, r stars (-1 none), w date watched, at when logged, rv review, sp spoilers, lk liked,
 * rw rewatch, l link. Letterboxd has no public way to post, so reviews you write here wait on the computer
 * page; when one turns up in your own feed it's ticked off.
 */
final class Letterboxd {
    private Letterboxd() {}

    static final int MAX_PAGES = 12;                        // 28 a page: the latest 336

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("watch", Context.MODE_PRIVATE); }

    static String user(Context c) { return prefs(c).getString("lb_user", ""); }

    static void setUser(Context c, String u) {
        u = clean(u);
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
        if (out.length() == 0 && total != 0)                  // a changed page or a challenge page: keep what you had
            return "Letterboxd's page didn't read right. Your saved watchlist is kept.";
        prefs(c).edit().putString("lb_list", out.toString()).putLong("lb_at", System.currentTimeMillis())
                .putInt("lb_total", Math.max(total, out.length())).apply();
        return null;
    }

    // ---------------------------------------------------------------- friends
    static String clean(String u) {
        return u.trim().replaceAll("^.*letterboxd\\.com/", "").replaceAll("[/?#].*$", "").replace("@", "").toLowerCase(java.util.Locale.ROOT);
    }

    private static String rss(String u) {
        try { return Lookup.get("https://letterboxd.com/" + u + "/rss/"); } catch (Exception e) { return null; }
    }

    static JSONArray friends(Context c) {
        try { return new JSONArray(prefs(c).getString("lb_friends", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    /** Adds a friend after checking their feed opens. Blocking. Null when it worked, else why not. */
    static String addFriend(Context c, String raw) {
        String u = clean(raw);
        if (!u.matches("[a-z0-9_]{2,30}")) return "That doesn't look like a Letterboxd name.";
        JSONArray f = friends(c);
        for (int i = 0; i < f.length(); i++) if (u.equals(f.optString(i))) return null;
        String xml = rss(u);
        if (xml == null || !xml.contains("<rss")) return "Couldn't find " + u + " on Letterboxd.";
        synchronized (Letterboxd.class) {
            f = friends(c);
            for (int i = 0; i < f.length(); i++) if (u.equals(f.optString(i))) return null;
            f.put(u);
            prefs(c).edit().putString("lb_friends", f.toString()).apply();
        }
        merge(c, u, xml);
        return null;
    }

    static synchronized void removeFriend(Context c, String u) {
        JSONArray f = friends(c), out = new JSONArray(), feed = feed(c), keep = new JSONArray();
        for (int i = 0; i < f.length(); i++) if (!u.equals(f.optString(i))) out.put(f.optString(i));
        for (int i = 0; i < feed.length(); i++) if (!u.equals(feed.optJSONObject(i).optString("u"))) keep.put(feed.opt(i));
        prefs(c).edit().putString("lb_friends", out.toString()).putString("lb_feed", keep.toString()).apply();
    }

    static JSONArray feed(Context c) {
        try { return new JSONArray(prefs(c).getString("lb_feed", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static long feedAt(Context c) { return prefs(c).getLong("lb_feed_at", 0); }

    /** When you last looked at your friends' activity: newer entries count as new. */
    static long seen(Context c) { return prefs(c).getLong("lb_seen", 0); }
    static void markSeen(Context c) { prefs(c).edit().putLong("lb_seen", System.currentTimeMillis()).apply(); }

    static int unseen(Context c) {
        JSONArray f = feed(c);
        long s = seen(c);
        int n = 0;
        for (int i = 0; i < f.length(); i++) if (f.optJSONObject(i).optLong("at") > s) n++;
        return n;
    }

    /** Fetches every friend's feed (and yours, to tick off posted reviews). Blocking. Null when it worked. */
    static String refreshFeed(Context c) {
        JSONArray f = friends(c);
        int got = 0;
        for (int i = 0; i < f.length(); i++) {
            String u = f.optString(i), xml = rss(u);
            if (xml != null && xml.contains("<rss")) { merge(c, u, xml); got++; }
        }
        checkPosted(c);
        prefs(c).edit().putLong("lb_feed_at", System.currentTimeMillis()).apply();
        return f.length() > 0 && got == 0 ? "Couldn't reach Letterboxd. Is there signal?" : null;
    }

    /** One friend's latest entries in place of what was kept for them; newest first, 80 at most. */
    private static synchronized void merge(Context c, String u, String xml) {
        JSONArray fr = friends(c);
        boolean still = false;
        for (int i = 0; i < fr.length(); i++) if (u.equals(fr.optString(i))) still = true;
        if (!still) return;                                   // removed while their feed was loading
        java.util.List<JSONObject> all = new java.util.ArrayList<>();
        JSONArray old = feed(c);
        for (int i = 0; i < old.length(); i++) if (!u.equals(old.optJSONObject(i).optString("u"))) all.add(old.optJSONObject(i));
        try {
            for (LbFeed.Entry e : LbFeed.parse(xml, u))
                all.add(new JSONObject().put("u", u).put("t", e.title).put("y", e.year).put("r", e.rating).put("w", e.watched)
                        .put("at", e.at).put("rv", e.review).put("sp", e.spoilers).put("lk", e.like).put("rw", e.rewatch).put("l", e.link));
        } catch (Exception ignored) {}
        java.util.Collections.sort(all, (a, b) -> Long.compare(b.optLong("at"), a.optLong("at")));
        JSONArray out = new JSONArray();
        for (int i = 0; i < Math.min(80, all.size()); i++) out.put(all.get(i));
        prefs(c).edit().putString("lb_feed", out.toString()).apply();
    }

    /** Reviews written here that now show in your own feed are marked as posted. Blocking. */
    static void checkPosted(Context c) {
        String me = user(c);
        if (me.isEmpty()) return;
        JSONArray l = Watch.all(c);
        boolean waiting = false;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (!o.optString("rv").isEmpty() && !o.optBoolean("pst")) waiting = true;
        }
        if (!waiting) return;
        String xml = rss(me);
        if (xml == null) return;
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (LbFeed.Entry e : LbFeed.parse(xml, me)) if (!e.review.isEmpty()) mine.add(LbFeed.key(e.title));
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (!o.optString("rv").isEmpty() && !o.optBoolean("pst") && mine.contains(LbFeed.key(o.optString("t"))))
                try { Watch.update(c, o.optString("t"), new JSONObject().put("pst", true)); } catch (Exception ignored) {}
        }
    }

    /** Reviews written here, not yet on Letterboxd. */
    static int toPost(Context c) {
        JSONArray l = Watch.all(c);
        int n = 0;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (!o.optString("rv").isEmpty() && !o.optBoolean("pst")) n++;
        }
        return n;
    }

    /** A film's page: the exact one if it's on your watchlist or a friend logged it, else a good guess at it. */
    static String filmUrl(Context c, String title) {
        String k = LbFeed.key(title);
        JSONArray f = films(c);
        for (int i = 0; i < f.length(); i++) {
            JSONObject o = f.optJSONObject(i);
            if (LbFeed.key(title(o.optString("n"))).equals(k)) return "https://letterboxd.com/film/" + o.optString("s") + "/";
        }
        JSONArray feed = feed(c);
        for (int i = 0; i < feed.length(); i++) {
            JSONObject o = feed.optJSONObject(i);
            Matcher m = Pattern.compile("/film/([^/]+)/").matcher(o.optString("l"));
            if (LbFeed.key(o.optString("t")).equals(k) && m.find()) return "https://letterboxd.com/film/" + m.group(1) + "/";
        }
        String slug = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(java.util.Locale.ROOT).replace("&", "and").replaceAll("['’]", "").replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return "https://letterboxd.com/film/" + slug + "/";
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
