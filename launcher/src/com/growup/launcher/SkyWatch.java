package com.growup.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * The aurora knock. On a dark night with the Kp up and the sky clear enough, HOME gets a red line and the
 * phone one quiet notification (once a night, never in the bright summer). The check runs about hourly with
 * the network on; in daylight it stops straight away without going online.
 */
public class SkyWatch extends JobService {
    private static final int JOB = 4711, NOTE = 7201;
    private static final String CHANNEL = "sky";

    /** The line for HOME, or null: no good chance, too late in the night, or summer's light nights. */
    static String tonight(Context c) {
        SharedPreferences p = Weather.prefs(c);
        long now = System.currentTimeMillis();
        if (p.getLong("kp_at", 0) < now - 12L * 3600_000) return null;          // old reading: say nothing
        int kp10 = p.getInt("kp", 0), cloud = p.getInt("cloud_night", -1);
        if (Daylight.seconds(Calendar.getInstance(), Config.LATITUDE) > 19 * 3600) return null;   // no real dark
        if (!evening(p)) return null;
        String kp = "KP " + (kp10 / 10) + "." + (kp10 % 10);
        if (kp10 >= 50) return "AURORA STORM · LOOK UP · " + kp + (cloud >= 0 ? " · " + cloud + "% CLOUD" : "");
        if (kp10 >= 30 && cloud >= 0 && cloud <= 50) return "AURORA LIKELY TONIGHT · " + kp + " · " + cloud + "% CLOUD";
        return null;
    }

    /** From three hours before sunset until sunrise. */
    private static boolean evening(SharedPreferences p) {
        String rise = p.getString("sunrise", ""), set = p.getString("sunset", "");
        if (rise.length() != 5 || set.length() != 5) return false;
        int now = minutes(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
        return now >= minutes(set) - 180 || now < minutes(rise);
    }

    /** Dark now: after sunset or before sunrise. */
    private static boolean dark(SharedPreferences p) {
        String rise = p.getString("sunrise", ""), set = p.getString("sunset", "");
        if (rise.length() != 5 || set.length() != 5) return false;
        int now = minutes(new SimpleDateFormat("HH:mm", Locale.US).format(new Date()));
        return now >= minutes(set) + 30 || now < minutes(rise) - 30;
    }

    private static int minutes(String hm) {
        try { return Integer.parseInt(hm.substring(0, 2)) * 60 + Integer.parseInt(hm.substring(3, 5)); }
        catch (Exception e) { return 0; }
    }

    /** Hourly, with the network, kept over restarts. Off when the aurora tick is off in setup. */
    static void arm(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!Sections.on(c, "aurora") || !Sections.on(c, "auroraknock")) { js.cancel(JOB); return; }
        if (js.getPendingJob(JOB) != null) return;
        try {
            js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, SkyWatch.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(60 * 60_000L, 20 * 60_000L)
                    .setPersisted(true)
                    .build());
        } catch (Exception ignored) {}
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        final Context c = getApplicationContext();
        if (!dark(Weather.prefs(c)) || told(c)) return false;          // daylight, or already knocked tonight
        Weather.refresh(c, () -> {
            try { knock(c); } catch (Exception ignored) {}
            jobFinished(params, false);
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return false; }

    /** The evening this night belongs to: before noon, it's still last night. */
    private static String night() {
        Calendar n = Calendar.getInstance();
        if (n.get(Calendar.HOUR_OF_DAY) < 12) n.add(Calendar.DAY_OF_YEAR, -1);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(n.getTime());
    }

    private static boolean told(Context c) { return night().equals(Weather.prefs(c).getString("sky_told", "")); }

    /** One quiet notification a night, while it's dark and the line on HOME would show. */
    static void knock(Context c) {
        SharedPreferences p = Weather.prefs(c);
        String line = tonight(c);
        if (line == null || !dark(p) || told(c)) return;
        p.edit().putString("sky_told", night()).apply();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Aurora", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 31, new Intent(c, LauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String[] parts = line.split(" · ", 2);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.star_on)
                .setContentTitle(parts[0].charAt(0) + parts[0].substring(1).toLowerCase(Locale.US))
                .setContentText((parts.length > 1 ? parts[1].toLowerCase(Locale.US).replace("kp", "Kp") : "")
                        + " · dark till " + p.getString("sunrise", ""))
                .setContentIntent(open)
                .setAutoCancel(true);
        try { nm.notify(NOTE, b.build()); } catch (Exception ignored) {}
    }
}
