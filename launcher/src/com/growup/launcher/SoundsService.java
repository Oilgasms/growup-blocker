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
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Plays a SOUNDS scene in the background, so it keeps going with the screen off, until the sleep timer
 * runs out (the last minute fades away) or you stop it. A quiet notification has a stop button.
 */
public class SoundsService extends Service {
    static final float[] LEVELS = {0.2f, 0.4f, 0.65f, 1f};
    private static final String CH = "sounds";
    private static final int ID = 7714;
    private static final long FADE = 60_000;

    static volatile String playing;              // the scene, or null
    static volatile long endsAt;                 // 0 = all night
    private static volatile float level = 0.65f;

    private Thread thread;
    private volatile boolean run;
    private volatile boolean hushed;                      // a call or other audio has the speaker for now
    private android.media.AudioManager am;
    private android.media.AudioFocusRequest focus;

    /** Give way to calls and other audio: quiet while they last, stopped if something else takes over for good. */
    private void askFocus() {
        if (Build.VERSION.SDK_INT < 26) return;
        am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
        if (focus != null) am.abandonAudioFocusRequest(focus);
        focus = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener(ch -> {
                    if (ch == android.media.AudioManager.AUDIOFOCUS_LOSS) { playing = null; stopSelf(); }
                    else hushed = ch < 0;                          // transient loss: quiet; gain: back on
                }).build();
        am.requestAudioFocus(focus);
    }
    private PowerManager.WakeLock lock;

    /** Starts (or switches to) a scene. sleepMin <= 0 means all night. */
    static void play(Context c, String scene, boolean mixRain, int lvl, int sleepMin) {
        Intent i = new Intent(c, SoundsService.class).putExtra("scene", scene).putExtra("mix", mixRain)
                .putExtra("level", lvl).putExtra("sleep", sleepMin);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void stop(Context c) {
        playing = null;
        c.stopService(new Intent(c, SoundsService.class));
    }

    /** Louder or quieter, straight away. */
    static void level(int lvl) { level = LEVELS[Math.max(0, Math.min(3, lvl - 1))]; }

    static void sleep(int sleepMin) { endsAt = sleepMin > 0 ? System.currentTimeMillis() + sleepMin * 60_000L : 0; }

    /** "out in 32m" / "all night". */
    static String left() {
        if (endsAt == 0) return "all night";
        long m = Math.max(0, (endsAt - System.currentTimeMillis() + 59_999) / 60_000);
        return "out in " + m + "m";
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "stop".equals(i.getAction())) { playing = null; stopSelf(); return START_NOT_STICKY; }
        if (i == null || i.getStringExtra("scene") == null) { stopSelf(); return START_NOT_STICKY; }
        String scene = i.getStringExtra("scene");
        boolean mix = i.getBooleanExtra("mix", false);
        level(i.getIntExtra("level", 3));
        sleep(i.getIntExtra("sleep", 45));
        playing = scene;
        notifyUp(scene);
        SoundsActivity.loadMix(this, scene);
        begin(new Synth(scene, mix));
        return START_NOT_STICKY;
    }

    private void notifyUp(String scene) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Sounds", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, SoundsService.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, SoundsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String when = endsAt == 0 ? "all night" : "out at " + new SimpleDateFormat("h:mm", Locale.US).format(new Date(endsAt));
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(scene.substring(0, 1).toUpperCase(Locale.US) + scene.substring(1))
                .setContentText(when)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(ID, b.build());
    }

    private void begin(final Synth s) {
        end();
        if (lock == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "growup:sounds");
            lock.setReferenceCounted(false);
        }
        lock.acquire(13 * 3600_000L);
        hushed = false;
        askFocus();
        run = true;
        thread = new Thread(() -> {
            int min = AudioTrack.getMinBufferSize(Synth.SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(Synth.SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(Math.max(min * 4, Synth.SR))
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
            short[] buf = new short[2048];
            long started = System.currentTimeMillis();
            try {
                t.play();
                while (run) {
                    long now = System.currentTimeMillis();
                    float fadeIn = Math.min(1f, (now - started) / 4000f);                   // eases in over 4 s
                    float fadeOut = endsAt == 0 ? 1f : Math.max(0f, Math.min(1f, (endsAt - now) / (float) FADE));
                    s.volume(hushed ? 0f : level * fadeIn * fadeOut);
                    if (endsAt != 0 && now >= endsAt) break;
                    s.fill(buf);
                    t.write(buf, 0, buf.length);
                }
            } catch (Exception ignored) {
            } finally {
                try { t.stop(); } catch (Exception ignored) {}
                t.release();
            }
            if (run) {                                    // the timer ran out (not stopped by hand)
                playing = null;
                stopSelf();
            }
        }, "sounds");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    private void end() {
        run = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) {}
            thread = null;
        }
    }

    @Override
    public void onDestroy() {
        end();
        if (am != null && focus != null && Build.VERSION.SDK_INT >= 26) am.abandonAudioFocusRequest(focus);
        playing = null;
        if (lock != null && lock.isHeld()) lock.release();
        super.onDestroy();
    }
}
