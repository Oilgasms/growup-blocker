package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * The keypad's side keys: the one learned as BACK goes back a screen (or closes a sheet), the one learned
 * as HOME goes to the home screen, in every screen and sheet. Which keys they are is learned once
 * (Settings ▸ Side keys), since every keypad sends its own codes.
 */
final class Keys {
    private Keys() {}

    /** While the side-keys screen is waiting for a key: nothing is remapped. */
    static volatile boolean learning;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("keys", Context.MODE_PRIVATE); }

    static int back(Context c) { return prefs(c).getInt("back", -1); }

    static int home(Context c) { return prefs(c).getInt("home", -1); }

    static String name(int code) {
        if (code < 0) return "not set";
        String n = KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' ').toLowerCase(java.util.Locale.US);
        return n + " (" + code + ")";
    }

    /** Puts the side keys in front of this window's own key handling. */
    static void wrap(Window w) {
        Window.Callback cb = w.getCallback();
        if (cb == null || cb instanceof Wrap) return;
        w.setCallback(new Wrap(cb, w.getContext()));
    }

    private static final class Wrap implements Window.Callback {
        private final Window.Callback in;
        private final Context c;

        Wrap(Window.Callback in, Context c) { this.in = in; this.c = c; }

        @Override public boolean dispatchKeyEvent(KeyEvent e) {
            if (!learning) {
                int k = e.getKeyCode();
                if (k == back(c) && k != KeyEvent.KEYCODE_BACK) {
                    // as if it were the back key, so every screen and sheet does what it always does on back
                    return in.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), KeyEvent.KEYCODE_BACK,
                            e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource()));
                }
                if (k == home(c)) {
                    if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) {
                        Intent i = new Intent(c, LauncherActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                .putExtra("home", true);
                        try { c.startActivity(i); } catch (Exception ignored) {}
                    }
                    return true;
                }
            }
            return in.dispatchKeyEvent(e);
        }

        // everything else, as it was
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return in.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTouchEvent(MotionEvent e) { return in.dispatchTouchEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return in.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return in.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return in.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int f) { return in.onCreatePanelView(f); }
        @Override public boolean onCreatePanelMenu(int f, Menu m) { return in.onCreatePanelMenu(f, m); }
        @Override public boolean onPreparePanel(int f, View v, Menu m) { return in.onPreparePanel(f, v, m); }
        @Override public boolean onMenuOpened(int f, Menu m) { return in.onMenuOpened(f, m); }
        @Override public boolean onMenuItemSelected(int f, MenuItem i) { return in.onMenuItemSelected(f, i); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams a) { in.onWindowAttributesChanged(a); }
        @Override public void onContentChanged() { in.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean f) { in.onWindowFocusChanged(f); }
        @Override public void onAttachedToWindow() { in.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { in.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int f, Menu m) { in.onPanelClosed(f, m); }
        @Override public boolean onSearchRequested() { return in.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent e) { return in.onSearchRequested(e); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback a) { return in.onWindowStartingActionMode(a); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback a, int t) { return in.onWindowStartingActionMode(a, t); }
        @Override public void onActionModeStarted(ActionMode m) { in.onActionModeStarted(m); }
        @Override public void onActionModeFinished(ActionMode m) { in.onActionModeFinished(m); }
        @Override public void onPointerCaptureChanged(boolean h) { in.onPointerCaptureChanged(h); }
    }
}
