package com.growup.launcher;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.view.View;

/**
 * The desk phone's MESSAGE WAITING lamp. Once the launcher is the phone app, Android tells it (instead of
 * showing its own notice) when the carrier says voicemail is waiting, with how many; the carrier says so
 * again, with none, once you've listened. While the phone screen is open, the "message waiting" signal
 * itself is also watched, for carriers that send only that.
 */
final class Voicemail {
    private Voicemail() {}

    private static final String CHANNEL = "voicemail";
    private static final int NOTE = 7102;

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("voicemail", Context.MODE_PRIVATE); }

    /** How many are waiting: 0 none, -1 some (the carrier didn't say how many). */
    static int waiting(Context c) { return p(c).getInt("count", 0); }

    static long since(Context c) { return p(c).getLong("at", 0); }

    static void set(Context c, int count) {
        SharedPreferences.Editor e = p(c).edit().putInt("count", count);
        if (count == 0) e.remove("at");
        else if (waiting(c) == 0) e.putLong("at", System.currentTimeMillis());
        e.apply();
    }

    /** Dial the voicemail box. */
    static void call(Activity a) {
        Uri u = Uri.fromParts("voicemail", "", null);
        try {
            if (Phone.canCall(a)) { ((TelecomManager) a.getSystemService(Context.TELECOM_SERVICE)).placeCall(u, null); return; }
        } catch (Exception ignored) {}
        String n = p(a).getString("number", null);
        if (n != null) DeskPhone.call(a, n);
        else try { a.startActivity(new Intent(Intent.ACTION_CALL, u)); } catch (Exception ignored) {}
    }

    /** Android's "voicemail is waiting" (or "not any more"), sent to the phone app. */
    public static class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (!TelephonyManager.ACTION_SHOW_VOICEMAIL_NOTIFICATION.equals(i.getAction())) return;
            int n = i.getIntExtra(TelephonyManager.EXTRA_NOTIFICATION_COUNT, -1);
            String num = i.getStringExtra(TelephonyManager.EXTRA_VOICEMAIL_NUMBER);
            if (num != null && !num.isEmpty()) p(c).edit().putString("number", num).apply();
            set(c, n);
            note(c);
        }
    }

    /** Android leaves the notice to the phone app, so it's posted here: quiet, and it goes when the lamp does. */
    static void note(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        int n = waiting(c);
        if (n == 0) { nm.cancel(NOTE); return; }
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Voicemail", NotificationManager.IMPORTANCE_DEFAULT);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(c, 3, new Intent(c, DeskPhoneActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_voicemail)
                .setContentTitle(n > 0 ? n + (n == 1 ? " voicemail" : " voicemails") : "Voicemail waiting")
                .setContentText("Open the phone: OK on the lamp plays it")
                .setContentIntent(open)
                .setOngoing(false);
        try { nm.notify(NOTE, b.build()); } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- the lamp
    /** A round red lamp in a black bezel. Blinks while there's a message; dark (just the bezel) when not. */
    static final class Lamp extends View {
        static final int RED = MiniMap.ROUTE_RED;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler h = new Handler(Looper.getMainLooper());
        private final float d;
        private boolean waiting, lit = true;
        private final Runnable blink = new Runnable() {
            public void run() {
                lit = !lit;
                invalidate();
                h.postDelayed(this, lit ? 700 : 500);       // on a little longer than off, like a real lamp
            }
        };

        Lamp(Context c) {
            super(c);
            d = DeskPhone.dp(c);
        }

        void set(boolean on) {
            waiting = on;
            lit = true;
            h.removeCallbacks(blink);
            if (on && isAttachedToWindow()) h.postDelayed(blink, 700);
            invalidate();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (waiting) { h.removeCallbacks(blink); h.postDelayed(blink, 700); }
        }

        @Override protected void onDetachedFromWindow() {
            h.removeCallbacks(blink);
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 1.5f * d;
            p.setStyle(Paint.Style.FILL);
            p.setColor(DeskPhone.INK);                               // the bezel
            c.drawCircle(cx, cy, r, p);
            p.setColor(waiting && lit ? RED : DeskPhone.PAPER);      // the lens
            c.drawCircle(cx, cy, r - 3 * d, p);
            if (waiting && lit) {                                     // a glint, so it reads as glass
                p.setColor(0xFFFFFFFF);
                c.drawCircle(cx - r * 0.3f, cy - r * 0.3f, r * 0.16f, p);
            } else if (!waiting) {                                    // off: a fine ring inside, like an unlit lens
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f * d);
                p.setColor(DeskPhone.INK);
                c.drawCircle(cx, cy, r * 0.45f, p);
            }
        }
    }
}
