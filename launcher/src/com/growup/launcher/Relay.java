package com.growup.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The computer page from anywhere: while the computer page is on, the phone checks in with your relay script
 * (relay/apps-script/relay.gs, in your Google account), picks up what a computer asked for, and answers it with
 * the same code the Wi-Fi page uses. While a computer is using it the phone waits on the line, so answers come in
 * a second or two. When nobody is using it the phone sleeps between check-ins (an alarm wakes it): every 30
 * seconds for a quarter of an hour after a computer last used it, then every 2 minutes, then every 5 after
 * two hours, so it costs next to nothing in a pocket. Android may stretch those a little when the phone has
 * sat still for a long time.
 */
final class Relay {
    static final String PREF = "url_relay";

    static volatile long lastHeard;                 // when the relay last answered the phone
    static volatile long lastAsked;                 // when a computer last asked for something
    static volatile String problem = "";

    static String url(Context c) {
        String u = c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getString(PREF, "").trim();
        return looksLikeOne(u) ? u : null;
    }

    static boolean looksLikeOne(String u) {
        return u != null && u.startsWith("https://script.google.com/") && u.contains("/exec?") && u.contains("t=");
    }

    static void setUrl(Context c, String u) {
        c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).edit().putString(PREF, u == null ? "" : u.trim()).apply();
        Relay r = current;
        if (r != null) r.wake();
    }

    /** A relay link somewhere in some text (a drop from the computer), or null. */
    static String find(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("https://script\\.google\\.com/\\S+/exec\\?\\S*relay=1\\S*").matcher(text);
        return m.find() ? m.group() : null;
    }

    interface Answerer { JSONObject answer(String id, JSONObject req); }

    private final Context c;
    private final Answerer srv;
    private volatile boolean run = true;
    private final ExecutorService work = Executors.newFixedThreadPool(3);
    private Thread loop;

    private static volatile Relay current;
    private final Object kick = new Object();
    private boolean kicked;
    private PowerManager.WakeLock lock;
    private PendingIntent alarm;

    Relay(Context c, Answerer srv) { this.c = c.getApplicationContext(); this.srv = srv; }

    /** The alarm went off (or the link changed): check in now. */
    void wake() {
        if (lock != null) lock.acquire(60_000);
        synchronized (kick) { kicked = true; kick.notifyAll(); }
    }

    static void alarmed() {
        Relay r = current;
        if (r != null) r.wake();
    }

    /** Let the phone sleep until ms from now (or forever with 0), then check in again. */
    private void rest(long ms) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (ms > 0 && am != null && alarm != null) {
            long at = SystemClock.elapsedRealtime() + ms;
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm);
                else am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm);
            } catch (Exception e) { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm); }
        }
        if (lock != null && lock.isHeld() && busy.get() == 0) lock.release();    // still answering: its own time runs out
        synchronized (kick) {
            long end = ms > 0 ? SystemClock.elapsedRealtime() + ms : Long.MAX_VALUE;
            while (run && !kicked) {
                long left = end - SystemClock.elapsedRealtime();     // counts time asleep, unlike wait()
                if (left <= 0) break;
                try { kick.wait(Math.min(left, 60_000)); } catch (InterruptedException e) { break; }
            }
            kicked = false;
        }
        if (am != null && alarm != null) am.cancel(alarm);
        if (lock != null) lock.acquire(60_000);
    }

    /** How long to sleep between check-ins when nobody is using it. */
    private static long idleGap() {
        long since = System.currentTimeMillis() - Math.max(lastAsked, started);
        return since < 15 * 60_000L ? 30_000 : since < 2 * 3600_000L ? 120_000 : 300_000;
    }

    private static long started;

    void start() {
        started = System.currentTimeMillis();
        lock = ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "growup:relay");
        lock.setReferenceCounted(false);
        alarm = PendingIntent.getService(c, 5, new Intent(c, TextsServer.class).setAction("relay"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        current = this;
        loop = new Thread(this::loop, "relay");
        loop.start();
    }

    void stop() {
        run = false;
        if (current == this) current = null;
        if (loop != null) loop.interrupt();
        work.shutdownNow();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null && alarm != null) am.cancel(alarm);
        if (lock != null && lock.isHeld()) lock.release();
    }

    private void loop() {
        boolean active = false;
        if (lock != null) lock.acquire(60_000);
        while (run) {
            String u = url(c);
            if (u == null) { problem = ""; rest(0); continue; }             // no link: nothing to do until one comes
            String base = u.substring(0, u.indexOf('?')), token = param(u, "t");
            try {
                JSONObject r = new JSONObject(post(base, new JSONObject().put("v", "poll").put("t", token).put("wait", active ? 20 : 0).toString(), 45_000));
                if (r.has("error")) { problem = r.optString("error"); rest(10 * 60_000L); continue; }
                lastHeard = System.currentTimeMillis();
                problem = "";
                JSONArray reqs = r.optJSONArray("reqs");
                active = r.optBoolean("active") || (reqs != null && reqs.length() > 0);
                if (active && lock != null) lock.acquire(3 * 60_000L);      // a computer's on it: stay on the line
                if (reqs != null && reqs.length() > 0) {
                    lastAsked = System.currentTimeMillis();
                    for (int i = 0; i < reqs.length(); i++) {
                        final JSONObject q = reqs.getJSONObject(i);
                        work.execute(() -> answer(base, token, q));
                    }
                } else if (!active) rest(idleGap());
            } catch (Exception e) {
                if (!run) return;
                problem = "Can't reach the relay (no signal?)";
                active = false;
                rest(Math.max(60_000, idleGap()));
            }
        }
    }

    private final java.util.concurrent.atomic.AtomicInteger busy = new java.util.concurrent.atomic.AtomicInteger();

    private void answer(String base, String token, JSONObject q) {
        busy.incrementAndGet();
        if (lock != null) lock.acquire(2 * 60_000L);                           // don't sleep halfway through a reply
        try {
            JSONObject a = srv.answer(q.getString("id"), q.getJSONObject("r"));
            post(base, new JSONObject().put("v", "answer").put("t", token).put("answers", new JSONArray().put(a)).toString(), 60_000);
        } catch (Exception ignored) {
        } finally {
            busy.decrementAndGet();
        }
    }


    static String param(String u, String k) {
        int q = u.indexOf('?');
        if (q < 0) return "";
        for (String kv : u.substring(q + 1).split("&")) {
            int e = kv.indexOf('=');
            if (e > 0 && kv.substring(0, e).equals(k)) {
                try { return java.net.URLDecoder.decode(kv.substring(e + 1), "UTF-8"); } catch (Exception x) { return kv.substring(e + 1); }
            }
        }
        return "";
    }

    /** Apps Script answers a POST with a redirect to where the result waits: follow it with a GET. */
    static String post(String url, String json, int readMs) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(15_000);
        con.setReadTimeout(readMs);
        con.setInstanceFollowRedirects(false);
        con.setDoOutput(true);
        con.setRequestMethod("POST");
        con.setRequestProperty("Content-Type", "application/json");
        con.setRequestProperty("User-Agent", Lookup.UA);
        try (OutputStream o = con.getOutputStream()) { o.write(json.getBytes(StandardCharsets.UTF_8)); }
        int code = con.getResponseCode();
        for (int hop = 0; hop < 5 && code >= 300 && code < 400 && con.getHeaderField("Location") != null; hop++) {
            String next = new URL(new URL(url), con.getHeaderField("Location")).toString();
            con.disconnect();
            if (!next.startsWith("https://")) throw new Exception("refused a redirect off https");   // it carries your texts
            url = next;
            con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(15_000);
            con.setReadTimeout(30_000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", Lookup.UA);
            code = con.getResponseCode();
        }
        try {
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }
}
