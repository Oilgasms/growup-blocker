package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Whole albums, the way podcasts count: a song is heard once you've listened to 70% of it (the time until the
 * next song, against its length), and an album counts on a day you heard 70% of its songs. Its song count comes
 * from the app playing it if it says, else Spotify's own count, else iTunes; looked up once and kept.
 * The mixtape's log only goes back five weeks, so album listens are written down for good as they count
 * (kept in the diary's store) and the year in review reads them from there.
 */
final class Albums {
    private Albums() {}

    static final double COUNTS = 0.70;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("diary", Context.MODE_PRIVATE); }

    static String key(String album, String artist) { return (album + "|" + artist).toLowerCase(Locale.US).replaceAll("\\s+", " ").trim(); }

    /** One play from the mixtape's log. */
    static final class Play {
        long at, dur;
        String t, a, album, pkg;
        int tracks;
        boolean heard;
    }

    static List<Play> plays(Context c) {
        List<Play> out = new ArrayList<>();
        for (String line : Mixtape.prefs(c).getString("log", "").split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 5) continue;
            Play p = new Play();
            try { p.at = Long.parseLong(f[0]); } catch (NumberFormatException e) { continue; }
            p.pkg = f[1]; p.t = f[2]; p.a = f[3]; p.album = f[4];
            try { if (f.length > 5) p.dur = Long.parseLong(f[5]); if (f.length > 6) p.tracks = Integer.parseInt(f[6]); } catch (NumberFormatException ignored) {}
            out.add(p);
        }
        java.util.Collections.sort(out, (x, y) -> Long.compare(x.at, y.at));
        long now = System.currentTimeMillis();
        for (int i = 0; i < out.size(); i++) {                         // heard: 70% of its length went by before the next
            Play p = out.get(i);
            long gap = Mixtape.played(c, p.at, i + 1 < out.size() ? out.get(i + 1).at : now);   // less any pauses
            long need = p.dur > 0 ? (long) (p.dur * COUNTS) : 120_000L;
            p.heard = gap >= need;
        }
        return out;
    }

    /** How many songs the album has: the app's word, else Spotify's, else iTunes'. -1: nobody knows (asked again in a day). */
    static int total(Context c, String album, String artist, int fromApp, boolean ask) {
        String k = "n_" + key(album, artist);
        SharedPreferences s = c.getSharedPreferences("albums", Context.MODE_PRIVATE);
        if (fromApp > 1) { if (s.getInt(k, 0) != fromApp) s.edit().putInt(k, fromApp).apply(); return fromApp; }
        int had = s.getInt(k, 0);
        if (had > 0) return had;
        if (!ask || (had < 0 && System.currentTimeMillis() - s.getLong("at_" + k, 0) < 86400_000L)) return had < 0 ? -1 : 0;
        int n = SpotifyApi.connected(c) ? SpotifyApi.albumTracks(c, album, artist) : 0;
        if (n <= 0) n = itunes(album, artist);
        s.edit().putInt(k, n > 0 ? n : -1).putLong("at_" + k, System.currentTimeMillis()).apply();
        return n > 0 ? n : -1;
    }

    private static int itunes(String album, String artist) {
        try {
            String js = Lookup.get("https://itunes.apple.com/search?entity=album&limit=5&term=" + java.net.URLEncoder.encode((artist + " " + album).trim(), "UTF-8"));
            JSONArray rs = new JSONObject(js).optJSONArray("results");
            if (rs == null || rs.length() == 0) return 0;
            for (int i = 0; i < rs.length(); i++)
                if (rs.getJSONObject(i).optString("collectionName").equalsIgnoreCase(album)) return rs.getJSONObject(i).optInt("trackCount");
            return rs.getJSONObject(0).optInt("trackCount");
        } catch (Exception e) { return 0; }
    }

    private static String day(long at) { return Checkin.dayOf(at); }   // the evening's album, past midnight too

    /**
     * Go through the log and write down every album that has counted (once a day each). `ask`: allowed to look up
     * song counts on the network (not the UI thread). Returns how many new ones.
     */
    static synchronized int settle(Context c, boolean ask) {
        Map<String, Map<String, Set<String>>> heard = new HashMap<>();   // day → album key → songs heard
        Map<String, Play> any = new HashMap<>();
        for (Play p : plays(c)) {
            if (p.album.isEmpty() || !p.heard) continue;
            String d = day(p.at), k = key(p.album, p.a);
            Map<String, Set<String>> m = heard.get(d);
            if (m == null) heard.put(d, m = new HashMap<>());
            Set<String> s = m.get(k);
            if (s == null) m.put(k, s = new TreeSet<>());
            s.add(p.t.toLowerCase(Locale.US));
            Play was = any.get(k);
            if (was == null || p.tracks > was.tracks) any.put(k, p);
        }
        int added = 0;
        try {
            JSONObject all = all(c);
            for (Map.Entry<String, Map<String, Set<String>>> e : heard.entrySet()) {
                for (Map.Entry<String, Set<String>> al : e.getValue().entrySet()) {
                    int got = al.getValue().size();
                    if (got < 3) continue;                                 // a single or two: not an album listen
                    Play p = any.get(al.getKey());
                    int n = total(c, p.album, p.a, p.tracks, ask);
                    if (n <= 0 ? got < 8 : got < Math.ceil(n * COUNTS)) continue;   // unknown length: 8 songs will do
                    JSONArray day = all.optJSONArray(e.getKey());
                    if (day == null) all.put(e.getKey(), day = new JSONArray());
                    JSONObject had = null;
                    for (int i = 0; i < day.length(); i++) if (key(day.getJSONObject(i).optString("t"), day.getJSONObject(i).optString("a")).equals(al.getKey())) had = day.getJSONObject(i);
                    if (had == null) {
                        day.put(new JSONObject().put("t", p.album).put("a", p.a).put("heard", got).put("of", Math.max(n, 0))
                                .put("img", "/api/diary/img?s=" + java.net.URLEncoder.encode(p.t, "UTF-8") + "&a=" + java.net.URLEncoder.encode(p.a, "UTF-8")));
                        added++;
                    } else if (got > had.optInt("heard")) had.put("heard", got).put("of", Math.max(n, had.optInt("of")));
                }
            }
            p(c).edit().putString("albumsHeard", all.toString()).apply();
        } catch (Exception ignored) {}
        return added;
    }

    static JSONObject all(Context c) {
        try { return new JSONObject(p(c).getString("albumsHeard", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONArray on(Context c, String d) {
        JSONArray a = all(c).optJSONArray(d);
        return a == null ? new JSONArray() : a;
    }

    /**
     * The album playing now, today: {album, artist, heard, of, need, counted}; null if nothing with an album is playing.
     * No network: the song count only if it's known already.
     */
    static JSONObject progress(Context c, android.media.session.MediaController mc) {
        try {
            if (mc == null || !Media.isPlaying(mc) || Media.isPodcast(mc)) return null;
            android.media.MediaMetadata md = mc.getMetadata();
            String album = md == null ? null : md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM);
            if (album == null || album.trim().isEmpty()) return null;
            String artist = Media.subtitle(mc), k = key(album, artist), today = day(System.currentTimeMillis());
            Set<String> songs = new TreeSet<>();
            for (Play p : plays(c)) if (day(p.at).equals(today) && key(p.album, p.a).equals(k) && p.heard) songs.add(p.t.toLowerCase(Locale.US));
            int n = total(c, album, artist, (int) md.getLong(android.media.MediaMetadata.METADATA_KEY_NUM_TRACKS), false);
            boolean counted = false;
            JSONArray done = on(c, today);
            for (int i = 0; i < done.length(); i++) counted |= key(done.getJSONObject(i).optString("t"), done.getJSONObject(i).optString("a")).equals(k);
            int need = n > 0 ? (int) Math.ceil(n * COUNTS) : 8;
            return new JSONObject().put("album", album).put("artist", artist).put("heard", songs.size()).put("of", Math.max(n, 0))
                    .put("need", need).put("counted", counted || songs.size() >= need);
        } catch (Exception e) { return null; }
    }

    /** The year in records and albums: physical spins and whole albums heard, together. */
    static JSONObject year(Context c, int y) {
        JSONObject out = new JSONObject();
        try {
            settle(c, true);
            String yy = String.valueOf(y);
            Map<String, JSONObject> top = new LinkedHashMap<>();
            Map<String, Integer> artists = new HashMap<>(), formats = new LinkedHashMap<>();
            int[] months = new int[12];
            int spins = 0, listens = 0;
            String first = null, firstD = null, bigD = null;
            Map<String, Integer> perDay = new HashMap<>();
            JSONArray newOnes = new JSONArray();
            java.util.Set<String> before = new java.util.HashSet<>();
            JSONObject rec = Records.all(c), alb = all(c);
            List<String> days = new ArrayList<>();
            for (java.util.Iterator<String> it = rec.keys(); it.hasNext(); ) days.add(it.next());
            for (java.util.Iterator<String> it = alb.keys(); it.hasNext(); ) { String d = it.next(); if (!days.contains(d)) days.add(d); }
            java.util.Collections.sort(days);
            for (String d : days) {
                List<JSONObject> items = new ArrayList<>();
                JSONArray r = rec.optJSONArray(d), a = alb.optJSONArray(d);
                for (int i = 0; r != null && i < r.length(); i++) items.add(new JSONObject(r.getJSONObject(i).toString()));
                for (int i = 0; a != null && i < a.length(); i++) items.add(new JSONObject(a.getJSONObject(i).toString()).put("f", "streamed"));
                for (JSONObject x : items) {
                    String k = key(x.optString("t"), x.optString("a"));
                    if (d.compareTo(yy) < 0) { before.add(k); continue; }
                    if (!d.startsWith(yy)) continue;
                    if ("streamed".equals(x.optString("f"))) listens++; else spins++;
                    months[Integer.parseInt(d.substring(5, 7)) - 1]++;
                    String f = x.optString("f", "vinyl");
                    formats.put(f, (formats.containsKey(f) ? formats.get(f) : 0) + 1);
                    if (!x.optString("a").isEmpty()) artists.put(x.optString("a"), (artists.containsKey(x.optString("a")) ? artists.get(x.optString("a")) : 0) + 1);
                    perDay.put(d, (perDay.containsKey(d) ? perDay.get(d) : 0) + 1);
                    JSONObject t = top.get(k);
                    if (t == null) {
                        top.put(k, t = new JSONObject().put("t", x.optString("t")).put("a", x.optString("a")).put("img", x.optString("img")).put("n", 0).put("first", d).put("f", f));
                        if (!before.contains(k)) newOnes.put(t);
                    }
                    t.put("n", t.optInt("n") + 1).put("last", d);
                    if (t.optString("img").isEmpty() && !x.optString("img").isEmpty()) t.put("img", x.optString("img"));
                    if (!"streamed".equals(f)) t.put("f", f);
                    if (first == null) { first = x.optString("t") + (x.optString("a").isEmpty() ? "" : " · " + x.optString("a")); firstD = d; }
                }
            }
            List<JSONObject> ranked = new ArrayList<>(top.values());
            java.util.Collections.sort(ranked, (p1, p2) -> p2.optInt("n") - p1.optInt("n"));
            JSONArray tops = new JSONArray();
            for (JSONObject t : ranked) tops.put(t);
            String bestArtist = null;
            int ba = 0;
            for (Map.Entry<String, Integer> e : artists.entrySet()) if (e.getValue() > ba) { ba = e.getValue(); bestArtist = e.getKey(); }
            int bd = 0;
            for (Map.Entry<String, Integer> e : perDay.entrySet()) if (e.getValue() > bd || e.getValue() == bd && bigD != null && e.getKey().compareTo(bigD) < 0) { bd = e.getValue(); bigD = e.getKey(); }
            JSONArray ms = new JSONArray();
            for (int m : months) ms.put(m);
            out.put("y", y).put("spins", spins).put("listens", listens).put("albums", top.size()).put("top", tops)
                    .put("months", ms).put("formats", new JSONObject(formats)).put("days", perDay.size()).put("fresh", newOnes.length());
            if (bestArtist != null) out.put("artist", bestArtist).put("artistN", ba);
            if (first != null) out.put("first", first).put("firstD", firstD);
            if (bigD != null) out.put("bigD", bigD).put("bigN", bd);
        } catch (Exception ignored) {}
        return out;
    }
}
