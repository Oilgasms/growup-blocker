package com.growup.launcher;

import android.content.Context;
import android.graphics.Typeface;

/** Bundled type: Space Mono for the body, League Spartan (heavy) for the big display. */
final class Fonts {
    private Fonts() {}

    private static Typeface mono, monoBold, display, name;

    static Typeface mono(Context c) {
        if (mono == null) mono = load(c, "fonts/SpaceMono-Regular.ttf");
        return mono;
    }

    static Typeface monoBold(Context c) {
        if (monoBold == null) monoBold = load(c, "fonts/SpaceMono-Bold.ttf");
        return monoBold;
    }

    /** Rubik Mono One: heavy, wide capitals for people's names. */
    static Typeface name(Context c) {
        if (name == null) name = load(c, "fonts/RubikMonoOne.ttf");
        return name;
    }

    /** League Spartan is a variable font; pull the ExtraBold (800) instance. */
    static Typeface display(Context c) {
        if (display == null) {
            try {
                display = new Typeface.Builder(c.getAssets(), "fonts/LeagueSpartan.ttf")
                        .setFontVariationSettings("'wght' 800").build();
            } catch (Exception ignored) {}
            if (display == null) display = load(c, "fonts/LeagueSpartan.ttf");
            if (display == null) display = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
        }
        return display;
    }

    private static Typeface load(Context c, String path) {
        try { return Typeface.createFromAsset(c.getAssets(), path); }
        catch (Exception e) { return Typeface.MONOSPACE; }
    }
}
