package com.growup.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Things sent from the computer page: words (k "text") and files (k "file": name, mime, uri, size; a text file
 * becomes a note, with its note file in "note"). Newest first, kept until you let them go. "seen" once looked at.
 */
final class Drops {
    private Drops() {}

    private static final String CH = "drops";

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("drops", Context.MODE_PRIVATE); }

    static synchronized JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private static synchronized void put(Context c, JSONArray l) { prefs(c).edit().putString("list", l.toString()).apply(); }

    static int unseen(Context c) {
        JSONArray l = all(c);
        int n = 0;
        for (int i = 0; i < l.length(); i++) if (!l.optJSONObject(i).optBoolean("seen")) n++;
        return n;
    }

    static synchronized void addText(Context c, String text) {
        try { add(c, new JSONObject().put("k", "text").put("text", text)); } catch (Exception ignored) {}
        notify(c, "From your computer", text.length() > 80 ? text.substring(0, 78) + "…" : text);
    }

    static synchronized void addFile(Context c, String name, String mime, String uri, long size, String note) {
        try {
            add(c, new JSONObject().put("k", "file").put("name", name).put("mime", mime).put("uri", uri).put("size", size).put("note", note));
        } catch (Exception ignored) {}
        notify(c, "File from your computer", name);
    }

    private static void add(Context c, JSONObject o) throws Exception {
        JSONArray l = all(c), out = new JSONArray();
        long id = System.currentTimeMillis();
        for (int i = 0; i < l.length(); i++) id = Math.max(id, l.optJSONObject(i).optLong("id") + 1);
        o.put("id", id).put("at", System.currentTimeMillis()).put("seen", false);
        out.put(o);
        for (int i = 0; i < l.length() && out.length() < 200; i++) out.put(l.get(i));
        put(c, out);
    }

    static synchronized JSONObject get(Context c, long id) {
        JSONArray l = all(c);
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("id") == id) return l.optJSONObject(i);
        return null;
    }

    static synchronized void seen(Context c, long id) {
        try {
            JSONArray l = all(c);
            for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).optLong("id") == id) l.getJSONObject(i).put("seen", true);
            put(c, l);
        } catch (Exception ignored) {}
    }

    static synchronized void remove(Context c, long id) {
        JSONArray l = all(c), out = new JSONArray();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i).optLong("id") != id) out.put(l.opt(i));
        put(c, out);
    }

    /** A quiet note in the shade, so it's there when you pick the phone up. */
    private static void notify(Context c, String title, String text) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
                NotificationChannel ch = new NotificationChannel(CH, "From your computer", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setSound(null, null);
                nm.createNotificationChannel(ch);
            }
            PendingIntent open = PendingIntent.getActivity(c, 7, new Intent(c, DropsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(title).setContentText(text)
                    .setContentIntent(open).setAutoCancel(true);
            nm.notify(44, b.build());
        } catch (Exception ignored) {}
    }
}
