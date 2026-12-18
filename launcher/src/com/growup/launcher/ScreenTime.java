package com.growup.launcher;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Process;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Time on the phone today, from Android's own usage records (needs "Usage access", turned on once).
 * Counts time each app was on screen since midnight. The launcher itself doesn't count, since
 * it's also the lock screen. Read on the phone only; nothing leaves it.
 */
final class ScreenTime {
    private ScreenTime() {}

    static final class App {
        final String pkg, label;
        final long ms;
        App(String pkg, String label, long ms) { this.pkg = pkg; this.label = label; this.ms = ms; }
    }

    static boolean allowed(Context c) {
        try {
            AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Per-app time on screen today, biggest first. Empty if Usage access is off. */
    static List<App> today(Context c) {
        List<App> out = new ArrayList<App>();
        if (!allowed(c)) return out;
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis(), now = System.currentTimeMillis();

        Map<String, Long> total = new HashMap<String, Long>();
        Map<String, Long> open = new HashMap<String, Long>();
        try {
            UsageStatsManager um = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            UsageEvents ev = um.queryEvents(start, now);
            UsageEvents.Event e = new UsageEvents.Event();
            String self = c.getPackageName();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                String p = e.getPackageName();
                int t = e.getEventType();
                long ts = e.getTimeStamp();
                if (t == UsageEvents.Event.ACTIVITY_RESUMED) {
                    if (!p.equals(self) && !open.containsKey(p)) open.put(p, ts);
                } else if (t == UsageEvents.Event.ACTIVITY_PAUSED || t == 23 /* ACTIVITY_STOPPED */) {
                    Long s = open.remove(p);
                    if (s != null) add(total, p, ts - s);
                } else if (t == 16 /* SCREEN_NON_INTERACTIVE */) {
                    for (Map.Entry<String, Long> o : open.entrySet()) add(total, o.getKey(), ts - o.getValue());
                    open.clear();
                }
            }
            for (Map.Entry<String, Long> o : open.entrySet()) add(total, o.getKey(), now - o.getValue());
        } catch (Exception ignored) {
            return out;
        }

        PackageManager pm = c.getPackageManager();
        for (Map.Entry<String, Long> t : total.entrySet()) {
            if (t.getValue() < 30000) continue;               // ignore blips under 30 s
            String label;
            try { label = pm.getApplicationLabel(pm.getApplicationInfo(t.getKey(), 0)).toString(); }
            catch (Exception e) { label = t.getKey(); }
            out.add(new App(t.getKey(), label.toLowerCase(java.util.Locale.US), t.getValue()));
        }
        Collections.sort(out, new Comparator<App>() {
            public int compare(App a, App b) { return Long.compare(b.ms, a.ms); }
        });
        return out;
    }

    /** Time on screen for each of the last n days (oldest first, today last), each app by day, and
     *  unlocks by day. Android keeps about a week or two of
     *  detail, so the oldest days can read as nothing. */
    static final class History {
        long[] days;
        final Map<String, long[]> apps = new HashMap<String, long[]>();   // per app, per day, today last
        final Map<String, String> labels = new HashMap<String, String>();
        int[] pickups;                                                    // unlocks per day (Android 9+), or null
    }

    static History history(Context c, int n) {
        History h = new History();
        h.days = new long[n];
        if (!allowed(c)) return h;
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long[] mid = new long[n + 1];                     // midnights: mid[i] starts day i, mid[n] = now
        mid[n - 1] = cal.getTimeInMillis();
        for (int i = n - 2; i >= 0; i--) { cal.add(Calendar.DAY_OF_YEAR, -1); mid[i] = cal.getTimeInMillis(); }
        long now = System.currentTimeMillis();
        mid[n] = now;
        Map<String, Long> open = new HashMap<String, Long>();
        int[] pick = new int[n];
        try {
            UsageStatsManager um = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            UsageEvents ev = um.queryEvents(mid[0], now);
            UsageEvents.Event e = new UsageEvents.Event();
            String self = c.getPackageName();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                String p = e.getPackageName();
                int t = e.getEventType();
                long ts = e.getTimeStamp();
                if (t == UsageEvents.Event.ACTIVITY_RESUMED) {
                    if (!p.equals(self) && !open.containsKey(p)) open.put(p, ts);
                } else if (t == UsageEvents.Event.ACTIVITY_PAUSED || t == 23) {
                    Long s = open.remove(p);
                    if (s != null) spread(h, mid, p, s, ts);
                } else if (t == 16) {
                    for (Map.Entry<String, Long> o : open.entrySet()) spread(h, mid, o.getKey(), o.getValue(), ts);
                    open.clear();
                } else if (t == 18 /* KEYGUARD_HIDDEN: an unlock */) {
                    for (int i = n - 1; i >= 0; i--) if (ts >= mid[i]) { pick[i]++; break; }
                }
            }
            for (Map.Entry<String, Long> o : open.entrySet()) spread(h, mid, o.getKey(), o.getValue(), now);
        } catch (Exception ignored) {
            return h;
        }
        h.pickups = android.os.Build.VERSION.SDK_INT >= 28 ? pick : null;
        PackageManager pm = c.getPackageManager();
        for (String k : h.apps.keySet()) {
            String label;
            try { label = pm.getApplicationLabel(pm.getApplicationInfo(k, 0)).toString(); }
            catch (Exception ex) { label = k; }
            h.labels.put(k, label);
        }
        return h;
    }

    private static void spread(History h, long[] mid, String p, long s, long e) {
        int n = h.days.length;
        for (int i = 0; i < n; i++) {
            long a = Math.max(s, mid[i]), b = Math.min(e, mid[i + 1]);
            if (b <= a) continue;
            h.days[i] += b - a;
            long[] w = h.apps.get(p);
            if (w == null) { w = new long[n]; h.apps.put(p, w); }
            w[i] += b - a;
        }
    }

    static long sum(List<App> apps) {
        long s = 0;
        for (App a : apps) s += a.ms;
        return s;
    }

    /** "1h 12m" / "38m" */
    static String format(long ms) {
        long m = Math.round(ms / 60000.0);
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
    }

    private static void add(Map<String, Long> m, String k, long v) {
        if (v <= 0) return;
        Long o = m.get(k);
        m.put(k, (o == null ? 0 : o) + v);
    }
}
