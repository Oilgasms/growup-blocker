package com.growup.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AntennaPod's queue and new episodes, read the way a car dashboard reads them (its media browser),
 * so the launcher can list them and start one without AntennaPod's own screen.
 */
final class Podcasts {
    static final String PKG = "de.danoeh.antennapod";

    interface Done {
        void loaded(List<MediaBrowser.MediaItem> queue, List<MediaBrowser.MediaItem> fresh);
        void failed(String why);
    }

    private final Context c;
    private MediaBrowser mb;
    private MediaController ctl;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean finished;

    Podcasts(Context c) { this.c = c.getApplicationContext(); }

    static boolean installed(Context c) {
        return c.getPackageManager().getLaunchIntentForPackage(PKG) != null;
    }

    private ComponentName service() {
        Intent i = new Intent("android.media.browse.MediaBrowserService").setPackage(PKG);
        List<ResolveInfo> l = c.getPackageManager().queryIntentServices(i, 0);
        if (l == null || l.isEmpty()) return null;
        return new ComponentName(PKG, l.get(0).serviceInfo.name);
    }

    /** Connect, then read the queue and the new episodes. Calls back on the main thread, once. */
    void load(final Done done) {
        ComponentName cn = service();
        if (cn == null) { done.failed("AntennaPod isn't installed"); return; }
        h.postDelayed(new Runnable() {
            public void run() { finish(done, null, null, "AntennaPod didn't answer"); }
        }, 8000);
        mb = new MediaBrowser(c, cn, new MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                try { ctl = new MediaController(c, mb.getSessionToken()); } catch (Exception ignored) {}
                final String root = mb.getRoot();
                mb.subscribe(root, new MediaBrowser.SubscriptionCallback() {
                    @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> kids) {
                        mb.unsubscribe(root);
                        String q = null, n = null;
                        for (MediaBrowser.MediaItem k : kids) {
                            String id = String.valueOf(k.getMediaId()).toLowerCase(Locale.US);
                            String t = String.valueOf(k.getDescription().getTitle()).toLowerCase(Locale.US);
                            if (q == null && (id.contains("queue") || t.contains("queue"))) q = k.getMediaId();
                            else if (n == null && (id.contains("new") || t.contains("new") || id.contains("inbox") || t.contains("inbox")))
                                n = k.getMediaId();
                        }
                        if (q == null) {                       // no folders: the items themselves are the queue
                            List<MediaBrowser.MediaItem> play = new ArrayList<>();
                            for (MediaBrowser.MediaItem k : kids) if (k.isPlayable()) play.add(k);
                            finish(done, play, new ArrayList<MediaBrowser.MediaItem>(), null);
                            return;
                        }
                        final String nid = n;
                        children(q, new Got() {
                            public void got(final List<MediaBrowser.MediaItem> queue) {
                                if (nid == null) { finish(done, queue, new ArrayList<MediaBrowser.MediaItem>(), null); return; }
                                children(nid, new Got() {
                                    public void got(List<MediaBrowser.MediaItem> fresh) { finish(done, queue, fresh, null); }
                                });
                            }
                        });
                    }

                    @Override public void onError(String parent) { finish(done, null, null, "AntennaPod didn't share its list"); }
                });
            }

            @Override public void onConnectionFailed() { finish(done, null, null, "AntennaPod didn't let the launcher in"); }

            @Override public void onConnectionSuspended() {}
        }, null);
        try { mb.connect(); } catch (Exception e) { finish(done, null, null, "AntennaPod didn't answer"); }
    }

    private interface Got { void got(List<MediaBrowser.MediaItem> items); }

    private void children(final String id, final Got g) {
        mb.subscribe(id, new MediaBrowser.SubscriptionCallback() {
            @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> kids) {
                mb.unsubscribe(id);
                List<MediaBrowser.MediaItem> out = new ArrayList<>();
                for (MediaBrowser.MediaItem k : kids) if (k.isPlayable()) out.add(k);
                g.got(out);
            }

            @Override public void onError(String parent) { g.got(new ArrayList<MediaBrowser.MediaItem>()); }
        });
    }

    private void finish(Done d, List<MediaBrowser.MediaItem> q, List<MediaBrowser.MediaItem> f, String why) {
        if (finished) return;
        finished = true;
        h.removeCallbacksAndMessages(null);
        if (why != null) d.failed(why);
        else d.loaded(q, f);
    }

    /** Start an episode in AntennaPod, without opening it. */
    boolean play(MediaBrowser.MediaItem item) {
        try {
            if (ctl == null) return false;
            ctl.getTransportControls().playFromMediaId(item.getMediaId(), null);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void close() {
        h.postDelayed(new Runnable() {                  // after the play command has gone through
            public void run() { try { if (mb != null) mb.disconnect(); } catch (Exception ignored) {} }
        }, 3000);
    }
}
