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
            File out = new File(c.getCacheDir(), "map3" + (colour ? "c-" : "-") + id.replaceAll("[^A-Za-z0-9]", "") + "-"
                    + (located ? Math.round(hLat * 2000) + "_" + Math.round(hLon * 2000) : "x") + ".png");
            if (out.exists() && System.currentTimeMillis() - out.lastModified() < WEEK) {
                File l = labelledFile(out);
                return l.exists() ? l : out;
            }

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
                else if (colour) {                                                     // the colour print:
                    if (k0 == BLD) col = close && (byRoad || edge(e) || edge(w) || edge(sN) || edge(nN))
                            ? inkC : bldC;                                             //  red buildings (outlined up close)
                    else if (k0 == WATER) col = yy % 3 == 0 || (xx % 4 == 0 && yy % 3 == 1) ? waterC : 0;   // blue water
                    else if (k0 == PARK) col = even ? ((xx + yy) % 4 != 0 ? waterC : tintC) : 0;           // green-ish
                    else if (even) col = tintC;                                         //  yellow blocks
                    else if (close && byRoad && xx % 2 == 0) col = inkC;               //  a dotted kerb up close
                }
                else if (byRoad && (close || k0 == BLD)) col = inkC;                   // the kerb
                else if (k0 == BLD) {
                    if (!close) col = bldC;                                            // far: solid blocks
                    else if (edge(e) || edge(w) || edge(sN) || edge(nN)) col = inkC;   // close: outlined,
                    else if (even) col = bldC;                                         //  with a light fill
                } else if (k0 == WATER) col = yy % 3 == 0 ? waterC : 0;               // water: ruled lines
                else if (k0 == PARK) col = even ? tintC : 0;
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
            FileOutputStream mo = new FileOutputStream(out.getPath() + ".meta");   // for the street names, later
            mo.write((z + " " + x0 + " " + y0 + " " + colour + " " + (showYou ? x(hLon, z) + " " + y(hLat, z) : "x x")
                    + " " + x(lon, z) + " " + y(lat, z)).getBytes("UTF-8"));
            mo.close();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ street names
    static File labelledFile(File base) {
        return new File(base.getPath().replace(".png", "-l.png"));
    }

    private static final java.util.Set<String> BUSY = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * The same map with street names printed along the streets (a few seconds: the names come from
     * OpenStreetMap, Overpass if it answers, else Nominatim a street at a time). Null if none could be had.
     * Background thread only.
     */
    static File labelled(Context c, File base) {
        File lf = labelledFile(base);
        if (lf.exists()) return lf;
        if (!BUSY.add(base.getPath())) return null;
        try {
            String[] m = new String(read(new File(base.getPath() + ".meta")), "UTF-8").trim().split(" ");
            int z = Integer.parseInt(m[0]);
            double x0 = Double.parseDouble(m[1]), y0 = Double.parseDouble(m[2]);
            boolean colour = Boolean.parseBoolean(m[3]);
            float k = PX / (float) F;
            java.util.List<float[]> keepOut = new java.util.ArrayList<float[]>();       // the pin and the cross
            for (int i = 4; i + 1 < m.length; i += 2) {
                if (m[i].equals("x")) continue;
                float cx = (float) ((Double.parseDouble(m[i]) - x0) * k), cy = (float) ((Double.parseDouble(m[i + 1]) - y0) * k);
                keepOut.add(new float[]{cx - 17, cy - 17, cx + 17, cy + 17});
            }
            double n = 256.0 * (1 << z);
            double west = x0 / n * 360 - 180, east = (x0 + W * F) / n * 360 - 180;
            double north = lat(y0 / n), south = lat((y0 + H * F) / n);
            java.util.List<Road> roads = overpass(south, west, north, east);
            if (roads == null) roads = nominatim(x0, y0, z);
            if (roads.isEmpty()) return null;

            Bitmap bm = BitmapFactory.decodeFile(base.getPath()).copy(Bitmap.Config.ARGB_8888, true);
            Canvas cv = new Canvas(bm);
            int ink = colour ? 0xFF2B2420 : 0xFF111111, paper = colour ? 0xFFFBF6EA : 0xFFFFFFFF;
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            tp.setTextSize(12.5f);
            tp.setLetterSpacing(0.06f);
            Paint halo = new Paint(tp);
            halo.setStyle(Paint.Style.STROKE);
            halo.setStrokeWidth(4.5f);
            halo.setStrokeJoin(Paint.Join.ROUND);
            halo.setColor(paper);
            tp.setColor(ink);
            keepOut.add(new float[]{0, bm.getHeight() - 22, bm.getWidth(), bm.getHeight()});   // scale + credit
            java.util.List<float[]> placed = new java.util.ArrayList<float[]>();
            java.util.Set<String> done = new java.util.HashSet<String>();
            java.util.Collections.sort(roads, new java.util.Comparator<Road>() {      // big roads get first pick
                public int compare(Road a, Road b) { return a.rank - b.rank; }
            });
            for (Road r : roads) {
                String name = shortName(r.name);
                if (name.isEmpty() || done.contains(name)) continue;
                float tw = tp.measureText(name) + 10;
                int np = r.lat.length;
                float[] px = new float[np], py = new float[np];
                for (int i = 0; i < np; i++) {
                    px[i] = (float) ((x(r.lon[i], z) - x0) * k);
                    py[i] = (float) ((y(r.lat[i], z) - y0) * k);
                }
                float[] best = null;
                double bestScore = 1e18;
                for (int i = 0; i < np - 1; i++) {                       // a straight enough stretch, long enough
                    double path = 0;
                    for (int j = i + 1; j < np; j++) {
                        path += Math.hypot(px[j] - px[j - 1], py[j] - py[j - 1]);
                        if (path < tw) continue;
                        double chord = Math.hypot(px[j] - px[i], py[j] - py[i]);
                        if (chord < path * 0.92) break;
                        float mx = (px[i] + px[j]) / 2, my = (py[i] + py[j]) / 2;
                        float ang = (float) Math.toDegrees(Math.atan2(py[j] - py[i], px[j] - px[i]));
                        if (ang > 90) ang -= 180;
                        if (ang < -90) ang += 180;
                        float[] box = box(mx, my, tw, 14, ang);
                        if (box[0] < 2 || box[1] < 2 || box[2] > bm.getWidth() - 2 || box[3] > bm.getHeight() - 2) break;
                        boolean clash = false;
                        for (float[] o : placed) if (hit(o, box)) clash = true;
                        for (float[] o : keepOut) if (hit(o, box)) clash = true;
                        if (!clash) {
                            double score = Math.hypot(mx - bm.getWidth() / 2f, my - bm.getHeight() / 2f);
                            if (score < bestScore) { bestScore = score; best = new float[]{mx, my, ang, box[0], box[1], box[2], box[3]}; }
                        }
                        break;
                    }
                }
                if (best == null) {                                      // one short block: let the name run past its ends
                    for (int i = 0; i < np - 1; i++) {
                        double len = Math.hypot(px[i + 1] - px[i], py[i + 1] - py[i]);
                        if (len < tw * 0.45) continue;
                        float mx = (px[i] + px[i + 1]) / 2, my = (py[i] + py[i + 1]) / 2;
                        float ang = (float) Math.toDegrees(Math.atan2(py[i + 1] - py[i], px[i + 1] - px[i]));
                        if (ang > 90) ang -= 180;
                        if (ang < -90) ang += 180;
                        float[] box = box(mx, my, tw, 14, ang);
                        if (box[0] < 2 || box[1] < 2 || box[2] > bm.getWidth() - 2 || box[3] > bm.getHeight() - 2) continue;
                        boolean clash = false;
                        for (float[] o : placed) if (hit(o, box)) clash = true;
                        for (float[] o : keepOut) if (hit(o, box)) clash = true;
                        if (clash) continue;
                        double score = Math.hypot(mx - bm.getWidth() / 2f, my - bm.getHeight() / 2f) + 1000;
                        if (score < bestScore) { bestScore = score; best = new float[]{mx, my, ang, box[0], box[1], box[2], box[3]}; }
                    }
                }
                if (best == null) continue;
                cv.save();
                cv.rotate(best[2], best[0], best[1]);
                float tx = best[0] - (tw - 10) / 2, ty = best[1] + 4.5f;
                cv.drawText(name, tx, ty, halo);
                cv.drawText(name, tx, ty, tp);
                cv.restore();
                placed.add(new float[]{best[3], best[4], best[5], best[6]});
                done.add(name);
                if (placed.size() >= 8) break;
            }
            if (placed.isEmpty()) return null;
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

    static final class Road {
        String name;
        double[] lat, lon;
        int rank;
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

    private static final String ROADS = "^(motorway|trunk|primary|secondary|tertiary|residential|unclassified|living_street|pedestrian)$";

    /** All the named streets in the box, in one go; null if no Overpass server answers. */
    private static java.util.List<Road> overpass(double s, double w, double n, double e) {
        String q = "[out:json][timeout:8];way(" + s + "," + w + "," + n + "," + e + ")[highway~\"" + ROADS + "\"][name];out geom;";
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
