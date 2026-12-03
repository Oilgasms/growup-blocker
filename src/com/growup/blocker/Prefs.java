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
    static final String KEY_FB_WORDS = "fb_words";
    static final String KEY_INSPECTOR = "inspector";
    static final String KEY_LOG = "log";
    static final String KEY_SCREEN = "screen";

    /** Matched against Messenger's internal screen class names and view IDs. */
    static final String DEFAULT_REEL_WORDS = "reel, clips, shorts, videohome, fbwatch";
    /** Matched against accessibility labels (what a screen reader would say). */
    static final String DEFAULT_LABEL_WORDS = "reel by, like reel, share reel, more reels, reels tab";
    /** Matched against page text, but only inside Messenger's built-in browser. */
    static final String DEFAULT_FB_WORDS = "facebook.com, fb.watch, fb.com";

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

    /** Inspector mode: remember what was on the most recent Messenger screen. */
    static void logScreen(Context c, List<String> items) {
        LinkedHashSet<String> unique = new LinkedHashSet<>(items);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String s : unique) {
            if (n++ >= 50) break;
            sb.append(s).append('\n');
        }
        get(c).edit().putString(KEY_SCREEN, sb.toString()).apply();
    }
}
