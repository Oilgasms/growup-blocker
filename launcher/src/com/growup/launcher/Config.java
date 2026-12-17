package com.growup.launcher;

/**
 * Everything you might want to change is here. Edit, then rebuild (GitHub does this for you),
 * or change the matching value and reinstall.
 */
final class Config {
    private Config() {}

    // ---- where you are (for weather / sunrise / sunset / moon) ----
    static final String PLACE = "Whitehorse";
    static final double LATITUDE = 60.7212;
    static final double LONGITUDE = -135.0568;
    static final String TIMEZONE = "America/Whitehorse";

    /** The weather page's NEARBY list: now, today's high/low, and chance of rain/snow. name, lat, lon. */
    static final Place[] NEARBY = {
        new Place("carcross",        60.1675, -134.7069),
        new Place("haines junction", 60.7522, -137.5108),
        new Place("atlin",           59.5780, -133.6895),
        new Place("white pass",      59.6253, -135.1394),
        new Place("skagway",         59.4583, -135.3139),
        new Place("haines",          59.2358, -135.4450),
        new Place("teslin",          60.1653, -132.7183),
        new Place("carmacks",        62.0886, -136.2894),
        new Place("mayo",            63.5928, -135.8964),
        new Place("dawson city",     64.0601, -139.4330),
        new Place("watson lake",     60.0636, -128.7086),
    };

    static final class Place {
        final String name;
        final double lat, lon;
        Place(String name, double lat, double lon) { this.name = name; this.lat = lat; this.lon = lon; }
    }

    static final boolean CLOCK_24H = false;   // false = 7:45, true = 07:45

    /** Daily phone-time goal in minutes: the home line turns red past it. */
    static final int SCREEN_GOAL_MIN = 90;

    /**
     * Email apps whose new mail shows in the INBOX page (your phone's default mail app is added too).
     */
    static final String[] EMAIL_APPS = {
            "com.google.android.gm", "com.fsck.k9", "net.thunderbird.android", "eu.faircode.email",
            "ch.protonmail.android", "com.microsoft.office.outlook", "org.kman.AquaMail",
            "me.bluemail.mail", "com.samsung.android.email.provider",
    };

    /** Emails left out of the inbox: sender or subject containing any of these (editable in setup). */
    static final String EMAIL_SKIP = "cheyne, morning paper, daily paper, workout, newsletters";

    /** The news brief's blurb on TODAY: the top 3 headlines of this feed (the Morning Paper's front page). */
    static final String NEWS_FEED = "https://rss.nytimes.com/services/xml/rss/nyt/HomePage.xml";

    /** NHL teams shown in bold on the DESK page (3-letter codes, e.g. VAN, EDM, SEA). */
    static final String[] NHL_FAVS = {"EDM"};

    /** NHL standings on DESK: both conferences in wild-card form, this one first. "W" = West, "E" = East. */
    static final String NHL_CONF = "W";

    /** TODAY page one-tap timers, in minutes. */
    static final int[] TIMERS = {5, 10, 25, 60};

    /** Alarm quick-sets on the desk (24-hour "h:mm"); a last button sets one 8 hours from now. */
    static final String[] ALARMS = {"6:00", "6:30", "7:00", "7:30"};

    /** TODAY page Focus (Do Not Disturb) lengths, in minutes. */
    static final int[] FOCUS = {25, 50, 90};

    /** Night: the raccoon wears a nightcap (and nods off sooner) from BEDTIME until WAKE_HOUR. */
    static final int BEDTIME_HOUR = 22, BEDTIME_MIN = 30, WAKE_HOUR = 6;

    /**
     * Home-screen message apps, always shown, with a "*" when there's an unread notification.
     * target: "sms" means whatever texting app is set as default; otherwise a package name.
     * An app that isn't installed is quietly skipped.
     * (The "*" needs Notification access, which you turn on once from the setup screen.)
     */
    static final HomeApp[] HOME_APPS = {
        new HomeApp("messages",  "sms"),
        new HomeApp("messenger", "com.facebook.orca"),
        new HomeApp("whatsapp",  "com.whatsapp"),
    };

    /**
     * The TODAY page (scroll down from the home screen).
     * target:
     *   "read:bible" / "read:workout" / "read:news"  open that page inside the launcher
     *                 (set the links once from the setup screen on the APPS page),
     *   "email"       opens your mail app,
     *   a package name (e.g. "com.whatever.app"), a link ("https://..."), or "mailto:you@example.com".
     */
    static final Shortcut[] SHORTCUTS = {
        new Shortcut("workout",       "read:workout"),
        new Shortcut("bible reading", "read:bible"),
        new Shortcut("news brief",    "read:news"),
    };

    /**
     * Music / podcast apps shown under "NOW PLAYING" on the home screen (and on the lock screen),
     * with play / pause / skip that work without unlocking. label, package name.
     */
    static final HomeApp[] MEDIA_APPS = {
        new HomeApp("spotify", "com.spotify.music"),
        new HomeApp("podcast", "de.danoeh.antennapod"),
    };

    static final class HomeApp {
        final String label, target;
        HomeApp(String label, String target) { this.label = label; this.target = target; }
    }

    static final class Shortcut {
        final String label, target;
        Shortcut(String label, String target) { this.label = label; this.target = target; }
    }
}
