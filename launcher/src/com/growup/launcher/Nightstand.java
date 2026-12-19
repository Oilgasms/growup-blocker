package com.growup.launcher;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;

/**
 * The charging clock, shown by the launcher itself: after a little while on the charger with nothing
 * pressed (or from setup, or "clock" in search). Keeps the screen on while plugged in, over the lock
 * screen; any key or touch, or unplugging, closes it.
 */
public class Nightstand extends Activity {
    private ClockFace face;

    private final BroadcastReceiver unplug = new BroadcastReceiver() {
        public void onReceive(Context c, Intent i) { finish(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 0.15f;                                // dim: it's a nightstand
        getWindow().setAttributes(lp);
        face = new ClockFace(this);
        setContentView(face.build());
        registerReceiver(unplug, new IntentFilter(Intent.ACTION_POWER_DISCONNECTED));
    }

    @Override protected void onResume() { super.onResume(); face.start(); }
    @Override protected void onPause() { face.stop(); super.onPause(); }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(unplug); } catch (RuntimeException ignored) {}
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_UP) finish();
        return true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_UP) finish();
        return true;
    }

    static void open(Context c) {
        c.startActivity(new Intent(c, Nightstand.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
}
