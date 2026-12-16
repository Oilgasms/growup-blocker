package com.growup.launcher;

import android.content.Context;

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
import java.util.Locale;

/**
 * The way from where you are to a place, along the streets, from OpenStreetMap's own router
 * (routing.openstreetmap.de, the one osm.org uses): a line for the map and turn-by-turn steps.
 * Kept for a day per start and end, so looking again doesn't ask again.
 */
final class Route {
    double[] lat, lon;          // the line
    double meters, seconds;     // by car
    final List<String[]> steps = new ArrayList<String[]>();   // {arrow, words, distance}
    final List<MiniMap.Road> named = new ArrayList<MiniMap.Road>();   // the streets along the way, to print their names
    File file;

    private static final long DAY = 24L * 3600 * 1000;

    /** Background thread. Null if the router can't be reached or there's no way there. */
    static Route get(Context c, double fLat, double fLon, double tLat, double tLon) {
        try {
            String key = Math.round(fLat * 5000) + "_" + Math.round(fLon * 5000) + "_" + Math.round(tLat * 20000) + "_" + Math.round(tLon * 20000);
            File f = new File(c.getCacheDir(), "route-" + key.replace('-', 'm') + ".json");
            if (!f.exists() || System.currentTimeMillis() - f.lastModified() > DAY) {
                String url = String.format(Locale.US, "https://routing.openstreetmap.de/routed-car/route/v1/driving/%.6f,%.6f;%.6f,%.6f"
                        + "?overview=full&geometries=geojson&steps=true", fLon, fLat, tLon, tLat);
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                try {
                    h.setConnectTimeout(6000);
                    h.setReadTimeout(10000);
                    h.setRequestProperty("User-Agent", "GrowUpLauncher/1.0 (personal phone launcher)");
                    if (h.getResponseCode() != 200) return null;
                    InputStream in = h.getInputStream();
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                    in.close();
                    FileOutputStream fo = new FileOutputStream(f);
                    fo.write(b.toByteArray());
                    fo.close();
                } finally {
                    h.disconnect();
                }
            }
            return load(f);
        } catch (Exception e) {
            return null;
        }
    }

    static Route load(File f) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            in.close();
            Route r = parse(b.toString("UTF-8"));
            if (r != null) r.file = f;
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    /** OSRM's answer -> the line and the steps in words. */
    static Route parse(String json) throws Exception {
        JSONObject o = new JSONObject(json);
        if (!"Ok".equals(o.optString("code"))) return null;
        JSONObject rt = o.getJSONArray("routes").getJSONObject(0);
        Route r = new Route();
        r.meters = rt.optDouble("distance");
        r.seconds = rt.optDouble("duration");
        JSONArray g = rt.getJSONObject("geometry").getJSONArray("coordinates");
        r.lat = new double[g.length()];
        r.lon = new double[g.length()];
        for (int i = 0; i < g.length(); i++) {
            r.lon[i] = g.getJSONArray(i).getDouble(0);
            r.lat[i] = g.getJSONArray(i).getDouble(1);
        }
        JSONArray legs = rt.getJSONArray("legs");
        double walked = 0;
        for (int l = 0; l < legs.length(); l++) {
            JSONArray st = legs.getJSONObject(l).getJSONArray("steps");
            for (int i = 0; i < st.length(); i++) {
                JSONObject s = st.getJSONObject(i), m = s.getJSONObject("maneuver");
                String type = m.optString("type"), mod = m.optString("modifier"), name = s.optString("name");
                if (name.isEmpty()) name = s.optString("ref");
                double before = walked;
                walked += s.optDouble("distance");
                JSONObject sg = s.optJSONObject("geometry");
                if (!name.isEmpty() && sg != null && sg.optJSONArray("coordinates") != null) {
                    JSONArray cs = sg.getJSONArray("coordinates");
                    MiniMap.Road last = r.named.isEmpty() ? null : r.named.get(r.named.size() - 1);
                    int start = last != null && last.name.equals(name) ? 1 : 0;      // the same street goes on: join
                    double[] la = new double[cs.length() - start], lo = new double[cs.length() - start];
                    for (int c = start; c < cs.length(); c++) {
                        lo[c - start] = cs.getJSONArray(c).getDouble(0);
                        la[c - start] = cs.getJSONArray(c).getDouble(1);
                    }
                    if (start == 1) {
                        last.lat = cat(last.lat, la);
                        last.lon = cat(last.lon, lo);
                        last.f1 = walked;
                    } else if (la.length >= 2) {
                        MiniMap.Road rd = new MiniMap.Road();
                        rd.name = name;
                        rd.rank = -1;
                        rd.beside = true;
                        rd.lat = la;
                        rd.lon = lo;
                        rd.f0 = before;
                        rd.f1 = walked;
                        r.named.add(rd);
                    }
                }
                String[] said = words(type, mod, name, m.optInt("bearing_after"), m.optInt("exit", 0));
                if (said == null) continue;
                String[] prev = r.steps.isEmpty() ? null : r.steps.get(r.steps.size() - 1);
                double d = s.optDouble("distance");
                // "continue" onto the same unnamed bit: fold it into the step before
                if (prev != null && said[1].equals("Continue") && !type.equals("arrive")) {
                    prev[2] = String.valueOf(Double.parseDouble(prev[2]) + d);
                    continue;
                }
                r.steps.add(new String[]{said[0], said[1], String.valueOf(d)});
            }
        }
        for (MiniMap.Road rd : r.named) {                         // along the route, 0-1; and the route itself
            rd.f0 = r.meters > 0 ? rd.f0 / r.meters : 0;
            rd.f1 = r.meters > 0 ? rd.f1 / r.meters : 1;
            rd.wlat = r.lat;
            rd.wlon = r.lon;
        }
        return r;
    }

    private static double[] cat(double[] a, double[] b) {
        double[] o = new double[a.length + b.length];
        System.arraycopy(a, 0, o, 0, a.length);
        System.arraycopy(b, 0, o, a.length, b.length);
        return o;
    }

    private static String[] words(String type, String mod, String name, int bearing, int exit) {
        String on = name.isEmpty() ? "" : name;
        String arrow = mod.contains("left") ? "◂" : mod.contains("right") ? "▸" : mod.equals("uturn") ? "▾" : "▴";
        if (type.equals("depart"))
            return new String[]{"▴", "Head " + compass(bearing) + (on.isEmpty() ? "" : " on " + on)};
        if (type.equals("arrive"))
            return new String[]{"●", "Arrive" + (mod.contains("left") ? ", it's on the left" : mod.contains("right") ? ", it's on the right" : "")};
        if (type.equals("roundabout") || type.equals("rotary"))
            return new String[]{"↻", "At the roundabout, take the " + ordinal(exit) + " exit" + (on.isEmpty() ? "" : " onto " + on)};
        if (type.equals("exit roundabout") || type.equals("exit rotary")) return null;
        if (mod.equals("uturn")) return new String[]{"▾", "Make a U-turn" + (on.isEmpty() ? "" : " onto " + on)};
        if (mod.equals("straight") || type.equals("new name") || type.equals("continue") && mod.isEmpty()) {
            return new String[]{"▴", on.isEmpty() ? "Continue" : "Continue onto " + on};
        }
        String how = (type.equals("fork") || type.equals("merge") || type.endsWith("ramp")) ? "Keep " : "Turn ";
        if (type.equals("continue")) how = "Keep ";
        return new String[]{arrow, how + mod + (on.isEmpty() ? "" : " onto " + on)};
    }

    private static String compass(int b) {
        String[] d = {"north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest"};
        return d[(int) Math.round(((b % 360) + 360) % 360 / 45.0) % 8];
    }

    private static String ordinal(int n) {
        String[] o = {"first", "second", "third", "fourth", "fifth", "sixth"};
        return n >= 1 && n <= 6 ? o[n - 1] : n + "th";
    }

    /** "walk 5 min · drive 1 min · 360 m" (walking at an easy 5 km/h along the same streets). */
    String summary(boolean walkFirst) {
        String walk = "walk " + minutes(meters / 1.39), drive = "drive " + minutes(seconds);
        if (meters > 5000) return drive + " · " + dist(meters);                // too far to bother walking
        return (walkFirst ? walk + " · " + drive : drive + " · " + walk) + " · " + dist(meters);
    }

    static String minutes(double s) {
        long m = Math.max(1, Math.round(s / 60));
        return m >= 60 ? (m / 60) + " h " + (m % 60) + " min" : m + " min";
    }

    static String dist(double m) {
        if (m < 1000) return Math.max(10, Math.round(m / 10) * 10) + " m";
        return String.format(Locale.US, "%.1f km", m / 1000);
    }
}
