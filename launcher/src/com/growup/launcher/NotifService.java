package com.growup.launcher;

import android.content.Context;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.provider.Telephony;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Watches notifications for two things:
 *  - counts, so the home screen can show a "*" next to a messaging app with something unread;
 *  - for the messaging apps on the home screen (Messages, Messenger, WhatsApp) and your email app:
 *    the sender, text and reply button, for the receipt-style INBOX page. Emails whose sender or
 *    subject contain a "skip" word (Bible, workout, Morning Paper...) are left out.
 * Everything stays in memory on the phone; nothing is saved or sent anywhere.
 * You turn this on once in Android's "Notification access" settings (the setup screen links there).
 */
public class NotifService extends NotificationListenerService {

    static final String ACTION = "com.growup.launcher.NOTIF";
    /** In ReaderActivity.PREFS: comma-separated words; matching emails stay out of the inbox. */
    static final String PREF_EMAIL_SKIP = "email_skip";
    private static volatile Map<String, Integer> COUNTS = new ConcurrentHashMap<String, Integer>();   // swapped whole, never half-filled
    private static final java.util.concurrent.ExecutorService SONGS = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final Map<String, Convo> CONVOS = new ConcurrentHashMap<String, Convo>();
    private static final int MAX_CONVOS = 40;

    /** One message line. me = sent by you. */
    static final class Msg {
        final String sender, text;
        final long time;
        final boolean me;
        Msg(String sender, String text, long time, boolean me) {
            this.sender = sender; this.text = text; this.time = time; this.me = me;
        }
    }

    /** One chat, as its notification shows it. */
    static final class Convo {
        final String key, pkg;
        String app = "", title = "";
        volatile List<Msg> msgs = new ArrayList<Msg>();
        final List<Msg> sentHere = new java.util.concurrent.CopyOnWriteArrayList<Msg>();   // replies sent from the inbox (two threads)
        Notification.Action reply, markRead, callBack;
        PendingIntent open;
        boolean live;                                       // notification still showing
        Convo(String key, String pkg) { this.key = key; this.pkg = pkg; }

        long time() {
            long t = 0;
            for (Msg m : all()) t = Math.max(t, m.time);
            return t;
        }

        /** The notification's messages plus replies sent here that it doesn't show yet. */
        List<Msg> all() {
            List<Msg> out = new ArrayList<Msg>(msgs);
            long last = 0;
            for (Msg m : msgs) last = Math.max(last, m.time);
            for (Msg m : sentHere) if (m.time > last) out.add(m);
            return out;
        }
    }

    static int count(String pkg) {
        Integer c = COUNTS.get(pkg);
        return c == null ? 0 : c;
    }

    /** Chats, newest first. */
    static List<Convo> convos() {
        List<Convo> l = new ArrayList<Convo>(CONVOS.values());
        Collections.sort(l, new Comparator<Convo>() {
            public int compare(Convo a, Convo b) { return Long.compare(b.time(), a.time()); }
        });
        return l;
    }

    static Convo convo(String key) { return key == null ? null : CONVOS.get(key); }

    @Override public void onListenerConnected() {
        live = this;
        hushAll(this);
        PodWatch.sync(this);
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active != null) for (StatusBarNotification s : active) capture(s);
        } catch (Exception ignored) {}
        rebuild();
    }

    private static NotifService live;

    /** Sabbath: snooze what's showing (apps that may not reach you now) till it ends. */
    static void hushAll(Context c) {
        NotifService s = live;
        if (s == null || !Sabbath.now(c)) return;
        try {
            StatusBarNotification[] all = s.getActiveNotifications();
            if (all != null) for (StatusBarNotification n : all) s.hush(n);
        } catch (Exception ignored) {}
    }

    /** True if it was snoozed for the sabbath. Ongoing ones (music, calls, services) are left alone. */
    private boolean hush(StatusBarNotification sbn) {
        if (sbn.isOngoing() || Sabbath.lets(this, sbn.getPackageName()) || !Sabbath.now(this)) return false;
        long left = Sabbath.ends(this) - System.currentTimeMillis();
        if (left <= 0) return false;
        try { snoozeNotification(sbn.getKey(), left); return true; } catch (Exception e) { return false; }
    }

    @Override public void onListenerDisconnected() { live = null; }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        if (hush(sbn)) return;                                              // the sabbath: it'll be back after
        if ("de.danoeh.antennapod".equals(sbn.getPackageName())) PodWatch.sync(this);   // podcasts count at 70%, screen off too
        if (Media.label(sbn.getPackageName()) != null && Sections.on(this, "mixtape")) {   // a song: note it for the mixtape
            final Context app = getApplicationContext();
            SONGS.execute(() -> { try { Mixtape.seen(app, Media.current(app)); } catch (Exception ignored) {} });   // one at a time
        }
        capture(sbn);
        rebuild();
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        Convo c = CONVOS.get(sbn.getKey());
        if (c != null) { c.live = false; c.reply = null; c.markRead = null; }
        rebuild();
    }

    // ---------------------------------------------------------------- messages
    private boolean isMessagingApp(String pkg) {
        for (Config.HomeApp a : Config.HOME_APPS) {
            String p = a.target;
            if ("sms".equalsIgnoreCase(p)) {
                p = Telephony.Sms.getDefaultSmsPackage(this);
                if (p == null) p = "com.google.android.apps.messaging";
            }
            if (p.equals(pkg)) return true;
        }
        return false;
    }

    private boolean isEmailApp(String pkg) {
        for (String p : Config.EMAIL_APPS) if (p.equals(pkg)) return true;
        try {
            Intent mail = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(mail, 0);
            return ri != null && ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** Bible / workout / Morning Paper emails etc.: matched on sender + subject, any case. */
    private boolean skipEmail(String sender, String subject) {
        String hay = ((sender == null ? "" : sender) + " " + (subject == null ? "" : subject))
                .toLowerCase(java.util.Locale.US).replace('\u2019', '\'');
        String words = getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE)
                .getString(PREF_EMAIL_SKIP, Config.EMAIL_SKIP);
        for (String w : words.split(",")) {
            w = w.trim().toLowerCase(java.util.Locale.US).replace('\u2019', '\'');
            if (!w.isEmpty() && hay.contains(w)) return true;
        }
        return false;
    }

    /** An email notification: sender, subject, preview. Summaries ("3 new emails") are skipped. */
    private void captureEmail(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle x = n.extras;
        if (x == null) return;
        CharSequence from = x.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence subject = x.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence big = x.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (from == null || (subject == null && big == null)) return;
        if (x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) != null && big == null) return;  // "inbox" list
        String body = big != null ? big.toString() : subject.toString();
        String subj = subject != null ? subject.toString() : body.split("\n", 2)[0];
        if (skipEmail(from.toString(), body + " " + subj)) {
            CONVOS.remove(sbn.getKey());
            return;
        }
        Convo c = CONVOS.get(sbn.getKey());
        if (c == null) c = new Convo(sbn.getKey(), sbn.getPackageName());
        c.app = "email";
        c.title = from.toString();
        List<Msg> msgs = new ArrayList<Msg>();
        msgs.add(new Msg(from.toString(), body.trim(), sbn.getPostTime(), false));
        c.msgs = msgs;
        c.open = n.contentIntent;
        c.reply = null;
        c.markRead = null;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                RemoteInput[] ri = a.getRemoteInputs();
                if (ri != null && ri.length > 0 && c.reply == null) c.reply = a;
                else if (Build.VERSION.SDK_INT >= 28
                        && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) c.markRead = a;
            }
        }
        c.live = true;
        CONVOS.put(c.key, c);
        trim();
    }

    // ---------------------------------------------------------------- missed calls
    private static final String[] DIALERS = {"com.google.android.dialer", "com.android.dialer",
            "com.samsung.android.dialer", "com.android.server.telecom", "com.android.phone"};

    private boolean isMissedCall(StatusBarNotification sbn) {
        String pkg = sbn.getPackageName();
        boolean dialer = false;
        for (String d : DIALERS) if (d.equals(pkg)) dialer = true;
        try {
            android.telecom.TelecomManager tm = (android.telecom.TelecomManager) getSystemService(TELECOM_SERVICE);
            if (tm != null && pkg.equals(tm.getDefaultDialerPackage())) dialer = true;
        } catch (Exception ignored) {}
        if (!dialer) return false;
        Notification n = sbn.getNotification();
        if (Build.VERSION.SDK_INT >= 30 && Notification.CATEGORY_MISSED_CALL.equals(n.category)) return true;
        Bundle x = n.extras;
        if (x == null) return false;
        String all = (String.valueOf(x.getCharSequence(Notification.EXTRA_TITLE)) + " "
                + String.valueOf(x.getCharSequence(Notification.EXTRA_TEXT))).toLowerCase(java.util.Locale.US);
        return all.contains("missed");
    }

    /** A missed call: who, and "missed call" (tap the chat to call back from the phone app). */
    private void captureCall(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle x = n.extras;
        if (x == null) return;
        CharSequence title = x.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = x.getCharSequence(Notification.EXTRA_TEXT);
        String who = title == null ? "unknown" : title.toString();
        String what = text == null ? "missed call" : text.toString();
        // Some dialers put "Missed call" in the title and the caller in the text.
        if (who.toLowerCase(java.util.Locale.US).contains("missed") && text != null) {
            String t = who; who = what; what = t;
        }
        Convo c = CONVOS.get(sbn.getKey());
        if (c == null) c = new Convo(sbn.getKey(), sbn.getPackageName());
        c.app = "missed call";
        c.title = who;
        List<Msg> msgs = new ArrayList<Msg>();
        msgs.add(new Msg(who, what, sbn.getPostTime(), false));
        c.msgs = msgs;
        c.open = n.contentIntent;
        c.reply = null;
        c.markRead = null;
        if (n.actions != null) {
            for (Notification.Action a : n.actions) {
                RemoteInput[] ri = a.getRemoteInputs();
                if (ri != null && ri.length > 0 && c.reply == null) c.reply = a;   // "message" back, if offered
                else if (a.title != null && a.title.toString().toLowerCase(java.util.Locale.US).contains("call"))
                    c.callBack = a;
            }
        }
        c.live = true;
        CONVOS.put(c.key, c);
        trim();
    }

    private String appLabel(String pkg) {
        for (Config.HomeApp a : Config.HOME_APPS) if (a.target.equals(pkg)) return a.label;
        return "messages";
    }

    private void capture(StatusBarNotification sbn) {
        try {
            String pkg = sbn.getPackageName();
            if (!isMessagingApp(pkg)) {
                if (isMissedCall(sbn)) {
                    if (Sections.on(this, "calls")) captureCall(sbn);
                    return;
                }
                if (isEmailApp(pkg)) {
                    if (Sections.on(this, "email")) captureEmail(sbn);
                    else CONVOS.remove(sbn.getKey());
                }
                return;
            }
            Notification n = sbn.getNotification();
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;   // the "3 new messages" summary
            Bundle x = n.extras;
            if (x == null) return;

            List<Msg> msgs = new ArrayList<Msg>();
            Parcelable[] arr = x.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (arr != null) {
                for (Parcelable p : arr) {
                    if (!(p instanceof Bundle)) continue;
                    Bundle b = (Bundle) p;
                    CharSequence text = b.getCharSequence("text");
                    if (text == null) continue;
                    CharSequence sender = b.getCharSequence("sender");
                    if (sender == null && Build.VERSION.SDK_INT >= 28) {
                        Parcelable person = b.getParcelable("sender_person");
                        if (person instanceof Person && ((Person) person).getName() != null) {
                            sender = ((Person) person).getName();
                        }
                    }
                    msgs.add(new Msg(sender == null ? "you" : sender.toString(), text.toString(),
                            b.getLong("time", sbn.getPostTime()), sender == null));
                }
            }
            CharSequence title = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
            if (title == null) title = x.getCharSequence(Notification.EXTRA_TITLE);
            if (msgs.isEmpty()) {
                CharSequence text = x.getCharSequence(Notification.EXTRA_TEXT);
                if (text == null) return;
                msgs.add(new Msg(title == null ? "" : title.toString(), text.toString(), sbn.getPostTime(), false));
            }

            Convo c = CONVOS.get(sbn.getKey());
            if (c == null) c = new Convo(sbn.getKey(), pkg);
            c.app = appLabel(pkg);
            c.title = title == null ? c.app : title.toString();
            c.msgs = msgs;
            c.open = n.contentIntent;
            c.reply = null;
            c.markRead = null;
            if (n.actions != null) {
                for (Notification.Action a : n.actions) {
                    RemoteInput[] ri = a.getRemoteInputs();
                    if (ri != null && ri.length > 0 && c.reply == null) c.reply = a;
                    else if (Build.VERSION.SDK_INT >= 28
                            && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) c.markRead = a;
                }
            }
            c.live = true;
            CONVOS.put(c.key, c);
            trim();
        } catch (Exception ignored) {
            // an app sent something unusual; just skip it
        }
    }

    private void trim() {
        if (CONVOS.size() <= MAX_CONVOS) return;
        List<Convo> l = convos();
        for (int i = MAX_CONVOS; i < l.size(); i++) CONVOS.remove(l.get(i).key);
    }

    // ---------------------------------------------------------------- counts (the "*" dots)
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
        COUNTS = new ConcurrentHashMap<String, Integer>(fresh);
        try { sendBroadcast(new Intent(ACTION).setPackage(getPackageName())); } catch (Exception ignored) {}
    }
}
