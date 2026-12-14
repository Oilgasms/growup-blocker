package com.growup.launcher;

import android.content.Context;

/** The extra sections you can switch off in setup. All on unless you untick them. */
final class Sections {
    private Sections() {}

    /** {key, what setup calls it}; a key starting with "#" is a heading. */
    static final String[][] ALL = {
            {"#HOME", ""},
            {"glance", "Weather line under the clock"},
            {"phone", "Time on the phone today"},
            {"bedtime", "Bedtime nudge (after 10:30 pm)"},
            {"media", "Now playing controls (Spotify / AntennaPod)"},
            {"torch", "Flashlight on long-press of the clock"},
            {"raccoon", "8-bit raccoon that follows the d-pad"},
            {"#TODAY PAGE", ""},
            {"streaks", "Streaks (12d, ✓) on workout / bible / news"},
            {"#DESK PAGE", ""},
            {"nhl", "NHL scores (today + yesterday)"},
            {"todo", "To do list"},
            {"timers", "Timers"},
            {"focus", "Focus (Do Not Disturb)"},
            {"quick", "Quick: wifi · sound · bt · data"},
            {"screen", "Screen time breakdown"},
            {"#WEATHER PAGE", ""},
            {"hourly", "Hourly"},
            {"moon", "Moon"},
            {"aurora", "Aurora + tonight's cloud"},
            {"days", "7 days"},
            {"nearby", "Nearby towns"},
            {"#INBOX + APPS", ""},
            {"email", "Emails in the inbox"},
            {"calls", "Missed calls in the inbox"},
            {"used", "Most used today (top of APPS)"},
    };

    static boolean on(Context c, String key) {
        return c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getBoolean("show_" + key, true);
    }

    static void set(Context c, String key, boolean on) {
        c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).edit().putBoolean("show_" + key, on).apply();
    }
}
