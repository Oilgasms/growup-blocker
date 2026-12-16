package com.growup.launcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Song lyrics from lrclib.net (free, no account): timed lines when there are some, else plain lines.
 * Looked up once per track (title + artist + length) and kept in memory for the last few songs.
 */
final class Lyrics {
    private Lyrics() {}

    /** One lyric line; at = ms into the song, or -1 for plain (untimed) lyrics. */
    static final class Line {
        final long at;
        final String text;
        Line(long at, String text) { this.at = at; this.text = text; }
    }

    static final class Song {
        final List<Line> lines = new ArrayList<Line>();
        boolean timed;

        /** The line being sung at this point (or -1 before the first one). Plain lyrics: always -1. */
        int index(long ms) {
            if (!timed) return -1;
            int i = -1;
            for (int k = 0; k < lines.size(); k++) { if (lines.get(k).at <= ms) i = k; else break; }
            return i;
        }
    }

    /** null = not looked up yet; NONE = looked up, nothing there. */
    static final Song NONE = new Song();

    private static final Map<String, Song> cache = new LinkedHashMap<String, Song>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Song> e) { return size() > 12; }
    };

    static String key(String title, String artist) {
        return (title + "|" + artist).toLowerCase(java.util.Locale.US);
    }

    static synchronized Song cached(String key) {
        return cache.get(key);
    }

    /** Look up (blocking: call off the main thread). Never returns null: NONE when there are no lyrics. */
    static Song fetch(String title, String artist, long durationMs) {
        String key = key(title, artist);
        Song have = cached(key);
        if (have != null) return have;
        Song s = NONE;
        try {
            String t = clean(title);
            String q = "track_name=" + URLEncoder.encode(t, "UTF-8") + "&artist_name=" + URLEncoder.encode(artist, "UTF-8");
            JSONObject best = null;
            String one = get("https://lrclib.net/api/get?" + q + (durationMs > 0 ? "&duration=" + Math.round(durationMs / 1000.0) : ""));
            if (one != null) best = new JSONObject(one);
            if (best == null || !hasLyrics(best)) {             // no exact match: search, prefer timed + nearest length
                String many = get("https://lrclib.net/api/search?" + q);
                JSONArray arr = many == null ? null : new JSONArray(many);
                double bestScore = 1e9;
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if (!hasLyrics(o)) continue;
                    double score = (durationMs > 0 ? Math.abs(o.optDouble("duration", 0) - durationMs / 1000.0) : 0)
                            + (o.optString("syncedLyrics", "").isEmpty() || "null".equals(o.optString("syncedLyrics")) ? 30 : 0);
                    if (score < bestScore) { bestScore = score; best = o; }
                }
                if (best != null && durationMs > 0 && Math.abs(best.optDouble("duration", 0) - durationMs / 1000.0) > 25) best = null;
            }
            if (best != null && hasLyrics(best)) s = parse(best);
        } catch (Exception e) {
            return NONE;                                       // offline: try again next time the song comes up
        }
        synchronized (Lyrics.class) { cache.put(key, s); }
        return s;
    }

    /** "Song (Remastered 2011) - Live" → "Song" */
    private static String clean(String t) {
        return t.replaceAll("(?i)\\s*[(\\[][^)\\]]*(remaster|version|edit|mix|live|mono|stereo|feat)[^)\\]]*[)\\]]", "")
                .replaceAll("(?i)\\s+-\\s+.*(remaster|version|edit|mix|live|mono|stereo).*$", "").trim();
    }

    private static boolean hasLyrics(JSONObject o) {
        if (o.optBoolean("instrumental", false)) return false;
        String s = o.optString("syncedLyrics", ""), p = o.optString("plainLyrics", "");
        return (!s.isEmpty() && !"null".equals(s)) || (!p.isEmpty() && !"null".equals(p));
    }

    private static final Pattern STAMP = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]");

    static Song parse(JSONObject o) {
        Song s = new Song();
        String synced = o.optString("syncedLyrics", "");
        if (!synced.isEmpty() && !"null".equals(synced)) {
            for (String raw : synced.split("\n")) {
                Matcher m = STAMP.matcher(raw);
                List<Long> at = new ArrayList<Long>();
                int end = 0;
                while (m.find() && m.start() == end) {                 // "[00:12.30][01:40.00] the same line twice"
                    String frac = m.group(3) == null ? "0" : m.group(3);
                    long ms = Long.parseLong(m.group(1)) * 60000 + Long.parseLong(m.group(2)) * 1000
                            + Math.round(Long.parseLong(frac) * Math.pow(10, 3 - frac.length()));
                    at.add(ms);
                    end = m.end();
                }
                String text = raw.substring(end).trim();
                for (long a : at) s.lines.add(new Line(a, text.isEmpty() ? "♪" : text));
            }
            java.util.Collections.sort(s.lines, new java.util.Comparator<Line>() {
                public int compare(Line a, Line b) { return Long.compare(a.at, b.at); }
            });
            s.timed = !s.lines.isEmpty();
        }
        if (s.lines.isEmpty()) {
            for (String raw : o.optString("plainLyrics", "").split("\n")) s.lines.add(new Line(-1, raw.trim()));
        }
        return s.lines.isEmpty() ? NONE : s;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(10000);
        con.setReadTimeout(15000);
        con.setRequestProperty("User-Agent", Lookup.UA);
        int code = con.getResponseCode();
        if (code == 404) return null;
        if (code != 200) throw new java.io.IOException("http " + code);
        InputStream in = con.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }
}
