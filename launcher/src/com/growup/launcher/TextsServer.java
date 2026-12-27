package com.growup.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TEXTS ON COMPUTER: while it's on, the phone serves a page on the home Wi-Fi (http://phone:8765) where a
 * computer reads your conversations and sends texts through the phone. Nothing goes through any outside
 * server. A computer gets in only with the 6-digit code shown on the phone; five wrong tries and the code
 * changes. Only computers on the same local network are answered, and it turns itself off after an hour
 * with no computer using it.
 */
public class TextsServer extends Service implements Relay.Answerer {
    static final int PORT = 8765;
    private static final String CH = "texts";
    private static final int ID = 43;
    private static final long DAY = 24 * 60 * 60_000L, MONTH = 30 * DAY;

    /** How long it stays on with no computer using it: "hour", "day" or "always" (until turned off; back after a restart). */
    static String stay(Context c) { return prefs(c).getString("stay", "hour"); }
    static void setStay(Context c, String v) { prefs(c).edit().putString("stay", v).apply(); }
    static boolean always(Context c) { return "always".equals(stay(c)); }
    private static long idleOff(Context c) {
        String s = stay(c);
        return s.equals("always") ? Long.MAX_VALUE : s.equals("day") ? DAY : 60 * 60_000L;
    }

    private static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("texts_server", MODE_PRIVATE); }

    /** What the phone's screen shows. */
    static volatile boolean on;
    static volatile String address = "", code = "", problem = "";
    static volatile long lastUsed;
    private static final Set<String> tokens = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final SecureRandom RANDOM = new SecureRandom();
    private static int wrong;
    private static long lockedUntil;

    private static volatile boolean setStayOff;   // turned off on purpose (not killed): don't come back after a restart

    /** After the phone restarts: back on if it was left on and set to "always". */
    static void restore(Context c) {
        if (always(c) && prefs(c).getBoolean("running", false)) { try { start(c); } catch (Exception ignored) {} }
    }

    private ServerSocket server;
    private ExecutorService pool;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    static void start(Context c) {
        Intent i = new Intent(c, TextsServer.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }

    static void stop(Context c) { setStayOff = true; c.stopService(new Intent(c, TextsServer.class)); }

    /** Signs out every computer; they need the (new) code again. */
    static void signOutAll(Context c) {
        tokens.clear();
        saveTokens(c);
        newCode();
    }

    /** Computers stay signed in for a month, through restarts of the phone or this server. */
    private static synchronized void saveTokens(Context c) {
        StringBuilder b = new StringBuilder();
        long now = System.currentTimeMillis();
        for (String t : tokens) {
            Long at = since.get(t);
            if (at == null || now - at > MONTH) continue;
            b.append(t).append(':').append(at).append('\n');
        }
        prefs(c).edit().putString("tokens", b.toString()).apply();
    }

    private static synchronized void loadTokens(Context c) {
        long now = System.currentTimeMillis();
        for (String line : prefs(c).getString("tokens", "").split("\n")) {
            int k = line.indexOf(':');
            if (k <= 0) continue;
            try {
                long at = Long.parseLong(line.substring(k + 1));
                if (now - at > MONTH) continue;
                tokens.add(line.substring(0, k));
                since.put(line.substring(0, k), at);
            } catch (Exception ignored) {}
        }
    }

    private static final Map<String, Long> since = new ConcurrentHashMap<>();

    /** Signed in, and less than a month ago. An old one is forgotten here and now. */
    private static boolean valid(String t) {
        if (!tokens.contains(t)) return false;
        Long at = since.get(t);
        if (at != null && System.currentTimeMillis() - at <= MONTH) return true;
        tokens.remove(t);
        since.remove(t);
        return false;
    }

    static int signedIn() { return tokens.size(); }

    /** The relay's key inside the phone: requests that came through the relay script count as signed in. */
    private static final String RELAY = Long.toHexString(new SecureRandom().nextLong()) + Long.toHexString(new SecureRandom().nextLong());
    private Relay relay;

    private static void newCode() { code = String.format(Locale.US, "%06d", RANDOM.nextInt(1_000_000)); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "stop".equals(i.getAction())) { setStayOff = true; stopSelf(); return START_NOT_STICKY; }
        if (i != null && "relay".equals(i.getAction())) {                 // the relay's alarm: check in now
            if (!on) { stopSelf(); return START_NOT_STICKY; }
            Relay.alarmed();
            return always(this) ? START_STICKY : START_NOT_STICKY;
        }
        int sticky = always(this) ? START_STICKY : START_NOT_STICKY;      // "always": Android brings it back if it has to stop it
        if (on) return sticky;
        newCode();
        loadTokens(this);
        address = localAddress();
        problem = "";
        lastUsed = System.currentTimeMillis();
        notifyUp();
        try {
            server = new ServerSocket(PORT);
            server.setSoTimeout(30_000);                         // wakes up now and then to check for idle
        } catch (Exception e) {
            problem = "Couldn't start: " + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        prefs(this).edit().putBoolean("running", true).apply();
        on = true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "growup:texts");
        wake.setReferenceCounted(false);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) {
            wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL, "growup:texts");
            wifi.setReferenceCounted(false);
        }
        busy();
        pool = Executors.newFixedThreadPool(8);
        Thread accept = new Thread(this::serve, "texts");
        accept.start();
        relay = new Relay(this, this);                           // from anywhere, when there's a relay link
        relay.start();
        return sticky;
    }

    @Override
    public void onDestroy() {
        on = false;
        if (setStayOff || !always(this)) prefs(this).edit().putBoolean("running", false).apply();
        setStayOff = false;
        tokens.clear();
        if (relay != null) relay.stop();
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        if (pool != null) pool.shutdownNow();
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }

    private void notifyUp() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null && nm.getNotificationChannel(CH) == null) {
            NotificationChannel ch = new NotificationChannel(CH, "Texts on computer", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            nm.createNotificationChannel(ch);
        }
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TextsServer.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent open = PendingIntent.getActivity(this, 2, new Intent(this, TextsActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("Texts on computer")
                .setContentText(address.isEmpty() ? "on" : "http://" + address + ":" + PORT)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Turn off", stop).build());
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(ID, b.build());
    }

    /** The phone's address on the Wi-Fi, like 192.168.1.23, or "" if it isn't on one. */
    static String localAddress() {
        String any = "";
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String nm = n.getName();
                    if (nm.startsWith("wlan")) return a.getHostAddress();
                    // the phone's own hotspot, or a cable to the computer; never mobile data (rmnet, ccmni…) or a VPN,
                    // whose addresses no computer can reach
                    if (any.isEmpty() && (nm.startsWith("swlan") || nm.startsWith("ap") || nm.startsWith("softap")
                            || nm.startsWith("rndis") || nm.startsWith("usb") || nm.startsWith("eth") || nm.startsWith("bt-pan")))
                        any = a.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return any;
    }

    // ---------------------------------------------------------------- the web server
    private void serve() {
        while (on) {
            try {
                final Socket s = server.accept();
                InetAddress from = s.getInetAddress();
                if (!(from.isSiteLocalAddress() || from.isLoopbackAddress() || from.isLinkLocalAddress())) {
                    s.close();                                    // only computers on this network
                    continue;
                }
                s.setSoTimeout(15_000);
                pool.execute(() -> handle(s));
            } catch (java.net.SocketTimeoutException quiet) {
                // nobody for a while: fall through to the idle check
            } catch (Exception e) {
                if (!on) return;
            }
            if (System.currentTimeMillis() - lastUsed > idleOff(this)) { setStayOff = true; stopSelf(); return; }
            if (System.currentTimeMillis() - busyAt > 9 * 60_000L && wifi != null && wifi.isHeld()) wifi.release();
        }
    }

    private volatile long busyAt;

    /**
     * A computer is using the page: keep the phone awake and Wi-Fi at full speed for ten minutes. Otherwise the
     * phone sleeps as usual; a computer knocking wakes it (the first page can take a moment longer).
     */
    private void busy() {
        busyAt = System.currentTimeMillis();
        try {
            if (wake != null) wake.acquire(10 * 60_000L);
            if (wifi != null && !wifi.isHeld()) wifi.acquire();
        } catch (Exception ignored) {}
    }

    /** One request, then the connection closes. */
    private void handle(Socket s) {
        try (Socket sock = s) {
            InputStream in = new BufferedInputStream(sock.getInputStream());
            String line = readLine(in);
            if (line == null) return;
            String[] rq = line.split(" ");
            if (rq.length < 2) return;
            String method = rq[0], target = rq[1];
            Map<String, String> head = new HashMap<>();
            int lines = 0;
            for (String h; ; ) {
                h = readLine(in);
                if (h == null) return;                                         // cut off, or a line far too long
                if (h.isEmpty()) break;
                if (++lines > 64) return;                                      // no real browser sends this many
                int k = h.indexOf(':');
                if (k > 0) head.put(h.substring(0, k).trim().toLowerCase(Locale.US), h.substring(k + 1).trim());
            }
            long len = 0;
            try { len = Long.parseLong(head.getOrDefault("content-length", "0")); } catch (NumberFormatException ignored) {}
            if (method.equals("POST") && target.startsWith("/api/upload")) {        // a file: straight onto the phone, not into memory
                upload(sock, target, head, in, len);
                return;
            }
            long most = method.equals("POST") && target.startsWith("/api/restore") ? 40_000_000L : 1_000_000L;   // a backup can be big
            if (len < 0 || len > most) { send(sock, 413, "text/plain", "too big".getBytes(StandardCharsets.UTF_8), null); return; }
            byte[] body = new byte[(int) len];
            for (int got = 0; got < len; ) { int r = in.read(body, got, (int) len - got); if (r < 0) return; got += r; }   // cut short: ignore it
            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            try {
                route(sock, method, path, params(query), head, new String(body, StandardCharsets.UTF_8));
            } catch (org.json.JSONException | NumberFormatException | java.text.ParseException bad) {   // an answer, not silence
                try { json(sock, 400, Desk.err("The phone couldn't read that.")); } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {
        }
    }

    private void route(Socket s, String method, String path, Map<String, String> p, Map<String, String> head, String body) throws Exception {
        if (path.equals("/") || path.equals("/index.html")) {
            send(s, 200, "text/html; charset=utf-8", asset("texts/index.html"), null);
            return;
        }
        if (path.equals("/icon.svg") || path.equals("/favicon.ico")) {          // the raccoon, for the browser tab
            send(s, 200, "image/svg+xml", asset("texts/icon.svg"), "Cache-Control: max-age=604800\r\n");
            return;
        }
        if (method.equals("POST") && !"1".equals(head.get("x-texts"))) {    // only our own page can post
            send(s, 403, "text/plain", "no".getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        if (path.equals("/api/login") && method.equals("POST")) {
            login(this, s, new JSONObject(body.isEmpty() ? "{}" : body).optString("code"));
            return;
        }
        String token = cookie(head.get("cookie"), "t");
        if (token == null || !(valid(token) || RELAY.equals(token))) { json(s, 401, new JSONObject().put("error", "code")); return; }
        lastUsed = System.currentTimeMillis();
        if (!RELAY.equals(token)) busy();                                      // a signed-in computer: stay awake for it
        Context c = this;
        switch (path) {
            case "/api/threads": {
                JSONArray a = new JSONArray();
                for (Sms.Thread t : Sms.threads(c, 80)) {
                    String dr = t.group || t.address == null ? "" : drafts(c).getString(key(t.address), "");
                    a.put(new JSONObject().put("id", t.id).put("name", t.name).put("snippet", t.snippet == null ? "" : t.snippet)
                            .put("date", t.date).put("unread", t.unread).put("group", t.group).put("mine", t.lastMine).put("draft", dr));
                }
                // the same colours as the phone's Messages: new in red, drafts in blue, when colour is on
                json(s, 200, new JSONObject().put("threads", a).put("colour", Sections.on(c, "rollcolour")));
                return;
            }
            case "/api/messages": {
                long thread = Long.parseLong(p.getOrDefault("thread", "-1"));
                List<Sms.Msg> ms = Sms.messages(c, thread, 200);
                JSONArray a = new JSONArray();
                for (Sms.Msg m : ms) {                                     // Sms gives them oldest first: newest at the bottom
                    JSONArray pics = new JSONArray();
                    for (long id : m.pictures) pics.put(id);
                    a.put(new JSONObject().put("body", m.body == null ? "" : m.body).put("date", m.date).put("mine", m.mine)
                            .put("failed", m.failed).put("pending", m.pending).put("unread", m.unread)
                            .put("from", m.from == null || m.mine ? "" : Sms.name(c, m.from)).put("pictures", pics));
                }
                List<String> who = Sms.recipients(c, thread);
                StringBuilder names = new StringBuilder();
                for (String w : who) names.append(names.length() > 0 ? ", " : "").append(Sms.name(c, w));
                if ("1".equals(p.get("seen"))) Sms.markSeen(c, thread);         // only while you're looking at it
                String dr = who.size() == 1 ? drafts(c).getString(key(who.get(0)), "") : "";
                json(s, 200, new JSONObject().put("name", names.toString()).put("group", who.size() > 1).put("draft", dr)
                        .put("number", who.size() == 1 ? who.get(0) : "").put("messages", a));
                return;
            }
            case "/api/picture": {
                android.graphics.Bitmap b = Sms.picture(c, Long.parseLong(p.getOrDefault("part", "-1")), 1400);
                if (b == null) { send(s, 404, "text/plain", new byte[0], null); return; }
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, o);
                send(s, 200, "image/jpeg", o.toByteArray(), "Cache-Control: private, max-age=86400\r\n");
                return;
            }
            case "/api/search": {
                JSONArray a = new JSONArray();
                for (String[] r : Sms.search(c, p.getOrDefault("q", ""), 12)) a.put(new JSONObject().put("name", r[0]).put("number", r[1]));
                json(s, 200, new JSONObject().put("people", a));
                return;
            }
            case "/api/send": {
                if (!method.equals("POST")) break;
                JSONObject o = new JSONObject(body);
                String text = o.optString("text").trim();
                String to = o.optString("to").trim();
                long thread = o.optLong("thread", -1);
                if (to.isEmpty() && thread >= 0) {
                    List<String> who = Sms.recipients(c, thread);
                    if (who.size() != 1) { json(s, 400, new JSONObject().put("error", "Group texts can only be read here, not sent.")); return; }
                    to = who.get(0);
                }
                if (text.isEmpty() || to.isEmpty()) { json(s, 400, new JSONObject().put("error", "Nothing to send.")); return; }
                try {
                    Sms.send(c, to, text);
                } catch (Exception e) {
                    json(s, 500, new JSONObject().put("error", "The phone couldn't send it: " + e.getMessage()));
                    return;
                }
                drafts(c).edit().remove(key(to)).apply();
                json(s, 200, new JSONObject().put("ok", true).put("thread", Sms.threadFor(c, to)));
                return;
            }
            case "/api/draft": {                                         // what's typed and not sent: shared with the phone's Messages
                if (!method.equals("POST")) break;
                JSONObject o = new JSONObject(body);
                String to = o.optString("to").trim();
                long thread = o.optLong("thread", -1);
                if (to.isEmpty() && thread >= 0) {
                    List<String> who = Sms.recipients(c, thread);
                    if (who.size() == 1) to = who.get(0);
                }
                if (!to.isEmpty()) {
                    String text = o.optString("text");
                    if (text.trim().isEmpty()) drafts(c).edit().remove(key(to)).apply();
                    else drafts(c).edit().putString(key(to), text).apply();
                }
                json(s, 200, new JSONObject().put("ok", true));
                return;
            }
            case "/api/diary/cover":
            case "/api/diary/img": {
                byte[] b = Diary.img(c, p);
                if (b == Diary.PENDING) { send(s, 503, "text/plain", new byte[0], "Retry-After: 4\r\nCache-Control: no-store\r\n"); return; }
                if (b == null) { send(s, 404, "text/plain", new byte[0], null); return; }
                send(s, 200, "image/png", b, "Cache-Control: private, max-age=86400\r\n");
                return;
            }
            case "/api/photo": {
                String[] name = {"photo.jpg"};
                boolean full = "1".equals(p.get("full"));
                byte[] b = Desk.photo(c, Long.parseLong(p.getOrDefault("id", "-1")), full, name);
                if (b == null) { send(s, 404, "text/plain", new byte[0], null); return; }
                send(s, 200, full ? Desk.mimeOf(name[0]) : "image/jpeg", b, full
                        ? "Content-Disposition: attachment; filename=\"" + safe(name[0]) + "\"\r\nCache-Control: no-store\r\n"
                        : "Cache-Control: private, max-age=86400\r\n");
                return;
            }
            case "/api/run": {                                               // one OpenTracks run, as its GPX file
                byte[] b = StravaUp.file(c, p.get("n"));
                if (b == null) { send(s, 404, "text/plain", new byte[0], null); return; }
                send(s, 200, "application/gpx+xml", b, "Content-Disposition: attachment; filename=\"" + safe(p.get("n")) + "\"\r\nCache-Control: no-store\r\n");
                return;
            }
            case "/api/memo": {
                java.io.File f = Desk.memo(c, p.get("id"));
                if (f == null) { send(s, 404, "text/plain", new byte[0], null); return; }
                try (java.io.FileInputStream fi = new java.io.FileInputStream(f)) {
                    send(s, 200, "audio/mp4", Desk.readAll(fi, f.length()), "1".equals(p.get("dl"))
                            ? "Content-Disposition: attachment; filename=\"" + safe(f.getName()) + "\"\r\nCache-Control: no-store\r\n" : null);
                }
                return;
            }
            case "/api/backup": {
                String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
                send(s, 200, "application/json; charset=utf-8", Backup.make(c).getBytes(StandardCharsets.UTF_8),
                        "Content-Disposition: attachment; filename=\"growup-backup-" + day + ".json\"\r\nCache-Control: no-store\r\n");
                return;
            }
            case "/api/restore": {
                if (!method.equals("POST")) break;
                JSONObject r = Backup.restore(c, body);
                json(s, r.has("error") ? 400 : 200, r);
                if (!r.has("error")) new Thread(() -> {                   // start fresh, so nothing old in memory writes over it
                    try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
                    android.os.Process.killProcess(android.os.Process.myPid());
                }).start();
                return;
            }
            case "/api/export": {
                String what = p.getOrDefault("what", "notes");
                if (!what.matches("words|books|notes")) what = "notes";
                String day = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
                send(s, 200, "text/plain; charset=utf-8", Desk.export(c, what).getBytes(StandardCharsets.UTF_8),
                        "Content-Disposition: attachment; filename=\"" + what + "-" + day + ".txt\"\r\nCache-Control: no-store\r\n");
                return;
            }
            case "/api/logout": {
                tokens.remove(token);
                since.remove(token);
                saveTokens(c);
                json(s, 200, new JSONObject().put("ok", true));
                return;
            }
        }
        JSONObject desk = Desk.route(c, method, path, p, body);
        if (desk != null) { json(s, desk.has("error") ? 400 : 200, desk); return; }
        send(s, 404, "text/plain", "not here".getBytes(StandardCharsets.UTF_8), null);
    }

    // ---------------------------------------------------------------- through the relay
    /** Stands in for a connection: what the page would have been sent is kept to hand back to the relay. */
    private static final class Captured extends Socket {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        @Override public OutputStream getOutputStream() { return out; }
        @Override public void setSoTimeout(int t) {}
    }

    private static final int RELAY_MAX = 5 * 1024 * 1024;

    /** One request that came through the relay, answered as the Wi-Fi page would be. */
    @Override public JSONObject answer(String id, JSONObject req) {
        JSONObject a = new JSONObject();
        try {
            a.put("id", id);
            lastUsed = System.currentTimeMillis();
            String m = req.optString("m", "GET"), target = req.optString("u", "/"), body = req.optString("b", "");
            String path = target, query = "";
            int q = target.indexOf('?');
            if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
            if (m.equals("POST") && path.equals("/api/upload")) {
                byte[] data = android.util.Base64.decode(body, android.util.Base64.DEFAULT);
                Map<String, String> p = params(query);
                JSONObject r = data.length == 0 ? Desk.err("That file is empty.")
                        : Desk.receive(this, p.getOrDefault("name", "file"), p.get("type"), new java.io.ByteArrayInputStream(data), data.length);
                return a.put("status", r.has("error") ? 400 : 200).put("type", "application/json").put("b64", false).put("body", r.toString());
            }
            if (path.equals("/api/restore"))                                     // a restore changes everything: at home only
                return a.put("status", 400).put("type", "application/json").put("b64", false)
                        .put("body", Desk.err("Restore a backup from a computer on your Wi-Fi.").toString());
            if (path.equals("/api/drop") && body.contains("script.google.com"))   // links that change where the phone
                return a.put("status", 400).put("type", "application/json").put("b64", false)   // listens are set at home only
                        .put("body", Desk.err("Links to your scripts can only be set from a computer on your Wi-Fi, or on the phone.").toString());
            Map<String, String> head = new HashMap<>();
            head.put("x-texts", "1");
            head.put("cookie", "t=" + RELAY);
            Captured s = new Captured();
            route(s, m, path, params(query), head, body);
            byte[] all = s.out.toByteArray();
            int split = 0;
            for (int i = 0; i + 3 < all.length; i++) if (all[i] == '\r' && all[i + 1] == '\n' && all[i + 2] == '\r' && all[i + 3] == '\n') { split = i; break; }
            String headers = new String(all, 0, split, StandardCharsets.UTF_8);
            byte[] payload = java.util.Arrays.copyOfRange(all, Math.min(all.length, split + 4), all.length);
            int status = 500;
            try { status = Integer.parseInt(headers.split(" ")[1]); } catch (Exception ignored) {}
            String type = "", disp = "";
            for (String h : headers.split("\r\n")) {
                String low = h.toLowerCase(Locale.US);
                if (low.startsWith("content-type:")) type = h.substring(13).trim();
                if (low.startsWith("content-disposition:")) disp = h.substring(20).trim();
            }
            if (payload.length > RELAY_MAX) return a.put("status", 413).put("type", "application/json").put("b64", false)
                    .put("body", Desk.err("Too big to come through the relay (5 MB at most).").toString());
            boolean text = type.startsWith("text/") || type.startsWith("application/json");
            a.put("status", status).put("type", type).put("disp", disp).put("b64", !text)
                    .put("body", text ? new String(payload, StandardCharsets.UTF_8) : android.util.Base64.encodeToString(payload, android.util.Base64.NO_WRAP));
        } catch (Throwable e) {                                                // a huge file can run out of memory
            try { a.put("status", 500).put("type", "application/json").put("b64", false).put("body", Desk.err("The phone tripped: " + e.getMessage()).toString()); } catch (Exception ignored) {}
        }
        return a;
    }

    /** POST /api/upload?name=…: the body is the file. Signed-in pages only, like every other post. */
    private void upload(Socket s, String target, Map<String, String> head, InputStream in, long len) throws Exception {
        String token = cookie(head.get("cookie"), "t");
        if (!"1".equals(head.get("x-texts")) || token == null || !valid(token)) { json(s, 401, new JSONObject().put("error", "code")); return; }
        busy();
        if (len <= 0) { json(s, 400, Desk.err("That file is empty.")); return; }
        if (len > Desk.MAX_UPLOAD) { json(s, 413, Desk.err("That's too big (500 MB at most).")); return; }
        lastUsed = System.currentTimeMillis();
        s.setSoTimeout(60_000);
        int q = target.indexOf('?');
        String name = params(q >= 0 ? target.substring(q + 1) : "").getOrDefault("name", "file");
        try {
            JSONObject r = Desk.receive(this, name, head.get("content-type"), in, len);
            lastUsed = System.currentTimeMillis();
            json(s, r.has("error") ? 400 : 200, r);
        } catch (Exception e) {
            json(s, 500, Desk.err("The phone couldn't save it: " + e.getMessage()));
        }
    }

    private static String safe(String n) { return n.replaceAll("[\"\\\\\r\n]", "_"); }

    private static void login(Context c, Socket s, String typed) throws Exception {
        synchronized (TextsServer.class) {
            long now = System.currentTimeMillis();
            if (now < lockedUntil) { json(s, 429, new JSONObject().put("error", "Too many wrong codes. Wait a minute, then use the new code on the phone.")); return; }
            if (!typed.equals(code)) {
                if (++wrong >= 5) { wrong = 0; lockedUntil = now + 60_000; newCode(); }
                json(s, 401, new JSONObject().put("error", "That's not the code on the phone."));
                return;
            }
            wrong = 0;
        }
        byte[] r = new byte[24];
        RANDOM.nextBytes(r);
        StringBuilder t = new StringBuilder();
        for (byte b : r) t.append(String.format(Locale.US, "%02x", b));
        tokens.add(t.toString());
        since.put(t.toString(), System.currentTimeMillis());
        saveTokens(c);
        lastUsed = System.currentTimeMillis();
        send(s, 200, "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8),
                "Set-Cookie: t=" + t + "; Path=/; Max-Age=" + (MONTH / 1000) + "; HttpOnly; SameSite=Strict\r\n");
    }

    // ---------------------------------------------------------------- plumbing
    /** The phone's Messages keeps drafts here, by number with only digits and +. */
    private static android.content.SharedPreferences drafts(Context c) { return c.getSharedPreferences("sms_drafts", MODE_PRIVATE); }

    private static String key(String address) { return address.replaceAll("[^0-9+]", ""); }

    private byte[] asset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toByteArray();
        }
    }

    private static void json(Socket s, int status, JSONObject o) throws Exception {
        send(s, status, "application/json; charset=utf-8", o.toString().getBytes(StandardCharsets.UTF_8), null);
    }

    private static void send(Socket s, int status, String type, byte[] body, String extra) throws Exception {
        String reason = status == 200 ? "OK" : status == 401 ? "Unauthorized" : status == 404 ? "Not Found" : "Error";
        String h = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nConnection: close\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
                + (type.startsWith("text/html") ? "Content-Security-Policy: default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self' 'unsafe-inline'; img-src 'self'\r\n" : "")
                + (extra == null ? "Cache-Control: no-store\r\n" : extra) + "\r\n";
        OutputStream o = s.getOutputStream();
        o.write(h.getBytes(StandardCharsets.UTF_8));
        o.write(body);
        o.flush();
    }

    private static String readLine(InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) >= 0; ) {
            if (c == '\n') return b.toString();
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) return null;
        }
        return b.length() == 0 ? null : b.toString();
    }

    private static Map<String, String> params(String q) {
        Map<String, String> m = new HashMap<>();
        for (String kv : q.split("&")) {
            int k = kv.indexOf('=');
            if (k <= 0) continue;
            try { m.put(kv.substring(0, k), URLDecoder.decode(kv.substring(k + 1), "UTF-8")); } catch (Exception ignored) {}
        }
        return m;
    }

    private static String cookie(String header, String name) {
        if (header == null) return null;
        for (String part : header.split(";")) {
            String p = part.trim();
            if (p.startsWith(name + "=")) return p.substring(name.length() + 1);
        }
        return null;
    }
}
