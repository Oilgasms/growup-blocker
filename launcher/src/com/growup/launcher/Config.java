package com.growup.launcher;

/**
 * Everything you might want to change is here. Edit, then rebuild (GitHub does this for you),
 * or change the matching value and reinstall.
 */
final class Config {
    private Config() {}

    // ---- where you are (for weather / sunrise / sunset) ----
    static final String PLACE = "Whitehorse";
    static final double LATITUDE = 60.7212;
    static final double LONGITUDE = -135.0568;
    static final String TIMEZONE = "America/Whitehorse";

    static final boolean CLOCK_24H = false;   // false = 7:45, true = 07:45

    /**
     * Home-screen shortcuts that only appear during their time window.
     * target: "email" (opens your mail app), an app's package name (e.g. "com.whatever.app"),
     *         a link ("https://..."), or a "mailto:you@example.com" address.
     * If you don't know the package name, open the app from the all-apps list once and I can read it,
     * or leave it blank for now and the shortcut will tell you it needs setting.
     * Windows are 24h "HH:MM-HH:MM"; list more than one separated by commas.
     */
    static final Shortcut[] SHORTCUTS = {
        new Shortcut("bible reading", "06:00-07:00, 21:00-23:00", "email"),
        new Shortcut("workout",       "07:00-09:00",              "email"),
    };

    static final class Shortcut {
        final String label, windows, target;
        Shortcut(String label, String windows, String target) {
            this.label = label; this.windows = windows; this.target = target;
        }
    }
}
