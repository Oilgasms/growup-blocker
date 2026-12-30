package com.growup.launcher;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * The launcher's own clock: alarms that really ring, your own named timers (several at once),
 * a stopwatch and other cities. Everything lives in one small prefs file; each alarm and running
 * timer is handed to AlarmManager as an alarm clock, which opens RingActivity at the time.
 */
final class Clock {
    private Clock() {}

    static final String PREFS = "clock";

    /** days: bit 0 = Monday … bit 6 = Sunday; 0 = once (then it turns itself off). */
    static final class Alarm {
        int id, h, m, days;
        boolean on = true;
    }

    /** A timer you keep: "tea  3:00". */
    static final class Preset {
        String name;
        int secs;
    }

    /** A timer counting down: ends at a time, or paused with some left. */
    static final class Running {
        int id, secs;
        String name;
        long ends, left = -1;                       // left >= 0: paused
        long remaining(long now) { return left >= 0 ? left : Math.max(0, ends - now); }
    }

    private static SharedPreferences p(Context c) { return prefs(c, PREFS); }

    private static volatile boolean moved;

    /**
     * Settings files by name; the clock's own lives in the phone's device storage, which can be read before the
     * phone is first unlocked: after a restart in the night (an update), the alarms are set again and ring
     * without waiting for your PIN. The first time, the old file is moved over.
     */
    static SharedPreferences prefs(Context c, String name) {
        if (!PREFS.equals(name)) return c.getSharedPreferences(name, Context.MODE_PRIVATE);
        Context dc = c.createDeviceProtectedStorageContext();
        if (!moved) {
            try {
                SharedPreferences dp = dc.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                if (!dp.getBoolean("moved", false)) {
                    if (!dc.moveSharedPreferencesFrom(c, PREFS)) throw new IllegalStateException("locked");
                    dc.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("moved", true).commit();
                }
                moved = true;
            } catch (Exception ignored) {}                     // still locked: the old file moves after unlocking
        }
        return dc.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Where the device-storage settings files are (for backups). */
    static File deviceDir(Context c) { return new File(c.createDeviceProtectedStorageContext().getDataDir(), "shared_prefs"); }

    static int nextId(Context c) {
        int id = p(c).getInt("id", 1);
        p(c).edit().putInt("id", id + 1).apply();
        return id;
    }

    // ---------------------------------------------------------------- alarms
    static List<Alarm> alarms(Context c) {
        List<Alarm> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("alarms", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Alarm x = new Alarm();
                x.id = o.getInt("id");
                x.h = o.getInt("h");
                x.m = o.getInt("m");
                x.days = o.optInt("days", 0);
                x.on = o.optBoolean("on", true);
                out.add(x);
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out, new java.util.Comparator<Alarm>() {
            public int compare(Alarm a, Alarm b) { return (a.h * 60 + a.m) - (b.h * 60 + b.m); }
        });
        return out;
    }

    static void saveAlarms(Context c, List<Alarm> list) {
        JSONArray a = new JSONArray();
        try {
            for (Alarm x : list) a.put(new JSONObject().put("id", x.id).put("h", x.h).put("m", x.m).put("days", x.days).put("on", x.on));
        } catch (Exception ignored) {}
        p(c).edit().putString("alarms", a.toString()).apply();
        schedule(c);
    }

    /** The desk's quick buttons: turn on the alarm at h:m, or add one that rings once. */
    static Alarm addOnce(Context c, int h, int m) {
        List<Alarm> list = alarms(c);
        for (Alarm a : list) if (a.h == h && a.m == m) { a.on = true; saveAlarms(c, list); return a; }
        Alarm a = new Alarm();
        a.id = nextId(c);
        a.h = h;
        a.m = m;
        list.add(a);
        saveAlarms(c, list);
        return a;
    }

    /** Monday = 0 … Sunday = 6. */
    static int dayIndex(Calendar cal) { return (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7; }

    /** When it rings next, after now. */
    static long next(Alarm a, long now) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.HOUR_OF_DAY, a.h);
        cal.set(Calendar.MINUTE, a.m);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_YEAR, 1);
        if (a.days != 0)
            for (int i = 0; i < 7 && (a.days & (1 << dayIndex(cal))) == 0; i++) cal.add(Calendar.DAY_OF_YEAR, 1);
        return cal.getTimeInMillis();
    }

    static String days(int days) {
        if (days == 0) return "once";
        if (days == 0x7F) return "every day";
        if (days == 0x1F) return "weekdays";
        if (days == 0x60) return "weekends";
        String[] n = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 7; i++) if ((days & (1 << i)) != 0) b.append(b.length() > 0 ? " " : "").append(n[i]);
        return b.toString();
    }

    static String hm(int h, int m) {
        return Config.CLOCK_24H ? String.format(Locale.US, "%02d:%02d", h, m)
                : String.format(Locale.US, "%d:%02d", h % 12 == 0 ? 12 : h % 12, m) + (h < 12 ? " am" : " pm");
    }

    /** "in 7 h 43 m" */
    static String until(long t, long now) {
        long min = Math.max(0, (t - now + 59_999) / 60_000);
        if (min < 60) return "in " + min + " m";
        if (min < 24 * 60) return "in " + (min / 60) + " h " + (min % 60) + " m";
        return "in " + (min / 1440) + " d " + ((min % 1440) / 60) + " h";
    }

    // ---------------------------------------------------------------- timers
    static List<Preset> presets(Context c) {
        List<Preset> out = new ArrayList<>();
        String raw = p(c).getString("presets", null);
        if (raw == null) raw = "[{\"n\":\"tea\",\"s\":180},{\"n\":\"eggs\",\"s\":420},{\"n\":\"pasta\",\"s\":600},"
                + "{\"n\":\"focus\",\"s\":1500},{\"n\":\"laundry\",\"s\":2700}]";
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                Preset x = new Preset();
                x.name = a.getJSONObject(i).getString("n");
                x.secs = a.getJSONObject(i).getInt("s");
                out.add(x);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void savePresets(Context c, List<Preset> list) {
        JSONArray a = new JSONArray();
        try {
            for (Preset x : list) a.put(new JSONObject().put("n", x.name).put("s", x.secs));
        } catch (Exception ignored) {}
        p(c).edit().putString("presets", a.toString()).apply();
    }

    static List<Running> running(Context c) {
        List<Running> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p(c).getString("running", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Running r = new Running();
                r.id = o.getInt("id");
                r.name = o.getString("n");
                r.secs = o.getInt("s");
                r.ends = o.getLong("e");
                r.left = o.optLong("l", -1);
                out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static void saveRunning(Context c, List<Running> list) {
        JSONArray a = new JSONArray();
        try {
            for (Running r : list) a.put(new JSONObject().put("id", r.id).put("n", r.name).put("s", r.secs).put("e", r.ends).put("l", r.left));
        } catch (Exception ignored) {}
        p(c).edit().putString("running", a.toString()).apply();
        schedule(c);
    }

    static Running startTimer(Context c, String name, int secs) {
        List<Running> list = running(c);
        Running r = new Running();
        r.id = nextId(c);
        r.name = name;
        r.secs = secs;
        r.ends = System.currentTimeMillis() + secs * 1000L;
        list.add(r);
        saveRunning(c, list);
        return r;
    }

    static void removeTimer(Context c, int id) {
        List<Running> list = running(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id == id) list.remove(i);
        saveRunning(c, list);
    }

    /** "3:00", "1:20:00" */
    static String dur(long secs) {
        long h = secs / 3600, m = (secs % 3600) / 60, s = secs % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s) : String.format(Locale.US, "%d:%02d", m, s);
    }

    /** What you typed as a length: "3" (minutes), "3:30", "1:20:00", "90s", "1h20", "1h 20m", "45m". -1 if unreadable. */
    static int parse(String s) {
        s = s.trim().toLowerCase(Locale.US).replace(" ", "");
        if (s.isEmpty()) return -1;
        try {
            if (s.matches("\\d+")) return Integer.parseInt(s) * 60;
            if (s.matches("\\d+(:\\d{1,2}){1,2}")) {
                String[] p = s.split(":");
                int t = 0;
                for (String x : p) t = t * 60 + Integer.parseInt(x);
                return t;               // m:ss or h:mm:ss
            }
            if (!s.matches("(\\d+[hms]?)+")) return -1;           // 1h20, 1h20m, 45m, 90s, 2m30s
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)([hms]?)").matcher(s);
            int t = 0;
            char last = 0;
            while (m.find()) {
                int n = Integer.parseInt(m.group(1));
                char u = m.group(2).isEmpty() ? (last == 'h' ? 'm' : last == 'm' ? 's' : 'm') : m.group(2).charAt(0);
                t += u == 'h' ? n * 3600 : u == 'm' ? n * 60 : n;
                last = u;
            }
            return t > 0 ? t : -1;
        } catch (Exception ignored) {}
        return -1;
    }

    // ---------------------------------------------------------------- stopwatch
    static long watchStarted(Context c) { return p(c).getLong("w_start", -1); }
    static long watchBanked(Context c) { return p(c).getLong("w_acc", 0); }
    static long watchElapsed(Context c, long now) {
        long st = watchStarted(c);
        return watchBanked(c) + (st >= 0 ? now - st : 0);
    }
    static void watchToggle(Context c) {
        long now = System.currentTimeMillis(), st = watchStarted(c);
        if (st >= 0) p(c).edit().putLong("w_acc", watchBanked(c) + now - st).putLong("w_start", -1).apply();
        else p(c).edit().putLong("w_start", now).apply();
    }
    static void watchReset(Context c) { p(c).edit().remove("w_acc").remove("w_start").remove("w_laps").apply(); }
    static void watchLap(Context c) {
        String l = p(c).getString("w_laps", "");
        p(c).edit().putString("w_laps", (l.isEmpty() ? "" : l + ",") + watchElapsed(c, System.currentTimeMillis())).apply();
    }
    static List<Long> laps(Context c) {
        List<Long> out = new ArrayList<>();
        for (String s : p(c).getString("w_laps", "").split(",")) if (!s.isEmpty()) out.add(Long.parseLong(s));
        return out;
    }

    // ---------------------------------------------------------------- other cities
    static List<String> cities(Context c) {
        List<String> out = new ArrayList<>();
        for (String s : p(c).getString("cities", "America/Vancouver,America/Toronto,Europe/London").split(","))
            if (!s.isEmpty()) out.add(s);
        return out;
    }

    static void saveCities(Context c, List<String> list) {
        StringBuilder b = new StringBuilder();
        for (String s : list) b.append(b.length() > 0 ? "," : "").append(s);
        p(c).edit().putString("cities", b.toString()).apply();
    }

    static String city(String zone) {
        String n = zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
        return n;
    }

    // ---------------------------------------------------------------- ringing
    /** Hand every alarm that's on, and every running timer, to the system. Call after any change. */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        for (String code : p(c).getString("codes", "").split(",")) {   // forget what was set before
            if (code.isEmpty()) continue;
            PendingIntent old = ring(c, Integer.parseInt(code), null, 0, PendingIntent.FLAG_NO_CREATE);
            if (old != null) { am.cancel(old); old.cancel(); }
        }
        StringBuilder codes = new StringBuilder();
        long now = System.currentTimeMillis();
        for (Alarm a : alarms(c)) {
            if (!a.on) continue;
            int code = 1000 + a.id;
            set(c, am, next(a, now), ring(c, code, "alarm", a.id, PendingIntent.FLAG_UPDATE_CURRENT));
            codes.append(code).append(',');
        }
        for (Running r : running(c)) {
            if (r.left >= 0) continue;
            int code = 1000 + r.id;
            set(c, am, Math.max(now + 500, r.ends), ring(c, code, "timer", r.id, PendingIntent.FLAG_UPDATE_CURRENT));
            codes.append(code).append(',');
        }
        p(c).edit().putString("codes", codes.toString()).apply();
    }

    private static PendingIntent ring(Context c, int code, String kind, int id, int flags) {
        Intent i = new Intent(c, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (kind != null) i.putExtra("kind", kind).putExtra("id", id);
        return PendingIntent.getActivity(c, code, i, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void set(Context c, AlarmManager am, long t, PendingIntent op) {
        PendingIntent show = PendingIntent.getActivity(c, 7, new Intent(c, ClockActivity.class), PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, op);
            else am.setAlarmClock(new AlarmManager.AlarmClockInfo(t, show), op);
        } catch (Exception e) {
            am.set(AlarmManager.RTC_WAKEUP, t, op);
        }
    }

    /** After a restart, a clock change or an update: set everything again. */
    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            schedule(c);                                     // works before unlocking too (device storage)
            try { Sabbath.arm(c); } catch (Exception ignored) {}
            try { Walk.arm(c); } catch (Exception ignored) {}   // (needs the phone unlocked once: settings)
            String a = i == null ? "" : String.valueOf(i.getAction());
            if (a.equals(Intent.ACTION_BOOT_COMPLETED) || a.equals(Intent.ACTION_MY_PACKAGE_REPLACED)) TextsServer.restore(c);
        }
    }
}
