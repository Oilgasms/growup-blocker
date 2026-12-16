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
            File out = new File(c.getCacheDir(), "map-" + id.replaceAll("[^A-Za-z0-9]", "") + "-"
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

            Bitmap small = Bitmap.createScaledBitmap(big, W, H, true);
            int[] p = new int[W * H];
            small.getPixels(p, 0, W, 0, 0, W, H);
            float[] g = new float[W * H];
            for (int yy = 0; yy < H; yy++) for (int xx = 0; xx < W; xx++) {
                int i = yy * W + xx, r = Color.red(p[i]), gr = Color.green(p[i]), b = Color.blue(p[i]);
                float l = 0.299f * r + 0.587f * gr + 0.114f * b;
                float t = Math.max(0, Math.min(1, (250 - l) / 100f));
                float ink = 255 * (float) Math.pow(t, 2.6);           // paper and streets white, names and edges black
                if (r - b > 10 && l < 235) ink = 40 + ink;            // buildings: a light speckle
                if (b - r > 25) ink = yy % 3 == 0 ? 255 : ink * 0.2f; // water: ruled lines
                g[i] = Math.min(255, ink);
            }

            Bitmap bm = Bitmap.createBitmap(W * PX, H * PX, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(bm);
            cv.drawColor(0xFFFFFFFF);
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(0xFF111111);
            float rad = PX * 0.62f;
            for (int yy = 0; yy < H; yy++) for (int xx = 0; xx < W; xx++) {
                int i = yy * W + xx;
                float old = g[i], nw = old >= 128 ? 255 : 0, e = old - nw;
                if (nw > 0) cv.drawCircle(xx * PX + PX / 2f, yy * PX + PX / 2f, rad, dot);
                if (xx + 1 < W) g[i + 1] = Math.max(0, g[i + 1] + e * 7 / 16);
                if (yy + 1 < H) {
                    if (xx > 0) g[i + W - 1] = Math.max(0, g[i + W - 1] + e * 3 / 16);
                    g[i + W] = Math.max(0, g[i + W] + e * 5 / 16);
                    if (xx + 1 < W) g[i + W + 1] = Math.max(0, g[i + W + 1] + e / 16);
                }
            }

            float k = PX / (float) F;                                // map pixels -> bitmap pixels
            Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
            white.setColor(0xFFFFFFFF);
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
