package com.growup.launcher;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Sabbath: from Saturday sunset to Sunday sunset (or all of Sunday, with its setup tick), the phone goes quiet.
 * Only messages come through (texts, Messenger, WhatsApp, Signal), and calls and alarms as always; every other app's
 * notifications are snoozed until it ends, not lost. One gentle note when it begins, and a line on HOME.
 */
final class Sabbath {
    private Sabbath() {}

    private static final int NOTE = 7301;
    private static final String CHANNEL = "sabbath";

    /** Apps that may still reach you. */
    private static final String[] LET = {"com.facebook.orca", "com.whatsapp", "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.android.mms",
            "com.samsung.android.messaging", "com.android.server.telecom", "com.google.android.dialer", "com.android.phone",
            "com.android.dialer", "com.google.android.deskclock", "com.android.deskclock", "android", "com.android.systemui"};

    static boolean on(Context c) { return Sections.on(c, "sabbath"); }

    /** Sunset on that day here, near enough: solar noon (from the longitude) plus half the day's light. */
    static Calendar sunset(Calendar day) {
        Calendar s = (Calendar) day.clone();
        s.set(Calendar.HOUR_OF_DAY, 0); s.set(Calendar.MINUTE, 0); s.set(Calendar.SECOND, 0); s.set(Calendar.MILLISECOND, 0);
        double offH = TimeZone.getDefault().getOffset(s.getTimeInMillis()) / 3600_000.0;
        double noonH = 12 + offH - Config.LONGITUDE / 15.0;              // Whitehorse: about 13:00 in winter
        double light = Daylight.seconds(day, Config.LATITUDE);
        s.add(Calendar.SECOND, (int) Math.round(noonH * 3600 + light / 2));
        return s;
    }

    /** [start, end] of the sabbath now or next. */
    static long[] window(Context c, long now) {
        boolean sundayOnly = Sections.on(c, "sabbathsunday");
        Calendar k = Calendar.getInstance();
        k.setTimeInMillis(now);
        for (int i = -1; i < 8; i++) {                                   // from yesterday on: one that's on now, or the next
            Calendar sat = (Calendar) k.clone();
            sat.add(Calendar.DAY_OF_YEAR, i);
            if (sat.get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY) continue;
            Calendar sun = (Calendar) sat.clone();
            sun.add(Calendar.DAY_OF_YEAR, 1);
            long start, end;
            if (sundayOnly) {
                Calendar a = (Calendar) sun.clone(); a.set(Calendar.HOUR_OF_DAY, 0); a.set(Calendar.MINUTE, 0); a.set(Calendar.SECOND, 0); a.set(Calendar.MILLISECOND, 0);
                start = a.getTimeInMillis();
                a.add(Calendar.DAY_OF_YEAR, 1);                          // midnight to midnight, a clock change or not
                end = a.getTimeInMillis();
            } else {
                start = sunset(sat).getTimeInMillis();
                end = sunset(sun).getTimeInMillis();
            }
            if (end > now) return new long[]{start, end};
        }
        return new long[]{Long.MAX_VALUE, Long.MAX_VALUE};
    }

    static boolean now(Context c) {
        if (!on(c)) return false;
        long t = System.currentTimeMillis();
        long[] w = window(c, t);
        return t >= w[0] && t < w[1];
    }

    static long ends(Context c) { return window(c, System.currentTimeMillis())[1]; }

    /** "SABBATH · REST · TILL 4:12 PM SUN" */
    static String line(Context c) {
        String t = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm EEE" : "h:mm a EEE", Locale.US).format(ends(c));
        return "SABBATH · REST · TILL " + t.toUpperCase(Locale.US);
    }

    /** May this app's notification come through now? */
    static boolean lets(Context c, String pkg) {
        if (pkg == null || pkg.equals(c.getPackageName())) return true;
        for (String p : LET) if (p.equals(pkg)) return true;
        String sms = null;
        try { sms = Telephony.Sms.getDefaultSmsPackage(c); } catch (Exception ignored) {}
        return pkg.equals(sms);
    }

    /** The bell at the start (and a check at the end), set again each time. */
    static void arm(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 41, new Intent(c, Bell.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.cancel(pi);
        if (!on(c)) return;
        long now = System.currentTimeMillis();
        long[] w = window(c, now);
        long at = now < w[0] ? w[0] : w[1] + 60_000;
        if (at == Long.MAX_VALUE) return;
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi); } catch (Exception ignored) {}
    }

    /** One quiet note a sabbath. */
    static void greet(Context c) {
        if (!now(c)) return;
        android.content.SharedPreferences p = c.getSharedPreferences("sabbath", Context.MODE_PRIVATE);
        long w = window(c, System.currentTimeMillis())[0];
        if (p.getLong("told", 0) == w) return;
        p.edit().putLong("told", w).apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Sabbath", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(c, 42, new Intent(c, LauncherActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String till = new SimpleDateFormat(Config.CLOCK_24H ? "EEEE HH:mm" : "EEEE h:mm a", Locale.US).format(ends(c));
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_low_battery)
                .setContentTitle("It's the Sabbath. Rest well.")
                .setContentText("Only messages come through till " + till + ".")
                .setStyle(new Notification.BigTextStyle().bigText("Only messages come through till " + till
                        + ". The rest will be waiting after.\n\n\u201CCome to me, all you who are weary and burdened, and I will give you rest.\u201D Matthew 11:28"))
                .setContentIntent(open).setAutoCancel(true).build();
        try { nm.notify(NOTE, n); } catch (Exception ignored) {}
    }

    public static class Bell extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            greet(c);
            NotifService.hushAll(c);                   // what's already showing goes quiet too
            arm(c);                                    // the next one
        }
    }
}
