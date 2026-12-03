package com.growup.blocker;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

/**
 * A full-screen teal "desktop" with an old-school grey error dialog in the middle.
 * Drawn by hand (no images), with anti-aliasing off so the edges stay crunchy.
 */
public class RetroPopupView extends View {

    private static final int TEAL = 0xFF008080;
    private static final int GREY = 0xFFC0C0C0;
    private static final int DARK = 0xFF808080;
    private static final int DARKER = 0xFF000000;
    private static final int LIGHT = 0xFFFFFFFF;
    private static final int NAVY = 0xFF000080;
    private static final int BLUE = 0xFF1084D0;

    private final Runnable onClose;
    private final Paint fill = new Paint();
    private final Paint text = new Paint();
    private final Rect okButton = new Rect();
    private final Rect closeBox = new Rect();
    private final float d; // density: 1 "dp" in pixels
    private boolean okPressed;

    public RetroPopupView(Context ctx, Runnable onClose) {
        super(ctx);
        this.onClose = onClose;
        this.d = ctx.getResources().getDisplayMetrics().density;
        fill.setAntiAlias(false);
        text.setAntiAlias(false);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(TEAL);

        // Dialog box size: most of the width on a tiny screen, capped on bigger ones.
        int dw = (int) Math.min(w * 0.92f, 340 * d);
        int titleH = (int) (22 * d);
        int pad = (int) (12 * d);
        int iconSize = (int) (40 * d);
        int btnW = (int) (84 * d), btnH = (int) (28 * d);

        // Fit "GROW UP LOSER" to the space next to the icon.
        int textArea = dw - pad * 3 - iconSize;
        float big = fitText("GROW UP LOSER", textArea, 30 * d);
        float small = 11 * d;

        int bodyH = Math.max(iconSize, (int) (big * 1.2f + small * 3.2f));
        int dh = titleH + pad + bodyH + pad + btnH + pad + (int) (6 * d);
        int left = (w - dw) / 2, top = (h - dh) / 2;
        Rect box = new Rect(left, top, left + dw, top + dh);

        // Drop shadow, then the bevelled grey window.
        fill.setColor(0x66000000);
        c.drawRect(box.left + 6 * d, box.top + 6 * d, box.right + 6 * d, box.bottom + 6 * d, fill);
        bevel(c, box, false);

        // Title bar with the classic navy-to-blue fade.
        int b = (int) (4 * d);
        Rect title = new Rect(box.left + b, box.top + b, box.right - b, box.top + b + titleH);
        fill.setShader(new LinearGradient(title.left, 0, title.right, 0, NAVY, BLUE, Shader.TileMode.CLAMP));
        c.drawRect(title, fill);
        fill.setShader(null);
        text.setColor(LIGHT);
        text.setTextSize(12 * d);
        c.drawText("Error", title.left + 6 * d, title.centerY() + 4 * d, text);

        // [x] close box.
        int cs = titleH - (int) (6 * d);
        closeBox.set(title.right - cs - (int) (3 * d), title.top + (int) (3 * d),
                title.right - (int) (3 * d), title.top + (int) (3 * d) + cs);
        bevel(c, closeBox, false);
        text.setColor(DARKER);
        text.setTextSize(cs * 0.8f);
        drawCentered(c, "x", closeBox, text);

        // Red "stop" icon with a white X.
        int iy = title.bottom + pad;
        int ix = box.left + pad;
        RectF icon = new RectF(ix, iy, ix + iconSize, iy + iconSize);
        fill.setColor(DARKER);
        c.drawOval(icon, fill);
        fill.setColor(0xFFFF0000);
        c.drawOval(icon.left + 2 * d, icon.top + 2 * d, icon.right - 2 * d, icon.bottom - 2 * d, fill);
        fill.setColor(LIGHT);
        fill.setStrokeWidth(5 * d);
        float m = iconSize * 0.3f;
        c.drawLine(icon.left + m, icon.top + m, icon.right - m, icon.bottom - m, fill);
        c.drawLine(icon.right - m, icon.top + m, icon.left + m, icon.bottom - m, fill);
        fill.setStrokeWidth(0);

        // The message.
        float tx = icon.right + pad;
        text.setColor(DARKER);
        text.setTextSize(big);
        c.drawText("GROW UP LOSER", tx, iy + big, text);
        text.setTextSize(small);
        text.setTypeface(Typeface.MONOSPACE);
        c.drawText("This program has performed", tx, iy + big + small * 1.6f, text);
        c.drawText("an illegal operation.", tx, iy + big + small * 2.8f, text);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        // OK button (pressed look while finger is down), with the dotted focus box.
        int by = box.bottom - pad - btnH - (int) (2 * d);
        okButton.set(box.centerX() - btnW / 2, by, box.centerX() + btnW / 2, by + btnH);
        bevel(c, okButton, okPressed);
        Paint dots = new Paint();
        dots.setStyle(Paint.Style.STROKE);
        dots.setColor(DARKER);
        dots.setPathEffect(new android.graphics.DashPathEffect(new float[]{d, d}, 0));
        int f = (int) (4 * d);
        c.drawRect(okButton.left + f, okButton.top + f, okButton.right - f, okButton.bottom - f, dots);
        text.setTextSize(13 * d);
        drawCentered(c, "OK", okButton, text);
    }

    /** Win95-style 3D border: light top-left, dark bottom-right (flipped when pressed). */
    private void bevel(Canvas c, Rect r, boolean pressed) {
        int s = Math.max(1, (int) d);
        int outerHi = pressed ? DARKER : LIGHT, outerLo = pressed ? LIGHT : DARKER;
        int innerHi = pressed ? DARK : GREY, innerLo = pressed ? GREY : DARK;
        fill.setColor(outerLo);
        c.drawRect(r, fill);
        fill.setColor(outerHi);
        c.drawRect(r.left, r.top, r.right - s, r.bottom - s, fill);
        fill.setColor(innerLo);
        c.drawRect(r.left + s, r.top + s, r.right - s, r.bottom - s, fill);
        fill.setColor(innerHi);
        c.drawRect(r.left + s, r.top + s, r.right - 2 * s, r.bottom - 2 * s, fill);
        fill.setColor(GREY);
        c.drawRect(r.left + 2 * s, r.top + 2 * s, r.right - 2 * s, r.bottom - 2 * s, fill);
    }

    private float fitText(String s, float maxWidth, float startSize) {
        float size = startSize;
        text.setTextSize(size);
        while (size > 8 && text.measureText(s) > maxWidth) {
            size -= 1;
            text.setTextSize(size);
        }
        return size;
    }

    private static void drawCentered(Canvas c, String s, Rect r, Paint p) {
        Paint.FontMetrics fm = p.getFontMetrics();
        float x = r.centerX() - p.measureText(s) / 2f;
        float y = r.centerY() - (fm.ascent + fm.descent) / 2f;
        c.drawText(s, x, y, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int x = (int) e.getX(), y = (int) e.getY();
        boolean onOk = okButton.contains(x, y) || closeBox.contains(x, y);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                if (okPressed != onOk) {
                    okPressed = onOk;
                    invalidate();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (onOk) onClose.run();
                okPressed = false;
                invalidate();
                break;
        }
        return true; // swallow every touch so nothing reaches the app underneath
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        // Keypad: any key closes it (it comes straight back if they're still on Reels).
        if (e.getAction() == KeyEvent.ACTION_UP) onClose.run();
        return true;
    }
}
