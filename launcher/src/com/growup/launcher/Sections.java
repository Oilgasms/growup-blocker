package com.growup.launcher;

import android.content.Context;

/** The extra sections you can switch off in setup. All on unless you untick them. */
final class Sections {
    private Sections() {}

    /** {key, what setup calls it}; a key starting with "#" is a heading. */
    static final String[][] ALL = {
            {"#HOME", ""},
            {"overworld", "Try the map: 25 rooms round HOME, 0 for the atlas (off: the five pages)"},
            {"checkin", "Check-in: the first time you open the phone each day, did you read, work out, do the Bible yesterday (dismiss it and the computer asks)"},
            {"glance", "Weather line under the clock"},
            {"phone", "Time on the phone today"},
            {"emailbtn", "Email in the home list, under the messages (red * for unread)"},
            {"media", "Now playing sheet (Spotify / AntennaPod)"},
            {"torch", "Torch switch with wifi · sound · bt · data · ink"},
            {"raccoon", "8-bit raccoon that follows the d-pad (and acts out each TODAY line)"},
            {"anim", "Animations: pictures print in, cards come out line by line"},
            {"#TODAY PAGE", ""},
            {"streaks", "DONE stamp on workout / bible"},
            {"strava", "Run: one press into OpenTracks (or Strava), under workout"},
            {"blurbs", "What's in each: passages · sets"},
            {"mixtape", "Sunday mixtape: the week's top 10 songs"},
            {"todo", "To do (folds open)"},
            {"spotify", "Music: search Spotify, your last plays and playlists"},
            {"quick", "Phone: wifi · sound · bt · data · ink · torch"},
            {"nhl", "Oilers games: last · today · next"},
            {"standings", "NHL standings (wild card)"},
            {"leaders", "NHL top 10 points"},
            {"f1", "F1: next race · last podium · drivers"},
            {"films", "Films: what friends watched on Letterboxd"},
            {"roll", "Camera roll on film (bottom of TODAY)"},
            {"rollcolour", "Colour: roll + raccoon + fox (Thermo-Autochrome); maps get a red route + blue pins"},
            {"nearmap", "Directory: printed mini map of the place"},
            {"daylight", "Home: daylight ticker (minutes gained or lost today)"},
            {"churchyear", "Home: the church year (Advent, Christmas, Lent, Easter…) with its colour"},
            {"drawing", "Drawing: asked in the check-in, kept as a habit"},
            {"essaynudge", "Home: on weekends, an essay you saved (only if you haven't read one that week)"},
            {"sabbath", "Sabbath: Saturday sunset to Sunday sunset only messages come through; the rest waits till after"},
            {"walk", "Walk: a plain note at 2 pm on work days, with the temperature and when it gets dark"},
            {"sabbathsunday", "Sabbath: all of Sunday instead (midnight to midnight)"},
            {"birthdays", "Home: birthdays from your contacts, this week"},
            {"onthisday", "Today: a line from the diary a year ago (films, books, your notes)"},
            {"morningslip", "Stopping a morning alarm prints the day's slip: weather, light, what's on, the list"},
            {"dreamphoto", "Charging screen: a photo from the roll each day"},
            {"nightstand", "Charging clock after 20s idle on the charger"},
            {"#WEATHER PAGE", ""},
            {"hourly", "Hourly"},
            {"moon", "Moon"},
            {"aurora", "Aurora + tonight's cloud"},
            {"auroraknock", "Aurora knock: one notification on a dark night worth stepping out for"},
            {"days", "7 days"},
            {"nearby", "Nearby towns"},
            {"#INBOX + APPS", ""},
            {"email", "Emails in the inbox"},
            {"calls", "Missed calls in the inbox"},
            {"tools", "TOOLS on APPS, in folders: listen · follow · plan · people · outside"},
            {"chess", "Chess line on TODAY"},
            {"french", "French line on TODAY (lesson + cards)"},
            {"used", "Most used today (top of APPS)"},
            {"ask", "Look up + quick math (top of APPS, or press /)"},
            {"ownapps", "Open Phone, Clock, AntennaPod, Messages, Messenger, WhatsApp, K-9 as the launcher's own versions"},
    };

    /** Off until you tick them. */
    private static final java.util.Set<String> OFF = new java.util.HashSet<String>(java.util.Arrays.asList("overworld", "sabbathsunday"));

    static boolean on(Context c, String key) {
        try {
            return c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).getBoolean("show_" + key, !OFF.contains(key));
        } catch (IllegalStateException locked) {           // an alarm ringing before the phone's first unlock
            return !OFF.contains(key);
        }
    }

    static void set(Context c, String key, boolean on) {
        c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE).edit().putBoolean("show_" + key, on).apply();
    }
}
