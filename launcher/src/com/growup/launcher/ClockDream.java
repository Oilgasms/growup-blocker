package com.growup.launcher;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.service.dreams.DreamService;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/**
 * The screen saver ("Grow Up clock"): the launcher's look, for when the phone is charging.
 * Date, big League Spartan time, red rule, weather, moon, and a red * line for unread messages.
 * Follows the phone's dark mode, and shifts a little every minute so nothing burns in.
 * Pick it in Settings > Display > Screen saver (or APPS > setup > Open Screen saver settings).
 */
public class ClockDream extends DreamService {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private float d;
    private int paper, ink, fade, red;
    private LinearLayout block;
    private TextView date, clock, weather, moon, unread;

    private final Runnable tick = new Runnable() {
        public void run() {
            update();
            long now = System.currentTimeMillis();
            handler.postDelayed(this, 60000 - (now % 60000) + 50);   // just after each minute
        }
    };

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);       // any touch wakes the phone
        setFullscreen(true);
        setScreenBright(false);
        d = getResources().getDisplayMetrics().density;

        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        paper = dark ? 0xFF171410 : 0xFFFFFFFF;
        ink = dark ? 0xFFF2F2F2 : 0xFF111111;
        fade = dark ? 0xFF8A8A8A : 0xFF8A8A8A;
        red = ink;                                       // black and white

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(paper);

        block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setGravity(Gravity.CENTER_HORIZONTAL);

        date = text(10, fade);
        date.setLetterSpacing(0.28f);
        block.addView(date);

        clock = text(64, ink);
        clock.setTypeface(Fonts.display(this));
        block.addView(clock);

        View rule = new View(this);
        rule.setBackgroundColor(red);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams((int) (200 * d), (int) (2.2f * d));
        rp.setMargins(0, (int) (8 * d), 0, (int) (10 * d));
        block.addView(rule, rp);

        weather = text(11.5f, ink);
        block.addView(weather);
        moon = text(11.5f, fade);
        moon.setPadding(0, (int) (4 * d), 0, 0);
        block.addView(moon);
        unread = text(11.5f, red);
        unread.setTypeface(Fonts.monoBold(this));
        unread.setPadding(0, (int) (10 * d), 0, 0);
        block.addView(unread);

        root.addView(block, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        handler.post(tick);
    }

    @Override
    public void onDreamingStopped() {
        handler.removeCallbacks(tick);
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private void update() {
        Date now = new Date();
        date.setText(new SimpleDateFormat("EEE · dd MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US));
        clock.setText(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now));

        SharedPreferences p = Weather.prefs(this);
        if (p.getLong("at", 0) != 0) {
            weather.setText(p.getInt("temp", 0) + "°C  " + Weather.condition(p.getInt("code", -1))
                    + "   " + p.getInt("hi", 0) + "°/" + p.getInt("lo", 0) + "°");
            weather.setVisibility(View.VISIBLE);
        } else {
            weather.setVisibility(View.GONE);
        }
        moon.setText(Moon.symbol() + "  " + Moon.name());
        PixelIcons.apply(moon);

        StringBuilder u = new StringBuilder();
        for (Config.HomeApp a : Config.HOME_APPS) {
            String pkg = a.target;
            if ("sms".equalsIgnoreCase(pkg)) {
                pkg = Telephony.Sms.getDefaultSmsPackage(this);
                if (pkg == null) pkg = "com.google.android.apps.messaging";
            }
            int n = NotifService.count(pkg);
            if (n <= 0) continue;
            if (u.length() > 0) u.append("   ");
            u.append(a.label.toLowerCase(Locale.US)).append(' ').append(n == 1 ? "*" : n == 2 ? "**" : "***");
        }
        unread.setText(u);
        unread.setVisibility(u.length() > 0 ? View.VISIBLE : View.GONE);

        // Drift a little each minute so the screen doesn't burn in.
        int range = (int) (18 * d);
        block.setTranslationX(random.nextInt(2 * range + 1) - range);
        block.setTranslationY(random.nextInt(2 * range + 1) - range);
    }

    private TextView text(float sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(this));
        t.setGravity(Gravity.CENTER);
        return t;
    }
}
