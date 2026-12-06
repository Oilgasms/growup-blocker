package com.growup.launcher;

import android.content.Intent;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Watches for notifications so the home screen can show a "*" next to a messaging app
 * that has something unread. Reads only the package names and counts; no message content.
 * You turn this on once in Android's "Notification access" settings (the setup screen links there).
 */
public class NotifService extends NotificationListenerService {

    static final String ACTION = "com.growup.launcher.NOTIF";
    private static final Map<String, Integer> COUNTS = new ConcurrentHashMap<String, Integer>();

    static int count(String pkg) {
        Integer c = COUNTS.get(pkg);
        return c == null ? 0 : c;
    }

    @Override public void onListenerConnected() { rebuild(); }
    @Override public void onNotificationPosted(StatusBarNotification sbn) { rebuild(); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { rebuild(); }

    private void rebuild() {
        Map<String, Integer> fresh = new HashMap<String, Integer>();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification s : active) {
                    if (!s.isClearable()) continue;            // skip ongoing/system (music, charging...)
                    String pkg = s.getPackageName();
                    Integer c = fresh.get(pkg);
                    fresh.put(pkg, (c == null ? 0 : c) + 1);
                }
            }
        } catch (Exception ignored) {
            // getActiveNotifications can throw if we're mid-disconnect; keep the old counts
            return;
        }
        COUNTS.clear();
        COUNTS.putAll(fresh);
        try { sendBroadcast(new Intent(ACTION).setPackage(getPackageName())); } catch (Exception ignored) {}
    }
}
