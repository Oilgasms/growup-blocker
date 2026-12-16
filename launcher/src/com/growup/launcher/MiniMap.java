package com.growup.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * A little top-down map for one place in the directory, printed in dots like the roll:
 * streets stay white paper, blocks and buildings are a speckle, water is ruled lines,
 * the place is a big round pin (and "you" a small cross, if the phone knows where you are).
 * Built from OpenStreetMap tiles, which are kept for a week so the same streets aren't fetched twice.
 */
final class MiniMap {
    private MiniMap() {}

    static final int W = 150, H = 96;      // dots across and down
    static final int F = 2;                // map pixels per dot
    static final int PX = 3;               // bitmap pixels per dot
    private static final long WEEK = 7L * 24 * 3600 * 1000;

    /** The printed map as a file, or null when the tiles can't be had. Runs on a background thread. */
    static File make(Context c, String id, double lat, double lon, double hLat, double hLon, boolean located) {
        try {
            boolean colour = Sections.on(c, "rollcolour");
            File out = new File(c.getCacheDir(), "map2" + (colour ? "c-" : "-") + id.replaceAll("[^A-Za-z0-9]", "") + "-"
                    + (located ? Math.round(hLat * 2000) + "_" + Math.round(hLon * 2000) : "x") + ".png");
            if (out.exists() && System.currentTimeMillis() - out.lastModified() < WEEK) return out;

            // zoom: as close as possible with both the place and you on it (streets first: no closer than 16)
            int z = 16;
            double cx = x(lon, z), cy = y(lat, z);
            boolean showYou = false;
            if (located) {
                for (int zz = 16; zz >= 12; zz--) {
                    double ax = x(lon, zz), ay = y(lat, zz), bx = x(hLon, zz), by = y(hLat, zz);
                    if (Math.abs(ax - bx) <= W * F * 0.8 && Math.abs(ay - by) <= H * F * 0.8) {
                        z = zz;
                        cx = (ax + bx) / 2;
                        cy = (ay + by) / 2;
                        showYou = true;
                        break;
                    }
                }
            }
            int bw = W * F, bh = H * F;
            double x0 = cx - bw / 2.0, y0 = cy - bh / 2.0;
            Bitmap big = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas bc = new Canvas(big);
            bc.drawColor(0xFFF2EFE9);
            int got = 0;
            for (int tx = (int) Math.floor(x0 / 256); tx <= (int) Math.floor((x0 + bw) / 256); tx++)
                for (int ty = (int) Math.floor(y0 / 256); ty <= (int) Math.floor((y0 + bh) / 256); ty++) {
                    Bitmap t = tile(c, z, tx, ty);
                    if (t == null) continue;
                    bc.drawBitmap(t, (float) (tx * 256 - x0), (float) (ty * 256 - y0), null);
                    got++;
                }
            if (got == 0) return null;

            // what each dot is: the majority of its map pixels (any road wins, so thin streets survive)
            int[] p = new int[bw * bh];
            big.getPixels(p, 0, bw, 0, 0, bw, bh);
            int[] cls = new int[W * H];
            int[] cnt = new int[5];
            for (int yy = 0; yy < H; yy++) for (int xx = 0; xx < W; xx++) {
                java.util.Arrays.fill(cnt, 0);
                for (int dy = 0; dy < F; dy++) for (int dx = 0; dx < F; dx++) cnt[kind(p[(yy * F + dy) * bw + xx * F + dx])]++;
                int best = LAND;
                if (cnt[ROAD] >= 2) best = ROAD;
                else for (int q = 0; q < 5; q++) if (cnt[q] > cnt[best] || (cnt[q] == cnt[best] && q > best)) best = q;
                cls[yy * W + xx] = best;
            }
            for (int yy = 0; yy < H; yy++) for (int xx = 0; xx < W; xx++) {      // a lone building dot is just noise
                if (cls[yy * W + xx] != BLD) continue;
                int n = 0;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) if (at(cls, xx + dx, yy + dy) == BLD) n++;
                if (n <= 2) cls[yy * W + xx] = LAND;
            }

            Bitmap bm = Bitmap.createBitmap(W * PX, H * PX, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            int paper = colour ? 0xFFFBF6EA : 0xFFFFFFFF;
            cv.drawColor(paper);
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(0xFF111111);
            float rad = PX * 0.6f;
            boolean close = z >= 16;
            // Thermo-Autochrome (when colour is on): the roll's inks on cream; else black on white
            int inkC = colour ? 0xFF2B2420 : 0xFF111111, bldC = colour ? 0xFFD6384E : inkC, bld2 = colour ? 0xFFD6388E : 0;
            int waterC = colour ? 0xFF16A6C9 : inkC, tintC = colour ? 0xFFF4D21E : inkC;
            for (int yy = 0; yy < H; yy++) for (int xx = 0; xx < W; xx++) {
                int k0 = cls[yy * W + xx];
                int e = at(cls, xx + 1, yy), w = at(cls, xx - 1, yy), sN = at(cls, xx, yy + 1), nN = at(cls, xx, yy - 1);
                boolean byRoad = e == ROAD || w == ROAD || sN == ROAD || nN == ROAD;
                boolean even = xx % 2 == 0 && yy % 2 == 0;
                int col = 0;
                if (k0 == ROAD) col = 0;                                               // streets: bare paper
                else if (byRoad && (close || k0 == BLD)) col = inkC;                   // the kerb
                else if (k0 == BLD) {
                    if (!close) col = bldC;                                            // far: solid blocks
                    else if (edge(e) || edge(w) || edge(sN) || edge(nN)) col = inkC;   // close: outlined,
                    else if (even) col = bldC;                                         //  with a light fill
                    else if (xx % 2 == 1 && yy % 2 == 1) col = bld2;
                } else if (k0 == WATER) col = yy % 3 == 0 || (colour && xx % 4 == 0 && yy % 3 == 1) ? waterC : 0;
                else if (k0 == PARK) col = even ? (colour && (xx + yy) % 4 != 0 ? 0xFF16A6C9 : tintC) : 0;
                else if (!close && even) col = tintC;                                  // land far out: a tint
                if (col == 0) continue;
                dot.setColor(col);
                cv.drawCircle(xx * PX + PX / 2f, yy * PX + PX / 2f, rad, dot);
            }
            dot.setColor(inkC);

            float k = PX / (float) F;                                // map pixels -> bitmap pixels
            Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(paper);
            if (showYou) {                                           // you: a cross in a ring
                float yx = (float) ((x(hLon, z) - x0) * k), yy = (float) ((y(hLat, z) - y0) * k);
                cv.drawCircle(yx, yy, 13, white);
                cv.drawCircle(yx, yy, 11, dot);
                cv.drawCircle(yx, yy, 8.6f, white);
                Paint ln = new Paint(Paint.ANTI_ALIAS_FLAG);
                ln.setColor(0xFF111111);
                ln.setStrokeWidth(2.6f);
                ln.setStrokeCap(Paint.Cap.ROUND);
                cv.drawLine(yx - 4.5f, yy - 4.5f, yx + 4.5f, yy + 4.5f, ln);
                cv.drawLine(yx - 4.5f, yy + 4.5f, yx + 4.5f, yy - 4.5f, ln);
            }
            float px = (float) ((x(lon, z) - x0) * k), py = (float) ((y(lat, z) - y0) * k);
            cv.drawCircle(px, py, 15, white);                        // the place: a black pin with a white eye
            if (colour) dot.setColor(0xFFD6384E);
            cv.drawCircle(px, py, 11.5f, dot);
            cv.drawCircle(px, py, 4, white);

            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);              // OpenStreetMap asks for credit on the map
            tp.setColor(0xFF111111);
            tp.setTextSize(13);
            tp.setTypeface(Typeface.MONOSPACE);
            String credit = "© OPENSTREETMAP";
            float tw = tp.measureText(credit);
            cv.drawRect(bm.getWidth() - tw - 10, bm.getHeight() - 19, bm.getWidth(), bm.getHeight(), white);
            cv.drawText(credit, bm.getWidth() - tw - 5, bm.getHeight() - 5, tp);
            String scale = scaleText(z, lat);
            float sw = tp.measureText(scale);
            cv.drawRect(0, bm.getHeight() - 19, sw + 10, bm.getHeight(), white);
            cv.drawText(scale, 5, bm.getHeight() - 5, tp);

            FileOutputStream fo = new FileOutputStream(out);
            bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
            fo.close();
            return out;
        } catch (Exception e) {
            return null;
        }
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

    private static int at(int[] c, int x, int y) {
        return x < 0 || y < 0 || x >= W || y >= H ? -1 : c[y * W + x];
    }

    private static boolean edge(int n) {
        return n != BLD && n != -1;
    }

    /** "WIDTH 700 M": how much ground the map covers, left to right. */
    static String scaleText(int z, double lat) {
        double m = W * F * 156543.03 * Math.cos(Math.toRadians(lat)) / (1 << z);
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
