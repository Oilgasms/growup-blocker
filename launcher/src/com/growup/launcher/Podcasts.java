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
            ctl.getTransportControls().playFromMediaId(item.getMediaId(), new android.os.Bundle());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- for the full podcast screen
    interface Ready { void ready(); void failed(String why); }
    interface Items { void got(List<MediaBrowser.MediaItem> items); }

    /** Which AntennaPod: the released one (3.x, PlaybackService) names its lists by their English
     *  labels and has its own button names; the newer one (Media3) uses ids like "queue". */
    private boolean oldService;
    private boolean browsing;
    private final java.util.Map<String, String> ids = new java.util.HashMap<>();
    private int attempt;

    /** Connect and stay connected (until close). Calls back once, on the main thread. If AntennaPod won't
     *  open its library, it tries again after waking it, then settles for what's playing (ready, not browsing). */
    void connect(final Ready r) {
        final ComponentName cn = service();
        if (cn == null) { r.failed("AntennaPod isn't installed"); return; }
        oldService = !cn.getClassName().contains("Media3");
        attempt = 0;
        tryConnect(cn, r, new boolean[]{false});
    }

    private void tryConnect(final ComponentName cn, final Ready r, final boolean[] said) {
        final int n = ++attempt;
        final MediaBrowser[] mine = new MediaBrowser[1];
        h.postDelayed(new Runnable() {
            public void run() {
                if (said[0] || n != attempt) return;
                try { mine[0].disconnect(); } catch (Exception ignored) {}
                if (n == 1) {                                  // asleep: wake its service, then ask again
                    try { c.startService(new Intent().setComponent(cn)); } catch (Exception ignored) {}
                    h.postDelayed(new Runnable() { public void run() { tryConnect(cn, r, said); } }, 800);
                } else {
                    settle(r, said, "AntennaPod didn't answer");
                }
            }
        }, n == 1 ? 10000 : 15000);
        mb = new MediaBrowser(c, cn, new MediaBrowser.ConnectionCallback() {
            @Override public void onConnected() {
                if (said[0] || n != attempt) return;
                try { ctl = new MediaController(c, mb.getSessionToken()); } catch (Exception ignored) {}
                readRoot(new Runnable() {
                    public void run() {
                        if (said[0]) return;
                        said[0] = true;
                        browsing = true;
                        h.removeCallbacksAndMessages(null);
                        r.ready();
                    }
                });
            }
            @Override public void onConnectionFailed() {
                if (said[0] || n != attempt) return;
                h.removeCallbacksAndMessages(null);
                settle(r, said, "AntennaPod didn't let the launcher in");
            }
            @Override public void onConnectionSuspended() {}
        }, null);
        mine[0] = mb;
        try { mb.connect(); } catch (Exception e) { h.removeCallbacksAndMessages(null); settle(r, said, "AntennaPod didn't answer"); }
    }

    /** Can't browse: use AntennaPod's playing session if it has one, so the player still works. */
    private void settle(Ready r, boolean[] said, String why) {
        if (said[0]) return;
        said[0] = true;
        browsing = false;
        try {
            android.media.session.MediaSessionManager m =
                    (android.media.session.MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            for (MediaController mc : m.getActiveSessions(new ComponentName(c, NotifService.class)))
                if (PKG.equals(mc.getPackageName())) { ctl = mc; r.ready(); return; }
        } catch (Exception ignored) {}
        r.failed(why);
    }

    /** Learn the names of AntennaPod's lists from its top level. */
    private void readRoot(final Runnable then) {
        final String root = mb.getRoot();
        try {
            mb.subscribe(root, new MediaBrowser.SubscriptionCallback() {
                @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> kids) {
                    try { mb.unsubscribe(root); } catch (Exception ignored) {}
                    for (MediaBrowser.MediaItem k : kids) {
                        String id = String.valueOf(k.getMediaId());
                        String key = (id + " " + k.getDescription().getTitle()).toLowerCase(Locale.US);
                        if (key.contains("queue")) ids.put("queue", id);
                        else if (key.contains("download")) ids.put("downloads", id);
                        else if (key.contains("subscri")) ids.put("subscriptions", id);
                        else if (key.contains("continue") || key.contains("current")) ids.put("continue_listening", id);
                        else if (key.contains("episode")) ids.put("episodes", id);
                    }
                    then.run();
                }
                @Override public void onError(String parent) { then.run(); }
            });
        } catch (Exception e) {
            then.run();
        }
    }

    /** Still connected to AntennaPod's library (or its playing session). */
    boolean alive() { return (mb != null && mb.isConnected()) || (!browsing && ctl != null); }

    // ---------------------------------------------------------------- the launcher's own line to AntennaPod
    /**
     * The launcher keeps one connection open while it runs: it keeps AntennaPod's service awake (so the
     * podcast screen and LISTEN don't find it asleep) and feeds LISTEN's newest episodes.
     */
    private static Podcasts shared;
    private static boolean sharedReady, sharedAsking;
    private static String sharedWhy;

    static Podcasts shared() { return sharedReady ? shared : null; }
    static String sharedWhy() { return sharedAsking ? null : sharedWhy; }

    /** Connect (again) if not connected; then runs done on the main thread. */
    static void keep(Context c, final Runnable done) {
        if (!installed(c) || sharedAsking) return;
        if (shared != null && sharedReady && shared.alive()) return;
        if (shared != null) shared.disconnect();
        sharedAsking = true;
        sharedReady = false;
        shared = new Podcasts(c);
        shared.connect(new Ready() {
            public void ready() { sharedAsking = false; sharedReady = true; sharedWhy = null; if (done != null) done.run(); }
            public void failed(String why) { sharedAsking = false; sharedReady = false; sharedWhy = why; if (done != null) done.run(); }
        });
    }

    /** A cover printed like the roll, into iv (small, cached). */
    private static final android.util.LruCache<String, android.graphics.Bitmap> COVERS = new android.util.LruCache<>(40);
    private static final java.util.concurrent.ExecutorService WORK = java.util.concurrent.Executors.newSingleThreadExecutor();

    static void cover(final Context c, final android.widget.ImageView iv, android.media.MediaDescription ds, final int cells) {
        final android.net.Uri u = ds.getIconUri();
        final android.graphics.Bitmap icon = ds.getIconBitmap();
        final String key = (u != null ? u.toString() : String.valueOf(ds.getMediaId())) + "@" + cells;
        android.graphics.Bitmap have = COVERS.get(key);
        if (have != null) { iv.setImageBitmap(have); return; }
        iv.setImageBitmap(NowPlaying.blank(cells, 3));
        if (u == null && icon == null) return;
        final boolean colour = Sections.on(c, "rollcolour");
        final Handler main = new Handler(Looper.getMainLooper());
        WORK.execute(new Runnable() {
            public void run() {
                try {
                    android.graphics.Bitmap src = icon;
                    if (src == null) {
                        String s = u.toString();
                        if (s.startsWith("http")) {
                            java.io.File dir = new java.io.File(c.getCacheDir(), "podcovers");
                            dir.mkdirs();
                            java.io.File f = new java.io.File(dir, Integer.toHexString(s.hashCode()) + ".img");
                            if (!f.exists()) {
                                byte[] b = Films.bytes(s);
                                java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                                o.write(b);
                                o.close();
                            }
                            android.graphics.BitmapFactory.Options op = new android.graphics.BitmapFactory.Options();
                            op.inSampleSize = 4;
                            src = android.graphics.BitmapFactory.decodeFile(f.getPath(), op);
                        } else {
                            java.io.InputStream in = c.getContentResolver().openInputStream(u);
                            if (in != null) try { src = android.graphics.BitmapFactory.decodeStream(in); } finally { in.close(); }
                        }
                    }
                    if (src == null) return;
                    final android.graphics.Bitmap out = colour ? Roll.autochrome(src, cells, 3) : NowPlaying.print(src, null, cells, 3, 0.6f, 0.9f);
                    COVERS.put(key, out);
                    main.post(new Runnable() { public void run() { iv.setImageBitmap(out); } });
                } catch (Exception ignored) {}
            }
        });
    }

    /** False when only the playing episode is reachable (AntennaPod wouldn't open its library). */
    boolean browsing() { return browsing; }

    MediaController controller() { return ctl; }

    /** Everything in a folder: "queue", "episodes", "downloads", "subscriptions", "continue_listening", or a podcast. */
    void list(String key, final Items g) {
        final String id = ids.containsKey(key) ? ids.get(key) : key;
        if (!browsing || mb == null || !mb.isConnected()) { g.got(new ArrayList<MediaBrowser.MediaItem>()); return; }
        try {
            mb.subscribe(id, new MediaBrowser.SubscriptionCallback() {
                @Override public void onChildrenLoaded(String parent, List<MediaBrowser.MediaItem> kids) {
                    try { mb.unsubscribe(id); } catch (Exception ignored) {}
                    g.got(new ArrayList<>(kids));
                }
                @Override public void onError(String parent) { g.got(new ArrayList<MediaBrowser.MediaItem>()); }
            });
        } catch (Exception e) {
            g.got(new ArrayList<MediaBrowser.MediaItem>());
        }
    }

    /** Play one episode by AntennaPod's own id (it starts from where you stopped). */
    void playId(String id) {
        try { if (ctl != null) ctl.getTransportControls().playFromMediaId(id, new android.os.Bundle()); } catch (Exception ignored) {}
    }

    /** Play AntennaPod's best match for what was typed (its own search, across every episode). */
    void playSearch(String q) {
        try { if (ctl != null) ctl.getTransportControls().playFromSearch(q, new android.os.Bundle()); } catch (Exception ignored) {}
    }

    /** AntennaPod's own buttons: "rewind", "fast_forward", "next_chapter", "skip_episode",
     *  "set_sleep_timer", "disable_sleep_timer", "extend_sleep_timer" (value: ms). */
    boolean oldService() { return oldService; }

    void command(String action, long value) {
        try {
            android.os.Bundle b = new android.os.Bundle();
            if (value != 0) b.putLong("value", value);
            if (oldService) {                           // the released AntennaPod's names for the same buttons
                String o = null;
                switch (action) {
                    case "rewind": o = "rewind"; break;
                    case "fast_forward": o = "fastForward"; break;
                    case "next_chapter": o = "next_chapter"; break;
                    case "playback_speed": o = "changePlaybackSpeed"; break;
                    case "set_sleep_timer": case "disable_sleep_timer": o = "toggleSleepTimer"; break;
                    case "skip_episode": if (ctl != null) ctl.getTransportControls().skipToNext(); return;
                }
                if (o == null) return;
                action = "action.de.danoeh.antennapod.core.service." + o;
            }
            if (ctl != null) ctl.getTransportControls().sendCustomAction(action, b);
        } catch (Exception ignored) {}
    }

    void disconnect() {
        h.removeCallbacksAndMessages(null);
        try { if (mb != null) mb.disconnect(); } catch (Exception ignored) {}
    }

    void close() {
        h.postDelayed(new Runnable() {                  // after the play command has gone through
            public void run() { try { if (mb != null) mb.disconnect(); } catch (Exception ignored) {} }
        }, 3000);
    }
}
