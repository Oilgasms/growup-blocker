package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Recent listening: the last episodes AntennaPod played, where you stopped in each, so a paused one is a press
 * away. Filled from AntennaPod's playing session as it changes; AntennaPod keeps its own place in each episode,
 * so resuming just asks it to play that episode again.
 * Fields: t episode, show, id AntennaPod's media id, pos ms, dur ms, at last heard, art cover uri.
 */
final class PodRecent {
    private PodRecent() {}

    private static final int KEEP = 12;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("pod_recent", Context.MODE_PRIVATE); }

    static JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static void put(Context c, JSONArray l) { prefs(c).edit().putString("list", l.toString()).apply(); }

    private static String key(String t, String show) { return (t + "|" + show).toLowerCase(java.util.Locale.ROOT); }

    /** Notes where the playing (or paused) episode is. */
    static synchronized void heard(Context c, MediaController mc) {
        try {
            MediaMetadata md = mc.getMetadata();
            PlaybackState st = mc.getPlaybackState();
            if (md == null || st == null) return;
            String t = Media.title(mc), show = Media.subtitle(mc);
            if (t.isEmpty()) return;
            long pos = st.getPosition();
            if (st.getState() == PlaybackState.STATE_PLAYING && st.getLastPositionUpdateTime() > 0)
                pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
            long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            String id = md.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
            String art = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
            if (art == null) art = md.getString(MediaMetadata.METADATA_KEY_ART_URI);
            if (art == null) art = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI);

            JSONArray l = all(c), out = new JSONArray();
            String k = key(t, show);
            JSONObject o = null;
            for (int i = 0; i < l.length(); i++) {
                JSONObject x = l.getJSONObject(i);
                if (k.equals(key(x.optString("t"), x.optString("show")))) o = x;
            }
            if (o == null) o = new JSONObject();
            o.put("t", t).put("show", show).put("at", System.currentTimeMillis());
            if (pos > 0) o.put("pos", pos);
            if (dur > 0) o.put("dur", dur);
            if (id != null && !id.isEmpty()) o.put("id", id);
            if (art != null && !art.isEmpty()) o.put("art", art);
            out.put(o);
            for (int i = 0; i < l.length() && out.length() < KEEP; i++) {
                JSONObject x = l.getJSONObject(i);
                if (!k.equals(key(x.optString("t"), x.optString("show")))) out.put(x);
            }
            put(c, out);
            Diary.keepPodArt(c, mc, t, show);
            counted(c, t, show, pos, dur);
        } catch (Exception ignored) {}
    }

    /** Heard enough to count (70%)? Then it's in the diary, once. No length known: it doesn't count. */
    static final double COUNTS = 0.70;

    static void counted(Context c, String t, String show, long pos, long dur) {
        if (dur > 0 && pos >= COUNTS * dur) Diary.heardPodcast(c, t, show);
    }

    /**
     * Where an episode got to, as it gives way to the next one (or stops): when it played to its end with the
     * screen off, this is the only place that sees it. Updates its place in the list and counts it if it's 70%.
     */
    static synchronized void lastHeard(Context c, String t, String show, long pos, long dur) {
        try {
            if (t == null || t.isEmpty()) return;
            if (show == null) show = "";
            JSONArray l = all(c);
            String k = key(t, show);
            boolean found = false;
            for (int i = 0; i < l.length(); i++) {
                JSONObject x = l.getJSONObject(i);
                if (!k.equals(key(x.optString("t"), x.optString("show")))) continue;
                if (pos > x.optLong("pos")) x.put("pos", pos);
                if (dur > 0) x.put("dur", dur);
                x.put("at", System.currentTimeMillis());
                found = true;
                break;
            }
            if (!found) {                                   // heard only with the screen off: on the list all the same
                JSONArray out = new JSONArray().put(new JSONObject().put("t", t).put("show", show).put("pos", pos)
                        .put("dur", dur).put("at", System.currentTimeMillis()));
                for (int i = 0; i < l.length() && out.length() < KEEP; i++) out.put(l.get(i));
                l = out;
            }
            put(c, l);
            counted(c, t, show, pos, dur);
        } catch (Exception ignored) {}
    }

    /**
     * A sweep for ones that slipped by (the phone was busy, or the player went quiet without saying so): anything
     * in the recent list heard to 70% goes in the diary on the day it was last heard. Cheap; run it often.
     */
    static void sweep(Context c) {
        JSONArray l = all(c);
        for (int i = 0; i < l.length(); i++) {
            JSONObject x = l.optJSONObject(i);
            if (x == null || x.optLong("dur") <= 0 || x.optLong("pos") < COUNTS * x.optLong("dur")) continue;
            Diary.heardPodcast(c, x.optString("t"), x.optString("show"), Checkin.dayOf(x.optLong("at", System.currentTimeMillis())));
        }
    }

    /** How far an episode got, as far as the list knows (0 if it isn't on it). */
    static long posOf(Context c, String t, String show) {
        JSONArray l = all(c);
        String k = key(t, show == null ? "" : show);
        for (int i = 0; i < l.length(); i++) {
            JSONObject x = l.optJSONObject(i);
            if (x != null && k.equals(key(x.optString("t"), x.optString("show")))) return x.optLong("pos");
        }
        return 0;
    }

    static void forget(Context c, String t, String show) {
        JSONArray l = all(c), out = new JSONArray();
        String k = key(t, show);
        for (int i = 0; i < l.length(); i++) {
            JSONObject x = l.optJSONObject(i);
            if (x != null && !k.equals(key(x.optString("t"), x.optString("show")))) out.put(x);
        }
        put(c, out);
    }

    /** Heard to (nearly) the end. */
    static boolean finished(JSONObject o) {
        long dur = o.optLong("dur"), pos = o.optLong("pos");
        return dur > 0 && pos >= dur - 60000;
    }

    /** "23 min left", "1 h 5 min left", "finished", or "" when there's no length. */
    static String left(JSONObject o) {
        if (finished(o)) return "finished";
        long dur = o.optLong("dur"), pos = o.optLong("pos");
        if (dur <= 0) return pos > 0 ? "at " + clock(pos) : "";
        long min = Math.max(1, (dur - pos) / 60000);
        return (min >= 60 ? min / 60 + " h " + (min % 60) + " min" : min + " min") + " left";
    }

    static String clock(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** ▰▰▰▱▱▱▱▱▱▱ */
    static String bar(JSONObject o, int cells) {
        long dur = o.optLong("dur"), pos = o.optLong("pos");
        int full = dur <= 0 ? 0 : (int) Math.round((double) cells * Math.min(pos, dur) / dur);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cells; i++) b.append(i < full ? '▰' : '▱');
        return b.toString();
    }

    /** The cover, as AntennaPod's items carry it, for Podcasts.cover. */
    static android.media.MediaDescription description(JSONObject o) {
        android.media.MediaDescription.Builder b = new android.media.MediaDescription.Builder()
                .setMediaId(o.optString("id", o.optString("t"))).setTitle(o.optString("t")).setSubtitle(o.optString("show"));
        if (!o.optString("art").isEmpty()) b.setIconUri(android.net.Uri.parse(o.optString("art")));
        return b.build();
    }
}
