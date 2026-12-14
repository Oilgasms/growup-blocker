package com.growup.launcher;

import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Focus: turns on Do Not Disturb (alarms still ring, starred contacts per your DND settings)
 * for N minutes, then turns it back off by itself.
 */
public class Focus extends BroadcastReceiver {
    private static final String PREFS = "focus";

    static boolean allowed(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    static long until(Context c) {
        long u = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("until", 0);
        return u > System.currentTimeMillis() ? u : 0;
    }

    static void start(Context c, int minutes) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY);
        long until = System.currentTimeMillis() + minutes * 60000L;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("until", until).apply();
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, endIntent(c));
    }

    static void stop(Context c) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("until", 0).apply();
        try {
            ((AlarmManager) c.getSystemService(Context.ALARM_SERVICE)).cancel(endIntent(c));
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE))
                    .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        } catch (Exception ignored) {}
    }

    private static PendingIntent endIntent(Context c) {
        return PendingIntent.getBroadcast(c, 0, new Intent(c, Focus.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context c, Intent i) {
        stop(c);
        c.sendBroadcast(new Intent(NotifService.ACTION).setPackage(c.getPackageName()));   // redraw home
    }
}
