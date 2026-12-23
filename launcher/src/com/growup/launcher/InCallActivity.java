package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telecom.Call;
import android.telecom.TelecomManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * A call, on the desk phone: RINGING (ANSWER / DECLINE / TEXT BACK), CALLING, TALKING (the timer, a speaker
 * grille, MUTE SPEAKER HOLD KEYPAD VOL, HANG UP) and CALL ENDED.
 *
 * The phone has no proximity sensor, so a keyguard stands in for it: held up to your ear (upright, not flat)
 * for a moment, the keys lock and the screen ignores touch. ✱ then # unlocks, and so does lowering the phone
 * flat to look at it. BACK never hangs up: only HANG UP does (or the phone's own end-call key).
 */
public class InCallActivity extends Activity implements SensorEventListener {
    static final int INK = DeskPhone.INK, PAPER = DeskPhone.PAPER;
    static final int RINGING = 0, CALLING = 1, TALKING = 2, HELD = 3, ENDED = 4;

    /** What's on screen, read from the call (or set by hand to take pictures of the screen). */
    static final class Line {
        int state;
        String who = "", number = "";
        long since;                       // when it connected (System.currentTimeMillis), 0 if not yet
        boolean muted, speaker, canHold = true;
        long endedLength = -1;
    }

    static Line preview;                  // non-null: show this instead of a real call
    static Boolean previewLocked;
    static boolean previewKeypad;

    private final Handler h = new Handler(Looper.getMainLooper());
    private ScrollView scroll;
    private LinearLayout body;
    private float d;
    private int shown = -1;
    private boolean locked, keypad, star;
    private long noAutoLockUntil;
    private TextView timer;
    private final Runnable watch = () -> h.post(this::refresh);

    // the tilt check
    private SensorManager sm;
    private Sensor accel;
    private long uprightSince, flatSince;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);
        d = DeskPhone.dp(this);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (20 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        accel = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (preview != null) {
            locked = previewLocked != null && previewLocked;
            keypad = previewKeypad;
        }
        act(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        act(i);
    }

    /** ANSWER or DECLINE pressed on the notification. */
    private void act(Intent i) {
        String what = i == null ? null : i.getStringExtra("do");
        if (what == null) return;
        Call c = CallService.current();
        if (c == null || CallService.state(c) != Call.STATE_RINGING) return;
        if (what.equals("answer")) c.answer(0);
        else c.reject(false, null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        CallService.watchers.add(watch);
        if (accel != null) sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL);
        shown = -1;
        refresh();
        h.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CallService.watchers.remove(watch);
        if (sm != null) sm.unregisterListener(this);
        h.removeCallbacksAndMessages(null);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            Line l = line();
            if (timer != null && l != null && (l.state == TALKING || l.state == HELD)) timer.setText(clock(l));
            if (l != null && l.state == TALKING && preview == null && accel == null && !locked && !l.speaker
                    && l.since > 0 && System.currentTimeMillis() - l.since > 6000 && SystemClock.uptimeMillis() > noAutoLockUntil) {
                lock(true);                                         // no tilt sensor: lock a few seconds in
            }
            h.postDelayed(this, 1000);
        }
    };

    private Line line() {
        if (preview != null) return preview;
        Call c = CallService.current();
        if (c == null) {
            if (CallService.endedLength < 0) return null;
            Line l = new Line();
            l.state = ENDED;
            l.who = CallService.endedWho == null ? "" : CallService.endedWho;
            l.endedLength = CallService.endedLength;
            return l;
        }
        Line l = new Line();
        int s = CallService.state(c);
        l.state = s == Call.STATE_RINGING ? RINGING : s == Call.STATE_ACTIVE ? TALKING : s == Call.STATE_HOLDING ? HELD
                : s == Call.STATE_DISCONNECTED || s == Call.STATE_DISCONNECTING ? ENDED : CALLING;
        l.who = CallService.who(this, c);
        l.number = CallService.number(c);
        try { l.since = c.getDetails().getConnectTimeMillis(); } catch (Exception ignored) {}
        try { l.canHold = c.getDetails().can(Call.Details.CAPABILITY_HOLD) || s == Call.STATE_HOLDING; } catch (Exception ignored) {}
        l.muted = CallService.muted();
        l.speaker = CallService.onSpeaker();
        return l;
    }

    /** Rebuild when the state changes; otherwise only the bits that move. */
    private void refresh() {
        Line l = line();
        if (l == null) { finish(); return; }
        if (l.state == ENDED) h.postDelayed(() -> { if (CallService.current() == null && preview == null) finish(); }, 2500);
        if ((l.state == RINGING || l.state == ENDED) && preview == null) locked = false;
        render(l);
    }

    private void render(Line l) {
        body.removeAllViews();
        timer = null;
        if (l.state == RINGING) ringing(l);
        else if (l.state == ENDED) ended(l);
        else if (locked) lockedScreen(l);
        else talking(l);
        shown = l.state;
    }

    // ================================================================ RINGING
    private void ringing(final Line l) {
        DeskPhone.plate(this, body, "LINE 1 · RINGING", "((●))");
        LinearLayout lcd = DeskPhone.lcd(this);
        TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        top[0].setText("INCOMING CALL");
        top[1].setText("RING");
        DeskPhone.inverse(top[1], true);
        name(lcd, l, 44);
        body.addView(lcd);
        grille(false, 130);
        LinearLayout keys = DeskPhone.gridRow(this, body, 6);
        TextView answer = DeskPhone.key(this, "ANSWER", 26, true);
        answer.setOnClickListener(v -> { Call c = CallService.current(); if (c != null) c.answer(0); });
        DeskPhone.cell(keys, answer, 72, 10);
        ((LinearLayout.LayoutParams) answer.getLayoutParams()).weight = 2;
        TextView decline = DeskPhone.key(this, "DECLINE", 18, false);
        decline.setOnClickListener(v -> { Call c = CallService.current(); if (c != null) c.reject(false, null); });
        DeskPhone.cell(keys, decline, 72, 10);
        TextView text = DeskPhone.key(this, "DECLINE & TEXT BACK ▸", 15, false);
        text.setOnClickListener(v -> QuickReplies.pick(this, t -> {
            Call c = CallService.current();
            if (c != null) c.reject(true, t);
        }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (46 * d));
        lp.topMargin = (int) (10 * d);
        body.addView(text, lp);
        body.addView(DeskPhone.hint(this, "OK ANSWERS · BACK HUSHES THE RING"));
        answer.requestFocus();
    }

    // ================================================================ CALLING / TALKING / ON HOLD
    private void talking(final Line l) {
        String state = l.state == CALLING ? "CALLING…" : l.state == HELD ? "ON HOLD" : "TALKING";
        DeskPhone.plate(this, body, "LINE 1 · IN USE", l.state == HELD ? "● ○ ●" : "● ● ●");
        LinearLayout lcd = DeskPhone.lcd(this);
        TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        top[0].setText(state);
        top[1].setText(l.speaker ? "SPKR ON" : "SPKR OFF");
        DeskPhone.inverse(top[1], l.speaker);
        timer = DeskPhone.lcdText(this, 56);
        timer.setText(l.state == CALLING ? "--:--" : clock(l));
        lcd.addView(timer);
        name(lcd, l, 34);
        if (l.muted) {
            TextView m = DeskPhone.lcdText(this, 20);
            m.setText("MUTED · THEY CAN'T HEAR YOU");
            DeskPhone.inverse(m, true);
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mp.topMargin = (int) (4 * d);
            lcd.addView(m, mp);
        }
        body.addView(lcd);

        if (keypad) dtmfPad();
        else grille(l.speaker, 120);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout r1 = DeskPhone.gridRow(this, grid, 8);
        TextView mute = DeskPhone.key(this, "MUTE", 17, l.muted);
        mute.setOnClickListener(v -> { CallService.mute(!l.muted); later(); });
        DeskPhone.cell(r1, mute, 50, 8);
        TextView spk = DeskPhone.key(this, "SPEAKER", 17, l.speaker);
        spk.setOnClickListener(v -> { CallService.speaker(!l.speaker); later(); });
        DeskPhone.cell(r1, spk, 50, 8);
        TextView hold = DeskPhone.key(this, l.state == HELD ? "RESUME" : "HOLD", 17, l.state == HELD);
        hold.setOnClickListener(v -> hold(l));
        DeskPhone.cell(r1, hold, 50, 8);
        LinearLayout r2 = DeskPhone.gridRow(this, grid, 10);
        TextView kp = DeskPhone.key(this, "KEYPAD", 17, keypad);
        kp.setOnClickListener(v -> { keypad = !keypad; render(l); });
        DeskPhone.cell(r2, kp, 50, 8);
        TextView down = DeskPhone.key(this, "VOL −", 17, false);
        down.setOnClickListener(v -> volume(-1));
        DeskPhone.cell(r2, down, 50, 8);
        TextView up = DeskPhone.key(this, "VOL +", 17, false);
        up.setOnClickListener(v -> volume(1));
        DeskPhone.cell(r2, up, 50, 8);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.topMargin = (int) (6 * d);
        body.addView(grid, gp);

        TextView end = DeskPhone.key(this, "HANG UP", 26, true);
        end.setOnClickListener(v -> hangUp());
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (64 * d));
        ep.topMargin = (int) (14 * d);
        body.addView(end, ep);
        body.addView(DeskPhone.hint(this, "BACK DOES NOTHING ON A CALL · SIDE KEYS = VOLUME"));
        body.addView(DeskPhone.hint(this, "AT YOUR EAR THE KEYS LOCK THEMSELVES"));
        (keypad ? kp : mute).requestFocus();
    }

    private void dtmfPad() {
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setPadding(0, (int) (10 * d), 0, (int) (6 * d));
        String[] k = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "✱", "0", "#"};
        LinearLayout row = null;
        for (int i = 0; i < k.length; i++) {
            if (i % 3 == 0) row = DeskPhone.gridRow(this, pad, 6);
            final char c = k[i].equals("✱") ? '*' : k[i].charAt(0);
            TextView key = DeskPhone.key(this, k[i], 24, false);
            key.setOnClickListener(v -> tone(c));
            DeskPhone.cell(row, key, 44, 8);
        }
        body.addView(pad);
    }

    private void grille(boolean loud, int heightDp) {
        DeskPhone.Grille g = new DeskPhone.Grille(this);
        g.loud = loud;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (heightDp * d));
        lp.topMargin = (int) (12 * d);
        lp.bottomMargin = (int) (6 * d);
        body.addView(g, lp);
    }

    // ================================================================ KEYS LOCKED
    private void lockedScreen(final Line l) {
        DeskPhone.plate(this, body, "LINE 1 · IN USE", "KEYS LOCKED");
        LinearLayout lcd = DeskPhone.lcd(this);
        TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        top[0].setText(l.state == HELD ? "ON HOLD" : l.state == CALLING ? "CALLING…" : "TALKING");
        top[1].setText("KEYGUARD ON");
        DeskPhone.inverse(top[1], true);
        timer = DeskPhone.lcdText(this, 56);
        timer.setText(l.state == CALLING ? "--:--" : clock(l));
        lcd.addView(timer);
        TextView n = DeskPhone.lcdText(this, 34);
        n.setText(l.who.toUpperCase(Locale.US));
        lcd.addView(n);
        body.addView(lcd);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(PAPER);
        g.setStroke((int) (3 * d), INK);
        box.setBackground(g);
        box.setPadding((int) (16 * d), (int) (12 * d), (int) (16 * d), (int) (14 * d));
        TextView t = new TextView(this);
        t.setTypeface(Fonts.monoBold(this));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(26));
        t.setLetterSpacing(0.2f);
        t.setTextColor(INK);
        t.setText("KEYS LOCKED");
        box.addView(t);
        box.addView(small("Your cheek can't press anything. The screen ignores touch while it's at your ear."));
        LinearLayout un = new LinearLayout(this);
        un.setOrientation(LinearLayout.HORIZONTAL);
        un.setGravity(Gravity.CENTER_VERTICAL);
        un.setPadding(0, (int) (12 * d), 0, (int) (10 * d));
        un.addView(word("UNLOCK:"));
        un.addView(cap("✱", star), capLp());
        un.addView(word(star ? "  NOW" : "  THEN"));
        un.addView(cap("#", false), capLp());
        box.addView(un);
        box.addView(small("Or just lower the phone flat: it unlocks by itself."));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.topMargin = (int) (14 * d);
        body.addView(box, bp);

        LinearLayout dead = DeskPhone.gridRow(this, body, 14);
        for (String s : new String[]{"MUTE", "SPEAKER", "HOLD"}) DeskPhone.cell(dead, DeskPhone.deadKey(this, s), 44, 8);

        body.addView(DeskPhone.label(this, "STILL WORKS"));
        stillRow("SIDE KEYS", "volume");
        stillRow("◀ BACK", "does nothing on a call");
        stillRow("HANG UP", "unlock first, then HANG UP");
    }

    private TextView small(String s) {
        TextView t = new TextView(this);
        t.setTypeface(Fonts.mono(this));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(12.5f));
        t.setTextColor(INK);
        t.setLineSpacing(0, 1.15f);
        t.setText(s);
        t.setPadding(0, (int) (4 * d), 0, 0);
        return t;
    }

    private TextView word(String s) {
        TextView t = new TextView(this);
        t.setTypeface(Fonts.monoBold(this));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, DeskPhone.type(17));
        t.setLetterSpacing(0.15f);
        t.setTextColor(INK);
        t.setText(s);
        t.setPadding(0, 0, (int) (8 * d), 0);
        return t;
    }

    private TextView cap(String s, boolean on) {
        TextView t = DeskPhone.key(this, s, 26, on);
        t.setFocusable(false);
        t.setClickable(false);
        return t;
    }

    private LinearLayout.LayoutParams capLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (48 * d), (int) (50 * d));
        lp.rightMargin = (int) (8 * d);
        return lp;
    }

    private void stillRow(String key, String what) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, (int) (3 * d), 0, (int) (3 * d));
        TextView a = word(key);
        a.setSingleLine(true);
        r.addView(a, new LinearLayout.LayoutParams((int) (130 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView b = small(what);
        b.setPadding(0, (int) (2 * d), 0, 0);
        r.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(r);
    }

    // ================================================================ CALL ENDED
    private void ended(Line l) {
        DeskPhone.plate(this, body, "LINE 1 · FREE", "○ ○ ○");
        LinearLayout lcd = DeskPhone.lcd(this);
        TextView[] top = DeskPhone.lcdRow(this, lcd, 20);
        top[0].setText("CALL ENDED");
        TextView t = DeskPhone.lcdText(this, 56);
        t.setText(l.endedLength > 0 ? mmss(l.endedLength / 1000) : "--:--");
        lcd.addView(t);
        TextView n = DeskPhone.lcdText(this, 34);
        n.setText(l.who.toUpperCase(Locale.US));
        lcd.addView(n);
        body.addView(lcd);
        grille(false, 120);
        body.addView(DeskPhone.hint(this, "BACK TO THE PHONE IN A MOMENT"));
    }

    // ================================================================ doing things
    private void hangUp() {
        Call c = CallService.current();
        if (c == null) { finish(); return; }
        if (CallService.state(c) == Call.STATE_RINGING) c.reject(false, null);
        else c.disconnect();
    }

    private void hold(Line l) {
        Call c = CallService.current();
        if (c == null) return;
        if (l.state == HELD) c.unhold();
        else if (l.canHold) c.hold();
        else Toast.makeText(this, "This call can't be put on hold", Toast.LENGTH_SHORT).show();
    }

    private void volume(int dir) {
        AudioManager a = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (a != null) a.adjustStreamVolume(AudioManager.STREAM_VOICE_CALL,
                dir > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
    }

    private void tone(char c) {
        Call call = CallService.current();
        if (call == null) return;
        call.playDtmfTone(c);
        h.postDelayed(call::stopDtmfTone, 180);
    }

    /** Audio changes come back through CallService; this catches the ones that don't. */
    private void later() { h.postDelayed(this::refresh, 250); }

    private void lock(boolean on) {
        if (locked == on) return;
        locked = on;
        star = false;
        if (!on) noAutoLockUntil = SystemClock.uptimeMillis() + 15000;
        redraw();
    }

    // ================================================================ the tilt check (no proximity sensor)
    @Override
    public void onSensorChanged(SensorEvent e) {
        if (preview != null) return;
        Line l = line();
        if (l == null || (l.state != TALKING && l.state != HELD && l.state != CALLING)) return;
        float z = Math.abs(e.values[2]);
        long now = SystemClock.uptimeMillis();
        boolean flat = z > 8.6f, upright = z < 5.0f;               // face up on a table / held up on its edge
        flatSince = flat ? (flatSince == 0 ? now : flatSince) : 0;
        uprightSince = upright ? (uprightSince == 0 ? now : uprightSince) : 0;
        if (locked && flatSince > 0 && now - flatSince > 700) { lock(false); noAutoLockUntil = 0; return; }
        if (flat) noAutoLockUntil = 0;                              // looked at it: the next raise may lock again
        if (!locked && !l.speaker && uprightSince > 0 && now - uprightSince > 1500 && now > noAutoLockUntil) lock(true);
    }

    @Override public void onAccuracyChanged(Sensor s, int a) {}

    // ================================================================ keys and touch
    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (locked) return true;                                     // the cheek: ignored
        return super.dispatchTouchEvent(e);
    }

    /** Locked: only the volume keys get through; ✱ and # are read here; nothing reaches the keys on screen. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int c = e.getKeyCode();
        if (!locked || c == KeyEvent.KEYCODE_VOLUME_UP || c == KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) onKeyDown(c, e);
        return true;
    }

    private void redraw() {
        Line l = line();
        if (l != null) render(l);
    }

    @Override
    public void onBackPressed() {
        Line l = line();
        if (l == null || l.state == ENDED) { finish(); return; }
        if (l.state == RINGING) {                                    // hush the ring; it still shows
            try { ((TelecomManager) getSystemService(Context.TELECOM_SERVICE)).silenceRinger(); } catch (Exception ignored) {}
        }
        // on a call: nothing at all
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) return super.onKeyDown(code, e);
        if (code == KeyEvent.KEYCODE_BACK) { e.startTracking(); return true; }
        if (locked) {
            if (code == KeyEvent.KEYCODE_STAR) { star = true; redraw(); }
            else if (code == KeyEvent.KEYCODE_POUND && star) lock(false);
            else if (star) { star = false; redraw(); }
            return true;                                             // nothing else gets through
        }
        Line l = line();
        if (code == KeyEvent.KEYCODE_CALL && l != null && l.state == RINGING) {
            Call c = CallService.current();
            if (c != null) c.answer(0);
            return true;
        }
        if (code == KeyEvent.KEYCODE_ENDCALL) { hangUp(); return true; }
        if (l != null && (l.state == TALKING || l.state == HELD)) {
            char c = 0;
            if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) c = (char) ('0' + code - KeyEvent.KEYCODE_0);
            else if (code == KeyEvent.KEYCODE_STAR) c = '*';
            else if (code == KeyEvent.KEYCODE_POUND) c = '#';
            if (c != 0) { tone(c); return true; }
        }
        return super.onKeyDown(code, e);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!locked) onBackPressed();
            return true;
        }
        if (locked && code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return true;
        return super.onKeyUp(code, e);
    }

    // ================================================================ bits
    private void name(LinearLayout lcd, Line l, float sp) {
        TextView n = DeskPhone.lcdText(this, sp);
        n.setText(l.who.toUpperCase(Locale.US));
        lcd.addView(n);
        String num = DeskPhone.pretty(DeskPhone.digits(l.number));
        if (!num.isEmpty() && !num.equalsIgnoreCase(l.who)) {
            TextView t = DeskPhone.lcdText(this, 26);
            t.setLetterSpacing(0.08f);
            t.setText(num);
            lcd.addView(t);
        }
    }

    private static String clock(Line l) {
        if (l.since <= 0) return "00:00";
        return mmss((System.currentTimeMillis() - l.since) / 1000);
    }

    static String mmss(long s) {
        s = Math.max(0, s);
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }
}
