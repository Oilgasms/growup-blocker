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
            String img = "/api/diary/img?b=" + java.net.URLEncoder.encode(b.optString("t"), "UTF-8");
            String saved = covers.optString("book:" + key(b.optString("t")), "");
            if (!saved.isEmpty() && b.optString("cover").isEmpty()) img = raw + saved;
            if (Books.DONE.equals(b.optString("s")) && b.optLong("fin") > 0) {
                String d = day.format(new Date(b.optLong("fin")));
                if (d.startsWith(month)) put(days, d, new JSONObject().put("k", "book").put("t", b.optString("t")).put("a", b.optString("a"))
                        .put("r", stars(b.opt("r"))).put("img", img).put("rv", b.optString("review")));
            }
        }

        // books you're reading: only on the days you actually read them (said yes in the check-in, or turned
        // pages in the phone's reader), counted as reading days: "day 5" is the fifth day you read it
        JSONObject reads = Books.reads(c);
        java.util.List<String> readDays = new java.util.ArrayList<>();
        for (java.util.Iterator<String> it = reads.keys(); it.hasNext(); ) readDays.add(it.next());
        java.util.Collections.sort(readDays);
        for (int i = 0; i < bs.length(); i++) {
            JSONObject b = bs.optJSONObject(i);
            if (b == null) continue;
            boolean done = Books.DONE.equals(b.optString("s"));
            String bk = Books.key(b.optString("t"));
            java.util.List<String> mine = new java.util.ArrayList<>();
            for (String d : readDays) if (reads.optJSONObject(d) != null && reads.optJSONObject(d).has(bk)) mine.add(d);
            for (int n = 1; n <= mine.size(); n++) {
                String d = mine.get(n - 1);
                if (!d.startsWith(month)) continue;
                boolean last = done && n == mine.size();
                JSONObject o = new JSONObject().put("k", "read").put("t", b.optString("t")).put("a", b.optString("a"))
                        .put("n", n).put("of", done ? mine.size() : 0).put("first", n == 1).put("last", last).put("done", last)
                        .put("img", "/api/diary/img?b=" + java.net.URLEncoder.encode(b.optString("t"), "UTF-8"));
                JSONObject pg = reads.getJSONObject(d).getJSONObject(bk);
                if (pg.optInt("to") > pg.optInt("from")) o.put("from", pg.optInt("from")).put("to", pg.optInt("to")).put("pages", pg.optInt("to") - pg.optInt("from"));
                put(days, d, o);
            }
        }

        // the songs you played each day (most played first), with their covers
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
            names.put(k, new String[] { f[2], f[3], f.length > 4 ? f[4] : "" });
            Map<String, int[]> m = plays.get(d);
            if (m == null) plays.put(d, m = new HashMap<>());
            int[] n = m.get(k);
            if (n == null) m.put(k, n = new int[1]);
            n[0]++;
        }
        for (Map.Entry<String, Map<String, int[]>> e : plays.entrySet()) {
            java.util.List<Map.Entry<String, int[]>> ts = new java.util.ArrayList<>(e.getValue().entrySet());
            java.util.Collections.sort(ts, (x, y) -> y.getValue()[0] - x.getValue()[0]);
            int all = 0;
            for (Map.Entry<String, int[]> t : ts) all += t.getValue()[0];
            JSONArray tracks = new JSONArray();
            for (int i = 0; i < ts.size() && i < 12; i++) {
                String[] nm = names.get(ts.get(i).getKey());
                tracks.put(new JSONObject().put("t", nm[0]).put("a", nm[1]).put("n", ts.get(i).getValue()[0]).put("img", songImg(nm[0], nm[1])));
            }
            // whole albums: five or more different songs off one record that day
            Map<String, JSONObject> albums = new java.util.LinkedHashMap<>();
            for (Map.Entry<String, int[]> t : ts) {
                String[] nm = names.get(t.getKey());
                if (nm[2].trim().isEmpty()) continue;
                String ak = (nm[2] + "|" + nm[1]).toLowerCase(Locale.US);
                JSONObject al = albums.get(ak);
                if (al == null) albums.put(ak, al = new JSONObject().put("t", nm[2]).put("a", nm[1]).put("songs", 0).put("plays", 0).put("img", songImg(nm[0], nm[1])));
                al.put("songs", al.optInt("songs") + 1).put("plays", al.optInt("plays") + t.getValue()[0]);
            }
            JSONArray whole = new JSONArray();                                 // whole albums: their own entries now (Albums)
            JSONObject top = tracks.getJSONObject(0);
            put(days, e.getKey(), new JSONObject().put("k", "song").put("t", top.optString("t")).put("a", top.optString("a"))
                    .put("n", top.optInt("n")).put("all", all).put("songs", ts.size()).put("tracks", tracks).put("albums", whole)
                    .put("img", whole.length() > 0 ? whole.getJSONObject(0).optString("img") : top.optString("img")));
        }

        // whole albums heard (70% of the songs, each 70% heard: see Albums)
        Albums.settle(c, android.os.Looper.myLooper() != android.os.Looper.getMainLooper());   // no network on the UI thread
        JSONObject heardAll = Albums.all(c);
        for (java.util.Iterator<String> it = heardAll.keys(); it.hasNext(); ) {
            String d = it.next();
            if (!d.startsWith(month)) continue;
            JSONArray a = heardAll.getJSONArray(d);
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                put(days, d, new JSONObject().put("k", "album").put("t", x.optString("t")).put("a", x.optString("a"))
                        .put("heard", x.optInt("heard")).put("of", x.optInt("of")).put("img", x.optString("img")));
            }
        }

        // records you put on (vinyl, CDs, tapes)
        JSONObject spins = Records.all(c);
        for (java.util.Iterator<String> it = spins.keys(); it.hasNext(); ) {
            String d = it.next();
            if (!d.startsWith(month)) continue;
            JSONArray a = spins.getJSONArray(d);
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                put(days, d, new JSONObject().put("k", "spin").put("id", x.optString("id")).put("t", x.optString("t")).put("a", x.optString("a"))
                        .put("f", x.optString("f")).put("img", x.optString("img")));
            }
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
                            .put("img", x.optString("art").isEmpty() ? "" : "/api/diary/img?f=" + x.optString("art")).put("c", x.optString("c")));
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
        warm(c, out);
        return new JSONObject().put("month", month).put("days", out).put("favs", favs);
    }

    // ---- podcasts: an episode counts once you're 70% through it, on that day, once (kept a year)
    static String podArt(String t, String show) {
        return "p" + Integer.toHexString((show.isEmpty() ? t : show).toLowerCase(Locale.US).hashCode()) + ".png";
    }

    /** The show's art, saved the first time a play carries it (before the episode counts, so it's there when it does). */
    static void keepPodArt(Context c, android.media.session.MediaController mc, String t, String show) {
        try {
            File f = new File(new File(c.getFilesDir(), "mixtape"), podArt(t, show));
            if (f.exists() || mc == null) return;
            android.graphics.Bitmap b = NowPlaying.cover(mc);
            if (b == null) return;
            f.getParentFile().mkdirs();
            android.graphics.Bitmap sm = android.graphics.Bitmap.createScaledBitmap(b, 160, Math.max(1, Math.round(160f * b.getHeight() / b.getWidth())), true);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { sm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
        } catch (Exception ignored) {}
    }

    /** Heard 70% of it: into the diary today, unless it's in already (any day). */
    static void heardPodcast(Context c, String t, String show) { heardPodcast(c, t, show, Checkin.dayOf(System.currentTimeMillis())); }

    /** …on day d (yyyy-MM-dd): the day it was last heard, or the day you said in the check-in. */
    static synchronized void heardPodcast(Context c, String t, String show, String d) {
        if (t == null || t.trim().isEmpty()) return;
        if (show == null) show = "";
        try {
            JSONObject all = new JSONObject(prefs(c).getString("pods", "{}"));
            String art = podArt(t, show);
            boolean haveArt = new File(new File(c.getFilesDir(), "mixtape"), art).exists();
            for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
                JSONArray a = all.optJSONArray(it.next());
                for (int i = 0; a != null && i < a.length(); i++) {
                    JSONObject had = a.getJSONObject(i);
                    if (!t.equals(had.optString("t")) || !show.equals(had.optString("show"))) continue;
                    if (had.optString("art").isEmpty() && haveArt) {          // counted before the art came: add it now
                        had.put("art", art);
                        prefs(c).edit().putString("pods", all.toString()).apply();
                    }
                    return;
                }
            }
            JSONArray a = all.optJSONArray(d);
            if (a == null) all.put(d, a = new JSONArray());
            a.put(new JSONObject().put("t", t).put("show", show).put("at", System.currentTimeMillis()).put("art", haveArt ? art : ""));
            String cut = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(System.currentTimeMillis() - 400 * 86400_000L));
            JSONArray names = all.names();
            for (int i = 0; names != null && i < names.length(); i++) if (names.getString(i).compareTo(cut) < 0) all.remove(names.getString(i));
            prefs(c).edit().putString("pods", all.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---- your own: a note for the day, essays you read (a heart for favourites)
    /** How many of your own entries of kind k from day `from` (yyyy-MM-dd) on. */
    static int countSince(Context c, String k, String from) {
        int n = 0;
        JSONObject all = entries(c);
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) {
            String d = it.next();
            if (d.compareTo(from) < 0) continue;
            JSONArray a = all.optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) if (k.equals(a.optJSONObject(i).optString("k"))) n++;
        }
        return n;
    }

    private static JSONObject entries(Context c) {
        try { return new JSONObject(prefs(c).getString("entries", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    /** The episodes heard on day d (70% or more): [{t, a, c}], c your comment. */
    static synchronized JSONArray podsOn(Context c, String d) {
        JSONArray out = new JSONArray();
        try {
            JSONArray a = new JSONObject(prefs(c).getString("pods", "{}")).optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                out.put(new JSONObject().put("t", x.optString("t")).put("a", x.optString("show")).put("c", x.optString("c")));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Your comment on an episode heard on day d (empty takes it off). */
    static synchronized JSONObject podComment(Context c, String d, String title, String text) {
        try {
            JSONObject pods = new JSONObject(prefs(c).getString("pods", "{}"));
            JSONArray a = pods.optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                if (!x.optString("t").equals(title)) continue;
                String t = text == null ? "" : text.trim();
                if (t.length() > 2000) t = t.substring(0, 2000);
                if (t.isEmpty()) x.remove("c"); else x.put("c", t);
                prefs(c).edit().putString("pods", pods.toString()).apply();
                return Desk.ok();
            }
        } catch (Exception ignored) {}
        return Desk.err("Couldn't find that episode.");
    }

    /** POST /api/diary/entry {d, op: add|edit|remove, id, k: note|essay, t, a, url, text, fav} */
    static synchronized JSONObject entry(Context c, JSONObject in) throws Exception {
        String d = in.optString("d");
        if (!d.matches("\\d{4}-\\d{2}-\\d{2}")) return Desk.err("Which day?");
        JSONObject all = entries(c);
        JSONArray a = all.optJSONArray(d), out = new JSONArray();
        if (a == null) a = new JSONArray();
        String op = in.optString("op"), id = in.optString("id");
        if (op.equals("move")) {                                                 // to another day
            String to = in.optString("to");
            if (!to.matches("\\d{4}-\\d{2}-\\d{2}")) return Desk.err("Which day should it go to?");
            JSONObject moving = null;
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); if (o.optString("id").equals(id)) moving = o; else out.put(o); }
            if (moving == null) return Desk.err("Couldn't find that one.");
            if (out.length() == 0) all.remove(d); else all.put(d, out);
            JSONArray there = all.optJSONArray(to);
            if (there == null) all.put(to, there = new JSONArray());
            there.put(moving);
            prefs(c).edit().putString("entries", all.toString()).apply();
            return month(c, to.substring(0, 7));
        }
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

    private static Object stars(Object r) {
        if (r instanceof Number) { double v = ((Number) r).doubleValue(); return Double.isNaN(v) || Double.isInfinite(v) ? 0 : v; }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)").matcher(String.valueOf(r));
        return m.find() ? Double.parseDouble(m.group(1)) : 0;
    }

    private static String songImg(String t, String a) {
        try { return "/api/diary/img?s=" + java.net.URLEncoder.encode(t, "UTF-8") + "&a=" + java.net.URLEncoder.encode(a, "UTF-8"); }
        catch (Exception e) { return ""; }
    }

    /**
     * GET /api/diary/img: a picture for the diary, as PNG. f = a cover the phone keeps (mixtape or podcast),
     * s & a = a song (its mixtape cover, else looked up on iTunes once and kept), u = a picture on the web.
     * dot=1 prints it in dots, like the launcher's receipt. Kept in files/diary.
     */
    static byte[] img(Context c, Map<String, String> p) {
        try {
            boolean dot = "1".equals(p.get("dot"));
            String f = p.get("f"), s = p.get("s"), u = p.get("u"), id;
            File local = null;
            if (f != null) {
                if (!f.matches("p?[0-9a-f-]{1,12}\\.png")) return null;
                local = new File(new File(c.getFilesDir(), "mixtape"), f);
                id = "f" + f;
            } else if (s != null) {
                String k = Mixtape.key(s, p.containsKey("a") ? p.get("a") : "");
                local = Mixtape.coverFile(c, k);
                if (!local.exists()) {
                    final File to = local;
                    final String ss = s, aa = p.containsKey("a") ? p.get("a") : "";
                    lookUp(() -> { songArt(c, ss, aa, to); return null; });
                    if (!to.exists() && due(prefs(c), "art_" + Integer.toHexString(k.hashCode()))) return PENDING;   // not tried yet: ask again
                }
                id = "s" + k;
            } else if (p.get("b") != null) {
                final String bt = p.get("b");
                u = lookUp(() -> bookCover(c, bt));
                if (u == null) {
                    JSONObject bo = Books.find(c, bt);                              // not looked up yet: ask again
                    return bo != null && due(prefs(c), "bc_" + Books.key(bt)) ? PENDING : null;
                }
                id = "u" + u;
            } else if (u != null && u.matches("https?://\\S+")) {
                id = "u" + u;
            } else return null;
            if (!dot && local != null) return local.exists() ? java.nio.file.Files.readAllBytes(local.toPath()) : null;

            File dir = new File(c.getFilesDir(), "diary");
            File out = new File(dir, (dot ? "d" : "c") + Integer.toHexString(id.hashCode()) + ".png");
            if (out.exists()) return java.nio.file.Files.readAllBytes(out.toPath());
            android.graphics.Bitmap b;
            if (local != null) b = local.exists() ? android.graphics.BitmapFactory.decodeFile(local.getPath()) : null;
            else b = decode(download(u));
            if (b == null) return null;
            if (dot) b = NowPlaying.print(b, null, 72, 3, 0.85f, 0.6f);
            else if (b.getWidth() > 400) b = android.graphics.Bitmap.createScaledBitmap(b, 400, Math.max(1, Math.round(400f * b.getHeight() / b.getWidth())), true);
            if (b == null) return null;
            dir.mkdirs();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, bo);
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(out)) { o.write(bo.toByteArray()); }
            return bo.toByteArray();
        } catch (Throwable e) { return null; }
    }

    // ---- looking pictures up on the web: one at a time, a little apart (a month of days asks for dozens at once,
    // and iTunes and Open Library turn away a burst). A look-up that fails is tried again in half an hour; only
    // "there's no picture for this" waits a week.
    private static final Object LOOKUP = new Object();
    private static long lastLookup;
    private static final long RETRY = 30 * 60_000L, NONE = 7 * 86400_000L;

    /** The one worker that looks pictures up, so the page's other requests never queue behind them. */
    private static final java.util.concurrent.ExecutorService WORKER = java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Run a look-up on the worker; wait a moment for it. Slower ones carry on: the page asks again (PENDING). */
    private static <T> T lookUp(java.util.concurrent.Callable<T> job) {
        try { return WORKER.submit(job).get(2500, java.util.concurrent.TimeUnit.MILLISECONDS); }
        catch (Exception e) { return null; }
    }

    /** img()'s answer for "still looking": the page tries again in a few seconds instead of giving up. */
    static final byte[] PENDING = new byte[0];

    private static final java.util.Set<String> queued = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * A month opened: start looking up every cover it's missing now, in order, in the background, so they're
     * there (or on their way) by the time the page asks for them, instead of each picture waiting its turn.
     */
    static void warm(final Context c, JSONObject days) {
        final Context app = c.getApplicationContext();
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (java.util.Iterator<String> it = days.keys(); it.hasNext(); ) keys.add(it.next());
        java.util.Collections.sort(keys, java.util.Collections.reverseOrder());     // the latest days first
        for (String d : keys) {
            JSONArray a = days.optJSONArray(d);
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject x = a.optJSONObject(i);
                if (x == null) continue;
                java.util.List<String> imgs = new java.util.ArrayList<>();
                imgs.add(x.optString("img"));
                JSONArray tr = x.optJSONArray("tracks");
                for (int j = 0; tr != null && j < tr.length() && j < 3; j++) imgs.add(tr.optJSONObject(j).optString("img"));
                for (String img : imgs) {
                    final Map<String, String> q = query(img);
                    if (q == null) continue;
                    final String id = q.toString();
                    if (!queued.add(id)) continue;
                    WORKER.submit(() -> {
                        try {
                            if (q.get("s") != null) {
                                String aa = q.containsKey("a") ? q.get("a") : "";
                                File to = Mixtape.coverFile(app, Mixtape.key(q.get("s"), aa));
                                if (!to.exists()) songArt(app, q.get("s"), aa, to);
                            } else if (q.get("b") != null) bookCover(app, q.get("b"));
                        } finally { queued.remove(id); }
                    });
                }
            }
        }
    }

    /** "/api/diary/img?s=…&a=…" → {s, a}; only song and book look-ups (null for anything else). */
    private static Map<String, String> query(String img) {
        if (img == null || !img.startsWith("/api/diary/img?")) return null;
        Map<String, String> q = new java.util.TreeMap<>();
        try {
            for (String kv : img.substring(img.indexOf('?') + 1).split("&")) {
                int e = kv.indexOf('=');
                if (e > 0) q.put(kv.substring(0, e), java.net.URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            }
        } catch (Exception e) { return null; }
        return q.containsKey("s") || q.containsKey("b") ? q : null;
    }

    /** Is it time to try this one (again)? (Older copies kept when it was last tried: those are all due now.) */
    private static boolean due(SharedPreferences p, String k) { return System.currentTimeMillis() >= p.getLong(k, 0); }

    private static void notUntil(SharedPreferences p, String k, long wait) {
        p.edit().putLong(k, System.currentTimeMillis() + wait).apply();
    }

    /** Hold the lock: wait so look-ups go out at most one a second and a bit. */
    private static void pace() {
        long wait = lastLookup + 1300 - System.currentTimeMillis();
        if (wait > 0) try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
        lastLookup = System.currentTimeMillis();
    }

    /** A book's cover: the one it has, else Open Library's (looked up once a week at most, then kept on the book). */
    static String bookCover(Context c, String title) {
        JSONObject o = Books.find(c, title);
        if (o == null) return null;
        String have = o.optString("cover");
        if (have.matches("https?://\\S+")) return have;
        SharedPreferences p = prefs(c);
        String k = "bc_" + Books.key(title);
        synchronized (LOOKUP) {
            o = Books.find(c, title);                                    // another look-up may have just found it
            if (o == null) return null;
            if (o.optString("cover").matches("https?://\\S+")) return o.optString("cover");
            if (!due(p, k)) return null;
            boolean failed = false;
            // with the author first, then by the title alone (an author spelt another way finds nothing)
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1 && o.optString("a").isEmpty()) break;
                try {
                    pace();
                    String q = "https://openlibrary.org/search.json?limit=5&fields=cover_i,title,author_name&title=" + java.net.URLEncoder.encode(o.optString("t"), "UTF-8")
                            + (pass == 0 && !o.optString("a").isEmpty() ? "&author=" + java.net.URLEncoder.encode(o.optString("a"), "UTF-8") : "");
                    String js = Lookup.get(q);
                    if (js == null) { failed = true; break; }
                    JSONArray docs = new JSONObject(js).optJSONArray("docs");
                    for (int i = 0; docs != null && i < docs.length(); i++) {
                        int id = docs.getJSONObject(i).optInt("cover_i");
                        if (id <= 0) continue;
                        String url = "https://covers.openlibrary.org/b/id/" + id + "-L.jpg";
                        Books.update(c, o.optString("t"), new JSONObject().put("cover", url));
                        p.edit().remove(k).apply();
                        return url;
                    }
                } catch (Exception e) { failed = true; break; }
            }
            notUntil(p, k, failed ? RETRY : NONE);
        }
        return null;
    }

    /** After you change a book's cover: look again, and drop the kept pictures. */
    static void forgetBook(Context c, String title) {
        prefs(c).edit().remove("bc_" + Books.key(title)).apply();
    }

    /** A song's cover from iTunes, saved as its mixtape cover (so the mixtape has it too). Not found: asked again in a
     *  week; turned away or no signal: in half an hour. */
    private static void songArt(Context c, String title, String artist, File to) {
        SharedPreferences p = prefs(c);
        String k = "art_" + Integer.toHexString(Mixtape.key(title, artist).hashCode());
        synchronized (LOOKUP) {
            if (to.exists() || !due(p, k)) return;                       // got by another look-up just now, or not yet
            try {
                pace();
                String q = (title.replaceAll("\\s*[(\\[].*?[)\\]]", "") + " " + artist).trim();
                String js = Lookup.get("https://itunes.apple.com/search?entity=song&limit=5&term=" + java.net.URLEncoder.encode(q, "UTF-8"));
                if (js == null) { notUntil(p, k, RETRY); return; }          // turned away (too many at once): soon
                JSONArray a = new JSONObject(js).optJSONArray("results");
                if (a == null || a.length() == 0) { notUntil(p, k, NONE); return; }
                JSONObject best = a.getJSONObject(0);
                for (int i = 0; i < a.length(); i++)
                    if (a.getJSONObject(i).optString("artistName").equalsIgnoreCase(artist)) { best = a.getJSONObject(i); break; }
                String art = best.optString("artworkUrl100").replace("100x100bb", "300x300bb");
                if (art.isEmpty()) { notUntil(p, k, NONE); return; }
                android.graphics.Bitmap b = decode(download(art));
                if (b == null) { notUntil(p, k, RETRY); return; }
                to.getParentFile().mkdirs();
                android.graphics.Bitmap sm = android.graphics.Bitmap.createScaledBitmap(b, 120, Math.max(1, Math.round(120f * b.getHeight() / b.getWidth())), true);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(to)) { sm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); }
                p.edit().remove(k).apply();
            } catch (Exception e) { notUntil(p, k, RETRY); }                // no signal, a timeout: soon
        }
    }

    private static byte[] download(String url) throws Exception {
        if (url == null || !url.matches("https?://\\S+")) return null;
        for (int hop = 0; hop < 5; hop++) {
            java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            con.setConnectTimeout(10_000);
            con.setReadTimeout(15_000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = new java.net.URL(new java.net.URL(url), con.getHeaderField("Location")).toString();
                con.disconnect();
                continue;
            }
            if (code != 200) return null;
            try (java.io.InputStream in = con.getInputStream()) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) { b.write(buf, 0, n); if (b.size() > 6_000_000) return null; }
                return b.toByteArray();
            }
        }
        return null;
    }

    private static android.graphics.Bitmap decode(byte[] b) {
        if (b == null) return null;
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= 400) s *= 2;
        o = new android.graphics.BitmapFactory.Options();
        o.inSampleSize = s;
        return android.graphics.BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }
}
