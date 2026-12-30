package com.growup.launcher;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.util.Calendar;
import java.util.Locale;

/**
 * The 2 pm walk: one plain note on work days (Monday to Friday) with what it's like outside and when the
 * light goes. No streaks, no cheering. It clears itself after 45 minutes. Off in settings ("walk").
 */
public class Walk extends BroadcastReceiver {
    static final int HOUR = 14;
    private static final String CHANNEL = "walk";
    private static final int NOTE = 7140;

    /** The next weekday at 2 pm, set again after each one (and at boot, and when the launcher opens). */
    static void arm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = intent(c);
        am.cancel(pi);
        if (!Sections.on(c, "walk")) return;
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next(System.currentTimeMillis()), pi); } catch (Exception ignored) {}
    }

    static long next(long now) {
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(now);
        k.set(Calendar.HOUR_OF_DAY, HOUR);
        k.set(Calendar.MINUTE, 0);
        k.set(Calendar.SECOND, 0);
        k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= now) k.add(Calendar.DAY_OF_MONTH, 1);
        while (!workday(k)) k.add(Calendar.DAY_OF_MONTH, 1);
        return k.getTimeInMillis();
    }

    static boolean workday(Calendar k) {
        int d = k.get(Calendar.DAY_OF_WEEK);
        return d != Calendar.SATURDAY && d != Calendar.SUNDAY;
    }

    private static PendingIntent intent(Context c) {
        return PendingIntent.getBroadcast(c, 71, new Intent(c, Walk.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** "−18°, feels −24 · dark at 4:38": only what's known and fresh (weather from the last 3 hours, sunset from today). */
    static String line(Context c, long now) {
        SharedPreferences w = Weather.prefs(c);
        StringBuilder b = new StringBuilder();
        long at = w.getLong("at", 0);
        if (at > 0 && now - at < 3 * 3600_000L && w.contains("temp")) {
            int t = w.getInt("temp", 0), f = w.getInt("feels", t);
            b.append(deg(t));
            if (Math.abs(f - t) >= 3) b.append(", feels ").append(deg(f));
        }
        Calendar a = Calendar.getInstance(), n = Calendar.getInstance();
        a.setTimeInMillis(at);
        n.setTimeInMillis(now);
        String set = w.getString("sunset", "");
        if (at > 0 && a.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR) && set.matches("\\d\\d:\\d\\d")) {
            if (b.length() > 0) b.append(" · ");
            b.append("dark at ").append(clock(set));
        }
        return b.toString();
    }

    private static String deg(int t) { return (t < 0 ? "\u2212" + (-t) : String.valueOf(t)) + "\u00B0"; }

    private static String clock(String hhmm) {
        if (Config.CLOCK_24H) return hhmm;
        int h = Integer.parseInt(hhmm.substring(0, 2));
        return (h % 12 == 0 ? 12 : h % 12) + hhmm.substring(2);
    }

    static void note(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "2 pm walk", NotificationManager.IMPORTANCE_DEFAULT));
        String l = line(c, System.currentTimeMillis());
        Notification.Builder n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentTitle("Walk")
                .setContentText(l.isEmpty() ? "Twenty minutes outside." : l)
                .setTimeoutAfter(45 * 60_000L)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        try { nm.notify(NOTE, n.build()); } catch (Exception ignored) {}
    }

    @Override public void onReceive(Context c, Intent i) {
        Calendar k = Calendar.getInstance();
        if (Sections.on(c, "walk") && workday(k) && !Sabbath.now(c)) note(c);
        arm(c);
    }
}
