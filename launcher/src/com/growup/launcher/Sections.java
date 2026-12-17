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
            {"media", "Now playing sheet (Spotify / AntennaPod)"},
            {"torch", "Flashlight on long-press of the clock"},
            {"raccoon", "8-bit raccoon that follows the d-pad"},
            {"anim", "Animations: pictures print in, cards come out line by line"},
            {"#TODAY PAGE", ""},
            {"streaks", "DONE stamp on workout / bible / news"},
            {"blurbs", "What's in each: passages · sets · headlines"},
            {"mixtape", "Sunday mixtape: the week's top 10 songs"},
            {"#DESK PAGE", ""},
            {"todo", "To do list"},
            {"timers", "Timers"},
            {"alarm", "Alarm: the next one, and quick ones to set"},
            {"spotify", "Play on Spotify: type it, it plays (and your last plays)"},
            {"focus", "Focus (Do Not Disturb)"},
            {"quick", "Quick: wifi · sound · bt · data"},
            {"screen", "Screen time breakdown"},
            {"nhl", "Oilers games: last · today · next"},
            {"standings", "NHL standings (wild card)"},
            {"leaders", "NHL top 10 points"},
            {"f1", "F1: next race · last podium · drivers"},
            {"films", "Films: what friends watched on Letterboxd"},
            {"roll", "Camera roll on film (very bottom)"},
            {"rollcolour", "Colour: roll + raccoon + fox (Thermo-Autochrome); maps get a red route + blue pins"},
            {"nearmap", "Directory: printed mini map of the place"},
            {"daylight", "Home: daylight ticker (minutes gained or lost today)"},
            {"dreamphoto", "Charging screen: a photo from the roll each day"},
            {"nightstand", "Charging clock after 20s idle on the charger"},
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
            {"ask", "Look up + quick math (top of APPS, or press /)"},
            {"ownapps", "Open Phone, Clock, AntennaPod, Messages, Messenger, WhatsApp, K-9 as the launcher's own versions"},
    };

    static boolean on(Context c, String key) {
        return c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getBoolean("show_" + key, true);
    }

    static void set(Context c, String key, boolean on) {
        c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).edit().putBoolean("show_" + key, on).apply();
    }
}
