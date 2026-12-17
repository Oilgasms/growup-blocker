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

    /** Play it. True if it went to Spotify in the background; false if Spotify had to open. */
    static boolean play(Context c, String q, String kind) {
        remember(c, q, kind);
        Bundle ex = extras(q, kind);
        MediaController mc = session(c);
        if (mc != null) {
            try {
                mc.getTransportControls().playFromSearch(q, ex);
                return true;
            } catch (Exception ignored) {}
        }
        Intent i = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(PKG)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        i.putExtras(ex);
        c.startActivity(i);
        return false;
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
                if (a.length() >= 8) break;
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
