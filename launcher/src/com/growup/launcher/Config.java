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

    static final boolean CLOCK_24H = false;   // false = 7:45, true = 07:45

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
