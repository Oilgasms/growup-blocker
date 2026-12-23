package com.growup.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Android hands every call to this once the launcher is the phone app. It keeps the calls, tells the call
 * screen when anything changes, and puts the call screen up (full screen when one rings, even on the lock screen).
 * Telecom still rings the phone and writes the call log itself.
 */
public class CallService extends InCallService {
    static volatile CallService me;
    static final List<Call> calls = new CopyOnWriteArrayList<>();
    static final List<Runnable> watchers = new CopyOnWriteArrayList<>();
    /** The last call that ended, so the screen can say "CALL ENDED 03:41" for a moment. */
    static volatile String endedWho;
    static volatile long endedLength = -1;

    private static final String CHANNEL = "calls";
    private static final int NOTE = 7101;

    private final Call.Callback cb = new Call.Callback() {
        @Override public void onStateChanged(Call c, int state) { changed(); note(); }
        @Override public void onDetailsChanged(Call c, Call.Details d) { changed(); }
    };

    @Override public void onCreate() { super.onCreate(); me = this; }

    @Override public void onDestroy() {
        if (me == this) me = null;
        super.onDestroy();
    }

    @Override public void onCallAdded(Call c) {
        calls.add(c);
        c.registerCallback(cb);
        endedLength = -1;
        note();
        open(this);                         // Android lets the phone app's call service bring its screen up, ringing too
        changed();
    }

    @Override public void onCallRemoved(Call c) {
        c.unregisterCallback(cb);
        calls.remove(c);
        try {
            long at = c.getDetails().getConnectTimeMillis();
            endedLength = at > 0 ? System.currentTimeMillis() - at : 0;
            endedWho = who(this, c);
        } catch (Exception ignored) {}
        note();
        changed();
    }

    @Override public void onCallAudioStateChanged(CallAudioState s) { changed(); }

    static void changed() { for (Runnable r : watchers) r.run(); }

    /** The one on screen: one ringing comes first, then the one you're talking on. */
    static Call current() {
        Call best = null;
        for (Call c : calls) {
            int s = state(c);
            if (s == Call.STATE_RINGING) return c;
            if (best == null || s == Call.STATE_ACTIVE) best = c;
        }
        return best;
    }

    @SuppressWarnings("deprecation")
    static int state(Call c) { return c.getState(); }

    static String number(Call c) {
        try {
            android.net.Uri u = c.getDetails().getHandle();
            return u == null ? "" : u.getSchemeSpecificPart();
        } catch (Exception e) { return ""; }
    }

    static String who(Context ctx, Call c) {
        try {
            String n = c.getDetails().getContactDisplayName();
            if (n != null && !n.isEmpty()) return n;
        } catch (Throwable ignored) {}
        String num = number(c);
        if (num.isEmpty()) return "PRIVATE";
        String n = Sms.name(ctx, num);
        return n == null || n.equals(num) ? DeskPhone.pretty(DeskPhone.digits(num)) : n;
    }

    static void open(Context c) {
        try {
            c.startActivity(new Intent(c, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Exception ignored) {}
    }

    /**
     * Ringing: a full-screen notification (Android shows the call screen over everything, lock screen included).
     * On a call: a quiet one that takes you back to it. No calls: none.
     */
    private void note() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        Call c = current();
        if (c == null) { nm.cancel(NOTE); return; }
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);                                           // Telecom rings; this stays silent
        ch.enableVibration(false);
        nm.createNotificationChannel(ch);
        boolean ringing = state(c) == Call.STATE_RINGING;
        Intent screen = new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent show = PendingIntent.getActivity(this, 0, screen, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_phone_call)
                .setContentTitle(ringing ? "Ringing: " + who(this, c) : "On a call: " + who(this, c))
                .setContentText(ringing ? "OK answers" : "back to the call")
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setContentIntent(show);
        if (ringing) {
            b.setFullScreenIntent(show, true);
            PendingIntent answer = PendingIntent.getActivity(this, 1, new Intent(screen).putExtra("do", "answer"),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent decline = PendingIntent.getActivity(this, 2, new Intent(screen).putExtra("do", "decline"),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            b.addAction(new Notification.Action.Builder(null, "Answer", answer).build());
            b.addAction(new Notification.Action.Builder(null, "Decline", decline).build());
        }
        try { nm.notify(NOTE, b.build()); } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- what the call screen asks for
    static void mute(boolean on) { CallService s = me; if (s != null) s.setMuted(on); }

    @SuppressWarnings("deprecation")
    static void speaker(boolean on) {
        CallService s = me;
        if (s != null) s.setAudioRoute(on ? CallAudioState.ROUTE_SPEAKER : CallAudioState.ROUTE_WIRED_OR_EARPIECE);
    }

    @SuppressWarnings("deprecation")
    static boolean muted() {
        CallService s = me;
        CallAudioState a = s == null ? null : s.getCallAudioState();
        return a != null && a.isMuted();
    }

    @SuppressWarnings("deprecation")
    static boolean onSpeaker() {
        CallService s = me;
        CallAudioState a = s == null ? null : s.getCallAudioState();
        return a != null && a.getRoute() == CallAudioState.ROUTE_SPEAKER;
    }
}
