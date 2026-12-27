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
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Bible read by a real person: Winfred W. Henson's recording of the World English Bible (public domain),
 * from eBible.org, one MP3 per chapter. Chapters are fetched to the phone as they're needed (the next one
 * while this one plays, and a day's readings ahead of time on Wi-Fi), kept a few days, then cleared.
 * A reading of part of a chapter starts and stops at about the right verse, judged by how far through the
 * chapter's text it is. Plays on with the screen off; the notification pauses or stops it.
 */
public class BibleAudio extends Service {
    static final String BASE = "https://ebible.org/eng-web/audio/";
    private static final String CH = "bible";
    private static final int ID = 7715;

    /** One stretch to play: a chapter, or part of one (from/to are fractions of it). */
    static final class Seg {
        String ref, url, name, reading;
        float from, to = 1f;
    }

    // what the pages show
    static volatile List<Seg> queue = new ArrayList<>();
    static volatile int index;
    static volatile String state = "";          // "", fetching, playing, paused, done, offline
    static volatile int pos, dur;

    private static final ExecutorService fetcher = Executors.newSingleThreadExecutor();    // ahead of time
    private static final ExecutorService player = Executors.newSingleThreadExecutor();     // what's wanted now
    private static Map<String, String> files;   // "book" -> folder + files

    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private int startMs, stopMs;
    private PowerManager.WakeLock lock;
    private AudioManager am;
    private AudioFocusRequest focus;
    private boolean lostFocus;
    private int gen;

    // ---------------------------------------------------------------- what to play
    private static final Pattern REF = Pattern.compile("(.+?) (\\d+)(?::(\\d+))?(?:-(\\d+)(?::(\\d+))?)?");

    private static synchronized Map<String, String> files(Context c) {
        if (files == null) {
            files = new HashMap<>();
            for (String l : BibleActivity.asset(c, "bible/audio.txt", false)) {
                String[] p = l.split("\t");
                if (p.length == 3) files.put(p[0], p[1] + "\t" + p[2]);
            }
        }
        return files;
    }

    /** "Psalm 119:1-24", "Luke 1:1-38", "Genesis 1-2", "1 John 3; 4" → the stretches of recording. */
    static List<Seg> segments(Context c, String ref) {
        List<Seg> out = new ArrayList<>();
        String book = "";
        for (String part : ref.split("\\s*[,;]\\s*")) {
            if (part.matches("^\\d.*") && !book.isEmpty() && !part.matches("^[1-3] ?[A-Za-z].*")) part = book + " " + part;
            Matcher m = REF.matcher(part.trim());
            String[] b = m.matches() ? BibleActivity.book(c, m.group(1)) : null;
            if (b == null) continue;
            book = m.group(1);
            int c1 = Integer.parseInt(m.group(2)), v1 = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
            int c2 = c1, v2 = 999;
            if (m.group(4) != null) {
                if (m.group(3) != null && m.group(5) == null) v2 = Integer.parseInt(m.group(4));
                else { c2 = Integer.parseInt(m.group(4)); if (m.group(5) != null) v2 = Integer.parseInt(m.group(5)); }
            }
            String f = files(c).get(b[0]);
            if (f == null) continue;
            String[] fs = f.split("\t")[1].split("\\|");
            List<String> text = (v1 > 1 || v2 < 999) ? BibleActivity.asset(c, "bible/" + b[0] + ".gz", true) : null;
            for (int ch = c1; ch <= c2 && ch <= fs.length; ch++) {
                Seg s = new Seg();
                s.ref = b[1] + " " + ch;
                s.reading = ref;
                s.name = b[0] + "_" + ch + ".mp3";
                s.url = BASE + f.split("\t")[0] + fs[ch - 1];
                int from = ch == c1 ? v1 : 1, to = ch == c2 ? v2 : 999;
                if (text != null && (from > 1 || to < 999)) {
                    float[] fr = fractions(text, ch, from, to);
                    s.from = fr[0];
                    s.to = fr[1];
                    s.ref += ":" + from + (to < 999 ? "-" + to : "");
                }
                out.add(s);
            }
        }
        return out;
    }

    /** How far through the chapter's words verse `from` starts and verse `to` ends (0..1). */
    private static float[] fractions(List<String> lines, int ch, int from, int to) {
        int at = 0, total = 0, before = 0, upTo = -1;
        for (String l : lines) {
            if (l.startsWith("C ")) { at = Integer.parseInt(l.substring(2)); continue; }
            if (at != ch) continue;
            int tab = l.indexOf('\t');
            if (tab < 0) continue;
            int v;
            try { v = Integer.parseInt(l.substring(0, tab)); } catch (Exception e) { continue; }   // headings
            int n = l.length() - tab;
            if (v < from) before += n;
            if (v > to && upTo < 0) upTo = total;
            total += n;
        }
        if (total == 0) return new float[]{0, 1};
        return new float[]{before / (float) total, upTo < 0 ? 1f : upTo / (float) total};
    }

    // ---------------------------------------------------------------- on the phone
    private static File dir(Context c) {
        File d = new File(c.getCacheDir(), "bibleaudio");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File file(Context c, Seg s) { return new File(dir(c), s.name); }

    private static final Map<String, Object> LOCKS = new HashMap<>();

    private static Object lockFor(String name) {
        synchronized (LOCKS) {
            Object o = LOCKS.get(name);
            if (o == null) { o = new Object(); LOCKS.put(name, o); }
            return o;
        }
    }

    /** Fetches a chapter if it isn't here yet. Blocking: call it off the main thread. One chapter at a time per
     *  file, so a chapter already here never waits behind another one downloading. */
    static boolean fetch(Context c, Seg s) {
        File f = file(c, s);
        if (f.exists() && f.length() > 10000) { f.setLastModified(System.currentTimeMillis()); return true; }
        synchronized (lockFor(s.name)) { return fetchNow(c, s, f); }
    }

    private static boolean fetchNow(Context c, Seg s, File f) {
        if (f.exists() && f.length() > 10000) return true;                 // fetched while we waited
        File part = new File(f.getPath() + ".part");
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(s.url).openConnection();
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestProperty("User-Agent", "GrowUpLauncher (Android)");
            if (h.getResponseCode() != 200) return false;
            try (InputStream in = h.getInputStream(); FileOutputStream o = new FileOutputStream(part)) {
                byte[] buf = new byte[32768];
                for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
            }
            return part.renameTo(f);
        } catch (Exception e) {
            part.delete();
            return false;
        }
    }

    /** A day's readings, fetched ahead on Wi-Fi so listening needs no signal. Clears out old chapters. */
    static void prefetch(final Context c, final String[] refs) {
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(CONNECTIVITY_SERVICE);
        final Context app = c.getApplicationContext();
        fetcher.execute(() -> {
            java.util.Set<String> keep = new java.util.HashSet<>();          // what's still to be heard stays, however old
            List<Seg> want = new ArrayList<>();
            for (String r : refs) for (Seg s : segments(app, r)) { want.add(s); keep.add(s.name); }
            File[] old = dir(app).listFiles();
            long cutoff = System.currentTimeMillis() - 4 * 86400_000L;
            if (old != null) for (File f : old) if (f.lastModified() < cutoff && !keep.contains(f.getName())) f.delete();
            if (cm == null || cm.isActiveNetworkMetered()) return;
            for (Seg s : want) fetch(app, s);
        });
    }

    /** How many of these readings are on the phone already, ready with no signal. */
    static int saved(Context c, String[] refs) {
        int n = 0;
        for (String r : refs) {
            boolean all = true;
            for (Seg s : segments(c, r)) { File f = file(c, s); if (!f.exists() || f.length() <= 10000) all = false; }
            if (all) n++;
        }
        return n;
    }

    // ---------------------------------------------------------------- the controls the pages use
    static void play(Context c, List<Seg> segs) {
        if (segs.isEmpty()) return;
        queue = segs;
        index = 0;
        state = "fetching";
        pos = dur = 0;
        Intent i = new Intent(c, BibleAudio.class).setAction("play");
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void command(Context c, String action) {
        if (state.isEmpty() || state.equals("done")) return;
        try { c.startService(new Intent(c, BibleAudio.class).setAction(action)); }
        catch (IllegalStateException e) { state = ""; }                     // the service was gone: nothing playing
    }

    /** Is that reading the one on now (playing, paused, fetching)? */
    static boolean on(String reading) {
        List<Seg> q = queue;
        int i = index;
        return !state.isEmpty() && !state.equals("done") && i < q.size() && reading.equals(q.get(i).reading);
    }

    static Seg current() {
        List<Seg> q = queue;
        int i = index;
        return i < q.size() ? q.get(i) : null;
    }

    static String clock(int ms) {
        int s = Math.max(0, ms / 1000);
        return s / 60 + ":" + String.format(java.util.Locale.US, "%02d", s % 60);
    }

    // ---------------------------------------------------------------- the service
    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (a == null) { stopSelf(); return START_NOT_STICKY; }
        switch (a) {
            case "play":
                up();
                if (lock == null) {
                    lock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "growup:bible");
                    lock.setReferenceCounted(false);
                }
                lock.acquire(4 * 3600_000L);
                askFocus();
                begin();
                break;
            case "toggle":
                if (mp != null && mp.isPlaying()) pause(); else resume();
                break;
            case "back": seek(-15000); break;
            case "ahead": seek(15000); break;
            case "next": if (index + 1 < queue.size()) { index++; begin(); } break;
            case "stop": finish(""); break;
        }
        return START_NOT_STICKY;
    }

    private void up() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Bible", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        Notification n = note();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        else startForeground(ID, n);
    }

    private Notification note() {
        Seg s = index < queue.size() ? queue.get(index) : null;
        PendingIntent toggle = PendingIntent.getService(this, 11, new Intent(this, BibleAudio.class).setAction("toggle"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 12, new Intent(this, BibleAudio.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 13, new Intent(this, BibleActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        boolean paused = "paused".equals(state);
        return b.setSmallIcon(paused ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play)
                .setContentTitle(s == null ? "Bible" : s.ref)
                .setContentText(queue.size() > 1 ? (index + 1) + " of " + queue.size() + " · World English Bible" : "World English Bible")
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
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs()).setOnAudioFocusChangeListener(l).build();
            am.requestAudioFocus(focus);
        } else am.requestAudioFocus(l, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
    }

    private static AudioAttributes attrs() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    /** Plays queue[index]: fetch it (and the next one behind it), then start at the right place. */
    private void begin() {
        release();
        final int g = ++gen;
        if (index >= queue.size()) { finish("done"); return; }
        final Seg s = queue.get(index);
        state = "fetching";
        pos = dur = 0;
        refreshNote();
        player.execute(() -> {
            boolean ok = fetch(this, s);
            h.post(() -> {
                if (g != gen) return;
                if (!ok) { state = "offline"; if (lock != null && lock.isHeld()) lock.release(); refreshNote(); return; }
                start(s, g);
            });
            if (ok && index + 1 < queue.size()) fetch(this, queue.get(index + 1));
        });
    }

    private void start(Seg s, int g) {
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(attrs());
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(file(this, s).getPath());
            mp.setOnCompletionListener(x -> { if (g == gen) { index++; begin(); } });
            mp.prepare();
            dur = mp.getDuration();
            startMs = s.from > 0 ? Math.max(0, (int) (s.from * dur) - 2500) : 0;   // a little early: the guess is rough
            stopMs = s.to < 1 ? Math.min(dur, (int) (s.to * dur) + 2500) : dur + 1;
            if (startMs > 0) mp.seekTo(startMs);
            mp.start();
            state = "playing";
            refreshNote();
            tick(g);
        } catch (Exception e) {
            file(this, s).delete();                                              // a bad download: get it again next time
            state = "offline";
            if (lock != null && lock.isHeld()) lock.release();
            refreshNote();
        }
    }

    private boolean ticking;

    private void tick(final int g) {
        ticking = true;
        h.postDelayed(() -> {
            if (g != gen || mp == null) return;
            try {
                pos = mp.getCurrentPosition();
                if (mp.isPlaying() && pos >= stopMs) { index++; begin(); return; }   // the end of a part-chapter
                if (!mp.isPlaying()) { ticking = false; return; }                 // paused: resume() starts it again
            } catch (Exception ignored) {}
            tick(g);
        }, 500);
    }

    private void pause() {
        if (mp == null) return;
        try { mp.pause(); pos = mp.getCurrentPosition(); } catch (Exception ignored) {}
        state = "paused";
        if (lock != null && lock.isHeld()) lock.release();                // paused: let the phone sleep
        refreshNote();
    }

    private void resume() {
        if (mp == null && !"offline".equals(state)) return;
        if (lock != null) lock.acquire(4 * 3600_000L);
        if (mp == null) { begin(); return; }
        try { mp.start(); } catch (Exception ignored) {}
        state = "playing";
        refreshNote();
        if (!ticking) tick(gen);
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

    private void finish(String end) {
        gen++;
        release();
        state = end;
        if (am != null) {
            if (Build.VERSION.SDK_INT >= 26 && focus != null) am.abandonAudioFocusRequest(focus);
        }
        if (lock != null && lock.isHeld()) lock.release();
        stopForeground(true);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        gen++;
        h.removeCallbacksAndMessages(null);
        release();
        if (am != null && Build.VERSION.SDK_INT >= 26 && focus != null) am.abandonAudioFocusRequest(focus);
        if (lock != null && lock.isHeld()) lock.release();
        if (!"done".equals(state)) state = "";
        super.onDestroy();
    }
}
