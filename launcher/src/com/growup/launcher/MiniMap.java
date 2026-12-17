package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * A top-down map printed in dots like the roll: streets are bare paper, blocks a yellow tint,
 * buildings red, water blue ruled lines (or all in black on white); the place is a round pin,
 * "you" a cross, the way there a red dotted line, the street names printed along the streets.
 * Built from OpenStreetMap tiles, kept for a week so the same streets aren't fetched twice.
 * The card's map is a file; MapActivity draws the same thing, bigger, to scroll and zoom.
 */
final class MiniMap {
    private MiniMap() {}

    static final int W = 150, H = 96;      // the card's map: dots across and down
    static final int F = 2;                // map pixels per dot
    static final int PX = 3;               // the card's bitmap pixels per dot
    private static final long WEEK = 7L * 24 * 3600 * 1000;
    static final int RED = 0xFFD6384E;

    /** The card's printed map as a file, or null when the tiles can't be had. Background thread. */
    static File make(Context c, String id, double lat, double lon, double hLat, double hLon, boolean located, Route route) {
        try {
            boolean colour = Sections.on(c, "rollcolour");
            File out = new File(c.getCacheDir(), "map12" + (colour ? "c-" : "-") + id.replaceAll("[^A-Za-z0-9]", "") + "-"
                    + (located ? Math.round(hLat * 2000) + "_" + Math.round(hLon * 2000) : "x") + (route != null ? "r" : "") + ".png");
            if (out.exists() && System.currentTimeMillis() - out.lastModified() < WEEK) {
                File l = labelledFile(out);
                return l.exists() ? l : out;
            }

            // zoom: as close as possible with the place, you and the way there all on it (no closer than 16)
            double[] lats = route != null ? route.lat : located ? new double[]{lat, hLat} : new double[]{lat};
            double[] lons = route != null ? route.lon : located ? new double[]{lon, hLon} : new double[]{lon};
            int z = 16;
            double cx = x(lon, z), cy = y(lat, z);
            boolean showYou = false;
            if (located) {
                for (int zz = 16; zz >= 10; zz--) {
                    double minX = 1e18, maxX = -1e18, minY = 1e18, maxY = -1e18;
                    for (int i = 0; i < lats.length; i++) {
                        double px = x(lons[i], zz), py = y(lats[i], zz);
                        minX = Math.min(minX, px); maxX = Math.max(maxX, px);
                        minY = Math.min(minY, py); maxY = Math.max(maxY, py);
                    }
                    if (maxX - minX <= W * F * 0.92 && maxY - minY <= H * F * 0.9) {
                        z = zz;
                        cx = (minX + maxX) / 2;
                        cy = (minY + maxY) / 2;
                        showYou = true;
                        break;
                    }
                }
            }
            double x0 = cx - W * F / 2.0, y0 = cy - H * F / 2.0;
            Bitmap bm = dots(c, z, x0, y0, W, H, PX, colour);
            if (bm == null) return null;
            Canvas cv = new Canvas(bm);
            float k = PX / (float) F, sc = 1f;
            if (route != null && showYou) drawRoute(cv, route, z, x0, y0, k, sc, colour);
            drawPins(cv, lat, lon, showYou ? new double[]{hLat, hLon} : null, z, x0, y0, k, sc, colour);
            thermal(cv, sc, colour);
            drawFooter(cv, z, lat, sc, colour);

            FileOutputStream fo = new FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            JSONObject meta = new JSONObject().put("z", z).put("x0", x0).put("y0", y0).put("colour", colour)
                    .put("lat", lat).put("lon", lon);
            if (showYou) meta.put("ylat", hLat).put("ylon", hLon);
            if (route != null && showYou && route.file != null) meta.put("route", route.file.getPath());
            FileOutputStream mo = new FileOutputStream(out.getPath() + ".meta");   // for the street names, and the big map
            mo.write(meta.toString().getBytes("UTF-8"));
            mo.close();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    static JSONObject meta(File map) {
        try {
            String p = map.getPath().replace("-l.png", ".png");
            return new JSONObject(new String(read(new File(p + ".meta")), "UTF-8"));
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Print a w x h-dot piece of the map at zoom z whose top-left is (x0, y0) in map pixels;
     * each dot px bitmap pixels. Null if no tiles at all could be had. Background thread.
     */
    static Bitmap dots(Context c, int z, double x0, double y0, int w, int h, int px, boolean colour) {
        // far out, read the next zoom's tiles: there the main roads are drawn wide enough to survive as dots
        int zt = z <= 13 ? z + 1 : z, ff = zt > z ? F * 2 : F;
        double tx0 = x0 * ff / F, ty0 = y0 * ff / F;
        int bw = w * ff, bh = h * ff;
        Bitmap big = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas bc = new Canvas(big);
        bc.drawColor(0xFFF2EFE9);
        int got = 0;
        int max = (1 << zt) - 1;
        for (int tx = (int) Math.floor(tx0 / 256); tx <= (int) Math.floor((tx0 + bw) / 256); tx++)
            for (int ty = (int) Math.floor(ty0 / 256); ty <= (int) Math.floor((ty0 + bh) / 256); ty++) {
                if (ty < 0 || ty > max) continue;
                Bitmap t = tile(c, zt, ((tx % (max + 1)) + max + 1) % (max + 1), ty);
                if (t == null) continue;
                bc.drawBitmap(t, (float) (tx * 256 - tx0), (float) (ty * 256 - ty0), null);
                got++;
            }
        if (got == 0) return null;

        // what each dot is: the majority of its map pixels (any road wins, so thin streets survive)
        int[] p = new int[bw * bh];
        big.getPixels(p, 0, bw, 0, 0, bw, bh);
        big.recycle();
        int[] cls = new int[w * h];
        int[] cnt = new int[5];
        for (int yy = 0; yy < h; yy++) for (int xx = 0; xx < w; xx++) {
            java.util.Arrays.fill(cnt, 0);
            for (int dy = 0; dy < ff; dy++) for (int dx = 0; dx < ff; dx++) cnt[kind(p[(yy * ff + dy) * bw + xx * ff + dx])]++;
            int best = LAND;
            if (cnt[ROAD] >= 2) best = ROAD;                            // any road wins, so thin streets survive
            else for (int q = 0; q < 5; q++) if (cnt[q] > cnt[best] || (cnt[q] == cnt[best] && q > best)) best = q;
            cls[yy * w + xx] = best;
        }
        for (int yy = 0; yy < h; yy++) for (int xx = 0; xx < w; xx++) {      // a lone building dot is just noise
            if (cls[yy * w + xx] != BLD) continue;
            int n = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) if (at(cls, w, h, xx + dx, yy + dy) == BLD) n++;
            if (n <= 2) cls[yy * w + xx] = LAND;
        }

        Bitmap bm = Bitmap.createBitmap(w * px, h * px, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        cv.drawColor(paper(colour));
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(ink(colour));
        // a thermal print, one ink: buildings with a crisp edge and a 50% screen inside, water as ruled lines,
        // land a light 25% screen so the streets read as clean paper; far out, main roads print as dark lines
        for (int yy = 0; yy < h; yy++) for (int xx = 0; xx < w; xx++) {
            int k0 = cls[yy * w + xx];
            float r = 0;
            if (k0 == ROAD) r = z <= 13 ? 0.6f : 0;
            else if (k0 == BLD) {
                boolean rim = edge(at(cls, w, h, xx + 1, yy)) || edge(at(cls, w, h, xx - 1, yy))
                        || edge(at(cls, w, h, xx, yy + 1)) || edge(at(cls, w, h, xx, yy - 1));
                r = rim ? 0.55f : (xx + yy) % 2 == 0 ? 0.45f : 0;
            }
            else if (k0 == WATER) r = yy % 3 == 0 ? 0.42f : 0;
            else if (k0 == PARK) r = (xx + yy) % 4 == 0 && yy % 2 == 0 ? 0.3f : 0;
            else r = xx % 2 == 0 && yy % 2 == 0 ? 0.28f : 0;
            if (r > 0) cv.drawCircle(xx * px + px / 2f, yy * px + px / 2f, px * r, dot);
        }
        return bm;
    }

    static int paper(boolean colour) {
        return 0xFFFFFFFF;                                       // plain white paper, colour or not
    }

    static int ink(boolean colour) {
        return colour ? 0xFF2B2420 : 0xFF111111;
    }

    /** Like a print from a thermal head: faint bands where it warmed up, and a slightly lighter right edge. */
    static void thermal(Canvas cv, float s, boolean colour) {
        int bw = cv.getWidth(), bh = cv.getHeight(), pc = paper(colour) & 0xFFFFFF;
        Paint p = new Paint();
        java.util.Random rnd = new java.util.Random(7);
        float row = 2 * s;
        for (int i = 0; i * row < bh; i++) {
            int a = (i % 37 < 2 ? 70 : 0) + rnd.nextInt(18);
            p.setColor((a << 24) | pc);
            cv.drawRect(0, i * row, bw, i * row + s, p);
        }
        float fw = Math.min(60 * s, bw / 5f);
        p.setShader(new android.graphics.LinearGradient(bw - fw, 0, bw, 0, pc, (90 << 24) | pc,
                android.graphics.Shader.TileMode.CLAMP));
        cv.drawRect(bw - fw, 0, bw, bh, p);
    }

    static final int ROUTE_RED = 0xFFC81E2E, PIN_BLUE = 0xFF1F4FB8;

    /**
     * The way there: a string of red dots, like the second colour on a black-and-red thermal roll
     * (black in black-and-white).
     * k = bitmap pixels per map pixel; s = how much bigger than the card everything is drawn.
     */
    static void drawRoute(Canvas cv, Route r, int z, double x0, double y0, float k, float s, boolean colour) {
        if (r == null || r.lat.length < 2) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        // a string of printed dots: a paper ring under each, then the dot (violet; black in black-and-white)
        int[] cols = {paper(colour), colour ? ROUTE_RED : ink(colour)};
        float[] rads = {4.6f * s, 3.0f * s};
        float step = 7.0f * s;
        for (int pass = 0; pass < 2; pass++) {
            p.setColor(cols[pass]);
            float left = 0;
            for (int i = 1; i < r.lat.length; i++) {
                float ax = (float) ((x(r.lon[i - 1], z) - x0) * k), ay = (float) ((y(r.lat[i - 1], z) - y0) * k);
                float bx = (float) ((x(r.lon[i], z) - x0) * k), by = (float) ((y(r.lat[i], z) - y0) * k);
                float len = (float) Math.hypot(bx - ax, by - ay);
                float t = left;
                while (t <= len) {
                    float px = ax + (bx - ax) * (len == 0 ? 0 : t / len), py = ay + (by - ay) * (len == 0 ? 0 : t / len);
                    cv.drawCircle(px, py, rads[pass], p);
                    t += step;
                }
                left = t - len;
            }
        }
    }

    /**
     * The place and you, stamped in blue (black in black-and-white) like a second ink pass, a hair off register:
     * the place a halftone disc with a paper eye, you a ring and a cross of dots.
     */
    static void drawPins(Canvas cv, double lat, double lon, double[] you, int z, double x0, double y0, float k, float s, boolean colour) {
        Paint white = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        white.setColor(paper(colour));
        dot.setColor(colour ? PIN_BLUE : ink(colour));
        float ox = 0.6f * s, oy = 0.4f * s;                     // off register
        if (you != null) {
            float yx = (float) ((x(you[1], z) - x0) * k), yy = (float) ((y(you[0], z) - y0) * k);
            cv.drawCircle(yx, yy, 13.5f * s, white);
            for (int a = 0; a < 18; a++) {
                double t = a * 2 * Math.PI / 18;
                cv.drawCircle(yx + (float) (10.2 * s * Math.cos(t)) + ox, yy + (float) (10.2 * s * Math.sin(t)) + oy, 1.6f * s, dot);
            }
            for (int q = -2; q <= 2; q++) {
                float d = q * 2.35f * s;
                cv.drawCircle(yx + d + ox, yy + d + oy, 1.4f * s, dot);
                if (q != 0) cv.drawCircle(yx + d + ox, yy - d + oy, 1.4f * s, dot);
            }
        }
        float px = (float) ((x(lon, z) - x0) * k), py = (float) ((y(lat, z) - y0) * k);
        cv.drawCircle(px, py, 15.5f * s, white);
        float g = 2.9f * s;                                      // dots on a hex grid, a touch bigger toward the eye
        int n = (int) (13 * s / g) + 1;
        for (int j = -n; j <= n; j++) for (int i = -n; i <= n; i++) {
            float dx = i * g + (j % 2 != 0 ? g / 2 : 0), dy = j * g * 0.87f;
            float dd = (float) Math.hypot(dx, dy);
            if (dd > 12.2f * s || dd < 4.8f * s) continue;
            cv.drawCircle(px + dx + ox, py + dy + oy, 1.35f * s * (1.15f - 0.35f * dd / (12.2f * s)), dot);
        }
        cv.drawCircle(px + ox, py + oy, 2f * s, dot);              // the eye's pupil
    }

    /**
     * A printed strip along the bottom: a ruler for the scale, and OpenStreetMap's credit (which it asks for);
     * and crop marks in the corners.
     */
    static void drawFooter(Canvas cv, int z, double lat, float s, boolean colour) {
        int bw = cv.getWidth(), bh = cv.getHeight();
        Paint paper = new Paint();
        paper.setColor(paper(colour));
        cv.drawRect(0, bh - 19 * s, bw, bh, paper);
        Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
        ln.setColor(ink(colour));
        ln.setStrokeWidth(1.2f * s);
        float c = 7 * s;                                         // crop marks
        cv.drawLine(0, 0, c, 0, ln); cv.drawLine(0, 0, 0, c, ln);
        cv.drawLine(bw - c, 0, bw, 0, ln); cv.drawLine(bw, 0, bw, c, ln);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(ink(colour));
        tp.setTextSize(11 * s);
        tp.setTypeface(Typeface.MONOSPACE);
        tp.setLetterSpacing(0.08f);
        String credit = "© OPENSTREETMAP";
        cv.drawText(credit, bw - tp.measureText(credit) - 5 * s, bh - 5 * s, tp);
        // the ruler: a round distance about a quarter of the way across
        double mPerPx = 156543.03 * Math.cos(Math.toRadians(lat)) / (1 << z) / (PX * s / F);
        double want = bw * 0.25 * mPerPx, m = 10;
        double[] nice = {10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000};
        for (double v : nice) if (v <= want) m = v;
        float len = (float) (m / mPerPx), x0 = 5 * s, yb = bh - 6 * s;
        ln.setStrokeWidth(1.6f * s);
        cv.drawLine(x0, yb, x0 + len, yb, ln);
        ln.setStrokeWidth(1f * s);
        for (int i = 0; i <= 4; i++) {
            float tx = x0 + len * i / 4;
            cv.drawLine(tx, yb - (i % 4 == 0 ? 6 : 3) * s, tx, yb, ln);
        }
        cv.drawText(m < 1000 ? (int) m + " M" : (int) (m / 1000) + " KM", x0 + len + 6 * s, bh - 5 * s, tp);
    }

    // ------------------------------------------------------------------ street names
    static File labelledFile(File base) {
        return new File(base.getPath().replace(".png", "-l.png"));
    }

    private static final java.util.Set<String> BUSY = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * The same map with street names printed along the streets (a few seconds: the names come from
     * OpenStreetMap, Overpass if it answers, else Nominatim a street at a time). Null if none could be had.
     * The streets are kept beside the map, so the big map can name them too. Background thread only.
     */
    static File labelled(Context c, File base) {
        File lf = labelledFile(base);
        if (lf.exists()) return lf;
        if (!BUSY.add(base.getPath())) return null;
        try {
            JSONObject m = meta(base);
            if (m == null) return null;
            int z = m.getInt("z");
            double x0 = m.getDouble("x0"), y0 = m.getDouble("y0");
            boolean colour = m.getBoolean("colour");
            double n = 256.0 * (1 << z);
            // streets for three times the card's width and height: the big map scrolls around a bit
            double west = (x0 - W * F) / n * 360 - 180, east = (x0 + 2 * W * F) / n * 360 - 180;
            double north = lat((y0 - H * F) / n), south = lat((y0 + 2 * H * F) / n);
            List<Road> roads = new ArrayList<Road>();
            Route rt = m.has("route") ? Route.load(new File(m.optString("route"))) : null;
            if (rt != null) roads.addAll(rt.named);                     // the way there names its own streets
            List<Road> more = overpass(south, west, north, east, z <= 13);
            if (more == null) more = nominatim(x0, y0, z);
            roads.addAll(more);
            if (roads.isEmpty()) return null;
            saveRoads(new File(base.getPath() + ".roads"), roads);

            Bitmap bm = BitmapFactory.decodeFile(base.getPath()).copy(Bitmap.Config.ARGB_8888, true);
            Canvas cv = new Canvas(bm);
            float k = PX / (float) F;
            List<float[]> keepOut = keepOut(m, z, x0, y0, k, 1f, bm.getWidth(), bm.getHeight());
            keepOffRoute(keepOut, rt, z, x0, y0, k, 1f);
            if (drawLabels(cv, roads, z, x0, y0, k, 1f, colour, keepOut, 8) == 0) return null;
            FileOutputStream fo = new FileOutputStream(lf);
            bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            return lf;
        } catch (Exception e) {
            return null;
        } finally {
            BUSY.remove(base.getPath());
        }
    }

    /** Where names mustn't go: over the pin, the cross, or the footer. */
    static List<float[]> keepOut(JSONObject m, int z, double x0, double y0, float k, float s, int bw, int bh) {
        List<float[]> out = new ArrayList<float[]>();
        float r = 17 * s;
        float cx = (float) ((x(m.optDouble("lon"), z) - x0) * k), cy = (float) ((y(m.optDouble("lat"), z) - y0) * k);
        out.add(new float[]{cx - r, cy - r, cx + r, cy + r});
        if (m.has("ylat")) {
            cx = (float) ((x(m.optDouble("ylon"), z) - x0) * k);
            cy = (float) ((y(m.optDouble("ylat"), z) - y0) * k);
            out.add(new float[]{cx - r, cy - r, cx + r, cy + r});
        }
        out.add(new float[]{0, bh - 22 * s, bw, bh});
        return out;
    }

    /** Print up to max street names along their streets, following their bends; how many fitted. */
    static int drawLabels(Canvas cv, List<Road> roads, int z, double x0, double y0, float k, float s, boolean colour,
                          List<float[]> keepOut, int max) {
        int bw = cv.getWidth(), bh = cv.getHeight();
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        tp.setTextSize((z <= 13 ? 8.5f : 9.5f) * s);                 // small, like a printed street map
        tp.setLetterSpacing(0.06f);
        Paint halo = new Paint(tp);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(3.4f * s);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setColor(paper(colour));
        tp.setColor(ink(colour));
        List<float[]> placed = new ArrayList<float[]>();
        java.util.Set<String> done = new java.util.HashSet<String>();
        List<Road> sorted = new ArrayList<Road>(roads);
        java.util.Collections.sort(sorted, new java.util.Comparator<Road>() {      // the route's, then big roads, first
            public int compare(Road a, Road b) { return a.rank - b.rank; }
        });
        float th = (z <= 13 ? 10 : 11) * s, step = 2 * s, base = (z <= 13 ? 3 : 3.4f) * s;
        int sm = z <= 13 ? 8 : 4;                                    // far out, smooth the wiggles more
        for (Road r : sorted) {
            String name = shortName(r.name);
            if (name.isEmpty() || done.contains(name)) continue;
            float tw = tp.measureText(name) + 8 * s;
            boolean whole = r.beside && r.wlat != null;
            float[][] line = whole ? smooth(r.wlat, r.wlon, z, x0, y0, k, step, sm) : smooth(r.lat, r.lon, z, x0, y0, k, step, sm);
            if (line == null) continue;
            int n = line[0].length, span = (int) Math.ceil(tw / step);
            if (n <= span + 1) continue;
            // on the route, the name's middle stays on its own street (or near its middle, if the street is short)
            double c0 = whole ? r.f0 * n : -1e9, c1 = whole ? r.f1 * n : 1e9, mid = (c0 + c1) / 2;
            if (whole) { c0 = Math.min(c0, mid - span * 0.6); c1 = Math.max(c1, mid + span * 0.6); }
            float off = th * 0.8f + (z <= 13 ? 6 : 2.5f) * s;   // far out the smoothed line cuts corners: stand clear of the dots
            float[] sides = r.beside ? new float[]{-off, off} : new float[]{0};
            float[] best = null;                                     // {start, end, side, reversed, score}
            List<float[]> bestBoxes = null;
            for (int i0 = 0; i0 + span < n; i0 += 2) {
                int i1 = i0 + span;
                if (i0 + span / 2.0 < c0 || i0 + span / 2.0 > c1) continue;
                if (!gentle(line, i0, i1, z <= 13 ? 20 : 25, z <= 13 ? 45 : 70)) continue;
                boolean rev = line[0][i1] < line[0][i0];                // read left to right
                for (float side : sides) {
                    List<float[]> boxes = new ArrayList<float[]>();
                    boolean ok = true;
                    for (int i = i0; i <= i1 && ok; i += Math.max(1, (int) (th * 0.6f / step))) {
                        int j = Math.min(i + 1, n - 1), h = Math.max(j - 1, 0);
                        float dx = line[0][j] - line[0][h], dy = line[1][j] - line[1][h];
                        float len = (float) Math.hypot(dx, dy);
                        if (len == 0) continue;
                        float nx = -dy / len, ny = dx / len;               // "below", going the way the points go
                        float sd = rev ? -side : side;
                        float cx = line[0][i] + nx * sd, cy = line[1][i] + ny * sd, hh = th / 2;
                        float[] bx = {cx - hh, cy - hh, cx + hh, cy + hh};
                        if (bx[0] < 2 || bx[1] < 2 || bx[2] > bw - 2 || bx[3] > bh - 22 * s) ok = false;
                        for (float[] o : placed) if (ok && hit(o, bx)) ok = false;
                        for (float[] o : keepOut) if (ok && hit(o, bx)) ok = false;
                        boxes.add(bx);
                    }
                    if (!ok) continue;
                    float mx = line[0][(i0 + i1) / 2], my = line[1][(i0 + i1) / 2];
                    double score = Math.hypot(mx - bw / 2f, my - bh / 2f) + (side > 0 ? 5 : 0);
                    if (best == null || score < best[4]) {
                        best = new float[]{i0, i1, side, rev ? 1 : 0, (float) score};
                        bestBoxes = boxes;
                    }
                }
            }
            if (best == null) continue;
            android.graphics.Path path = new android.graphics.Path();
            int i0 = (int) best[0], i1 = (int) best[1];
            boolean rev = best[3] > 0;
            for (int q = 0; q <= i1 - i0; q++) {
                int i = rev ? i1 - q : i0 + q;
                if (q == 0) path.moveTo(line[0][i], line[1][i]); else path.lineTo(line[0][i], line[1][i]);
            }
            float v = best[2] + base;
            cv.drawTextOnPath(name, path, 4 * s, v, halo);
            cv.drawTextOnPath(name, path, 4 * s, v, tp);
            placed.addAll(bestBoxes);
            done.add(name);
            if (done.size() >= max + 4) break;
        }
        return done.size();
    }

    /** The road as bitmap points every `step` pixels, smoothed so names don't wobble: {xs, ys}. */
    private static float[][] smooth(double[] lat, double[] lon, int z, double x0, double y0, float k, float step, int w) {
        int np = lat.length;
        if (np < 2) return null;
        List<float[]> pts = new ArrayList<float[]>();
        float ax = (float) ((x(lon[0], z) - x0) * k), ay = (float) ((y(lat[0], z) - y0) * k), left = 0;
        pts.add(new float[]{ax, ay});
        for (int i = 1; i < np; i++) {
            float bx = (float) ((x(lon[i], z) - x0) * k), by = (float) ((y(lat[i], z) - y0) * k);
            float len = (float) Math.hypot(bx - ax, by - ay), t = step - left;
            while (t <= len) {
                pts.add(new float[]{ax + (bx - ax) * t / len, ay + (by - ay) * t / len});
                t += step;
            }
            left = len - (t - step);
            ax = bx;
            ay = by;
            if (pts.size() > 4000) break;
        }
        int n = pts.size();
        if (n < 3) return null;
        float[][] out = new float[2][n];
        for (int i = 0; i < n; i++) {
            float sx = 0, sy = 0;
            int c = 0;
            for (int j = Math.max(0, i - w); j <= Math.min(n - 1, i + w); j++) { sx += pts.get(j)[0]; sy += pts.get(j)[1]; c++; }
            out[0][i] = sx / c;
            out[1][i] = sy / c;
        }
        return out;
    }

    /** No sharp bends between i0 and i1: text can follow a curve, not a corner. */
    private static boolean gentle(float[][] l, int i0, int i1, double turn, double bend) {
        double first = Math.atan2(l[1][Math.min(i0 + 2, i1)] - l[1][i0], l[0][Math.min(i0 + 2, i1)] - l[0][i0]);
        double prev = first;
        for (int i = i0 + 2; i + 2 <= i1; i += 2) {
            double a = Math.atan2(l[1][i + 2] - l[1][i], l[0][i + 2] - l[0][i]);
            if (Math.abs(wrap(a - prev)) > Math.toRadians(turn)) return false;     // a corner
            if (Math.abs(wrap(a - first)) > Math.toRadians(bend)) return false;    // too much bend overall
            prev = a;
        }
        return true;
    }

    private static double wrap(double a) {
        while (a > Math.PI) a -= 2 * Math.PI;
        while (a < -Math.PI) a += 2 * Math.PI;
        return a;
    }

    /** The route's dots, so names don't print over them. */
    static void keepOffRoute(List<float[]> out, Route r, int z, double x0, double y0, float k, float s) {
        if (r == null) return;
        float left = 0, step = 6 * s, h = 4 * s;
        for (int i = 1; i < r.lat.length; i++) {
            float ax = (float) ((x(r.lon[i - 1], z) - x0) * k), ay = (float) ((y(r.lat[i - 1], z) - y0) * k);
            float bx = (float) ((x(r.lon[i], z) - x0) * k), by = (float) ((y(r.lat[i], z) - y0) * k);
            float len = (float) Math.hypot(bx - ax, by - ay), t = left;
            while (t <= len) {
                float qx = ax + (bx - ax) * (len == 0 ? 0 : t / len), qy = ay + (by - ay) * (len == 0 ? 0 : t / len);
                out.add(new float[]{qx - h, qy - h, qx + h, qy + h});
                t += step;
            }
            left = t - len;
        }
    }

    static void saveRoads(File f, List<Road> roads) {
        try {
            JSONArray a = new JSONArray();
            for (Road r : roads) {
                JSONArray la = new JSONArray(), lo = new JSONArray();
                for (int i = 0; i < r.lat.length; i++) { la.put(r.lat[i]); lo.put(r.lon[i]); }
                a.put(new JSONObject().put("n", r.name).put("r", r.rank).put("b", r.beside).put("f0", r.f0).put("f1", r.f1)
                        .put("la", la).put("lo", lo));
            }
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(a.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Exception ignored) {}
    }

    static List<Road> loadRoads(File f) {
        List<Road> out = new ArrayList<Road>();
        try {
            JSONArray a = new JSONArray(new String(read(f), "UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Road r = new Road();
                r.name = o.getString("n");
                r.rank = o.optInt("r");
                r.beside = o.optBoolean("b");
                r.f0 = o.optDouble("f0", 0);
                r.f1 = o.optDouble("f1", 1);
                JSONArray la = o.getJSONArray("la"), lo = o.getJSONArray("lo");
                r.lat = new double[la.length()];
                r.lon = new double[la.length()];
                for (int j = 0; j < la.length(); j++) { r.lat[j] = la.getDouble(j); r.lon[j] = lo.getDouble(j); }
                out.add(r);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static final class Road {
        String name;
        double[] lat, lon;
        int rank;
        boolean beside;        // one of the route's: name it beside the dots, not over them
        double[] wlat, wlon;   // ...and the whole route, which the name may follow past this street's ends
        double f0, f1;         // where this street is along it (0-1)
    }

    /** "Main Street" -> "MAIN ST", like a printed street map. */
    static String shortName(String n) {
        String s = " " + n.toUpperCase(java.util.Locale.US).trim() + " ";
        String[][] ab = {{"STREET", "ST"}, {"AVENUE", "AVE"}, {"ROAD", "RD"}, {"DRIVE", "DR"}, {"BOULEVARD", "BLVD"},
                {"HIGHWAY", "HWY"}, {"CRESCENT", "CRES"}, {"PLACE", "PL"}, {"COURT", "CT"}, {"LANE", "LN"},
                {"TERRACE", "TER"}, {"PARKWAY", "PKWY"}, {"NORTH", "N"}, {"SOUTH", "S"}, {"EAST", "E"}, {"WEST", "W"}};
        for (String[] a : ab) s = s.replace(" " + a[0] + " ", " " + a[1] + " ");
        return s.trim();
    }

    private static int rank(String hw) {
        String[] order = {"motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street"};
        for (int i = 0; i < order.length; i++) if (hw.startsWith(order[i])) return i;
        return order.length;
    }

    private static final String ROADS_FAR = "^(motorway|trunk|primary|secondary|tertiary)$";   // zoomed out: the big ones
    private static final String ROADS = "^(motorway|trunk|primary|secondary|tertiary|residential|unclassified|living_street|pedestrian)$";

    /** All the named streets in the box, in one go; null if no Overpass server answers. */
    private static java.util.List<Road> overpass(double s, double w, double n, double e, boolean far) {
        String q = "[out:json][timeout:8];way(" + s + "," + w + "," + n + "," + e + ")[highway~\"" + (far ? ROADS_FAR : ROADS)
                + "\"][name];out geom;";
        for (String server : new String[]{"https://overpass-api.de/api/interpreter",
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter"}) {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(server).openConnection();
                h.setConnectTimeout(5000);
                h.setReadTimeout(10000);
                h.setDoOutput(true);
                h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (personal phone launcher)");
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                h.getOutputStream().write(("data=" + java.net.URLEncoder.encode(q, "UTF-8")).getBytes("UTF-8"));
                if (h.getResponseCode() != 200) continue;
                org.json.JSONArray els = new org.json.JSONObject(new String(readAll(h.getInputStream()), "UTF-8")).getJSONArray("elements");
                java.util.List<Road> out = new java.util.ArrayList<Road>();
                for (int i = 0; i < els.length(); i++) {
                    org.json.JSONObject o = els.getJSONObject(i);
                    org.json.JSONArray g = o.optJSONArray("geometry");
                    org.json.JSONObject t = o.optJSONObject("tags");
                    if (g == null || t == null || g.length() < 2) continue;
                    Road r = new Road();
                    r.name = t.optString("name");
                    r.rank = rank(t.optString("highway"));
                    r.lat = new double[g.length()];
                    r.lon = new double[g.length()];
                    for (int j = 0; j < g.length(); j++) {
                        r.lat[j] = g.getJSONObject(j).getDouble("lat");
                        r.lon[j] = g.getJSONObject(j).getDouble("lon");
                    }
                    out.add(r);
                }
                return out;
            } catch (Exception ignored) {
                // next server
            }
        }
        return null;
    }

    /** Nominatim: the street under a handful of spots on the map, a second apart (its rules). */
    private static java.util.List<Road> nominatim(double x0, double y0, int z) {
        java.util.List<Road> out = new java.util.ArrayList<Road>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        double n = 256.0 * (1 << z);
        float[][] spots = {{0.5f, 0.5f}, {0.2f, 0.3f}, {0.8f, 0.3f}, {0.2f, 0.75f}, {0.8f, 0.75f}, {0.5f, 0.15f}, {0.5f, 0.85f}};
        int tries = 0;
        for (int si = 0; si < spots.length; si++) {
            float[] sp = spots[si];
            try {
                double lon = (x0 + sp[0] * W * F) / n * 360 - 180, lat = lat((y0 + sp[1] * H * F) / n);
                HttpURLConnection h = (HttpURLConnection) new URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=17"
                        + "&layer=address&polygon_geojson=1&polygon_threshold=0.00001&lat=" + lat + "&lon=" + lon).openConnection();
                h.setConnectTimeout(6000);
                h.setReadTimeout(8000);
                h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (personal phone launcher)");
                h.setRequestProperty("Accept-Language", "en");
                int code = h.getResponseCode();
                if (code != 200 && tries++ < 2) {                        // busy: wait a little, that spot again
                    Thread.sleep(3000);
                    si--;
                    continue;
                }
                if (code == 200) {
                    org.json.JSONObject o = new org.json.JSONObject(new String(readAll(h.getInputStream()), "UTF-8"));
                    org.json.JSONObject gj = o.optJSONObject("geojson");
                    String key = o.optString("osm_type") + o.optLong("osm_id");
                    if ("highway".equals(o.optString("category")) && !o.optString("name").isEmpty() && gj != null
                            && rank(o.optString("type")) < 8                     // streets, not tracks and paths
                            && "LineString".equals(gj.optString("type")) && seen.add(key)) {
                        org.json.JSONArray g = gj.getJSONArray("coordinates");
                        Road r = new Road();
                        r.name = o.optString("name");
                        r.rank = rank(o.optString("type"));
                        r.lat = new double[g.length()];
                        r.lon = new double[g.length()];
                        for (int j = 0; j < g.length(); j++) {
                            r.lon[j] = g.getJSONArray(j).getDouble(0);
                            r.lat[j] = g.getJSONArray(j).getDouble(1);
                        }
                        out.add(r);
                    }
                }
                Thread.sleep(1500);
            } catch (Exception ignored) {
                // skip that spot
            }
        }
        return out;
    }

    private static double lat(double yFrac) {
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * yFrac))));
    }

    /** The axis-aligned box around a w x h label centred at (cx, cy), turned by ang degrees. */
    private static float[] box(float cx, float cy, float w, float h, float ang) {
        double a = Math.toRadians(ang);
        float hw = (float) (Math.abs(Math.cos(a)) * w / 2 + Math.abs(Math.sin(a)) * h / 2);
        float hh = (float) (Math.abs(Math.sin(a)) * w / 2 + Math.abs(Math.cos(a)) * h / 2);
        return new float[]{cx - hw, cy - hh, cx + hw, cy + hh};
    }

    private static boolean hit(float[] a, float[] b) {
        return a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3];
    }

    private static byte[] read(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try { return readAll(in); } finally { in.close(); }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    static final int LAND = 0, ROAD = 1, BLD = 2, WATER = 3, PARK = 4;

    /** Sort a pixel of the OpenStreetMap style into what it shows. */
    static int kind(int px) {
        int r = Color.red(px), g = Color.green(px), b = Color.blue(px);
        float l = 0.299f * r + 0.587f * g + 0.114f * b;
        if (b - r > 25) return WATER;
        if (l >= 247) return ROAD;                                            // white streets
        if (r >= 240 && g >= 200 && b <= 200 && r - b > 40) return ROAD;      // yellow / orange main roads
        if (r >= 230 && g <= 190 && b <= 190 && r - g > 50) return ROAD;      // red-pink highways
        if (r - b >= 10 && l >= 190 && l <= 222 && Math.abs(r - g) < 20) return BLD;
        if (g - r > 12 && g - b > 8) return PARK;
        return LAND;
    }

    private static int at(int[] c, int w, int h, int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h ? -1 : c[y * w + x];
    }

    private static boolean edge(int n) {
        return n != BLD && n != -1;
    }

    /** "WIDTH 700 M": how much ground the map covers, left to right. */
    static String scaleText(int z, double lat, double mapPx) {
        double m = mapPx * 156543.03 * Math.cos(Math.toRadians(lat)) / (1 << z);
        return "WIDTH " + (m < 1000 ? Math.round(m / 50) * 50 + " M" : String.format(java.util.Locale.US, "%.1f KM", m / 1000));
    }

    private static Bitmap tile(Context c, int z, int x, int y) {
        File dir = new File(c.getCacheDir(), "tiles");
        dir.mkdirs();
        File f = new File(dir, z + "_" + x + "_" + y + ".png");
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > WEEK) {
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(
                        "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png").openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(10000);
                con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (personal phone launcher)");
                if (con.getResponseCode() == 200) {
                    InputStream in = con.getInputStream();
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(bos.toByteArray());
                    fo.close();
                }
            } catch (Exception ignored) {
                // offline: an old tile is better than none
            }
        }
        return f.exists() ? BitmapFactory.decodeFile(f.getAbsolutePath()) : null;
    }

    // web-mercator pixel coordinates at zoom z (256-pixel tiles)
    static double x(double lon, int z) {
        return (lon + 180) / 360 * (1 << z) * 256;
    }

    static double y(double lat, int z) {
        double r = Math.toRadians(lat);
        return (1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2 * (1 << z) * 256;
    }
}
