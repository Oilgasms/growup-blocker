package com.growup.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The clock, one receipt: the flip clock, then ALARMS, TIMERS (your own, several at once),
 * STOPWATCH and ELSEWHERE, all on one page you scroll with the d-pad.
 */
public class ClockActivity extends Activity {
    static final int INK = 0xFF111111, FADE = 0xFF7A7A7A, PAPER = 0xFFFFFFFF, LINE = 0xFFC8C8C8;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<Runnable> live = new ArrayList<>();          // things that change every second
    private LinearLayout body;
    private ScrollView scroll;
    private FlipClock flip;
    private float d;

    private final Runnable tick = new Runnable() {
        public void run() {
            for (Runnable r : live) r.run();
            h.postDelayed(this, 1000 - (System.currentTimeMillis() % 1000));
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        d = getResources().getDisplayMetrics().density;
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        body.setPadding(p, (int) (14 * d), p, (int) (28 * d));
        scroll.addView(body, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        Clock.schedule(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    @Override
    public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_ESCAPE) { finish(); return true; }
        return super.onKeyUp(code, e);
    }

    private static String now12() {
        Calendar c = Calendar.getInstance();
        return Clock.hm(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)).replace(" am", "").replace(" pm", "");
    }

    // ---------------------------------------------------------------- the page
    private void render() {
        Object focus = getCurrentFocus() == null ? null : getCurrentFocus().getTag();
        int y = scroll.getScrollY();
        live.clear();
        body.removeAllViews();
        TextView back = text(9.5f, FADE, false);
        back.setLetterSpacing(0.2f);
        back.setText("← BACK");
        back.setPadding(0, (int) (2 * d), 0, (int) (10 * d));
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } });
        body.addView(dpad(back, "back"), wrap());

        if (flip == null) flip = new FlipClock(this, 112);
        if (flip.getParent() != null) ((ViewGroup) flip.getParent()).removeView(flip);
        flip.setTime(now12());
        body.addView(flip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        live.add(new Runnable() { public void run() { flip.setTime(now12()); } });
        final TextView date = text(9.5f, FADE, false);
        date.setGravity(Gravity.CENTER);
        date.setLetterSpacing(0.12f);
        date.setPadding(0, (int) (12 * d), 0, 0);
        body.addView(date);
        final SunArc arc = new SunArc(this);                     // today's sun and tonight's moon over the horizon
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ap.topMargin = (int) (10 * d);
        body.addView(arc, ap);
        final int[] arcMin = {-1};
        live.add(() -> {                                         // a new minute only: nothing on it moves faster
            int m = Calendar.getInstance().get(Calendar.MINUTE);
            if (m != arcMin[0]) { arcMin[0] = m; arc.invalidate(); }
        });
        final TextView light = text(9, FADE, false);
        light.setGravity(Gravity.CENTER);
        light.setPadding(0, (int) (3 * d), 0, 0);
        body.addView(light);
        Runnable dl = new Runnable() {
            public void run() {
                Calendar c = Calendar.getInstance();
                date.setText((new SimpleDateFormat("EEE d MMM", Locale.US).format(c.getTime())
                        + (Config.CLOCK_24H ? "" : c.get(Calendar.HOUR_OF_DAY) < 12 ? "  ·  AM" : "  ·  PM")).toUpperCase(Locale.US));
                light.setText(Daylight.line(c, Config.LATITUDE));
            }
        };
        dl.run();
        live.add(dl);
        body.addView(rule(true));

        alarms();
        timers();
        stopwatch();
        elsewhere();

        TextView end = text(9.5f, FADE, false);
        end.setGravity(Gravity.CENTER);
        end.setText("* * *   END   * * *");
        end.setPadding(0, (int) (22 * d), 0, 0);
        body.addView(end);

        final int keepY = y;
        final Object keepFocus = focus;
        scroll.post(new Runnable() {
            public void run() {
                scroll.scrollTo(0, keepY);
                View v = keepFocus == null ? null : body.findViewWithTag(keepFocus);
                if (v != null) v.requestFocus();
                else if (keepFocus == null) { View a = body.findViewWithTag("alarm:add"); View f = firstAlarm(); (f != null ? f : a).requestFocus(); }
            }
        });
    }

    private View firstAlarm() {
        List<Clock.Alarm> list = Clock.alarms(this);
        return list.isEmpty() ? null : body.findViewWithTag("alarm:" + list.get(0).id);
    }

    // ---------------------------------------------------------------- ALARMS
    private void alarms() {
        body.addView(label("ALARMS", "OK on/off · hold to change"));
        List<Clock.Alarm> list = Clock.alarms(this);
        long now = System.currentTimeMillis();
        for (final Clock.Alarm a : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView box = text(13, a.on ? INK : FADE, false);
            box.setText(a.on ? "[x]" : "[ ]");
            row.addView(box, new LinearLayout.LayoutParams((int) (34 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView t = text(17, a.on ? INK : FADE, a.on);
            t.setText(Clock.hm(a.h, a.m));
            TextView when = text(10, FADE, false);
            when.setText(Clock.days(a.days));
            row.addView(leaderRow(t, when), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<Clock.Alarm> all = Clock.alarms(ClockActivity.this);
                    for (Clock.Alarm x : all) if (x.id == a.id) x.on = !x.on;
                    Clock.saveAlarms(ClockActivity.this, all);
                    render();
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { editAlarm(a); return true; }
            });
            body.addView(dpad(row, "alarm:" + a.id));
        }
        TextView add = text(11.5f, INK, false);
        add.setText("+ alarm");
        add.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { editAlarm(null); } });
        body.addView(dpad(add, "alarm:add"), wrap());

        long next = Long.MAX_VALUE;
        for (Clock.Alarm a : list) if (a.on) next = Math.min(next, Clock.next(a, now));
        if (next != Long.MAX_VALUE) {
            final long nx = next;
            final TextView n = text(10, FADE, false);
            n.setPadding(0, (int) (4 * d), 0, 0);
            Runnable r = new Runnable() {
                public void run() {
                    Calendar c = Calendar.getInstance();
                    c.setTimeInMillis(nx);
                    n.setText("next: " + new SimpleDateFormat("EEE", Locale.US).format(c.getTime()).toLowerCase(Locale.US) + " "
                            + Clock.hm(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) + "  ·  " + Clock.until(nx, System.currentTimeMillis()));
                }
            };
            r.run();
            live.add(r);
            body.addView(n);
        }
    }

    /** Set the time with the buttons, pick the days, save. */
    private void editAlarm(final Clock.Alarm old) {
        final Dialog dlg = sheet();
        LinearLayout col = sheetColumn(old == null ? "NEW ALARM" : "ALARM");
        final int[] hm = {old == null ? 7 : old.h, old == null ? 0 : old.m};
        final int[] days = {old == null ? 0 : old.days};
        final TextView big = text(40, INK, false);
        big.setTypeface(Fonts.display(this));
        big.setGravity(Gravity.CENTER);
        big.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        col.addView(big);
        final Runnable show = new Runnable() { public void run() { big.setText(Clock.hm(hm[0], hm[1])); } };
        show.run();
        LinearLayout steps = new LinearLayout(this);
        int[] by = {-60, -5, -1, 1, 5, 60};
        String[] names = {"−1h", "−5", "−1", "+1", "+5", "+1h"};
        for (int i = 0; i < by.length; i++) {
            final int delta = by[i];
            TextView s = chip(names[i]);
            s.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    int t = ((hm[0] * 60 + hm[1] + delta) % 1440 + 1440) % 1440;
                    hm[0] = t / 60;
                    hm[1] = t % 60;
                    show.run();
                }
            });
            steps.addView(s, weight());
        }
        col.addView(steps);

        TextView dl = text(9.5f, FADE, false);
        dl.setText("DAYS");
        dl.setLetterSpacing(0.2f);
        dl.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        col.addView(dl);
        final LinearLayout week = new LinearLayout(this);
        final String[] letters = {"M", "T", "W", "T", "F", "S", "S"};
        final TextView[] dayViews = new TextView[7];
        final Runnable paint = new Runnable() {
            public void run() {
                for (int i = 0; i < 7; i++) {
                    boolean on = (days[0] & (1 << i)) != 0;
                    dayViews[i].setText(on ? "[" + letters[i] + "]" : letters[i].toLowerCase(Locale.US));
                    dayViews[i].setTypeface(on ? Fonts.monoBold(ClockActivity.this) : Fonts.mono(ClockActivity.this));
                }
            }
        };
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            dayViews[i] = chip("");
            dayViews[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { days[0] ^= bit; paint.run(); }
            });
            week.addView(dayViews[i], weight());
        }
        paint.run();
        col.addView(week);
        LinearLayout quick = new LinearLayout(this);
        String[] qn = {"once", "weekdays", "weekends", "daily"};
        final int[] qv = {0, 0x1F, 0x60, 0x7F};
        for (int i = 0; i < qn.length; i++) {
            final int v = qv[i];
            TextView q = chip(qn[i]);
            q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            q.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { days[0] = v; paint.run(); } });
            quick.addView(q, weight());
        }
        col.addView(quick);

        TextView save = bigButton("SAVE", true);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                List<Clock.Alarm> all = Clock.alarms(ClockActivity.this);
                Clock.Alarm a = null;
                if (old != null) for (Clock.Alarm x : all) if (x.id == old.id) a = x;
                if (a == null) { a = new Clock.Alarm(); a.id = Clock.nextId(ClockActivity.this); all.add(a); }
                a.h = hm[0];
                a.m = hm[1];
                a.days = days[0];
                a.on = true;
                Clock.saveAlarms(ClockActivity.this, all);
                android.widget.Toast.makeText(ClockActivity.this, "Rings " + Clock.until(Clock.next(a, System.currentTimeMillis()),
                        System.currentTimeMillis()), android.widget.Toast.LENGTH_SHORT).show();
                dlg.dismiss();
                render();
            }
        });
        col.addView(save, buttonLp(14));
        if (old != null) {
            TextView del = bigButton("delete", false);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<Clock.Alarm> all = Clock.alarms(ClockActivity.this);
                    for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).id == old.id) all.remove(i);
                    Clock.saveAlarms(ClockActivity.this, all);
                    dlg.dismiss();
                    render();
                }
            });
            col.addView(del, buttonLp(8));
        }
        showSheet(dlg, col);
        save.requestFocus();
    }

    // ---------------------------------------------------------------- TIMERS
    private void timers() {
        body.addView(label("TIMERS", "OK start · hold to change"));
        long now = System.currentTimeMillis();
        for (final Clock.Running r : Clock.running(this)) {
            if (r.name.equals("snooze")) continue;
            final TextView name = text(13, INK, true);
            name.setText((r.left >= 0 ? "‖ " : "▶ ") + r.name);
            final TextView left = text(13, INK, true);
            Runnable u = new Runnable() {
                public void run() {
                    long ms = r.remaining(System.currentTimeMillis());
                    left.setText(ms == 0 ? "done" : Clock.dur((ms + 999) / 1000) + (r.left >= 0 ? " paused" : " left"));
                }
            };
            u.run();
            live.add(u);
            LinearLayout row = leaderRow(name, left);
            row.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { runningSheet(r); } });
            body.addView(dpad(row, "run:" + r.id));
        }
        for (final Clock.Preset p : Clock.presets(this)) {
            TextView name = text(12.5f, INK, false);
            name.setText(p.name);
            TextView len = text(11, FADE, false);
            len.setText(Clock.dur(p.secs));
            LinearLayout row = leaderRow(name, len);
            row.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Clock.startTimer(ClockActivity.this, p.name, p.secs);
                    android.widget.Toast.makeText(ClockActivity.this, p.name + ": " + Clock.dur(p.secs), android.widget.Toast.LENGTH_SHORT).show();
                    render();
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { editTimer(p); return true; }
            });
            body.addView(dpad(row, "preset:" + p.name));
        }
        TextView add = text(11.5f, INK, false);
        add.setText("+ timer");
        add.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { editTimer(null); } });
        body.addView(dpad(add, "timer:add"), wrap());
    }

    /** Name it, say how long ("3:30", "1h20", "90s", or just minutes), keep it and/or start it. */
    private void editTimer(final Clock.Preset old) {
        final Dialog dlg = sheet();
        LinearLayout col = sheetColumn(old == null ? "NEW TIMER" : "TIMER");
        final EditText name = field("name  (tea, sauna, bread…)");
        if (old != null) name.setText(old.name);
        col.addView(name);
        final EditText len = field("how long  (3:30 · 1h20 · 90s · 12)");
        if (old != null) len.setText(Clock.dur(old.secs));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        col.addView(len, lp);
        final TextView heard = text(10, FADE, false);
        heard.setPadding(0, (int) (4 * d), 0, (int) (2 * d));
        col.addView(heard);
        len.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                int t = Clock.parse(e.toString());
                heard.setText(e.length() == 0 ? "" : t < 0 ? "? try 3:30, 1h20, 90s" : "= " + Clock.dur(t));
            }
        });
        LinearLayout quick = new LinearLayout(this);
        String[] qs = {"1m", "3m", "5m", "10m", "25m", "1h"};
        for (final String q : qs) {
            TextView c = chip(q);
            c.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { len.setText(q); } });
            quick.addView(c, weight());
        }
        col.addView(quick);

        TextView start = bigButton("START", true);
        start.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int t = Clock.parse(len.getText().toString());
                if (t <= 0) { heard.setText("? how long - try 3:30, 1h20, 90s"); return; }
                String n = name.getText().toString().trim();
                if (n.isEmpty()) n = Clock.dur(t);
                else keep(old, n, t);
                Clock.startTimer(ClockActivity.this, n, t);
                dlg.dismiss();
                render();
            }
        });
        col.addView(start, buttonLp(14));
        TextView save = bigButton("keep it, don't start", false);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int t = Clock.parse(len.getText().toString());
                String n = name.getText().toString().trim();
                if (t <= 0 || n.isEmpty()) { heard.setText("it needs a name and a length"); return; }
                keep(old, n, t);
                dlg.dismiss();
                render();
            }
        });
        col.addView(save, buttonLp(8));
        if (old != null) {
            TextView del = bigButton("delete", false);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    List<Clock.Preset> all = Clock.presets(ClockActivity.this);
                    for (int i = all.size() - 1; i >= 0; i--) if (all.get(i).name.equals(old.name)) all.remove(i);
                    Clock.savePresets(ClockActivity.this, all);
                    dlg.dismiss();
                    render();
                }
            });
            col.addView(del, buttonLp(8));
        }
        showSheet(dlg, col);
        if (old == null) name.requestFocus(); else start.requestFocus();
    }

    /** Save (or update) a named timer, in the order they were made. */
    private void keep(Clock.Preset old, String n, int t) {
        List<Clock.Preset> all = Clock.presets(this);
        Clock.Preset p = null;
        for (Clock.Preset x : all) if (x.name.equals(old != null ? old.name : n)) p = x;
        if (p == null) { p = new Clock.Preset(); all.add(p); }
        p.name = n;
        p.secs = t;
        Clock.savePresets(this, all);
    }

    private void runningSheet(final Clock.Running r) {
        final Dialog dlg = sheet();
        LinearLayout col = sheetColumn(r.name.toUpperCase(Locale.US));
        final TextView left = text(36, INK, false);
        left.setTypeface(Fonts.display(this));
        left.setGravity(Gravity.CENTER);
        left.setText(Clock.dur((r.remaining(System.currentTimeMillis()) + 999) / 1000));
        col.addView(left);
        final boolean paused = r.left >= 0;
        TextView pause = bigButton(paused ? "RESUME" : "PAUSE", true);
        pause.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                List<Clock.Running> all = Clock.running(ClockActivity.this);
                long now = System.currentTimeMillis();
                for (Clock.Running x : all) if (x.id == r.id) {
                    if (x.left >= 0) { x.ends = now + x.left; x.left = -1; }
                    else x.left = Math.max(0, x.ends - now);
                }
                Clock.saveRunning(ClockActivity.this, all);
                dlg.dismiss();
                render();
            }
        });
        col.addView(pause, buttonLp(14));
        TextView more = bigButton("+1 min", false);
        more.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                List<Clock.Running> all = Clock.running(ClockActivity.this);
                for (Clock.Running x : all) if (x.id == r.id) {
                    if (x.left >= 0) x.left += 60_000; else x.ends += 60_000;
                }
                Clock.saveRunning(ClockActivity.this, all);
                dlg.dismiss();
                render();
            }
        });
        col.addView(more, buttonLp(8));
        TextView cancel = bigButton("cancel timer", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Clock.removeTimer(ClockActivity.this, r.id);
                dlg.dismiss();
                render();
            }
        });
        col.addView(cancel, buttonLp(8));
        showSheet(dlg, col);
        pause.requestFocus();
    }

    // ---------------------------------------------------------------- STOPWATCH
    private void stopwatch() {
        body.addView(label("STOPWATCH", null));
        final boolean running = Clock.watchStarted(this) >= 0;
        final TextView t = text(26, INK, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (4 * d), 0, (int) (6 * d));
        Runnable u = new Runnable() {
            public void run() { t.setText(watch(Clock.watchElapsed(ClockActivity.this, System.currentTimeMillis()), !running)); }
        };
        u.run();
        live.add(u);
        body.addView(t);
        LinearLayout btns = new LinearLayout(this);
        TextView go = chip(running ? "pause" : Clock.watchBanked(this) > 0 ? "go on" : "start");
        go.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { Clock.watchToggle(ClockActivity.this); render(); }
        });
        btns.addView(go, weight());
        tagged(go, "watch:go");
        TextView lap = chip("lap");
        lap.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { if (Clock.watchStarted(ClockActivity.this) >= 0) { Clock.watchLap(ClockActivity.this); render(); } }
        });
        btns.addView(lap, weight());
        tagged(lap, "watch:lap");
        TextView reset = chip("reset");
        reset.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { Clock.watchReset(ClockActivity.this); render(); }
        });
        btns.addView(reset, weight());
        tagged(reset, "watch:reset");
        body.addView(btns);
        List<Long> laps = Clock.laps(this);
        long prev = 0;
        for (int i = 0; i < laps.size(); i++) {
            TextView l = text(11, FADE, false);
            l.setText("lap " + (i + 1));
            TextView v = text(11, INK, false);
            v.setText(watch(laps.get(i) - prev, true) + "   " + watch(laps.get(i), true));
            prev = laps.get(i);
            LinearLayout row = leaderRow(l, v);
            row.setPadding(0, (int) (3 * d), 0, (int) (3 * d));
            body.addView(row);
        }
    }

    /** 04:31 / 1:04:31, with tenths when it's stopped. */
    private static String watch(long ms, boolean tenths) {
        long s = ms / 1000, h = s / 3600, m = (s % 3600) / 60, ss = s % 60;
        String t = h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, ss) : String.format(Locale.US, "%02d:%02d", m, ss);
        return tenths ? t + "." + (ms % 1000) / 100 : t;
    }

    // ---------------------------------------------------------------- ELSEWHERE
    private void elsewhere() {
        body.addView(label("ELSEWHERE", "hold to remove"));
        for (final String zone : Clock.cities(this)) {
            TextView n = text(12.5f, INK, false);
            n.setText(Clock.city(zone));
            final TextView t = text(11, FADE, false);
            Runnable u = new Runnable() {
                public void run() {
                    TimeZone tz = TimeZone.getTimeZone(zone);
                    Calendar there = Calendar.getInstance(tz);
                    long now = System.currentTimeMillis();
                    int diff = (tz.getOffset(now) - TimeZone.getDefault().getOffset(now)) / 60_000;
                    String off = diff == 0 ? "same" : (diff > 0 ? "+" : "−") + (Math.abs(diff) / 60) + (Math.abs(diff) % 60 != 0 ? ":" + String.format(Locale.US, "%02d", Math.abs(diff) % 60) : "") + "h";
                    int dd = there.get(Calendar.DAY_OF_YEAR) - Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
                    t.setText(Clock.hm(there.get(Calendar.HOUR_OF_DAY), there.get(Calendar.MINUTE))
                            + (dd > 0 && dd < 2 ? " tmrw" : dd < 0 && dd > -2 ? " yday" : "") + "   " + off);
                }
            };
            u.run();
            live.add(u);
            LinearLayout row = leaderRow(n, t);
            row.setPadding(0, (int) (5 * d), 0, (int) (5 * d));
            row.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) {
                    List<String> all = Clock.cities(ClockActivity.this);
                    all.remove(zone);
                    Clock.saveCities(ClockActivity.this, all);
                    render();
                    return true;
                }
            });
            row.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {} });
            body.addView(dpad(row, "city:" + zone));
        }
        TextView add = text(11.5f, INK, false);
        add.setText("+ city");
        add.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        add.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { addCity(); } });
        body.addView(dpad(add, "city:add"), wrap());
    }

    private void addCity() {
        final Dialog dlg = sheet();
        LinearLayout col = sheetColumn("ADD A CITY");
        final EditText q = field("city  (Tokyo, Paris, Denver…)");
        col.addView(q);
        final LinearLayout hits = new LinearLayout(this);
        hits.setOrientation(LinearLayout.VERTICAL);
        col.addView(hits);
        final String[] ids = TimeZone.getAvailableIDs();
        q.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                hits.removeAllViews();
                String w = e.toString().trim().toLowerCase(Locale.US).replace(' ', '_');
                if (w.length() < 2) return;
                int n = 0;
                for (final String id : ids) {
                    if (!id.contains("/") || id.startsWith("Etc/") || id.startsWith("SystemV/")) continue;
                    if (!id.toLowerCase(Locale.US).substring(id.lastIndexOf('/') + 1).contains(w)) continue;
                    TextView t = text(12, INK, false);
                    t.setText(Clock.city(id) + "   " + id.substring(0, id.lastIndexOf('/')).toLowerCase(Locale.US));
                    t.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
                    t.setOnClickListener(new View.OnClickListener() {
                        public void onClick(View v) {
                            List<String> all = Clock.cities(ClockActivity.this);
                            if (!all.contains(id)) all.add(id);
                            Clock.saveCities(ClockActivity.this, all);
                            dlg.dismiss();
                            render();
                        }
                    });
                    hits.addView(dpad(t, null));
                    if (++n >= 8) break;
                }
            }
        });
        showSheet(dlg, col);
        q.requestFocus();
    }

    // ---------------------------------------------------------------- receipt bits
    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins((int) (1 * d), (int) (2 * d), (int) (1 * d), (int) (2 * d));
        return lp;
    }

    private LinearLayout.LayoutParams buttonLp(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (44 * d));
        lp.topMargin = (int) (top * d);
        return lp;
    }

    private TextView text(float sp, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setTypeface(bold ? Fonts.monoBold(this) : Fonts.mono(this));
        return t;
    }

    /** SECTION, a hint on the right, then a dashed line. */
    private View label(String s, String hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, (int) (18 * d), 0, (int) (4 * d));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.BOTTOM);
        TextView t = text(9.5f, INK, true);
        t.setLetterSpacing(0.2f);
        t.setText(s);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (hint != null) {
            TextView hh = text(8.5f, FADE, false);
            hh.setText(hint);
            row.addView(hh);
        }
        box.addView(row);
        box.addView(rule(false));
        return box;
    }

    private View rule(boolean heavy) {
        Dash v = new Dash(this, d, heavy ? INK : INK, heavy ? 2.2f : 1f, heavy ? 7 : 3, heavy ? 4 : 3);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) ((heavy ? 4 : 3) * d));
        lp.setMargins(0, (int) ((heavy ? 12 : 4) * d), 0, (int) (4 * d));
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout leaderRow(TextView left, TextView right) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        left.setSingleLine(true);
        left.setEllipsize(TextUtils.TruncateAt.END);
        left.setMaxWidth((int) (200 * d));
        r.addView(left, wrap());
        LinearLayout.LayoutParams lead = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lead.setMargins((int) (6 * d), 0, (int) (6 * d), 0);
        r.addView(new Dots(this, d), lead);
        LinearLayout.LayoutParams rp = wrap();
        rp.gravity = Gravity.BOTTOM;
        r.addView(right, rp);
        return r;
    }

    private TextView chip(String s) {
        TextView t = text(12, INK, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setText(s);
        t.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        GradientDrawable box = new GradientDrawable();
        box.setStroke(Math.max(1, (int) d), INK);
        GradientDrawable on = new GradientDrawable();
        on.setColor(INK);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{}, box);
        t.setBackground(bg);
        t.setFocusable(true);
        t.setTextColor(inverted(INK));
        return t;
    }

    private void tagged(View v, String tag) { v.setTag(tag); }

    private TextView bigButton(String s, boolean solid) {
        TextView t = chip(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, solid ? 14 : 12);
        if (solid) {
            GradientDrawable box = new GradientDrawable();
            box.setColor(INK);
            GradientDrawable on = new GradientDrawable();
            on.setColor(PAPER);
            on.setStroke((int) (3 * d), INK);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, on);
            bg.addState(new int[]{android.R.attr.state_pressed}, on);
            bg.addState(new int[]{}, box);
            t.setBackground(bg);
            t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                    new int[]{INK, INK, PAPER}));
        }
        return t;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        GradientDrawable box = new GradientDrawable();
        box.setColor(PAPER);
        box.setStroke((int) (1.5f * d), INK);
        e.setBackground(box);
        int p = (int) (10 * d);
        e.setPadding(p, p, p, p);
        return e;
    }

    private Dialog sheet() {
        Dialog dlg = new Dialog(this);
        Contrast.watch(dlg.getWindow());
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dlg;
    }

    private LinearLayout sheetColumn(String title) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (18 * d);
        col.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PAPER);
        bg.setStroke((int) (2 * d), INK);
        col.setBackground(bg);
        TextView t = text(10, INK, true);
        t.setLetterSpacing(0.25f);
        t.setText(title);
        col.addView(t);
        col.addView(rule(false));
        return col;
    }

    private void showSheet(Dialog dlg, LinearLayout col) {
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        dlg.setContentView(sv);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(0));
            dlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels - 24 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        Anim.feedIn(col);
        dlg.show();
    }

    private ColorStateList inverted(int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_focused}, {}},
                new int[]{PAPER, PAPER, normal});
    }

    /** D-pad focus: the row goes solid black with paper text, as everywhere in the launcher. */
    private <T extends View> T dpad(T v, Object tag) {
        v.setFocusable(true);
        if (tag != null) v.setTag(tag);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(INK));
        bg.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(INK));
        bg.addState(new int[]{}, new ColorDrawable(0));
        v.setBackground(bg);
        int p = (int) (6 * d);
        v.setPadding(Math.max(p, v.getPaddingLeft()), v.getPaddingTop(), Math.max(p, v.getPaddingRight()), v.getPaddingBottom());
        recolor(v);
        return v;
    }

    private void recolor(View v) {
        if (v instanceof TextView) ((TextView) v).setTextColor(inverted(((TextView) v).getCurrentTextColor()));
        else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                g.getChildAt(i).setDuplicateParentStateEnabled(true);
                recolor(g.getChildAt(i));
            }
        }
    }

    private static class Dash extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dash(Context c, float d, int colour, float width, float on, float off) {
            super(c);
            paint.setColor(colour);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, width * d));
            paint.setPathEffect(new DashPathEffect(new float[]{on * d, off * d}, 0));
        }
        @Override protected void onDraw(Canvas c) { c.drawLine(0, getHeight() / 2f, getWidth(), getHeight() / 2f, paint); }
    }

    private static class Dots extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        Dots(Context c, float density) {
            super(c);
            d = density;
            paint.setColor(LINE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(1.6f * d);
            paint.setPathEffect(new DashPathEffect(new float[]{0.1f, 3.4f * d}, 0));
        }
        @Override protected void onDraw(Canvas c) {
            float y = getHeight() - 4f * d;
            c.drawLine(0, y, getWidth(), y, paint);
        }
    }
}
