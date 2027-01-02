package com.growup.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Follows AntennaPod in the background (from the notification listener, which is always running), so a podcast
 * heard with the screen off still counts: it remembers how far each episode got, and when one gives way to the
 * next or stops, that furthest point is what decides whether you heard 70% of it. Only reacts when AntennaPod
 * says something changed: no polling.
 */
final class PodWatch {
    private PodWatch() {}

    private static final String PKG = "de.danoeh.antennapod";
    private static MediaController watched;
    private static Context app;
    private static String t, show;                 // the episode being followed
    private static long best, dur;                 // the furthest it got, its length
    private static long pos, at;                   // the last report: position, and when (elapsedRealtime)
    private static float speed = 1f;
    private static boolean playing;

    private static final MediaController.Callback CB = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState s) { update(); }
        @Override public void onMetadataChanged(MediaMetadata m) { update(); }
        @Override public void onSessionDestroyed() { finish(); unwatch(); }
    };

    /** Picks up AntennaPod's session if it has one now (called when notifications change, which media does). */
    static synchronized void sync(Context c) {
        app = c.getApplicationContext();
        MediaController mc = null;
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m != null) for (MediaController x : m.getActiveSessions(new ComponentName(c, NotifService.class)))
                if (PKG.equals(x.getPackageName())) { mc = x; break; }
        } catch (Exception e) { return; }                   // notification access is off
        if (mc == null) return;
        if (watched != null && watched.getSessionToken().equals(mc.getSessionToken())) return;
        unwatch();
        watched = mc;
        try { mc.registerCallback(CB, new Handler(Looper.getMainLooper())); } catch (Exception e) { watched = null; return; }
        update();
    }

    private static synchronized void unwatch() {
        if (watched != null) try { watched.unregisterCallback(CB); } catch (Exception ignored) {}
        watched = null;
    }

    /** Where it is by now, going by the last report. */
    private static long estimate() {
        long e = pos;
        if (playing && at > 0) e += (long) ((SystemClock.elapsedRealtime() - at) * speed);
        return dur > 0 ? Math.min(e, dur) : e;
    }

    /** The episode being followed is done with (another came on, it stopped, or AntennaPod closed). */
    private static synchronized void finish() {
        if (t == null || app == null) return;
        best = Math.max(best, estimate());
        PodRecent.lastHeard(app, t, show, best, dur);
    }

    private static synchronized void update() {
        MediaController mc = watched;
        if (mc == null || app == null) return;
        try {
            MediaMetadata md = mc.getMetadata();
            PlaybackState st = mc.getPlaybackState();
            String nt = Media.title(mc), ns = Media.subtitle(mc);
            if (t != null && (!t.equals(nt) || !show.equals(ns))) { finish(); t = null; }   // a new episode came on
            if (t != null) best = Math.max(best, estimate());                               // before the new report
            if (st != null && (st.getState() == PlaybackState.STATE_STOPPED || st.getState() == PlaybackState.STATE_NONE)) {
                finish();                                         // played out (the place may be reset to 0 after)
                t = null;
                playing = false;
                return;
            }
            if (nt.isEmpty() || st == null) return;
            if (t == null) { t = nt; show = ns; best = PodRecent.posOf(app, nt, ns); }   // picks up where it had got to (the phone may have restarted)
            long d = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            if (d > 0) dur = d;
            pos = st.getPosition();
            at = st.getLastPositionUpdateTime();
            speed = st.getPlaybackSpeed() > 0 ? st.getPlaybackSpeed() : 1f;
            playing = st.getState() == PlaybackState.STATE_PLAYING;
            best = Math.max(best, pos);
            if (!playing) PodRecent.heard(app, mc);              // paused: note the place (and count it if it's 70%)
            PodRecent.lastHeard(app, t, show, best, dur);        // every report: the furthest yet is kept, and counted at 70%
        } catch (Exception ignored) {}
    }
}
