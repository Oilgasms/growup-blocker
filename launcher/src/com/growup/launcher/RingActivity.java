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
import android.widget.ScrollView;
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
        if (slipShown) {                                          // it had gone quiet for the slip: ring again
            slipShown = false;
            startSound();
            h.postDelayed(giveUp, 10 * 60_000L);
        }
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
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (morning()) { silence(); slip(); } else stop();   // a morning alarm: the day's slip, then off
            }
        });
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

    /**
     * The alarm sound, coming up slowly. If the chosen sound won't play (a deleted file, or the phone just
     * restarted and hasn't been unlocked), the phone's default alarm, then its ringtone; and if none will,
     * beeps on the alarm channel, which always work. An alarm never rings silent.
     */
    private void startSound() {
        Uri[] tries = {
                safeUri(RingtoneManager.TYPE_ALARM, true),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)};
        for (Uri u : tries) {
            if (u == null) continue;
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                player.setDataSource(this, u);
                player.setLooping(true);
                player.setVolume(volume, volume);
                player.prepare();
                player.start();
                h.postDelayed(louder, 1500);
                break;
            } catch (Exception e) {
                try { if (player != null) player.release(); } catch (Exception ignored) {}
                player = null;
            }
        }
        if (player == null) {
            try {
                tone = new android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 100);
                h.post(beep);
            } catch (Exception ignored) {}
        }
        try {
            vib = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vib != null) vib.vibrate(VibrationEffect.createWaveform(new long[]{0, 600, 900}, 0),
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        } catch (Exception ignored) {}
    }

    private android.media.ToneGenerator tone;

    /** The last resort: two beeps a second and a half. */
    private final Runnable beep = new Runnable() {
        public void run() {
            try { if (tone != null) tone.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600); } catch (Exception ignored) {}
            h.postDelayed(this, 1500);
        }
    };

    private Uri safeUri(int type, boolean actual) {
        try { return actual ? RingtoneManager.getActualDefaultRingtoneUri(this, type) : RingtoneManager.getDefaultUri(type); }
        catch (Exception e) { return null; }
    }

    private void stop() {
        silence();
        finish();
    }

    /** Sound, buzz and timers off; the screen stays. */
    private void silence() {
        h.removeCallbacksAndMessages(null);
        try { if (tone != null) tone.release(); } catch (Exception ignored) {}
        tone = null;
        try { if (player != null) { player.stop(); player.release(); } } catch (Exception ignored) {}
        player = null;
        try { if (vib != null) vib.cancel(); } catch (Exception ignored) {}
    }

    // ---------------------------------------------------------------- the morning slip
    private boolean slipShown;

    /** An alarm (not a timer or snooze-turned-timer) stopped between 3 and 11 in the morning, phone unlocked once. */
    private boolean morning() {
        if (!kind.equals("alarm") || !Sections.on(this, "morningslip")) return false;
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        android.os.UserManager um = getSystemService(android.os.UserManager.class);
        return hr >= 3 && hr < 11 && (um == null || um.isUserUnlocked());
    }

    /** A short printed slip for the day: weather, light, what's on, who's having a birthday, the list. */
    private void slip() {
        slipShown = true;
        Calendar now = Calendar.getInstance();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(PAPER);
        int p = (int) (22 * d);
        col.setPadding(p, (int) (40 * d), p, p);
        slipCol = col;

        TextView hi = text(17, INK, true);
        hi.setLetterSpacing(0.18f);
        hi.setGravity(Gravity.CENTER);
        hi.setText("GOOD MORNING");
        col.addView(hi);
        TextView day = text(10.5f, FADE, false);
        day.setGravity(Gravity.CENTER);
        day.setLetterSpacing(0.12f);
        int doy = now.get(Calendar.DAY_OF_YEAR), len = now.getActualMaximum(Calendar.DAY_OF_YEAR);
        day.setText((new SimpleDateFormat("EEEE d MMMM", Locale.US).format(now.getTime()) + " · day " + doy + " of " + len)
                .toUpperCase(Locale.US));
        day.setPadding(0, (int) (4 * d), 0, (int) (10 * d));
        col.addView(day);
        col.addView(new Room.Rule(this, true), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (8 * d)));

        android.content.SharedPreferences w = Weather.prefs(this);
        if (w.getLong("at", 0) > System.currentTimeMillis() - 12 * 3600_000L) {
            int code = w.getInt("code", -1), pop = w.getInt("pop", 0);
            slipLine(w.getInt("temp", 0) + "° " + Weather.symbol(code) + " " + Weather.condition(code).toLowerCase(Locale.US),
                    "feels " + w.getInt("feels", 0) + "°", INK);
            slipLine("high " + w.getInt("hi", 0) + "° · low " + w.getInt("lo", 0) + "°",
                    pop >= 30 ? pop + "% " + (w.getInt("hi", 0) <= 0 ? "snow" : "rain") : "", FADE);
        }
        slipLine(Daylight.line(now, Config.LATITUDE).toLowerCase(Locale.US), "", FADE);
        if (Sections.on(this, "drawing")) slipLine("sketch: " + Sketches.prompt(now), "", FADE);
        if (Sections.on(this, "churchyear")) slipLine(Liturgy.on(now).line.toLowerCase(Locale.US), "", FADE);

        java.util.List<CalendarActivity.Ev> evs = CalendarActivity.upcoming(this, 1);
        if (!evs.isEmpty()) {
            slipHead("TODAY");
            int n = 0;
            for (CalendarActivity.Ev e : evs) {
                if (++n > 4) break;
                slipLine(String.format(Locale.US, "%-8s", e.allDay ? "all day" : Clock.hm(hour(e.begin), minute(e.begin))) + " " + e.title, "", INK);
            }
        }
        java.util.List<Birthdays.One> bd = Sections.on(this, "birthdays") ? Birthdays.soon(this, 2) : new java.util.ArrayList<Birthdays.One>();
        for (Birthdays.One o : bd) slipLine("birthday", o.line().toLowerCase(Locale.US), o.inDays == 0 ? Voicemail.Lamp.RED : INK);

        java.util.List<Todos.Item> todo = new java.util.ArrayList<>();
        for (Todos.Item t : Todos.load(this)) if (!t.done) todo.add(t);
        if (!todo.isEmpty()) {
            slipHead("ON THE LIST · " + todo.size());
            for (int i = 0; i < Math.min(3, todo.size()); i++) slipLine("[ ] " + todo.get(i).text, "", INK);
            if (todo.size() > 3) slipLine("    and " + (todo.size() - 3) + " more", "", FADE);
        }

        col.addView(new Room.Rule(this, true), slipGap(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (8 * d))));
        TextView go = button("START THE DAY", true);
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        col.addView(go, slipGap(lp(56)));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(col);
        setContentView(sv);
        go.requestFocus();
        h.postDelayed(new Runnable() { public void run() { finish(); } }, 3 * 60_000L);   // left on the nightstand: away
    }

    private LinearLayout slipCol;

    private LinearLayout.LayoutParams slipGap(LinearLayout.LayoutParams lp) { lp.topMargin = (int) (18 * d); return lp; }

    /** "left ........ right" on the slip. */
    private void slipLine(String left, String right, int colour) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, (int) (3 * d), 0, (int) (3 * d));
        TextView l = text(11, colour, false);
        l.setText(left);
        PixelIcons.apply(l);                                          // the weather symbol, printed
        l.setSingleLine(right.isEmpty() ? false : true);
        row.addView(l, new LinearLayout.LayoutParams(right.isEmpty() ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        if (!right.isEmpty()) {
            TextView r = text(11, colour, false);
            r.setText(right);
            r.setGravity(Gravity.END);
            r.setSingleLine(true);
            r.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rp.leftMargin = (int) (12 * d);
            row.addView(r, rp);
        }
        slipCol.addView(row);
    }

    private void slipHead(String s) {
        TextView t = text(10, INK, true);
        t.setLetterSpacing(0.2f);
        t.setText(s);
        t.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        slipCol.addView(t);
        slipCol.addView(new Room.Rule(this, false), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (5 * d)));
    }

    private static int hour(long t) { Calendar c = Calendar.getInstance(); c.setTimeInMillis(t); return c.get(Calendar.HOUR_OF_DAY); }
    private static int minute(long t) { Calendar c = Calendar.getInstance(); c.setTimeInMillis(t); return c.get(Calendar.MINUTE); }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (slipShown && code == KeyEvent.KEYCODE_BACK) { finish(); return true; }            // the slip: back closes it
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return true;   // no accidental dismiss
        return super.onKeyDown(code, e);
    }

    @Override
    public void onBackPressed() {}                                 // STOP or snooze, on purpose

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        try { if (tone != null) tone.release(); } catch (Exception ignored) {}
        try { if (player != null) player.release(); } catch (Exception ignored) {}
        try { if (vib != null) vib.cancel(); } catch (Exception ignored) {}
    }
}
