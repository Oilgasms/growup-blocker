package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.session.MediaController;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The week's mixtape: every song you play (Spotify etc., not podcasts) is noted, with a small copy of
 * its cover; on Sunday the week's top 10 are printed as a cassette insert. All kept on the phone.
 * A song counts again only once its length has gone by since it last counted (so pausing doesn't).
 * With the relay link set, the week's list also goes to your relay script once a day (see share).
 */
final class Mixtape {
    private Mixtape() {}

    static final long DAY = 86400_000L;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("mixtape", Context.MODE_PRIVATE);
    }

    static final class Track {
        String title, artist, pkg, key;
        int plays;
        long last;
    }

    static String key(String title, String artist) {
        return (title + "|" + artist).toLowerCase(java.util.Locale.US).trim();
    }

    /** Music paused or stopped (playing false) or going again (true): kept as "stop\tstart" lines, start 0 while
     *  still stopped, so a song only counts the time it really played. Five weeks kept. */
    static synchronized void playing(Context c, boolean on) {
        SharedPreferences p = prefs(c);
        String all = p.getString("pauses", "");
        boolean open = all.endsWith("\t0\n");
        long now = System.currentTimeMillis();
        if (on == !open) return;                                         // nothing changed
        if (!on) all += now + "\t0\n";
        else all = all.substring(0, all.length() - 2) + now + "\n";
        StringBuilder keep = new StringBuilder();
        for (String line : all.split("\n")) {
            int tab = line.indexOf('\t');
            try { if (tab > 0 && now - Long.parseLong(line.substring(0, tab)) < 35 * DAY) keep.append(line).append('\n'); } catch (NumberFormatException ignored) {}
        }
        p.edit().putString("pauses", keep.toString()).apply();
    }

    /** How long the music really played between a and b: less the pauses. */
    static long played(Context c, long a, long b) {
        long out = b - a;
        long now = System.currentTimeMillis();
        for (String line : prefs(c).getString("pauses", "").split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 2) continue;
            try {
                long st = Long.parseLong(f[0]), go = Long.parseLong(f[1]);
                if (go == 0) go = now;
                out -= Math.max(0, Math.min(b, go) - Math.max(a, st));
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    /** Note the song playing now, if it's a new play. Safe to call often, from any thread. */
    static synchronized void seen(Context c, MediaController mc) {
        if (mc == null || !Media.isPlaying(mc) || Media.isPodcast(mc)) return;
        playing(c, true);
        String t = Media.title(mc), a = Media.subtitle(mc);
        if (t.isEmpty()) return;
        String k = key(t, a);
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        long dur = Math.max(90_000L, NowPlaying.duration(mc));
        if (k.equals(p.getString("last", "")) && now - p.getLong("lastAt", 0) < dur) return;

        StringBuilder log = new StringBuilder();
        for (String line : p.getString("log", "").split("\n")) {          // keep five weeks
            if (line.isEmpty()) continue;
            int tab = line.indexOf('\t');
            try {
                if (tab > 0 && now - Long.parseLong(line.substring(0, tab)) < 35 * DAY) log.append(line).append('\n');
            } catch (NumberFormatException ignored) {}
        }
        String album = "";                                               // the album too, so the diary can tell a whole record
        long tracks = 0;                                                 // and how many songs it has, if the app says
        try {
            android.media.MediaMetadata md = mc.getMetadata();
            if (md != null && md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) != null) album = md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM);
            if (md != null) tracks = md.getLong(android.media.MediaMetadata.METADATA_KEY_NUM_TRACKS);
        } catch (Exception ignored) {}
        log.append(now).append('\t').append(mc.getPackageName()).append('\t')
                .append(clean(t)).append('\t').append(clean(a)).append('\t').append(clean(album))
                .append('\t').append(NowPlaying.duration(mc)).append('\t').append(tracks).append('\n');
        p.edit().putString("log", log.toString()).putString("last", k).putLong("lastAt", now).apply();

        File f = coverFile(c, k);
        if (!f.exists()) {
            Bitmap b = NowPlaying.cover(mc);
            if (b != null) {
                try {
                    f.getParentFile().mkdirs();
                    Bitmap s = Bitmap.createScaledBitmap(b, 120, Math.max(1, Math.round(120f * b.getHeight() / b.getWidth())), true);
                    FileOutputStream o = new FileOutputStream(f);
                    s.compress(Bitmap.CompressFormat.PNG, 100, o);
                    o.close();
                } catch (Exception ignored) {}
            }
        }
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').trim();
    }

    static File coverFile(Context c, String key) {
        return new File(new File(c.getFilesDir(), "mixtape"), Integer.toHexString(key.hashCode()) + ".png");
    }

    static Bitmap cover(Context c, Track t) {
        File f = coverFile(c, t.key);
        return f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
    }

    /** Start of the week the mixtape covers: the Sunday just gone (on Sunday or Monday), else this past Sunday. */
    static long weekStart(long now) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(now);
        k.set(Calendar.HOUR_OF_DAY, 0);
        k.set(Calendar.MINUTE, 0);
        k.set(Calendar.SECOND, 0);
        k.set(Calendar.MILLISECOND, 0);
        int back = (k.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY + 7) % 7;   // days since Sunday
        k.add(Calendar.DAY_OF_MONTH, -back - 7);                               // the full week before it
        return k.getTimeInMillis();
    }

    /** Is it mixtape day? (Sunday, and it stays up through Monday.) */
    static boolean showing(long now) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(now);
        int dow = k.get(Calendar.DAY_OF_WEEK);
        return dow == Calendar.SUNDAY || dow == Calendar.MONDAY;
    }

    /** The most-played songs between from and to, most plays first (ties: played most lately). */
    static List<Track> top(Context c, long from, long to, int n) {
        Map<String, Track> m = new LinkedHashMap<String, Track>();
        for (String line : prefs(c).getString("log", "").split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 4) continue;
            long at;
            try { at = Long.parseLong(f[0]); } catch (NumberFormatException e) { continue; }
            if (at < from || at >= to) continue;
            String k = key(f[2], f[3]);
            Track t = m.get(k);
            if (t == null) {
                t = new Track();
                t.key = k;
                t.title = f[2];
                t.artist = f[3];
                m.put(k, t);
            }
            t.pkg = f[1];
            t.plays++;
            t.last = Math.max(t.last, at);
        }
        List<Track> out = new ArrayList<Track>(m.values());
        Collections.sort(out, new Comparator<Track>() {
            public int compare(Track a, Track b) {
                return a.plays != b.plays ? b.plays - a.plays : Long.compare(b.last, a.last);
            }
        });
        return out.size() > n ? new ArrayList<Track>(out.subList(0, n)) : out;
    }

    static int plays(Context c, long from, long to) {
        int n = 0;
        for (String line : prefs(c).getString("log", "").split("\n")) {
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            try {
                long at = Long.parseLong(line.substring(0, tab));
                if (at >= from && at < to) n++;
            } catch (NumberFormatException ignored) {}
        }
        return n;
    }

    /**
     * Send the mixtape to your relay script (if the relay link is set), at most once a day: last week's
     * top 10 and this week's so far, with small covers. The relay keeps the last few weeks and hands them,
     * read-only, to the Yukon town's Slow Pour (with its own key, not the relay link). Runs off the UI thread.
     */
    static void share(final Context c) {
        final String u = Relay.url(c);
        if (u == null || !Sections.on(c, "mixtape")) return;
        final long now = System.currentTimeMillis();
        final String today = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(now));
        if (today.equals(prefs(c).getString("sharedDay", ""))) return;
        prefs(c).edit().putString("sharedDay", today).apply();
        new Thread(new Runnable() {
            public void run() {
                try {
                    long thisWeek = weekStart(now) + 7 * DAY;                     // the Sunday just gone (or this one)
                    org.json.JSONArray weeks = new org.json.JSONArray();
                    weeks.put(weekJson(c, thisWeek - 7 * DAY, thisWeek, false));
                    weeks.put(weekJson(c, thisWeek, now, true));
                    boolean any = false;                                          // a phone with no songs (a side phone) never blanks the town's
                    for (int i = 0; i < weeks.length(); i++) if (weeks.getJSONObject(i).optJSONArray("tracks") != null && weeks.getJSONObject(i).optJSONArray("tracks").length() > 0) any = true;
                    if (!any) return;
                    String base = u.substring(0, u.indexOf('?'));
                    String r = Relay.post(base, new org.json.JSONObject().put("v", "mixtape").put("t", Relay.param(u, "t"))
                            .put("at", now).put("weeks", weeks).toString(), 30_000);
                    if (!new org.json.JSONObject(r).optBoolean("ok")) throw new Exception("relay said no");   // e.g. an old relay link
                } catch (Exception e) {
                    prefs(c).edit().putString("sharedDay", "").apply();            // try again next time
                }
            }
        }, "mixtape-share").start();
    }

    private static org.json.JSONObject weekJson(Context c, long from, long to, boolean soFar) throws org.json.JSONException {
        org.json.JSONArray ts = new org.json.JSONArray();
        for (Track t : top(c, from, to, 10)) {
            org.json.JSONObject o = new org.json.JSONObject().put("title", t.title).put("artist", t.artist).put("plays", t.plays).put("last", t.last);
            String cv = smallCover(c, t);
            if (cv != null) o.put("cover", cv);
            ts.put(o);
        }
        return new org.json.JSONObject().put("from", new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(from)))
                .put("soFar", soFar).put("plays", plays(c, from, to)).put("tracks", ts);
    }

    /** The saved cover, 64 px square-ish, as a base64 JPEG (a few KB), or null. */
    private static String smallCover(Context c, Track t) {
        Bitmap b = cover(c, t);
        if (b == null) return null;
        try {
            Bitmap s = Bitmap.createScaledBitmap(b, 64, Math.max(1, Math.round(64f * b.getHeight() / b.getWidth())), true);
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            s.compress(Bitmap.CompressFormat.JPEG, 72, o);
            return android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Exception e) { return null; }
    }

    /** Week number of the year, for the insert's spine. */
    static int week(long at) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(at);
        return k.get(Calendar.WEEK_OF_YEAR);
    }
}
