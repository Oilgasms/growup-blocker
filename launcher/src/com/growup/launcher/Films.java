package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Friends on Letterboxd, for the DESK page: what they watched, their stars and their review.
 * Every member has a public diary feed (letterboxd.com/NAME/rss/), so it needs no login.
 * The usernames are typed in setup and kept on the phone only.
 */
final class Films {
    private Films() {}

    static final String PREF_FRIENDS = "lb_friends";
    static final String PREF_ME = "lb_me";
    private static final int MAX_FRIENDS = 40;
    private static final int KEEP = 30;

    static final class Entry {
        String user, who, film, link, poster, review = "", watched = "";
        int year;
        float stars = -1;                 // -1 = not rated
        boolean like, rewatch, spoilers;
        long at;                          // when it was logged
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("films", Context.MODE_PRIVATE);
    }

    /** Your own username from setup, or "". */
    static String me(Context c) {
        List<String> u = users(c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getString(PREF_ME, ""));
        return u.isEmpty() ? "" : u.get(0);
    }

    /** Everyone you follow on Letterboxd (read from your profile), plus any names typed in setup. */
    static List<String> friends(Context c) {
        List<String> out = users(c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getString(PREF_FRIENDS, ""));
        if (!me(c).isEmpty()) {
            for (String u : users(prefs(c).getString("following", ""))) if (!out.contains(u)) out.add(u);
        }
        return out;
    }

    /** True when there's someone to read: your username, or typed names. */
    static boolean setUp(Context c) {
        return !me(c).isEmpty() || !friends(c).isEmpty();
    }

    static List<String> users(String raw) {
        List<String> out = new ArrayList<>();
        for (String s : raw.split("[,\\s]+")) {
            s = s.trim().replaceAll("^.*letterboxd\\.com/", "").replaceAll("[/?#].*$", "").replace("@", "").toLowerCase(Locale.US);
            if (s.matches("[a-z0-9_]{2,}") && !out.contains(s)) out.add(s);
        }
        return out;
    }

    /** Every 2 hours. */
    static boolean isStale(Context c) {
        return System.currentTimeMillis() - prefs(c).getLong("at", 0) > 2 * 3600_000L;
    }

    static void refresh(final Context c, final Runnable onDone) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String me = me(c);
                    SharedPreferences p = prefs(c);
                    boolean daily = System.currentTimeMillis() - p.getLong("following_at", 0) > 86400_000L
                            || !me.equals(p.getString("following_of", ""));
                    if (!me.isEmpty() && daily) {             // who you follow, once a day
                        try {
                            List<String> f = following(me);
                            if (!f.isEmpty()) p.edit().putString("following", join(f)).putString("following_of", me)
                                    .putLong("following_at", System.currentTimeMillis()).apply();
                        } catch (Exception ignored) {}
                    }
                    List<String> us = friends(c);
                    if (us.size() > MAX_FRIENDS) us = us.subList(0, MAX_FRIENDS);
                    List<Entry> all = new ArrayList<>();
                    for (String u : us) {
                        try { all.addAll(parse(u, get("https://letterboxd.com/" + u + "/rss/"))); }
                        catch (Exception ignored) {}           // one friend's feed failing shouldn't blank the rest
                    }
                    if (!all.isEmpty() || us.isEmpty()) prefs(c).edit().putString("feed", toJson(newest(all, KEEP)).toString()).apply();
                    prefs(c).edit().putLong("at", System.currentTimeMillis()).apply();
                } catch (Exception ignored) {
                    // offline: keep what we had
                } finally {
                    if (onDone != null) onDone.run();
                }
            }
        }).start();
    }

    static List<Entry> load(Context c) {
        try { return fromJson(new JSONArray(prefs(c).getString("feed", "[]"))); }
        catch (Exception e) { return new ArrayList<>(); }
    }

    static List<Entry> newest(List<Entry> all, int n) {
        Collections.sort(all, new Comparator<Entry>() {
            public int compare(Entry a, Entry b) {
                int w = b.watched.compareTo(a.watched);       // by the day they watched it, then when they logged it
                return w != 0 ? w : Long.compare(b.at, a.at);
            }
        });
        return new ArrayList<>(all.subList(0, Math.min(n, all.size())));
    }

    // ---------------------------------------------------------------- who you follow
    private static final java.util.Set<String> NOT_PEOPLE = new java.util.HashSet<>(java.util.Arrays.asList(
            "film", "films", "lists", "list", "members", "journal", "about", "pro", "patron", "search", "settings",
            "activity", "sign-in", "create-account", "welcome", "legal", "contact", "apps", "showdown", "year-in-review",
            "tag", "tags", "director", "actor", "studio", "crew", "reviews", "diary", "watchlist", "likes", "following",
            "followers", "blocked", "page", "s", "api", "mobile", "gift-guide", "upcoming", "popular", "hq", "news"));

    /** The usernames on letterboxd.com/ME/following/, page by page. */
    static List<String> following(String me) throws Exception {
        List<String> out = new ArrayList<>();
        for (int page = 1; page <= 8 && out.size() < 200; page++) {
            String html = get("https://letterboxd.com/" + me + "/following/" + (page > 1 ? "page/" + page + "/" : ""));
            int before = out.size();
            for (String u : people(html, me)) if (!out.contains(u)) out.add(u);
            if (out.size() == before || !html.contains("/following/page/" + (page + 1) + "/")) break;
        }
        return out;
    }

    /** The members listed in a following page's table (the name links), leaving out you and site pages. */
    static List<String> people(String html, String me) {
        List<String> out = new ArrayList<>();
        int a = html.indexOf("table-person");
        String body = a < 0 ? html : html.substring(a);
        Matcher m = Pattern.compile("<a[^>]*href=\"/([A-Za-z0-9_]+)/\"[^>]*>").matcher(body);
        while (m.find()) {
            String tagText = m.group(0), u = m.group(1).toLowerCase(Locale.US);
            if (!tagText.contains("name") && !tagText.contains("avatar")) continue;     // only the person links
            if (u.equals(me) || NOT_PEOPLE.contains(u) || out.contains(u)) continue;
            out.add(u);
        }
        return out;
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(b.length() == 0 ? "" : ",").append(s);
        return b.toString();
    }

    // ---------------------------------------------------------------- the feed
    private static final Pattern ITEM = Pattern.compile("<item>(.*?)</item>", Pattern.DOTALL);

    /** The diary entries in one member's feed (lists are skipped). */
    static List<Entry> parse(String user, String xml) {
        List<Entry> out = new ArrayList<>();
        String who = tag(xml.substring(0, Math.max(0, xml.indexOf("<item>") < 0 ? xml.length() : xml.indexOf("<item>"))), "title");
        who = who == null ? user : who.replaceFirst("^Letterboxd - ", "").trim();
        Matcher m = ITEM.matcher(xml);
        SimpleDateFormat rfc = new SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.US);
        while (m.find()) {
            String it = m.group(1);
            String film = tag(it, "letterboxd:filmTitle");
            if (film == null) continue;                        // a list, not a film
            Entry e = new Entry();
            e.user = user;
            e.who = who;
            e.film = unescape(film);
            try { e.year = Integer.parseInt(tag(it, "letterboxd:filmYear")); } catch (Exception ignored) {}
            try { e.stars = Float.parseFloat(tag(it, "letterboxd:memberRating")); } catch (Exception ignored) {}
            e.like = "Yes".equals(tag(it, "letterboxd:memberLike"));
            e.rewatch = "Yes".equals(tag(it, "letterboxd:rewatch"));
            String w = tag(it, "letterboxd:watchedDate");
            e.watched = w == null ? "" : w;
            e.link = tag(it, "link");
            try { e.at = rfc.parse(tag(it, "pubDate")).getTime(); } catch (Exception ignored) {}
            String d = tag(it, "description");
            if (d != null) {
                d = d.replace("<![CDATA[", "").replace("]]>", "");
                Matcher img = Pattern.compile("<img src=\"([^\"]+)\"").matcher(d);
                if (img.find()) e.poster = img.group(1);
                d = d.replaceAll("<p><img[^>]*/?></p>", "");
                if (d.contains("This review may contain spoilers.")) {
                    e.spoilers = true;
                    d = d.replaceAll("<p><em>This review may contain spoilers\\.</em></p>", "");
                }
                String text = unescape(d.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("(?i)</p>\\s*<p>", "\n\n")
                        .replaceAll("<[^>]+>", "")).replaceAll("[ \\t]+", " ").trim();
                if (!text.matches("Watched on \\w+ \\w+ \\d+, \\d+\\.")) e.review = text;   // just a diary entry
            }
            out.add(e);
        }
        return out;
    }

    private static String tag(String s, String name) {
        int a = s.indexOf("<" + name + ">");
        if (a < 0) return null;
        int b = s.indexOf("</" + name + ">", a);
        return b < 0 ? null : s.substring(a + name.length() + 2, b).trim();
    }

    static String unescape(String s) {
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
        }
        m.appendTail(sb);
        return sb.toString().replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&");
    }

    // ---------------------------------------------------------------- how it reads
    /** ★★★½ ; "" when not rated. */
    static String stars(float r) {
        if (r < 0) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < (int) r; i++) b.append('★');
        if (r - (int) r >= 0.5f) b.append('½');
        return b.toString();
    }

    /** "today", "yesterday", "tue", "3 dec", "3 dec 2025". */
    static String when(String watched) {
        try {
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            Date d = iso.parse(watched);
            long days = (iso.parse(iso.format(new Date())).getTime() - d.getTime()) / 86400_000L;
            if (days <= 0) return "today";
            if (days == 1) return "yesterday";
            if (days < 7) return new SimpleDateFormat("EEE", Locale.US).format(d).toLowerCase(Locale.US);
            boolean thisYear = watched.startsWith(new SimpleDateFormat("yyyy", Locale.US).format(new Date()));
            return new SimpleDateFormat(thisYear ? "d MMM" : "d MMM yyyy", Locale.US).format(d).toLowerCase(Locale.US);
        } catch (Exception e) {
            return "";
        }
    }

    /** The poster, cached, or null offline. */
    static Bitmap poster(Context c, Entry e) {
        if (e.poster == null) return null;
        try {
            File dir = new File(c.getCacheDir(), "posters");
            dir.mkdirs();
            File f = new File(dir, Integer.toHexString(e.poster.hashCode()) + ".jpg");
            if (!f.exists()) {
                byte[] b = bytes(e.poster);
                FileOutputStream o = new FileOutputStream(f);
                o.write(b);
                o.close();
            }
            return BitmapFactory.decodeFile(f.getPath());
        } catch (Exception ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- storage + net
    static JSONArray toJson(List<Entry> es) throws Exception {
        JSONArray a = new JSONArray();
        for (Entry e : es) {
            JSONObject o = new JSONObject();
            o.put("u", e.user).put("w", e.who).put("f", e.film).put("y", e.year).put("s", (double) e.stars)
                    .put("l", e.like).put("r", e.rewatch).put("sp", e.spoilers).put("d", e.watched)
                    .put("t", e.review).put("at", e.at);
            if (e.link != null) o.put("k", e.link);
            if (e.poster != null) o.put("p", e.poster);
            a.put(o);
        }
        return a;
    }

    static List<Entry> fromJson(JSONArray a) {
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Entry e = new Entry();
            e.user = o.optString("u");
            e.who = o.optString("w", e.user);
            e.film = o.optString("f");
            e.year = o.optInt("y");
            e.stars = (float) o.optDouble("s", -1);
            e.like = o.optBoolean("l");
            e.rewatch = o.optBoolean("r");
            e.spoilers = o.optBoolean("sp");
            e.watched = o.optString("d");
            e.review = o.optString("t");
            e.at = o.optLong("at");
            e.link = o.has("k") ? o.optString("k") : null;
            e.poster = o.has("p") ? o.optString("p") : null;
            out.add(e);
        }
        return out;
    }

    private static String get(String url) throws Exception {
        return new String(bytes(url), "UTF-8");
    }

    private static byte[] bytes(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(10000);
        h.setReadTimeout(15000);
        h.setRequestProperty("User-Agent", "GrowUp-Launcher/1.0");
        try {
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            InputStream in = h.getInputStream();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            return o.toByteArray();
        } finally {
            h.disconnect();
        }
    }
}
