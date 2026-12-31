package com.growup.launcher;

import android.service.dreams.DreamService;

/**
 * The screen saver ("phonesmart clock"), for when the phone is charging: the ClockFace.
 * Pick it in Settings > Display > Screen saver (or APPS > setup > Open Screen saver settings).
 * Phones without screen savers get the same face from the launcher itself (Nightstand).
 */
public class ClockDream extends DreamService {
    private ClockFace face;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);       // any touch wakes the phone
        setFullscreen(true);
        setScreenBright(false);
        face = new ClockFace(this);
        setContentView(face.build());
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        face.start();
    }

    @Override
    public void onDreamingStopped() {
        face.stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        if (face != null) face.stop();
        super.onDetachedFromWindow();
    }
}
