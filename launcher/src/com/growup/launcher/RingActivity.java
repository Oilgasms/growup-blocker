package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * An alarm or timer going off: over the lock screen, the flip clock, what it is, then a big STOP
 * and a snooze (alarms) or +1 min (timers). The sound comes up slowly; it gives up after 10 minutes.
 */
public class RingActivity extends Activity {
    private static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private Vibrator vib;
    private float d, volume = 0.15f;
    private String kind = "alarm", label = "";
    private int id;
    private FlipClock flip;

    private final Runnable louder = new Runnable() {
        public void run() {
            if (player == null) return;
            volume = Math.min(1f, volume + 0.05f);
            try { player.setVolume(volume, volume); } catch (Exception ignored) {}
            if (volume < 1f) h.postDelayed(this, 1500);
        }
    };
    private final Runnable tick = new Runnable() {
        public void run() {
            if (flip != null) flip.setTime(Clock.hm(Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                    Calendar.getInstance().get(Calendar.MINUTE)).replace(" am", "").replace(" pm", ""));
            h.postDelayed(this, 1000);
        }
    };
    private final Runnable giveUp = new Runnable() { public void run() { stop(); } };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        take(getIntent());
        build();
        startSound();
        h.postDelayed(giveUp, 10 * 60_000L);
    }

    @Override
    protected void onNewIntent(Intent i) {                        // another one went off while this rings
        super.onNewIntent(i);
        take(i);
        build();
    }

    /** What rang: a once-alarm turns itself off, a timer is done; the rest gets set again. */
    private void take(Intent i) {
        kind = i.getStringExtra("kind") == null ? "alarm" : i.getStringExtra("kind");
        id = i.getIntExtra("id", 0);
        if (kind.equals("timer")) {
            label = "timer";
            for (Clock.Running r : Clock.running(this))
                if (r.id == id) label = r.name.equals("snooze") ? "snooze" : r.name + "  ·  " + Clock.dur(r.secs) + " done";
            if (label.equals("snooze")) kind = "alarm";
            Clock.removeTimer(this, id);
        } else {
            List<Clock.Alarm> list = Clock.alarms(this);
            label = "alarm";
            for (Clock.Alarm a : list) if (a.id == id) {
                label = "alarm  ·  " + Clock.days(a.days);
                if (a.days == 0) a.on = false;
            }
            Clock.saveAlarms(this, list);                         // schedules the next ones too
        }
    }

    private void build() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(PAPER);
        int p = (int) (22 * d);
        col.setPadding(p, (int) (56 * d), p, p);
        flip = new FlipClock(this, 130);
        col.addView(flip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tick.run();
        h.removeCallbacks(tick);
        h.postDelayed(tick, 1000);

        TextView what = text(13, INK, true);
        what.setGravity(Gravity.CENTER);
        what.setLetterSpacing(0.15f);
        what.setText(label.toUpperCase(Locale.US));
        what.setPadding(0, (int) (22 * d), 0, (int) (4 * d));
        col.addView(what);
        TextView day = text(10.5f, FADE, false);
        day.setGravity(Gravity.CENTER);
        day.setText(new SimpleDateFormat("EEEE d MMMM", Locale.US).format(new Date()).toUpperCase(Locale.US));
        col.addView(day);
        TextView light = text(9.5f, FADE, false);
        light.setGravity(Gravity.CENTER);
        light.setText(Daylight.line(Calendar.getInstance(), Config.LATITUDE));
        light.setPadding(0, (int) (4 * d), 0, 0);
        col.addView(light);

        View space = new View(this);
        col.addView(space, new LinearLayout.LayoutParams(1, 0, 1f));

        TextView stop = button("STOP", true);
        stop.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stop(); } });
        col.addView(stop, lp(64));
        boolean timer = kind.equals("timer");
        TextView again = button(timer ? "+1 min" : "snooze 9 min", false);
        again.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (kind.equals("timer")) Clock.startTimer(RingActivity.this, label.split("  ·  ")[0], 60);
                else Clock.startTimer(RingActivity.this, "snooze", 9 * 60);
                stop();
            }
        });
        LinearLayout.LayoutParams alp = lp(48);
        alp.topMargin = (int) (10 * d);
        col.addView(again, alp);
        setContentView(col);
        stop.requestFocus();
    }

    private LinearLayout.LayoutParams lp(int hdp) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (hdp * d));
    }

    private TextView text(float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(bold ? Fonts.monoBold(this) : Fonts.mono(this));
        return t;
    }

    /** STOP is solid black; snooze is a box. Focused: inverted, as everywhere. */
    private TextView button(String s, boolean solid) {
        TextView t = text(solid ? 20 : 14, solid ? PAPER : INK, true);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        t.setFocusable(true);
        android.graphics.drawable.GradientDrawable box = new android.graphics.drawable.GradientDrawable();
        box.setColor(solid ? INK : PAPER);
        box.setStroke((int) (2 * d), INK);
        android.graphics.drawable.GradientDrawable on = new android.graphics.drawable.GradientDrawable();
        on.setColor(solid ? PAPER : INK);
        on.setStroke((int) (3 * d), INK);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{}, box);
        t.setBackground(bg);
        t.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{solid ? INK : PAPER, solid ? INK : PAPER, solid ? PAPER : INK}));
        return t;
    }

    private void startSound() {
        try {
            Uri u = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM);
            if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            player.setDataSource(this, u);
            player.setLooping(true);
            player.setVolume(volume, volume);
            player.prepare();
            player.start();
            h.postDelayed(louder, 1500);
        } catch (Exception e) {
            player = null;
        }
        try {
            vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 900}, 0),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        } catch (Exception ignored) {}
    }

    private void stop() {
        h.removeCallbacksAndMessages(null);
        try { if (player != null) { player.stop(); player.release(); } } catch (Exception ignored) {}
        player = null;
        try { if (vib != null) vib.cancel(); } catch (Exception ignored) {}
        finish();
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return true;   // no accidental dismiss
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {}                                 // STOP or snooze, on purpose

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        try { if (player != null) player.release(); } catch (Exception ignored) {}
        try { if (vib != null) vib.cancel(); } catch (Exception ignored) {}
    }
}
