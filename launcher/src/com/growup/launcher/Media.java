package com.growup.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;

import java.util.List;

/**
 * What Spotify / AntennaPod is playing, and play/pause/skip, without opening the app (or unlocking).
 * Uses the same Notification access the "*" dots already need. Only the apps in Config.MEDIA_APPS.
 */
final class Media {
    private Media() {}

    private static final long PAUSED_SHOWN_MS = 30 * 60 * 1000;   // a paused track stays up this long

    /** The playing session from one of Config.MEDIA_APPS, else one paused in the last 30 min, else null. */
    static MediaController current(Context c) {
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m == null) return null;
            List<MediaController> list = m.getActiveSessions(new ComponentName(c, NotifService.class));
            MediaController paused = null;
            for (MediaController mc : list) {
                if (label(mc.getPackageName()) == null) continue;
                if (isPlaying(mc)) return mc;
                if (paused == null && mc.getMetadata() != null && recentlyPaused(mc)) paused = mc;
            }
            return paused;
        } catch (Exception e) {            // Notification access off, or the service isn't bound yet
            return null;
        }
    }

    private static boolean recentlyPaused(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        if (s == null || s.getState() != PlaybackState.STATE_PAUSED) return false;
        long at = s.getLastPositionUpdateTime();
        return at <= 0 || SystemClock.elapsedRealtime() - at < PAUSED_SHOWN_MS;
    }

    /** "spotify" / "podcast" for the apps we show, null for anything else. */
    static String label(String pkg) {
        for (Config.HomeApp a : Config.MEDIA_APPS) if (a.target.equals(pkg)) return a.label;
        return null;
    }

    static boolean isPodcast(MediaController mc) {
        return "de.danoeh.antennapod".equals(mc.getPackageName());
    }

    static boolean isPlaying(MediaController mc) {
        PlaybackState s = mc.getPlaybackState();
        return s != null && (s.getState() == PlaybackState.STATE_PLAYING
                || s.getState() == PlaybackState.STATE_BUFFERING);
    }

    static String title(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        if (md == null) return "";
        String t = md.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null) t = md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t == null ? "" : t;
    }

    static String subtitle(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        if (md == null) return "";
        String[] keys = {MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ALBUM};
        for (String k : keys) {
            String s = md.getString(k);
            if (s != null && !s.trim().isEmpty()) return s;
        }
        return "";
    }
}
