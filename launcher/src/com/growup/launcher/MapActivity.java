package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The directory's map, the whole screen, to move around and zoom: printed fresh in dots each time it stops.
 * D-pad: move. OK or volume up: closer. Volume down: farther. Back: back to the card.
 * Touch: drag to move, pinch or double-tap to zoom.
 */
public class MapActivity extends Activity {
    static final String META = "meta";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);                                  // selected lines stay readable
        String path = getIntent().getStringExtra(META);
        JSONObject m = path == null ? null : MiniMap.meta(new File(path));
        if (m == null) { finish(); return; }
        String title = getIntent().getStringExtra("title");
        MapView v = new MapView(this, m, new File(path.replace("-l.png", ".png") + ".roads"), title == null ? "" : title);
        setContentView(v);
        v.setFocusable(true);
        v.requestFocus();
    }

    static final class MapView extends View {
        private final Handler ui = new Handler(Looper.getMainLooper());
        private final JSONObject m;
        private final boolean colour;
        private final String title;
        private final Route route;
        private final List<MiniMap.Road> roads;
        private final double lat, lon;
        private final double[] you;
        private final int cell;            // screen pixels per dot
        private int z;
        private double cx, cy;             // the middle of the screen, in map pixels at zoom z
        private Bitmap shown;              // the last print, and where it was
        private int shownZ;
        private double shownX0, shownY0;
        private int gen;
        private boolean printing;
        private float pinch = 1f;
        private final ScaleGestureDetector scaler;
        private final GestureDetector gestures;

        MapView(Context c, JSONObject meta, File roadsFile, String title) {
            super(c);
            m = meta;
            this.title = title.toUpperCase(java.util.Locale.US);
            colour = m.optBoolean("colour");
            lat = m.optDouble("lat");
            lon = m.optDouble("lon");
            you = m.has("ylat") ? new double[]{m.optDouble("ylat"), m.optDouble("ylon")} : null;
            route = m.has("route") ? Route.load(new File(m.optString("route"))) : null;
            roads = roadsFile.exists() ? MiniMap.loadRoads(roadsFile) : new ArrayList<MiniMap.Road>();
            if (route != null) for (MiniMap.Road rd : roads) if (rd.beside) { rd.wlat = route.lat; rd.wlon = route.lon; }
            float d = c.getResources().getDisplayMetrics().density;
            cell = Math.max(3, Math.round(2.4f * d));
            z = Math.min(18, m.optInt("z", 16) + 1);                     // a step closer than the card
            int z0 = m.optInt("z", 16);
            double mx = m.optDouble("x0") + MiniMap.W * MiniMap.F / 2.0, my = m.optDouble("y0") + MiniMap.H * MiniMap.F / 2.0;
            cx = mx * (1 << (z - z0));
            cy = my * (1 << (z - z0));
            setBackgroundColor(MiniMap.paper(colour));
            scaler = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                public boolean onScale(ScaleGestureDetector g) {
                    pinch *= g.getScaleFactor();
                    invalidate();
                    return true;
                }

                public void onScaleEnd(ScaleGestureDetector g) {
                    int steps = (int) Math.round(Math.log(pinch) / Math.log(2));
                    pinch = 1f;
                    if (steps != 0) zoom(steps); else invalidate();
                }
            });
            gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                public boolean onDown(MotionEvent e) { return true; }

                public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (scaler.isInProgress()) return false;
                    float k = cell / (float) MiniMap.F;
                    cx += dx / k;
                    cy += dy / k;
                    invalidate();
                    return true;
                }

                public boolean onDoubleTap(MotionEvent e) {
                    zoom(1);
                    return true;
                }
            });
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            print();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            scaler.onTouchEvent(e);
            gestures.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) later();
            return true;
        }

        @Override
        public boolean onKeyDown(int code, KeyEvent e) {
            float k = cell / (float) MiniMap.F;
            double stepX = getWidth() / k / 3, stepY = getHeight() / k / 3;
            switch (code) {
                case KeyEvent.KEYCODE_DPAD_LEFT: cx -= stepX; break;
                case KeyEvent.KEYCODE_DPAD_RIGHT: cx += stepX; break;
                case KeyEvent.KEYCODE_DPAD_UP: cy -= stepY; break;
                case KeyEvent.KEYCODE_DPAD_DOWN: cy += stepY; break;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_VOLUME_UP:
                case KeyEvent.KEYCODE_PLUS:
                case KeyEvent.KEYCODE_ZOOM_IN:
                    zoom(1);
                    return true;
                case KeyEvent.KEYCODE_VOLUME_DOWN:
                case KeyEvent.KEYCODE_MINUS:
                case KeyEvent.KEYCODE_ZOOM_OUT:
                case KeyEvent.KEYCODE_DEL:
                    zoom(-1);
                    return true;
                default:
                    return super.onKeyDown(code, e);
            }
            invalidate();
            later();
            return true;
        }

        private void zoom(int steps) {
            int nz = Math.max(10, Math.min(18, z + steps));
            if (nz == z) return;
            double f = Math.pow(2, nz - z);
            cx *= f;
            cy *= f;
            z = nz;
            invalidate();
            later();
        }

        private final Runnable printLater = new Runnable() { public void run() { print(); } };

        /** Print once the moving stops for a moment (each print fetches and dots a screenful). */
        private void later() {
            ui.removeCallbacks(printLater);
            ui.postDelayed(printLater, 350);
        }

        private void print() {
            final int w = getWidth() / cell + 1, h = getHeight() / cell + 1;
            if (w < 4 || h < 4) return;
            final int zz = z, mine = ++gen;
            final double x0 = cx - w * MiniMap.F / 2.0, y0 = cy - h * MiniMap.F / 2.0;
            final Context app = getContext().getApplicationContext();
            printing = true;
            invalidate();
            new Thread(new Runnable() {
                public void run() {
                    Bitmap bm = MiniMap.dots(app, zz, x0, y0, w, h, cell, colour);
                    if (bm != null) {
                        Canvas cv = new Canvas(bm);
                        float k = cell / (float) MiniMap.F, s = cell / (float) MiniMap.PX;
                        MiniMap.drawRoute(cv, route, zz, x0, y0, k, s, colour);
                        List<float[]> keep = MiniMap.keepOut(m, zz, x0, y0, k, s, bm.getWidth(), bm.getHeight());
                        keep.add(new float[]{0, 0, bm.getWidth(), 46 * s});                       // the title strip
                        MiniMap.keepOffRoute(keep, route, zz, x0, y0, k, s * 0.9f);
                        if (!roads.isEmpty()) MiniMap.drawLabels(cv, roads, zz, x0, y0, k, s * 0.9f, colour, keep, 24);
                        MiniMap.drawPins(cv, lat, lon, you, zz, x0, y0, k, s * 0.85f, colour);
                    }
                    final Bitmap got = bm;
                    ui.post(new Runnable() {
                        public void run() {
                            if (mine != gen) return;
                            printing = false;
                            if (got != null) {
                                shown = got;
                                shownZ = zz;
                                shownX0 = x0;
                                shownY0 = y0;
                            }
                            invalidate();
                        }
                    });
                }
            }).start();
        }

        @Override
        protected void onDraw(Canvas c) {
            float k = cell / (float) MiniMap.F;
            float d = getResources().getDisplayMetrics().density;
            if (shown != null) {                                   // the last print, moved and scaled to where we are now
                double f = Math.pow(2, z - shownZ) * pinch;
                double x0 = cx - getWidth() / 2.0 / k / pinch, y0 = cy - getHeight() / 2.0 / k / pinch;
                c.save();
                c.translate((float) ((shownX0 * Math.pow(2, z - shownZ) - x0) * k * pinch),
                        (float) ((shownY0 * Math.pow(2, z - shownZ) - y0) * k * pinch));
                c.scale((float) f, (float) f);
                c.drawBitmap(shown, 0, 0, null);
                c.restore();
            }
            // the strip along the top: what it is, and how to move
            Paint bg = new Paint();
            bg.setColor(MiniMap.paper(colour));
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setColor(MiniMap.ink(colour));
            t.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            t.setTextSize(12 * d);
            t.setLetterSpacing(0.1f);
            float top = 34 * d;
            c.drawRect(0, 0, getWidth(), top, bg);
            String head = title + (route != null ? "  ·  " + Route.dist(route.meters).toUpperCase(java.util.Locale.US) : "");
            c.drawText(head, 10 * d, 15 * d, t);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextSize(9.5f * d);
            c.drawText(printing ? "PRINTING…" : "◂▴▾▸ MOVE · OK CLOSER · VOL– FARTHER · Z" + z, 10 * d, 28 * d, t);
            Paint rule = new Paint();
            rule.setColor(MiniMap.ink(colour));
            c.drawRect(0, top, getWidth(), top + Math.max(1, d), rule);
            // and along the bottom: scale and credit
            t.setTextSize(9.5f * d);
            String scale = MiniMap.scaleText(z, lat, getWidth() / k);
            String credit = "© OPENSTREETMAP";
            float bh = 18 * d;
            c.drawRect(0, getHeight() - bh, t.measureText(scale) + 14 * d, getHeight(), bg);
            c.drawText(scale, 7 * d, getHeight() - 5 * d, t);
            float cw = t.measureText(credit) + 14 * d;
            c.drawRect(getWidth() - cw, getHeight() - bh, getWidth(), getHeight(), bg);
            c.drawText(credit, getWidth() - cw + 7 * d, getHeight() - 5 * d, t);
        }
    }
}
