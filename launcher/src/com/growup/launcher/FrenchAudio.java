package com.growup.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Plays one French podcast episode straight from the web, with the screen off; remembers where each
 * episode was left, and every second it plays counts toward the French hours.
 */
public class FrenchAudio extends Service {
    private static final String CH = "french";
    private static final int ID = 7716;
    static final float[] SPEEDS = {0.8f, 0.9f, 1f, 1.15f};

    // what the French page shows
    static volatile String title = "", show = "", url = "", key = "";
    static volatile String state = "";          // "", loading, playing, paused, offline
    static volatile int pos, dur;
    static volatile float speed = 1f;

    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private PowerManager.WakeLock lock;
    private AudioManager am;
    private AudioFocusRequest focus;
    private boolean lostFocus;
    private int gen, unsaved;
    private String playingKey;

    static boolean active() { return !state.isEmpty(); }
    static boolean playing() { return "playing".equals(state); }

    static int savedAt(Context c, String k) { return FrenchActivity.prefs(c).getInt("pos_" + k, 0); }

    static void play(Context c, FrenchShows.Ep e) {
        title = e.title;
        show = e.show;
        url = e.url;
        key = e.key();
        state = "loading";
        pos = savedAt(c, key);
        dur = 0;
        Intent i = new Intent(c, FrenchAudio.class).setAction("play");
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void command(Context c, String action) {
        if (!active()) return;
        try { c.startService(new Intent(c, FrenchAudio.class).setAction(action)); }
        catch (IllegalStateException e) { state = ""; }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (a == null) { stopSelf(); return START_NOT_STICKY; }
        switch (a) {
            case "play":
                up();
                if (lock == null) {
                    lock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "growup:french");
                    lock.setReferenceCounted(false);
                }
                lock.acquire(3 * 3600_000L);
                askFocus();
                begin();
                break;
            case "toggle":
                if ("loading".equals(state)) break;                          // still loading: it starts by itself
                if (mp != null && mp.isPlaying()) pause(); else resume();
                break;
            case "back": seek(-15000); break;
            case "back5": seek(-5000); break;                               // once more: for shadowing a line
            case "mark":
                if (mp != null) try { pos = mp.getCurrentPosition(); } catch (Exception ignored) {}
                mark(this);
                break;
            case "ahead": seek(30000); break;
            case "speed": nextSpeed(); break;
            case "stop": finish(); break;
        }
        return START_NOT_STICKY;
    }

    private void up() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "French listening", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Notification n = note();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(ID, n);
    }

    private Notification note() {
        PendingIntent toggle = PendingIntent.getService(this, 21, new Intent(this, FrenchAudio.class).setAction("toggle"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 22, new Intent(this, FrenchAudio.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 23, new Intent(this, FrenchActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        boolean paused = !"playing".equals(state);
        return b.setSmallIcon(paused ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(show + ("offline".equals(state) ? " · couldn't load" : "loading".equals(state) ? " · loading…" : ""))
                .setContentIntent(open)
                .setOngoing(!paused)
                .addAction(new Notification.Action.Builder(null, paused ? "Play" : "Pause", toggle).build())
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .build();
    }

    private void refreshNote() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(ID, note());
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    private void askFocus() {
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && focus != null) am.abandonAudioFocusRequest(focus);
        AudioManager.OnAudioFocusChangeListener l = change -> h.post(() -> {
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                if (mp != null && mp.isPlaying()) { pause(); lostFocus = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT; }
            } else if (change == AudioManager.AUDIOFOCUS_GAIN && lostFocus) {
                lostFocus = false;
                resume();
            }
        });
        if (Build.VERSION.SDK_INT >= 26) {
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs()).setOnAudioFocusChangeListener(l).build();
            am.requestAudioFocus(focus);
        } else am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    /** Streams the episode, from where it was left. */
    private void begin() {
        if (mp != null && playingKey != null) {                   // another episode: remember where this one was
            try { FrenchActivity.prefs(this).edit().putInt("pos_" + playingKey, mp.getCurrentPosition()).apply(); } catch (Exception ignored) {}
            if (unsaved > 0) FrenchActivity.addSeconds(this, "s_listen", unsaved);
            unsaved = 0;
        }
        release();
        playingKey = key;
        final int g = ++gen;
        state = "loading";
        refreshNote();
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(attrs());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            if (FrenchShows.isSaved(this, key)) {                              // saved on the phone: no signal needed
                java.io.File f = FrenchShows.saved(this, key);
                f.setLastModified(System.currentTimeMillis());
                mp.setDataSource(f.getPath());
            } else {
                mp.setDataSource(url.startsWith("http://") ? "https://" + url.substring(7) : url);
                FrenchShows.save(this, url, key);                             // on Wi-Fi: keep it for next time
            }
            mp.setOnPreparedListener(m -> {
                if (g != gen) return;
                dur = m.getDuration();
                int at = savedAt(this, key);
                if (at > 0 && at < dur - 20000) m.seekTo(Math.max(0, at - 3000));   // a few seconds back, to catch the thread
                m.start();
                applySpeed();
                state = "playing";
                refreshNote();
                tick(g);
            });
            mp.setOnCompletionListener(m -> {
                if (g != gen) return;
                FrenchActivity.prefs(this).edit().putInt("pos_" + key, 0).putBoolean("heard_" + key, true).apply();
                Diary.heardPodcast(this, title, show);                           // a French episode counts as a podcast too
                FrenchActivity.addSeconds(this, "s_listen", unsaved);
                unsaved = 0;
                pos = 0;
                key = "";
                finish();
            });
            mp.setOnErrorListener((m, what, extra) -> {
                if (g == gen) { state = "offline"; letSleep(); refreshNote(); }
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            state = "offline";
            letSleep();
            refreshNote();
        }
    }

    /** Nothing playing (couldn't load): no reason to keep the phone awake. */
    private void letSleep() { if (lock != null && lock.isHeld()) lock.release(); }

    private boolean ticking;

    private void tick(final int g) {
        ticking = true;
        h.postDelayed(() -> {
            if (g != gen || mp == null) return;
            try {
                pos = mp.getCurrentPosition();
                if (mp.isPlaying()) {
                    unsaved++;
                    if (unsaved >= 15) save();
                } else { ticking = false; return; }                        // paused: resume() starts it again
            } catch (Exception ignored) {}
            tick(g);
        }, 1000);
    }

    /** The place in the episode, and the listening time, onto the phone. */
    private void save() {
        if (!key.isEmpty() && pos > 0) FrenchActivity.prefs(this).edit().putInt("pos_" + key, pos).apply();
        if (unsaved > 0) FrenchActivity.addSeconds(this, "s_listen", unsaved);
        unsaved = 0;
    }

    private void applySpeed() {
        if (mp == null || Build.VERSION.SDK_INT < 23) return;
        try {
            boolean was = mp.isPlaying();
            PlaybackParams p = mp.getPlaybackParams().setSpeed(speed);
            mp.setPlaybackParams(p);
            if (!was) mp.pause();                                // setting a speed starts it on some phones
        } catch (Exception ignored) {}
    }

    private void nextSpeed() {
        int i = 0;
        for (int k = 0; k < SPEEDS.length; k++) if (Math.abs(SPEEDS[k] - speed) < 0.01f) i = k;
        speed = SPEEDS[(i + 1) % SPEEDS.length];
        applySpeed();
    }

    private void pause() {
        if (mp == null) return;
        try { mp.pause(); pos = mp.getCurrentPosition(); } catch (Exception ignored) {}
        state = "paused";
        save();
        if (lock != null && lock.isHeld()) lock.release();                // paused: let the phone sleep
        refreshNote();
    }

    private void resume() {
        if (lock != null) lock.acquire(3 * 3600_000L);
        if (mp == null || "offline".equals(state)) { begin(); return; }
        try { mp.start(); applySpeed(); } catch (Exception ignored) {}
        state = "playing";
        refreshNote();
        if (!ticking) tick(gen);
    }

    /** "I want that line": the show, the episode and the moment, for the FRANÇAIS tab on the computer. */
    static void mark(Context c) {
        if (key.isEmpty()) return;
        try {
            org.json.JSONArray l = marks(c);
            l.put(new org.json.JSONObject().put("show", show).put("title", title).put("key", key).put("url", url)
                    .put("ms", Math.max(0, pos - 2000)).put("at", System.currentTimeMillis()));
            while (l.length() > 100) l.remove(0);
            FrenchActivity.prefs(c).edit().putString("marks", l.toString()).apply();
        } catch (Exception ignored) {}
    }

    static org.json.JSONArray marks(Context c) {
        try { return new org.json.JSONArray(FrenchActivity.prefs(c).getString("marks", "[]")); }
        catch (Exception e) { return new org.json.JSONArray(); }
    }

    static void unmark(Context c, long at) {
        org.json.JSONArray l = marks(c), out = new org.json.JSONArray();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("at") != at) out.put(l.opt(i));
        FrenchActivity.prefs(c).edit().putString("marks", out.toString()).apply();
    }

    private void seek(int ms) {
        if (mp == null) return;
        try { mp.seekTo(Math.max(0, Math.min(dur - 500, mp.getCurrentPosition() + ms))); } catch (Exception ignored) {}
    }

    private void release() {
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) {}
            mp.release();
            mp = null;
        }
    }

    private void finish() {
        if (mp != null && !key.isEmpty()) { try { pos = mp.getCurrentPosition(); } catch (Exception ignored) {} }
        if (!"loading".equals(state)) save();
        gen++;
        release();
        state = "";
        if (am != null && Build.VERSION.SDK_INT >= 26 && focus != null) am.abandonAudioFocusRequest(focus);
        if (lock != null && lock.isHeld()) lock.release();
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        if (!state.isEmpty()) save();
        gen++;
        h.removeCallbacksAndMessages(null);
        if (am != null && Build.VERSION.SDK_INT >= 26 && focus != null) am.abandonAudioFocusRequest(focus);
        release();
        if (lock != null && lock.isHeld()) lock.release();
        state = "";
        super.onDestroy();
    }
}
