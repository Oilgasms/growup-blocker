package com.growup.launcher;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Your BOOK TRACKER sheet, through its Apps Script link (books/apps-script/books.gs, pasted in setup):
 * a finished book goes in as a row (date, title, author, pages, rating, cover, review), and the rows already
 * there come into the reading list's READ. Network: call off the main thread.
 */
final class BookTracker {
    private BookTracker() {}

    static final String PREF_URL = "url_books";

    static String url(Context c) {
        String u = c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getString(PREF_URL, "").trim();
        return u.contains("/exec") && u.contains("t=") ? u : null;
    }

    /** A book tracker link, or else the relay (which writes the same sheet): either will do. */
    static boolean setUp(Context c) { return url(c) != null || Relay.url(c) != null; }

    /** Adds the book's row. Null when it went in (or was already there), else why not. */
    static String send(Context c, String title) {
        String u = url(c);
        if (u == null && Relay.url(c) == null) return "Put your relay link on the phone first (APPS > texts on computer).";
        JSONObject b = Books.find(c, title);
        if (b == null) return "Not on the list.";
        try {
            String cover = b.optString("cover");
            if (cover.isEmpty()) {
                cover = cover(b.optString("t"), b.optString("a"));
                if (!cover.isEmpty()) Books.update(c, title, new JSONObject().put("cover", cover));
            }
            long fin = b.optLong("fin") > 0 ? b.optLong("fin") : System.currentTimeMillis();
            JSONObject row = new JSONObject()
                    .put("date", new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(fin)))
                    .put("title", b.optString("t")).put("author", b.optString("a"))
                    .put("pages", b.optInt("n") > 0 ? b.optInt("n") : JSONObject.NULL)
                    .put("rating", b.optDouble("r", 0) > 0 ? b.optDouble("r") : JSONObject.NULL)
                    .put("cover", cover).put("review", b.optString("review"));
            JSONObject r = u != null ? new JSONObject(post(u, row.toString())) : Log.ask(c, new JSONObject().put("op", "book").put("row", row));
            if (r.has("error")) return r.optString("error");
            Books.update(c, title, new JSONObject().put("sheet", System.currentTimeMillis()));
            return null;
        } catch (Exception e) {
            return "Couldn't reach the sheet" + (e.getMessage() == null ? "." : ": " + e.getMessage());
        }
    }

    /** Brings the sheet's rows into READ (only ones not already on the list). How many came in, or -1. */
    static int pull(Context c) {
        String u = url(c);
        if (u == null && Relay.url(c) == null) return -1;
        try {
            JSONObject r = u != null ? new JSONObject(get(u + (u.contains("?") ? "&" : "?") + "v=list")) : Log.ask(c, new JSONObject().put("op", "books"));
            JSONArray rows = r.optJSONArray("rows");
            if (rows == null) return -1;
            synchronized (Books.class) {                                  // read, merge and write in one go
            JSONArray l = Books.all(c), out = new JSONArray();
            java.util.Set<String> have = new java.util.HashSet<>();
            for (int i = 0; i < l.length(); i++) have.add(Books.key(l.getJSONObject(i).optString("t")));
            int added = 0;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String t = row.optString("title");
                if (t.isEmpty() || have.contains(Books.key(t))) continue;
                have.add(Books.key(t));
                long fin = date(row.optString("date"));
                JSONObject o = new JSONObject().put("t", t).put("a", row.optString("author")).put("s", Books.DONE)
                        .put("p", 0).put("n", num(row.opt("pages"))).put("r", rating(row.optString("rating")))
                        .put("at", fin).put("fin", fin).put("review", row.optString("review"))
                        .put("cover", row.optString("cover")).put("sheet", System.currentTimeMillis());
                out.put(o);
                added++;
            }
            for (int i = 0; i < l.length(); i++) out.put(l.get(i));
            if (added > 0) Books.put(c, out);
            return added;
            }
        } catch (Exception e) {
            return -1;
        }
    }

    /** "3.5/5", "4", "4..5/5" → 3.5, 4, 4.5. */
    static double rating(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.+\\d+)?)").matcher(s);
        if (!m.find()) return 0;
        try { return Math.max(0, Math.min(5, Double.parseDouble(m.group(1).replaceAll("\\.+", ".")))); } catch (Exception e) { return 0; }
    }

    private static int num(Object o) {
        try { return (int) Math.round(Double.parseDouble(String.valueOf(o).trim())); } catch (Exception e) { return 0; }
    }

    /** "2026-12-13" or "12/13/2026" → that day, at noon. */
    private static long date(String s) {
        for (String f : new String[]{"yyyy-MM-dd", "M/d/yyyy", "M/d/yy"}) {
            try {
                Date d = new SimpleDateFormat(f, Locale.US).parse(s.trim());
                if (d != null) return d.getTime() + 12 * 3600_000L;
            } catch (Exception ignored) {}
        }
        return System.currentTimeMillis();
    }

    /** A cover picture link from Open Library, or "". */
    private static String cover(String title, String author) {
        try {
            String body = get("https://openlibrary.org/search.json?title=" + URLEncoder.encode(title, "UTF-8")
                    + (author.isEmpty() ? "" : "&author=" + URLEncoder.encode(author, "UTF-8")) + "&fields=title,cover_i&limit=5");
            JSONArray docs = new JSONObject(body).optJSONArray("docs");
            for (int i = 0; docs != null && i < docs.length(); i++) {
                int id = docs.getJSONObject(i).optInt("cover_i", 0);
                if (id > 0) return "https://covers.openlibrary.org/b/id/" + id + "-M.jpg";
            }
        } catch (Exception ignored) {}
        return "";
    }

    // Apps Script answers a POST with a redirect to where the answer waits: that is fetched with a GET.
    private static String post(String url, String json) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15000);
        con.setReadTimeout(30000);
        con.setInstanceFollowRedirects(false);
        con.setDoOutput(true);
        con.setRequestMethod("POST");
        con.setRequestProperty("Content-Type", "application/json");
        con.setRequestProperty("User-Agent", Lookup.UA);
        try (OutputStream o = con.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
        int code = con.getResponseCode();
        if (code >= 300 && code < 400 && con.getHeaderField("Location") != null)
            return get(secure(new URL(new URL(url), con.getHeaderField("Location")).toString()));
        if (code != 200) throw new Exception("HTTP " + code);
        return read(con.getInputStream());
    }

    private static String get(String url) throws Exception {
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", Lookup.UA);
            int code = con.getResponseCode();
            if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                url = secure(new URL(new URL(url), con.getHeaderField("Location")).toString());
                con.disconnect();
                continue;
            }
            if (code != 200) throw new Exception("HTTP " + code);
            return read(con.getInputStream());
        }
        throw new Exception("too many redirects");
    }

    /** The link carries a key: never follow it anywhere that isn't https. */
    static String secure(String u) throws Exception {
        if (!u.startsWith("https://")) throw new Exception("refused a redirect off https");
        return u;
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("UTF-8");
        }
    }
}
