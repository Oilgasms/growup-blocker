package com.growup.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.session.MediaController;
import android.text.TextPaint;
import android.text.TextUtils;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Live wallpaper ("phonesmart clock"): the launcher's look behind your lock screen.
 * Date, big League Spartan time, red rule, weather, moon, what's playing, and a red * line for unread.
 * Sits in the lower part of the screen, below Android's own lock screen clock. Redraws every minute while it's on screen, and follows the phone's dark mode.
 * Set it from APPS > setup > Set phonesmart wallpaper.
 */
public class ClockWallpaper extends WallpaperService {

    static final String PREF_SHOW_TIME = "wall_time";   // in ReaderActivity.PREFS; default on

    @Override
    public Engine onCreateEngine() { return new ClockEngine(); }

    private class ClockEngine extends Engine {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private boolean visible, receiving;

        private final Runnable tick = new Runnable() {
            public void run() {
                draw();
                long now = System.currentTimeMillis();
                if (visible) handler.postDelayed(this, 60000 - (now % 60000) + 50);
            }
        };

        private final BroadcastReceiver changed = new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) { draw(); }
        };

        @Override
        public void onVisibilityChanged(boolean v) {
            visible = v;
            handler.removeCallbacks(tick);
            if (v) {
                listen(true);
                handler.post(tick);
                if (Weather.isStale(ClockWallpaper.this)) {
                    Weather.refresh(ClockWallpaper.this, new Runnable() {
                        public void run() { handler.post(new Runnable() { public void run() { draw(); } }); }
                    });
                }
            } else {
                listen(false);
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder h, int format, int w, int hgt) {
            super.onSurfaceChanged(h, format, w, hgt);
            draw();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder h) {
            visible = false;
            handler.removeCallbacks(tick);
            listen(false);
            super.onSurfaceDestroyed(h);
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(tick);
            listen(false);
            super.onDestroy();
        }

        private void listen(boolean on) {
            if (on == receiving) return;
            receiving = on;
            if (on) {
                IntentFilter f = new IntentFilter(Intent.ACTION_TIME_CHANGED);
                f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
                f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);   // dark mode on/off
                f.addAction(NotifService.ACTION);
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(changed, f, Context.RECEIVER_NOT_EXPORTED);
                else registerReceiver(changed, f);
            } else {
                try { unregisterReceiver(changed); } catch (RuntimeException ignored) {}
            }
        }

        private void draw() {
            SurfaceHolder h = getSurfaceHolder();
            Canvas c = null;
            try {
                c = h.lockCanvas();
                if (c != null) paintAll(c);
            } catch (Exception ignored) {
            } finally {
                if (c != null) try { h.unlockCanvasAndPost(c); } catch (Exception ignored) {}
            }
        }

        private void paintAll(Canvas c) {
            Context ctx = ClockWallpaper.this;
            boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            int paper = dark ? 0xFF171410 : 0xFFFFFFFF;
            int ink = dark ? 0xFFF2F2F2 : 0xFF111111;
            int fade = dark ? 0xFF8A8A8A : 0xFF8A8A8A;
            int red = ink;                                   // black and white
            float d = getResources().getDisplayMetrics().density;
            float sp = getResources().getDisplayMetrics().scaledDensity;
            float w = c.getWidth(), cx = w / 2f;

            c.drawColor(paper);
            paint.setTextAlign(Paint.Align.CENTER);

            Date now = new Date();
            boolean showTime = ctx.getSharedPreferences(ReaderActivity.PREFS, MODE_PRIVATE)
                    .getBoolean(PREF_SHOW_TIME, true);

            // Lines from top to bottom, centred a little above the middle.
            String dateTxt = new SimpleDateFormat("EEE · dd MMM yyyy", Locale.US).format(now).toUpperCase(Locale.US);
            String timeTxt = new SimpleDateFormat(Config.CLOCK_24H ? "HH:mm" : "h:mm", Locale.US).format(now);

            SharedPreferences p = Weather.prefs(ctx);
            String weatherTxt = p.getLong("at", 0) == 0 ? null
                    : p.getInt("temp", 0) + "°C  " + Weather.condition(p.getInt("code", -1))
                      + "   " + p.getInt("hi", 0) + "°/" + p.getInt("lo", 0) + "°";
            String moonTxt = Moon.symbol() + "  " + Moon.name();
            String unreadTxt = unread();
            MediaController mc = Media.current(ctx);
            String playTxt = null;
            if (mc != null && !Media.title(mc).isEmpty()) {
                String sub = Media.subtitle(mc);
                playTxt = (Media.isPlaying(mc) ? "♪ " : "❚❚ ") + Media.title(mc) + (sub.isEmpty() ? "" : " — " + sub);
            }

            float clockSize = 64 * sp, small = 11.5f * sp;
            float total = 10 * sp + 8 * d + (showTime ? clockSize : 0) + 20 * d
                    + (weatherTxt != null ? small + 6 * d : 0) + small + (playTxt == null ? 0 : small + 12 * d) + (unreadTxt.isEmpty() ? 0 : small + 12 * d);
            // Lower part of the screen, clear of Android's lock screen clock at the top.
            float y = c.getHeight() * 0.66f - total / 2f;

            // date
            paint.setTypeface(Fonts.mono(ctx));
            paint.setTextSize(10 * sp);
            paint.setLetterSpacing(0.28f);
            paint.setColor(fade);
            y += 10 * sp;
            c.drawText(dateTxt, cx, y, paint);
            paint.setLetterSpacing(0f);

            // time
            if (showTime) {
                paint.setTypeface(Fonts.display(ctx));
                paint.setTextSize(clockSize);
                paint.setColor(ink);
                y += 8 * d + clockSize * 0.86f;
                c.drawText(timeTxt, cx, y, paint);
                y += clockSize * 0.14f;
            }

            // red rule
            paint.setColor(red);
            float half = Math.min(100 * d, w * 0.36f);
            y += 10 * d;
            c.drawRect(cx - half, y, cx + half, y + 2.2f * d, paint);
            y += 2.2f * d + 10 * d;

            // weather, moon
            paint.setTypeface(Fonts.mono(ctx));
            paint.setTextSize(small);
            if (weatherTxt != null) {
                paint.setColor(ink);
                y += small;
                c.drawText(weatherTxt, cx, y, paint);
                y += 6 * d;
            }
            paint.setColor(fade);
            y += small;
            c.drawText(moonTxt, cx, y, paint);

            // what's playing (Spotify / AntennaPod)
            if (playTxt != null) {
                paint.setColor(ink);
                y += 12 * d + small;
                c.drawText(TextUtils.ellipsize(playTxt, paint, w * 0.82f, TextUtils.TruncateAt.END).toString(),
                        cx, y, paint);
            }

            // unread messages
            if (!unreadTxt.isEmpty()) {
                paint.setTypeface(Fonts.monoBold(ctx));
                paint.setColor(red);
                y += 12 * d + small;
                c.drawText(unreadTxt, cx, y, paint);
            }

            // the d-pad raccoon, asleep under it all (toque when it's cold, nightcap at bedtime)
            if (Sections.on(ctx, "raccoon")) {
                int rpx = Math.max(1, Math.round(2.2f * d));
                int rw = Raccoon.WALK1[0].length() * rpx;
                int[] col = !dark && Sections.on(ctx, "rollcolour") ? Raccoon.AUTOCHROME     // in colour, like the roll
                        : new int[]{ink, fade, dark ? 0xFF4A4A4A : 0xFFD2D2D2, paper, red, dark ? 0xFFA0A0A0 : 0xFF555555};
                boolean fox = Raccoon.foxTime(ctx);
                boolean cold = p.getLong("at", 0) != 0 && p.getInt("temp", 1) <= 0;
                Raccoon.Acc hat = Raccoon.pastBedtime() ? Raccoon.NIGHTCAP : cold ? Raccoon.TOQUE : null;
                boolean odd = (System.currentTimeMillis() / 60000) % 2 == 1;   // zZ drift each minute
                y += 40 * d;
                Raccoon.paint(c, paint, fox ? Raccoon.FOX_SLEEP : Raccoon.SLEEP, hat, odd ? Raccoon.Z1 : Raccoon.Z2,
                        Math.round(cx - rw / 2f), Math.round(y), rpx, col);
            }
        }

        private String unread() {
            StringBuilder u = new StringBuilder();
            for (Config.HomeApp a : Config.HOME_APPS) {
                String pkg = a.target;
                if ("sms".equalsIgnoreCase(pkg)) {
                    pkg = Telephony.Sms.getDefaultSmsPackage(ClockWallpaper.this);
                    if (pkg == null) pkg = "com.google.android.apps.messaging";
                }
                int n = NotifService.count(pkg);
                if (n <= 0) continue;
                if (u.length() > 0) u.append("   ");
                u.append(a.label.toLowerCase(Locale.US)).append(' ').append(n == 1 ? "*" : n == 2 ? "**" : "***");
            }
            return u.toString();
        }
    }
}
