package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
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
 * The charging clock's face, shared by the screen saver (ClockDream) and the launcher's own charging
 * screen (Nightstand), for phones whose Android leaves the screen saver out.
 * A photo from the camera roll (a different one each day, printed like the roll), then the date, big
 * League Spartan time, rule, weather, moon, and a * line for unread messages.
 * Follows the phone's dark mode, and shifts a little every minute so nothing burns in.
 */
final class ClockFace {
    private final Context ctx;

    ClockFace(Context c) { ctx = c; }

    private Resources getResources() { return ctx.getResources(); }


    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private float d;
    private int paper, ink, fade, red;
    private LinearLayout block;
    private TextView date, clock, weather, moon, unread, photoNote;
    private int moonInk;
    private android.widget.ImageView photo;

    private final Runnable tick = new Runnable() {
        public void run() {
            update();
            long now = System.currentTimeMillis();
            handler.postDelayed(this, 60000 - (now % 60000) + 50);   // just after each minute
        }
    };

    /** The face: a photo from the roll, then date, time, rule, weather, moon, unread. */
    View build() {
        d = getResources().getDisplayMetrics().density;

        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        paper = dark ? 0xFF171410 : 0xFFFFFFFF;
        ink = dark ? 0xFFF2F2F2 : 0xFF111111;
        fade = dark ? 0xFF8A8A8A : 0xFF8A8A8A;
        red = ink;                                       // black and white

        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(paper);

        block = new LinearLayout(ctx);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setGravity(Gravity.CENTER_HORIZONTAL);

        // a photo from the roll, printed big - a different one each day
        photo = new android.widget.ImageView(ctx);
        photo.setAdjustViewBounds(true);
        photo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        photo.setVisibility(View.GONE);
        final int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
        final int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.5f);
        photo.setMaxWidth(maxW);
        photo.setMaxHeight(maxH);
        int pp = (int) (4 * d);
        photo.setPadding(pp, pp, pp, pp);
        android.graphics.drawable.GradientDrawable frame = new android.graphics.drawable.GradientDrawable();
        frame.setColor(0xFFFFFFFF);
        frame.setStroke(Math.max(1, (int) d), 0xFF111111);
        photo.setBackground(frame);
        block.addView(photo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        photoNote = text(8.5f, fade);
        photoNote.setLetterSpacing(0.25f);
        photoNote.setPadding(0, (int) (5 * d), 0, (int) (14 * d));
        photoNote.setVisibility(View.GONE);
        block.addView(photoNote);
        if (Sections.on(ctx, "dreamphoto") && Roll.allowed(ctx)) {
            new Thread(new Runnable() {
                public void run() {
                    final Roll.Item it = Roll.ofTheDay(ctx);
                    if (it == null) return;
                    final android.graphics.Bitmap b = Roll.bigPrint(ctx, it, 200);
                    if (b == null) return;
                    handler.post(new Runnable() {
                        public void run() {
                            photo.setImageBitmap(b);
                            float k = Math.min(maxW / (float) b.getWidth(), maxH / (float) b.getHeight());   // as big as fits
                            int pad = photo.getPaddingLeft() * 2;
                            photo.setLayoutParams(new LinearLayout.LayoutParams(Math.round(b.getWidth() * k) + pad,
                                    Math.round(b.getHeight() * k) + pad));
                            photo.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
                            photo.setVisibility(View.VISIBLE);
                            String when = it.when > 0 ? new SimpleDateFormat("d MMM yyyy", Locale.US).format(new Date(it.when)) : "";
                            photoNote.setText(("from the roll" + (when.isEmpty() ? "" : "  ·  " + when)).toUpperCase(Locale.US));
                            photoNote.setVisibility(View.VISIBLE);
                            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 46);       // the photo leads; the time sits under it
                        }
                    });
                }
            }).start();
        }

        date = text(10, fade);
        date.setLetterSpacing(0.28f);
        block.addView(date);

        clock = text(64, ink);
        clock.setTypeface(Fonts.display(ctx));
        block.addView(clock);

        View rule = new View(ctx);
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
        unread.setTypeface(Fonts.monoBold(ctx));
        unread.setPadding(0, (int) (10 * d), 0, 0);
        block.addView(unread);

        root.addView(block, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return root;
    }

    void start() { handler.removeCallbacks(tick); handler.post(tick); }

    void stop() { handler.removeCallbacks(tick); }

    private void update() {
        Date now = new Date();
        date.setText(new SimpleDateFormat("EEE · dd MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US));
        clock.setText(new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now));

        SharedPreferences p = Weather.prefs(ctx);
        if (p.getLong("at", 0) != 0) {
            weather.setText(p.getInt("temp", 0) + "°C  " + Weather.condition(p.getInt("code", -1))
                    + "   " + p.getInt("hi", 0) + "°/" + p.getInt("lo", 0) + "°");
            weather.setVisibility(View.VISIBLE);
        } else {
            weather.setVisibility(View.GONE);
        }
        String sky = Sections.on(ctx, "aurora") ? SkyWatch.tonight(ctx) : null;   // a night worth stepping out: say so
        if (sky != null) {
            if (moonInk == 0) moonInk = moon.getCurrentTextColor();
            moon.setText(sky);
            moon.setTextColor(MiniMap.ROUTE_RED);
        } else {
            moon.setText(Moon.symbol() + "  " + Moon.name());
            if (moonInk != 0) moon.setTextColor(moonInk);
        }
        PixelIcons.apply(moon);

        StringBuilder u = new StringBuilder();
        for (Config.HomeApp a : Config.HOME_APPS) {
            String pkg = a.target;
            if ("sms".equalsIgnoreCase(pkg)) {
                pkg = Telephony.Sms.getDefaultSmsPackage(ctx);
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
        TextView t = new TextView(ctx);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(ctx));
        t.setGravity(Gravity.CENTER);
        return t;
    }
}
