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

    /** Note the song playing now, if it's a new play. Safe to call often, from any thread. */
    static synchronized void seen(Context c, MediaController mc) {
        if (mc == null || !Media.isPlaying(mc) || Media.isPodcast(mc)) return;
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
        log.append(now).append('\t').append(mc.getPackageName()).append('\t')
                .append(clean(t)).append('\t').append(clean(a)).append('\n');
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

    /** Week number of the year, for the insert's spine. */
    static int week(long at) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(at);
        return k.get(Calendar.WEEK_OF_YEAR);
    }
}
