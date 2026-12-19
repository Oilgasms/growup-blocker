package com.growup.launcher;

import android.os.Bundle;
import android.view.KeyEvent;

/**
 * SIDE KEYS: teaches the launcher the keypad's side keys. Pick a line, press OK, then press the key: the one
 * under the phone key goes back a screen, the one under the hang-up key goes home. Every keypad sends its own
 * codes, so they're learned rather than guessed.
 */
public class KeysActivity extends ToolActivity {
    private String waiting;                                  // "back" or "home" while waiting for the key
    private int lastSeen = -1;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); render("learn-back"); }

    @Override protected void onPause() { super.onPause(); Keys.learning = false; waiting = null; }

    private void render(String focus) {
        top("Side keys", "for a keypad");
        para("Teach the launcher two keys: one goes back a screen, the other goes home, from anywhere.", INK, 12);
        label("BACK A SCREEN");
        row("the key under the phone key", "back".equals(waiting) ? "press it now…" : Keys.name(Keys.back(this)) + " ▸", false,
                v -> learn("back"), "learn-back");
        label("HOME");
        row("the key under the hang-up key", "home".equals(waiting) ? "press it now…" : Keys.name(Keys.home(this)) + " ▸", false,
                v -> learn("home"), "learn-home");
        label("");
        row("forget both", "", false, v -> { Keys.prefs(this).edit().clear().apply(); render("forget"); }, "forget");
        para("Pick a line, press OK, then press the key."
                + (lastSeen >= 0 ? "\n\nLast key pressed: " + Keys.name(lastSeen) : "")
                + "\n\nIf nothing happens when you press a key, the phone keeps that key for itself and the launcher never sees it.", FADE, 10);
        if (body.findViewWithTag(focus) != null) body.findViewWithTag(focus).requestFocus();
    }

    private void learn(String which) {
        waiting = which;
        Keys.learning = true;
        render("learn-" + which);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (waiting != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            // the OK that picked the line comes up first: skip it, and the arrows, so they still move about
            if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                    || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) return super.dispatchKeyEvent(e);
            String which = waiting;
            if (k == KeyEvent.KEYCODE_BACK) {                // back cancels; the phone's own back already does that job
                waiting = null;
                Keys.learning = false;
                render("learn-" + which);
                return true;
            }
            Keys.prefs(this).edit().putInt(which, k).apply();
            if ("back".equals(which) && k == Keys.home(this)) Keys.prefs(this).edit().remove("home").apply();
            if ("home".equals(which) && k == Keys.back(this)) Keys.prefs(this).edit().remove("back").apply();
            waiting = null;
            Keys.learning = false;
            lastSeen = k;
            render("learn-" + which);
            toast("Learned: " + Keys.name(k));
            return true;
        }
        if (waiting != null && e.getAction() == KeyEvent.ACTION_UP) {
            if (k != KeyEvent.KEYCODE_DPAD_CENTER && k != KeyEvent.KEYCODE_ENTER) return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && waiting == null) lastSeen = k;
        return super.dispatchKeyEvent(e);
    }
}
