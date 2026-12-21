package com.growup.launcher;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.os.Bundle;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Play …" on Spotify from the desk: the words go to Spotify the way a voice assistant sends them,
 * and Spotify plays its best match. If Spotify is already running (playing or paused) it happens in
 * the background; otherwise Spotify has to open for a moment to start.
 */
final class Spotify {
    private Spotify() {}

    static final String PKG = "com.spotify.music";
    static final String[] KINDS = {"any", "song", "artist", "album", "list"};

    static boolean installed(Context c) {
        return c.getPackageManager().getLaunchIntentForPackage(PKG) != null;
    }

    private static Bundle extras(String q, String kind) {
        Bundle b = new Bundle();
        b.putString(SearchManager.QUERY, q);
        switch (kind) {
            case "song":
                b.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Media.ENTRY_CONTENT_TYPE);
                b.putString(MediaStore.EXTRA_MEDIA_TITLE, q);
                break;
            case "artist":
                b.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE);
                b.putString(MediaStore.EXTRA_MEDIA_ARTIST, q);
                break;
            case "album":
                b.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE);
                b.putString(MediaStore.EXTRA_MEDIA_ALBUM, q);
                break;
            case "list":
                b.putString(MediaStore.EXTRA_MEDIA_FOCUS, MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE);
                b.putString("android.intent.extra.playlist", q);
                break;
            default:
                b.putString(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
        }
        return b;
    }

    /** Spotify's own session, if it has one going (needs the launcher's notification access). */
    private static MediaController session(Context c) {
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : m.getActiveSessions(new ComponentName(c, NotifService.class)))
                if (PKG.equals(mc.getPackageName())) return mc;
        } catch (Exception ignored) {}
        return null;
    }

    /** Spotify's session, if it is running (for the launcher to check that something started). */
    static MediaController running(Context c) { return session(c); }

    /** What Spotify is on right now, to tell whether a request changed anything. */
    static String nowKey(MediaController mc) {
        try {
            String t = mc.getMetadata() == null ? "" : String.valueOf(mc.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_TITLE));
            int st = mc.getPlaybackState() == null ? 0 : mc.getPlaybackState().getState();
            return t + "|" + st;
        } catch (Exception e) {
            return "";
        }
    }

    /** Ask a running Spotify to play its best match, in the background. False if there's no session. */
    static boolean playQuiet(Context c, String q, String kind) {
        remember(c, q, kind);
        MediaController mc = session(c);
        if (mc == null) return false;
        try {
            mc.getTransportControls().playFromSearch(q, extras(q, kind));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Ask Spotify, the way a voice assistant does, to play its best match: Spotify comes up and plays. */
    static void playFromSearchApp(Context c, String q, String kind) {
        remember(c, q, kind);
        Intent j = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(PKG)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        j.putExtras(extras(q, kind));
        c.startActivity(j);
    }

    /** Open Spotify on its search results for the words: one tap on the top result plays it. */
    static void openSearch(Context c, String q, String kind) {
        remember(c, q, kind);
        String words = q;
        if (kind.equals("artist")) words = "artist:" + q;
        else if (kind.equals("album")) words = "album:" + q;
        else if (kind.equals("song")) words = "track:" + q;
        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("spotify:search:" + android.net.Uri.encode(words)))
                .setPackage(PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Exception e) {              // an old Spotify without the link: the assistant way
            Intent j = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(PKG)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            j.putExtras(extras(q, kind));
            c.startActivity(j);
        }
    }

    // ---------------------------------------------------------------- what you played from here
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("spotify", Context.MODE_PRIVATE); }

    /** {query, kind}, newest first. */
    static List<String[]> recent(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++)
                out.add(new String[]{a.getJSONObject(i).getString("q"), a.getJSONObject(i).optString("k", "any")});
        } catch (Exception ignored) {}
        return out;
    }

    private static void remember(Context c, String q, String kind) {
        List<String[]> old = recent(c);
        JSONArray a = new JSONArray();
        try {
            a.put(new JSONObject().put("q", q).put("k", kind));
            for (String[] r : old) {
                if (r[0].toLowerCase(Locale.US).equals(q.toLowerCase(Locale.US)) && r[1].equals(kind)) continue;
                if (a.length() >= 10) break;
                a.put(new JSONObject().put("q", r[0]).put("k", r[1]));
            }
        } catch (Exception ignored) {}
        p(c).edit().putString("recent", a.toString()).apply();
    }

    static void forget(Context c, String q, String kind) {
        JSONArray a = new JSONArray();
        try {
            for (String[] r : recent(c)) if (!(r[0].equals(q) && r[1].equals(kind))) a.put(new JSONObject().put("q", r[0]).put("k", r[1]));
        } catch (Exception ignored) {}
        p(c).edit().putString("recent", a.toString()).apply();
    }

    static String kindLabel(String k) { return k.equals("list") ? "playlist" : k.equals("any") ? "" : k; }
}
