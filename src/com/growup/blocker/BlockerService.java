package com.growup.blocker;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Watches Messenger (and the Facebook apps). When it sees Reels or Facebook,
 * it presses Back and covers the screen with a retro "GROW UP LOSER" error box.
 * Also Reddit: the Reddit apps are never allowed, and in any browser (or Messenger's
 * built-in one) a reddit.com address gets the same treatment.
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
    private String lastLoggedScreen = "";
    private String watchedPkg = MESSENGER;
    private boolean newScreen = true;
    private final Runnable autoHide = this::hidePopup;
    private final Set<String> browsers = new HashSet<>();

    /** Re-checks the screen after Back: returns a reason if it's still blocked, else null. */
    private interface Check { String run(); }

    // Screens in Messenger whose class name contains one of these count as an in-app browser.
    private static final String[] BROWSER_CLASS_HINTS = {"browser", "webview"};
    private static final int MAX_NODES = 600;
    private static final long POPUP_MS = 2600;

    @Override
    protected void onServiceConnected() {
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        findBrowsers();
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
        boolean stateChange = event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;

        if (stateChange && Prefs.inspector(this) && !pkg.equals(getPackageName())) {
            String line = "app: " + pkg + " | " + event.getClassName();
            if (!line.equals(lastLoggedScreen)) {
                lastLoggedScreen = line;
                Prefs.log(this, line);
            }
        }

        // The Facebook app itself: never allowed.
        for (String fb : FACEBOOK_APPS) {
            if (fb.equals(pkg)) {
                trigger("Facebook app opened", null);
                return;
            }
        }

        // Reddit: the apps are never allowed; in browsers, a reddit.com address is.
        if (Prefs.reddit(this)) {
            for (String r : Prefs.REDDIT_APPS) {
                if (r.equals(pkg)) {
                    trigger("Reddit app opened", null);
                    return;
                }
            }
            if (isBrowser(pkg)) {
                long t = System.currentTimeMillis();
                if (!stateChange && t - lastScanAt < 350) return;
                lastScanAt = t;
                final String browser = pkg;
                String why = checkBrowser(browser);
                if (why != null) trigger(why, () -> checkBrowser(browser));
                return;
            }
        }
        List<String> apps = Prefs.words(Prefs.get(this), Prefs.KEY_APPS, Prefs.DEFAULT_APPS);
        if (!apps.contains(pkg)) return;
        watchedPkg = pkg;

        if (stateChange && event.getClassName() != null) {
            currentWindowClass = event.getClassName().toString();
        }

        // Don't scan the screen more than ~3 times a second; it keeps the phone fast.
        long now = System.currentTimeMillis();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastScanAt < 350) return;
        lastScanAt = now;

        newScreen |= stateChange;
        String reason = check();
        if (reason != null) trigger(reason, this::check);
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

        List<String> textWords = Prefs.words(p, Prefs.KEY_TEXT_WORDS, Prefs.DEFAULT_TEXT_WORDS);
        List<String> redditWords = Prefs.reddit(this)
                ? Prefs.words(p, Prefs.KEY_REDDIT_WORDS, Prefs.DEFAULT_REDDIT_WORDS) : new ArrayList<String>();

        // Look at every window on screen that belongs to the watched app
        // (Reels or the browser can sit in a separate window from the chats).
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null
                        && watchedPkg.equals(r.getPackageName().toString())) {
                    queue.add(r);
                    String t = lower(w.getTitle());
                    if (firstMatch(t, reelWords) != null) return "Reels window (" + t + ")";
                    if (firstMatch(t, java.util.Arrays.asList(BROWSER_CLASS_HINTS)) != null) inBrowser = true;
                }
            }
        } catch (RuntimeException ignored) {
        }
        if (queue.isEmpty()) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null || root.getPackageName() == null
                    || !watchedPkg.equals(root.getPackageName().toString())) {
                return null;
            }
            queue.add(root);
        }

        boolean inspect = Prefs.inspector(this);
        ArrayList<String> seen = inspect ? new ArrayList<>() : null;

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
                String tx = lower(n.getText());
                if (!tx.isEmpty() && tx.length() <= 30) seen.add("text: " + tx);
                if (!cname.startsWith("android.")) seen.add("view: " + cname);
            }
            String shortText = lower(n.getText()).trim();

            if ((hit = firstMatch(id, reelWords)) != null) result = "Reels view id (" + hit + ")";
            else if ((hit = firstMatch(cname, reelWords)) != null) result = "Reels view (" + hit + ")";
            else if ((hit = firstMatch(desc, labelWords)) != null) result = "Reels label (" + hit + ")";
            else if (!shortText.isEmpty() && textWords.contains(shortText)) result = "Reels text (" + shortText + ")";
            else if (inBrowser) {
                // Only inside Messenger's built-in browser do we read page text/URLs,
                // so a facebook.com link sent in a chat won't set it off.
                String text = lower(n.getText());
                if ((hit = firstMatch(text, fbWords)) != null
                        || (hit = firstMatch(desc, fbWords)) != null) {
                    result = "Facebook in browser (" + hit + ")";
                } else if ((hit = firstMatch(text, redditWords)) != null) {
                    result = "Reddit in Messenger's browser (" + hit + ")";
                } else {
                    for (String t : Prefs.FB_TITLES) {
                        if (t.equals(shortText) || t.equals(desc.trim())) {
                            result = "Facebook in browser (title: " + t + ")";
                            break;
                        }
                    }
                }
            }

            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) queue.add(c);
            }
        }

        if (inspect && seen != null && !seen.isEmpty()) {
            seen.add(0, "screen: " + currentWindowClass);
            Prefs.logScreen(this, seen, newScreen);
            newScreen = false;
        }
        return result;
    }

    // ---------------------------------------------------------------- Reddit in browsers
    /** Every installed app that opens web links counts as a browser (Chrome, Firefox, Samsung...). */
    private void findBrowsers() {
        browsers.clear();
        try {
            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                    .addCategory(Intent.CATEGORY_BROWSABLE);
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(web, PackageManager.MATCH_ALL)) {
                browsers.add(ri.activityInfo.packageName);
            }
        } catch (RuntimeException ignored) {
        }
        browsers.remove(getPackageName());
    }

    private boolean isBrowser(String pkg) {
        if (browsers.contains(pkg)) return true;
        String l = pkg.toLowerCase(Locale.ROOT);
        return l.contains("browser") || l.contains("chrome") || l.contains("firefox") || l.contains("fenix");
    }

    /**
     * Reddit open in this browser? Reads only the address bar (so a Google result that merely
     * mentions Reddit is fine) and the page title.
     */
    private String checkBrowser(String pkg) {
        List<String> words = Prefs.words(Prefs.get(this), Prefs.KEY_REDDIT_WORDS, Prefs.DEFAULT_REDDIT_WORDS);
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !pkg.equals(root.getPackageName().toString())) {
            return null;
        }
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int count = 0;
        while (!queue.isEmpty() && count < MAX_NODES) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            count++;
            String id = lower(n.getViewIdResourceName());
            String hit;
            if (id.contains("url") || id.contains("omnibar") || id.contains("location_bar")
                    || id.contains("address") || id.contains("search_box")) {
                if ((hit = firstMatch(lower(n.getText()), words)) != null) return "Reddit in browser (" + hit + ")";
            }
            if (lower(n.getClassName()).contains("webview")) {
                if (redditTitle(lower(n.getText())) || redditTitle(lower(n.getContentDescription()))) {
                    return "Reddit page in browser";
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) queue.add(c);
            }
        }
        return null;
    }

    /** "reddit", "r/bikes : reddit", "... - reddit", "reddit - dive into anything" (but not a search page). */
    private static boolean redditTitle(String t) {
        t = t.trim();
        if (t.isEmpty() || t.contains("search")) return false;
        return t.equals("reddit") || t.endsWith(": reddit") || t.endsWith("- reddit") || t.endsWith("| reddit")
                || t.startsWith("reddit - ");
    }

    // ---------------------------------------------------------------- the popup
    private void trigger(String reason, final Check again) {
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
            if (again != null && again.run() != null) performGlobalAction(GLOBAL_ACTION_BACK);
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
