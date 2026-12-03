package com.growup.blocker;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Watches Messenger (and the Facebook apps). When it sees Reels or Facebook,
 * it presses Back and covers the screen with a retro "GROW UP LOSER" error box.
 *
 * How it recognises a screen: it looks at the screen's internal class name,
 * the internal IDs of the things on screen, and their accessibility labels,
 * and checks them against keyword lists the user can edit in the app.
 */
public class BlockerService extends AccessibilityService {

    static final String MESSENGER = "com.facebook.orca";
    static final String[] FACEBOOK_APPS = {"com.facebook.katana", "com.facebook.lite"};

    static volatile BlockerService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private RetroPopupView popup;
    private long lastScanAt;
    private long popupClosedAt;
    private String currentWindowClass = "";
    private final Runnable autoHide = this::hidePopup;

    // Screens in Messenger whose class name contains one of these count as an in-app browser.
    private static final String[] BROWSER_CLASS_HINTS = {"browser", "webview"};
    private static final int MAX_NODES = 600;
    private static final long POPUP_MS = 2600;

    @Override
    protected void onServiceConnected() {
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        Prefs.log(this, "Blocker switched on");
    }

    @Override
    public void onDestroy() {
        instance = null;
        hidePopup();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();

        // The Facebook app itself: never allowed.
        for (String fb : FACEBOOK_APPS) {
            if (fb.equals(pkg)) {
                trigger("Facebook app opened");
                return;
            }
        }
        if (!MESSENGER.equals(pkg)) return;

        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && event.getClassName() != null) {
            currentWindowClass = event.getClassName().toString();
            if (Prefs.inspector(this)) Prefs.log(this, "screen: " + currentWindowClass);
        }

        // Don't scan the screen more than ~3 times a second; it keeps the phone fast.
        long now = System.currentTimeMillis();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastScanAt < 350) return;
        lastScanAt = now;

        String reason = check();
        if (reason != null) trigger(reason);
    }

    /** Returns why the current Messenger screen should be blocked, or null if it's fine. */
    private String check() {
        SharedPreferences p = Prefs.get(this);
        List<String> reelWords = Prefs.words(p, Prefs.KEY_REEL_WORDS, Prefs.DEFAULT_REEL_WORDS);
        List<String> labelWords = Prefs.words(p, Prefs.KEY_LABEL_WORDS, Prefs.DEFAULT_LABEL_WORDS);
        List<String> fbWords = Prefs.words(p, Prefs.KEY_FB_WORDS, Prefs.DEFAULT_FB_WORDS);

        String cls = currentWindowClass.toLowerCase(Locale.ROOT);
        String hit = firstMatch(cls, reelWords);
        if (hit != null) return "Reels screen (" + hit + ")";

        boolean inBrowser = firstMatch(cls, java.util.Arrays.asList(BROWSER_CLASS_HINTS)) != null;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        if (root.getPackageName() == null || !MESSENGER.equals(root.getPackageName().toString())) {
            return null;
        }

        boolean inspect = Prefs.inspector(this);
        ArrayList<String> seen = inspect ? new ArrayList<>() : null;

        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int count = 0;
        String result = null;
        while (!queue.isEmpty() && count < MAX_NODES && result == null) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            count++;

            String id = lower(n.getViewIdResourceName());
            String desc = lower(n.getContentDescription());
            String cname = lower(n.getClassName());

            if (inspect) {
                if (!id.isEmpty()) seen.add("id: " + id);
                if (!desc.isEmpty() && desc.length() < 60) seen.add("label: " + desc);
            }

            if ((hit = firstMatch(id, reelWords)) != null) result = "Reels view id (" + hit + ")";
            else if ((hit = firstMatch(cname, reelWords)) != null) result = "Reels view (" + hit + ")";
            else if ((hit = firstMatch(desc, labelWords)) != null) result = "Reels label (" + hit + ")";
            else if (inBrowser) {
                // Only inside Messenger's built-in browser do we read page text/URLs,
                // so a facebook.com link sent in a chat won't set it off.
                String text = lower(n.getText());
                if ((hit = firstMatch(text, fbWords)) != null
                        || (hit = firstMatch(desc, fbWords)) != null) {
                    result = "Facebook in browser (" + hit + ")";
                }
            }

            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) queue.add(c);
            }
        }

        if (inspect && seen != null && !seen.isEmpty()) Prefs.logScreen(this, seen);
        return result;
    }

    private void trigger(String reason) {
        long now = System.currentTimeMillis();
        if (popup != null) {
            // Already showing. Keep pressing Back so they can't sneak past behind it.
            performGlobalAction(GLOBAL_ACTION_BACK);
            return;
        }
        if (now - popupClosedAt < 300) return;
        Prefs.log(this, "BLOCKED: " + reason);
        performGlobalAction(GLOBAL_ACTION_BACK);
        handler.postDelayed(() -> {
            // Still there after one Back (e.g. swiping between reels)? Press it again.
            if (check() != null) performGlobalAction(GLOBAL_ACTION_BACK);
        }, 450);
        showPopup();
    }

    void showPopup() {
        if (popup != null || windowManager == null) return;
        popup = new RetroPopupView(this, this::hidePopup);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        try {
            windowManager.addView(popup, lp);
            popup.requestFocus();
        } catch (RuntimeException e) {
            popup = null;
            Prefs.log(this, "Couldn't show popup: " + e);
            return;
        }
        beep();
        handler.postDelayed(autoHide, POPUP_MS);
    }

    void hidePopup() {
        if (popup == null) return;
        try {
            windowManager.removeView(popup);
        } catch (RuntimeException ignored) {
        }
        popup = null;
        popupClosedAt = System.currentTimeMillis();
        handler.removeCallbacks(autoHide);
    }

    private void beep() {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
            tg.startTone(ToneGenerator.TONE_SUP_ERROR, 400);
            handler.postDelayed(tg::release, 600);
        } catch (RuntimeException ignored) {
        }
    }

    private static String lower(CharSequence s) {
        return s == null ? "" : s.toString().toLowerCase(Locale.ROOT);
    }

    private static String firstMatch(String haystack, List<String> words) {
        if (haystack.isEmpty()) return null;
        for (String w : words) if (!w.isEmpty() && haystack.contains(w)) return w;
        return null;
    }
}
