package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The DIARY on the computer page: a month of days, each with what you watched (your Letterboxd diary, from
 * the Yukon repo's data/films.js), the books you finished (the reading list), and the song you played most
 * that day (the mixtape, with its cover), the podcast episodes you played, and your own notes and essays (a heart
 * marks a favourite). Films and book covers come from the repo the Almanac uses, kept
 * for six hours.
 */
final class Diary {
    private Diary() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("diary", Context.MODE_PRIVATE); }

    /** The repo's data folder: the Almanac's link if it's set, else the Yukon town's. */
    static String base(Context c) {
        String u = AlmanacActivity.url(c);
        if (u != null && u.endsWith("/almanac.json")) return u.substring(0, u.length() - "almanac.json".length());
        return "https://raw.githubusercontent.com/Oilgasms/yukon/main/data/";
    }

    private static String cached(Context c, String name) {
        SharedPreferences p = prefs(c);
        String had = p.getString("f_" + name, null);
        if (had != null && System.currentTimeMillis() - p.getLong("at_" + name, 0) < 6 * 3600_000L) return had;
        try {
            String s = Lookup.get(base(c) + name);
            if (s != null && s.length() > 10) { p.edit().putString("f_" + name, s).putLong("at_" + name, System.currentTimeMillis()).apply(); return s; }
        } catch (Exception ignored) {}
        return had;
    }

    /** "window.X = …;" → the JSON in it. */
    private static String json(String js) {
        if (js == null) return null;
        int a = js.indexOf('='), z = js.lastIndexOf(';');
        return a < 0 ? null : js.substring(a + 1, z > a ? z : js.length()).trim();
    }

    private static String key(String s) { return s == null ? "" : s.toLowerCase(Locale.US).replaceAll("\\s+", " ").trim(); }

    /** GET /api/diary?month=2026-12 → {month, days: {"2026-12-03": [{k: film|book|song, …}]}} */
    static JSONObject month(Context c, String month) throws Exception {
        if (month == null || !month.matches("\\d{4}-\\d{2}")) month = new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date());
        Map<String, JSONArray> days = new HashMap<>();
        SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

        JSONObject covers = new JSONObject();
        try { String cj = json(cached(c, "covers.js")); if (cj != null) covers = new JSONObject(cj); } catch (Exception ignored) {}
        String raw = base(c).replace("/data/", "/");

        // films: [title, year, "yyyy-MM-dd", stars, rewatch, poster, review]
        try {
            String fj = json(cached(c, "films.js"));
            JSONArray fs = fj == null ? new JSONArray() : new JSONArray(fj);
            for (int i = 0; i < fs.length(); i++) {
                JSONArray f = fs.optJSONArray(i);
                if (f == null || !f.optString(2).startsWith(month)) continue;
                String img = f.optString(5);
                String saved = covers.optString("film:" + key(f.optString(0)) + "|" + f.optInt(1), "");
                if (!saved.isEmpty()) img = raw + saved;
                JSONObject o = new JSONObject().put("k", "film").put("t", f.optString(0)).put("y", f.optInt(1))
                        .put("r", f.isNull(3) ? JSONObject.NULL : f.opt(3)).put("rw", f.optInt(4) == 1).put("img", img).put("rv", f.optString(6));
                put(days, f.optString(2), o);
            }
        } catch (Exception ignored) {}

        // books finished (and the day each one was started)
        JSONArray bs = Books.all(c);
        for (int i = 0; i < bs.length(); i++) {
            JSONObject b = bs.optJSONObject(i);
            if (b == null) continue;
            String img = b.optString("cover");
            String saved = covers.optString("book:" + key(b.optString("t")), "");
            if (!saved.isEmpty()) img = raw + saved;
            if (Books.DONE.equals(b.optString("s")) && b.optLong("fin") > 0) {
                String d = day.format(new Date(b.optLong("fin")));
                if (d.startsWith(month)) put(days, d, new JSONObject().put("k", "book").put("t", b.optString("t")).put("a", b.optString("a"))
                        .put("r", b.optDouble("r", 0)).put("img", img).put("rv", b.optString("review")));
            }
            if (b.optLong("st") > 0) {
                String d = day.format(new Date(b.optLong("st")));
                if (d.startsWith(month)) put(days, d, new JSONObject().put("k", "start").put("t", b.optString("t")).put("a", b.optString("a")).put("img", img));
            }
        }

        // the song you played most each day
        Map<String, Map<String, int[]>> plays = new HashMap<>();
        Map<String, String[]> names = new HashMap<>();
        for (String line : Mixtape.prefs(c).getString("log", "").split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4) continue;
            long at;
            try { at = Long.parseLong(f[0]); } catch (NumberFormatException e) { continue; }
            String d = day.format(new Date(at));
            if (!d.startsWith(month)) continue;
            String k = Mixtape.key(f[2], f[3]);
            names.put(k, new String[] { f[2], f[3] });
            Map<String, int[]> m = plays.get(d);
            if (m == null) plays.put(d, m = new HashMap<>());
            int[] n = m.get(k);
            if (n == null) m.put(k, n = new int[1]);
            n[0]++;
        }
        for (Map.Entry<String, Map<String, int[]>> e : plays.entrySet()) {
            String best = null; int most = 0, all = 0;
            for (Map.Entry<String, int[]> t : e.getValue().entrySet()) { all += t.getValue()[0]; if (t.getValue()[0] > most) { most = t.getValue()[0]; best = t.getKey(); } }
            if (best == null) continue;
            String[] nm = names.get(best);
            File cf = Mixtape.coverFile(c, best);
            put(days, e.getKey(), new JSONObject().put("k", "song").put("t", nm[0]).put("a", nm[1]).put("n", most).put("all", all)
                    .put("img", cf.exists() ? "/api/diary/cover?f=" + cf.getName() : ""));
        }

        // podcasts, and your own notes and essays
        try {
            JSONObject pods = new JSONObject(prefs(c).getString("pods", "{}"));
            for (java.util.Iterator<String> it = pods.keys(); it.hasNext(); ) {
                String d = it.next();
                if (!d.startsWith(month)) continue;
                JSONArray a = pods.getJSONArray(d);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject x = a.getJSONObject(i);
                    put(days, d, new JSONObject().put("k", "pod").put("t", x.optString("t")).put("a", x.optString("show"))
                            .put("img", x.optString("art").isEmpty() ? "" : "/api/diary/cover?f=" + x.optString("art")));
                }
            }
        } catch (Exception ignored) {}
        JSONObject mine = entries(c);
        JSONArray favs = new JSONArray();
        for (java.util.Iterator<String> it = mine.keys(); it.hasNext(); ) {
            String d = it.next();
            JSONArray a = mine.optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = new JSONObject(a.getJSONObject(i).toString()).put("d", d);
                if (d.startsWith(month)) put(days, d, x);
                if (x.optBoolean("fav")) favs.put(x);
            }
        }

        JSONObject out = new JSONObject();
        for (Map.Entry<String, JSONArray> e : days.entrySet()) out.put(e.getKey(), e.getValue());
        return new JSONObject().put("month", month).put("days", out).put("favs", favs);
    }

    // ---- podcasts: each episode you play, once per day, with the show's art (kept a year)
    static synchronized void heardPodcast(Context c, android.media.session.MediaController mc, String t, String show) {
        try {
            String d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            JSONObject all = new JSONObject(prefs(c).getString("pods", "{}"));
            JSONArray a = all.optJSONArray(d);
            if (a == null) all.put(d, a = new JSONArray());
            for (int i = 0; i < a.length(); i++) if (t.equals(a.getJSONObject(i).optString("t"))) return;
            String art = "p" + Integer.toHexString((show.isEmpty() ? t : show).toLowerCase(Locale.US).hashCode()) + ".png";
            File f = new File(new File(c.getFilesDir(), "mixtape"), art);
            if (!f.exists()) {
                android.graphics.Bitmap b = NowPlaying.cover(mc);
                if (b != null) {
                    f.getParentFile().mkdirs();
                    android.graphics.Bitmap sm = android.graphics.Bitmap.createScaledBitmap(b, 160, Math.max(1, Math.round(160f * b.getHeight() / b.getWidth())), true);
                    try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { sm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
                }
            }
            a.put(new JSONObject().put("t", t).put("show", show).put("at", System.currentTimeMillis()).put("art", f.exists() ? art : ""));
            String cut = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(System.currentTimeMillis() - 400 * 86400_000L));
            JSONArray names = all.names();
            for (int i = 0; names != null && i < names.length(); i++) if (names.getString(i).compareTo(cut) < 0) all.remove(names.getString(i));
            prefs(c).edit().putString("pods", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---- your own: a note for the day, essays you read (a heart for favourites)
    private static JSONObject entries(Context c) {
        try { return new JSONObject(prefs(c).getString("entries", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    /** POST /api/diary/entry {d, op: add|edit|remove, id, k: note|essay, t, a, url, text, fav} */
    static synchronized JSONObject entry(Context c, JSONObject in) throws Exception {
        String d = in.optString("d");
        if (!d.matches("\\d{4}-\\d{2}-\\d{2}")) return Desk.err("Which day?");
        JSONObject all = entries(c);
        JSONArray a = all.optJSONArray(d), out = new JSONArray();
        if (a == null) a = new JSONArray();
        String op = in.optString("op"), id = in.optString("id");
        if (op.equals("add")) {
            String k = in.optString("k").equals("essay") ? "essay" : "note";
            if (in.optString("t").trim().isEmpty() && in.optString("text").trim().isEmpty()) return Desk.err("Write something first.");
            JSONObject o = new JSONObject().put("id", Long.toString(System.currentTimeMillis(), 36)).put("k", k);
            for (String f : new String[] { "t", "a", "url", "text" }) o.put(f, in.optString(f).trim());
            o.put("fav", in.optBoolean("fav"));
            if (k.equals("essay")) preview(o);
            a.put(o);
            out = a;
        } else {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                if (!o.optString("id").equals(id)) { out.put(o); continue; }
                if (op.equals("remove")) continue;
                for (String f : new String[] { "t", "a", "url", "text" }) if (in.has(f)) o.put(f, in.optString(f).trim());
                if (in.has("fav")) o.put("fav", in.optBoolean("fav"));
                if (in.has("url") && "essay".equals(o.optString("k"))) { o.remove("img"); preview(o); }
                out.put(o);
            }
        }
        if (out.length() == 0) all.remove(d); else all.put(d, out);
        prefs(c).edit().putString("entries", all.toString()).apply();
        return month(c, d.substring(0, 7));
    }

    /** An essay's link: the picture it shows when shared (og:image, as on NYT and Substack), and its title and
     *  author when you left them blank. Best effort: a page that won't answer just keeps what you typed. */
    private static void preview(JSONObject o) {
        String url = o.optString("url");
        if (!url.matches("https?://\\S+")) return;
        try {
            String html = page(url);
            if (html == null) return;
            String img = meta(html, "og:image"), t = meta(html, "og:title"), a = meta(html, "author");
            if (a.isEmpty()) a = meta(html, "article:author");
            if (a.isEmpty()) a = meta(html, "byl").replaceFirst("(?i)^by\\s+", "");
            if (!img.isEmpty()) o.put("img", new java.net.URL(new java.net.URL(url), img).toString());
            if (o.optString("t").isEmpty() && !t.isEmpty()) o.put("t", t);
            if (o.optString("a").isEmpty() && !a.isEmpty() && !a.startsWith("http")) o.put("a", a);
        } catch (Exception ignored) {}
    }

    /** The start of a web page (where the <head> is), as a browser would ask for it. */
    private static String page(String url) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            con.setConnectTimeout(10_000);
            con.setReadTimeout(15_000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
            con.setRequestProperty("Accept", "text/html,application/xhtml+xml");
            con.setRequestProperty("Accept-Language", "en");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = new java.net.URL(new java.net.URL(url), con.getHeaderField("Location")).toString();
                con.disconnect();
                continue;
            }
            if (code != 200) return null;
            try (java.io.InputStream in = con.getInputStream()) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; b.size() < 400_000 && (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        }
        return null;
    }

    /** <meta property|name="key" content="…"> in either order. */
    private static String meta(String html, String key) {
        String k = java.util.regex.Pattern.quote(key);
        for (String re : new String[] {
                "<meta[^>]+(?:property|name)=[\"']" + k + "[\"'][^>]*?content=[\"']([^\"']*)[\"']",
                "<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*?(?:property|name)=[\"']" + k + "[\"']" }) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(re, java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html);
            if (m.find()) return android.text.Html.fromHtml(m.group(1)).toString().trim();
        }
        return "";
    }

    private static void put(Map<String, JSONArray> days, String d, JSONObject o) {
        JSONArray a = days.get(d);
        if (a == null) days.put(d, a = new JSONArray());
        a.put(o);
    }

    /** A mixtape cover by its file name (only files in the mixtape folder). */
    static byte[] cover(Context c, String name) {
        if (name == null || !name.matches("p?[0-9a-f-]{1,12}\\.png")) return null;
        File f = new File(new File(c.getFilesDir(), "mixtape"), name);
        try { return f.exists() ? java.nio.file.Files.readAllBytes(f.toPath()) : null; } catch (Exception e) { return null; }
    }
}
