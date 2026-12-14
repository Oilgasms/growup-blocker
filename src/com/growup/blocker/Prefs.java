package com.growup.blocker;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** Settings and a small on-phone log. Nothing ever leaves the phone. */
final class Prefs {
    static final String KEY_REEL_WORDS = "reel_words";
    static final String KEY_LABEL_WORDS = "label_words";
    static final String KEY_FB_WORDS = "fb_words2"; // renamed so old saved lists get the new defaults
    static final String KEY_APPS = "apps";
    static final String KEY_TEXT_WORDS = "text_words";
    static final String KEY_REDDIT = "block_reddit";
    static final String KEY_REDDIT_WORDS = "reddit_words";
    static final String KEY_INSPECTOR = "inspector";
    static final String KEY_LOG = "log";
    static final String KEY_SCREEN = "screen";

    /** Matched against Messenger's internal screen class names and view IDs. */
    static final String DEFAULT_REEL_WORDS = "reel, clips, shorts, videohome, fbwatch";
    /** Matched against accessibility labels (what a screen reader would say). */
    static final String DEFAULT_LABEL_WORDS = "reel by, like reel, share reel, more reels, reels tab";
    /**
     * Matched against page text and labels, but only inside Messenger's built-in browser
     * (that's how Messenger's "Also from Meta > Facebook Reels" opens Facebook).
     */
    static final String DEFAULT_FB_WORDS = "facebook.com, fb.watch, facebook logo, search facebook, "
            + "facebook menu, reel by, scroll to next video, navigate to your reels profile";
    /** Browser page titles that mean the page is Facebook (must match exactly). */
    static final String[] FB_TITLES = {"facebook", "facebook reels", "reels"};

    /** Apps whose screens get checked for Reels / Facebook (internal package names). */
    static final String DEFAULT_APPS = "com.facebook.orca, com.facebook.mlite";
    /** Short on-screen text that, if it appears exactly, means Reels. Empty until tuned. */
    static final String DEFAULT_TEXT_WORDS = "";

    /** Reddit: in any browser, an address bar containing one of these means Reddit. */
    static final String DEFAULT_REDDIT_WORDS = "reddit.com, redd.it, reddit.app.link, redditmedia.com";
    /** Reddit apps (the official one and the common third-party ones): never allowed. */
    static final String[] REDDIT_APPS = {
        "com.reddit.frontpage", "com.reddit.redditlite", "ml.docilealligator.infinityforreddit",
        "com.laurencedawson.reddit_sync", "com.laurencedawson.reddit_sync.pro", "free.reddit.news",
        "reddit.news", "com.rubenmayayo.reddit", "me.ccrama.redditslide", "com.onelouder.baconreader",
        "com.andrewshu.android.reddit", "com.andrewshu.android.redditdonation", "com.phyora.apps.reddit_now",
    };

    static boolean reddit(Context c) {
        return get(c).getBoolean(KEY_REDDIT, true);
    }

    private Prefs() {}

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences("growup", Context.MODE_PRIVATE);
    }

    static List<String> words(SharedPreferences p, String key, String def) {
        List<String> out = new ArrayList<>();
        for (String w : p.getString(key, def).split(",")) {
            String t = w.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    static boolean inspector(Context c) {
        return get(c).getBoolean(KEY_INSPECTOR, false);
    }

    static void log(Context c, String msg) {
        SharedPreferences p = get(c);
        String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
        String all = time + " " + msg + "\n" + p.getString(KEY_LOG, "");
        String[] lines = all.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, 60); i++) sb.append(lines[i]).append('\n');
        p.edit().putString(KEY_LOG, sb.toString()).apply();
    }

    /**
     * Inspector mode: remember the last 4 screens of the watched app. A new snapshot starts
     * each time the screen changes; updates while you stay on a screen replace the newest one.
     */
    static void logScreen(Context c, List<String> items, boolean newScreen) {
        LinkedHashSet<String> unique = new LinkedHashSet<>(items);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String s : unique) {
            if (n++ >= 120) break;
            sb.append(s).append('\n');
        }
        String snap = sb.toString();
        SharedPreferences p = get(c);
        String[] old = p.getString(KEY_SCREEN, "").split(SEP);
        StringBuilder out = new StringBuilder(snap);
        int kept = 0;
        boolean first = true;
        for (String o : old) {
            if (o.trim().isEmpty()) continue;
            // Same screen as last time (just scrolling/updating): replace it instead of adding.
            if (first && !newScreen) { first = false; continue; }
            first = false;
            if (++kept > 3) break;
            out.append(SEP).append(o);
        }
        p.edit().putString(KEY_SCREEN, out.toString()).apply();
    }

    static final String SEP = "\n=========\n";
}
