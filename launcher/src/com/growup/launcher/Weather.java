package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Bike-commute weather from Open-Meteo (no API key). Fetched on a background thread,
 * cached in SharedPreferences so the last reading shows instantly and still works offline.
 */
final class Weather {
    private Weather() {}

    private static final String PREFS = "weather";
    private static final long FRESH_MS = 15 * 60 * 1000;  // don't refetch more than every 15 min

    static final String[] WMO_KEYS = {
        "0", "1", "2", "3", "45", "48", "51", "53", "55", "56", "57", "61", "63", "65",
        "66", "67", "71", "73", "75", "77", "80", "81", "82", "85", "86", "95", "96", "99" };
    static final String[] WMO_TXT = {
        "clear", "mostly clear", "partly cloudy", "cloudy", "fog", "icy fog", "light drizzle",
        "drizzle", "heavy drizzle", "freezing drizzle", "freezing drizzle", "light rain", "rain",
        "heavy rain", "freezing rain", "freezing rain", "light snow", "snow", "heavy snow",
        "snow grains", "showers", "showers", "heavy showers", "snow showers", "heavy snow showers",
        "thunderstorms", "thunderstorms, hail", "thunderstorms, hail" };

    static String condition(int code) {
        for (int i = 0; i < WMO_KEYS.length; i++) if (Integer.parseInt(WMO_KEYS[i]) == code) return WMO_TXT[i];
        return "mixed";
    }

    /** A little receipt glyph for the sky. */
    static String symbol(int code) {
        if (code == 0) return "☀";                              // ☀ clear
        if (code == 1 || code == 2) return "⛅";                 // ⛅ part cloud
        if (code == 3) return "☁";                              // ☁ cloudy
        if (code == 45 || code == 48) return "≈";               // ≈ fog
        if (code >= 51 && code <= 57) return "‧";               // ‧ drizzle
        if (code >= 61 && code <= 67) return "☂";               // ☂ rain
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "❄"; // ❄ snow
        if (code >= 80 && code <= 82) return "☔";               // ☔ showers
        if (code >= 95) return "⚡";                             // ⚡ thunder
        return "·";
    }

    /** 16-point compass for the direction the wind blows FROM. */
    static String compass(double deg) {
        String[] pts = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
                "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"};
        return pts[(int) Math.round(deg / 22.5) % 16];
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isStale(Context c) {
        return System.currentTimeMillis() - prefs(c).getLong("at", 0) > FRESH_MS;
    }

    /** Fetch on a background thread; runs onDone (on that thread) when the cache has been updated. */
    static void refresh(final Context c, final Runnable onDone) {
        new Thread(new Runnable() {
            public void run() {
                try {
                    String url = "https://api.open-meteo.com/v1/forecast?latitude=" + Config.LATITUDE
                            + "&longitude=" + Config.LONGITUDE + "&timezone=" + Config.TIMEZONE
                            + "&wind_speed_unit=kmh"
                            + "&current=temperature_2m,apparent_temperature,weather_code,"
                            + "wind_speed_10m,wind_direction_10m,wind_gusts_10m"
                            + "&daily=sunrise,sunset,daylight_duration,precipitation_probability_max,"
                            + "temperature_2m_max,temperature_2m_min,weather_code&forecast_days=7"
                            + "&hourly=temperature_2m,weather_code,precipitation_probability,wind_speed_10m,cloud_cover";
                    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                    con.setConnectTimeout(12000);
                    con.setReadTimeout(12000);
                    con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
                    if (con.getResponseCode() != 200) return;
                    InputStream in = con.getInputStream();
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    JSONObject root = new JSONObject(bos.toString("UTF-8"));
                    JSONObject cur = root.getJSONObject("current");
                    JSONObject day = root.getJSONObject("daily");

                    // 7-day strip, packed as one string: date|code|hi|lo|pop ; date|code|...
                    JSONArray dates = day.getJSONArray("time");
                    JSONArray dcode = day.getJSONArray("weather_code");
                    JSONArray dhi = day.getJSONArray("temperature_2m_max");
                    JSONArray dlo = day.getJSONArray("temperature_2m_min");
                    JSONArray dpop = day.getJSONArray("precipitation_probability_max");
                    StringBuilder days = new StringBuilder();
                    for (int i = 0; i < dates.length(); i++) {
                        if (i > 0) days.append(';');
                        days.append(dates.getString(i)).append('|')
                            .append(dcode.optInt(i, -1)).append('|')
                            .append((int) Math.round(dhi.getDouble(i))).append('|')
                            .append((int) Math.round(dlo.getDouble(i))).append('|')
                            .append(dpop.optInt(i, 0));
                    }

                    // Hourly: from this hour to the end of today (at least 8 hours), packed as
                    // HH|code|temp|pop|wind ; ...   Plus tonight's average cloud cover, for the aurora.
                    StringBuilder hours = new StringBuilder();
                    int cloudNight = -1;
                    JSONObject hr = root.optJSONObject("hourly");
                    if (hr != null) {
                        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:00", Locale.US);
                        f.setTimeZone(TimeZone.getTimeZone(Config.TIMEZONE));
                        String nowHour = f.format(new Date());
                        String today = nowHour.substring(0, 10);
                        JSONArray ht = hr.getJSONArray("time");
                        JSONArray hcode = hr.getJSONArray("weather_code");
                        JSONArray htemp = hr.getJSONArray("temperature_2m");
                        JSONArray hpop = hr.getJSONArray("precipitation_probability");
                        JSONArray hwind = hr.getJSONArray("wind_speed_10m");
                        JSONArray hcloud = hr.getJSONArray("cloud_cover");
                        int picked = 0, cloudSum = 0, cloudN = 0;
                        for (int i = 0; i < ht.length(); i++) {
                            String t = ht.getString(i);
                            if (t.compareTo(nowHour) < 0) continue;
                            // tonight = 21:00 today .. 03:00 tomorrow
                            int h = Integer.parseInt(t.substring(11, 13));
                            boolean isToday = t.startsWith(today);
                            if ((isToday && h >= 21) || (!isToday && h <= 3 && cloudN < 7)) {
                                cloudSum += hcloud.optInt(i, 0);
                                cloudN++;
                            }
                            if (picked < 24 && (isToday || picked < 8)) {
                                if (hours.length() > 0) hours.append(';');
                                hours.append(t.substring(11, 13)).append('|')
                                     .append(hcode.optInt(i, -1)).append('|')
                                     .append((int) Math.round(htemp.getDouble(i))).append('|')
                                     .append(hpop.optInt(i, 0)).append('|')
                                     .append((int) Math.round(hwind.getDouble(i)));
                                picked++;
                            }
                            if (!isToday && picked >= 8 && cloudN >= 7) break;
                        }
                        if (cloudN > 0) cloudNight = Math.round(cloudSum / (float) cloudN);
                    }

                    prefs(c).edit()
                            .putString("hours", hours.toString())
                            .putInt("cloud_night", cloudNight)
                            .putString("days", days.toString())
                            .putLong("at", System.currentTimeMillis())
                            .putInt("temp", (int) Math.round(cur.getDouble("temperature_2m")))
                            .putInt("feels", (int) Math.round(cur.getDouble("apparent_temperature")))
                            .putInt("code", cur.getInt("weather_code"))
                            .putInt("wind", (int) Math.round(cur.getDouble("wind_speed_10m")))
                            .putInt("gust", (int) Math.round(cur.getDouble("wind_gusts_10m")))
                            .putString("from", compass(cur.getDouble("wind_direction_10m")))
                            .putInt("pop", day.getJSONArray("precipitation_probability_max").optInt(0, 0))
                            .putInt("hi", (int) Math.round(day.getJSONArray("temperature_2m_max").getDouble(0)))
                            .putInt("lo", (int) Math.round(day.getJSONArray("temperature_2m_min").getDouble(0)))
                            .putString("sunrise", tail5(day.getJSONArray("sunrise").getString(0)))
                            .putString("sunset", tail5(day.getJSONArray("sunset").getString(0)))
                            .putString("light", String.format(Locale.US, "%.1f",
                                    day.getJSONArray("daylight_duration").getDouble(0) / 3600.0))
                            .apply();
                } catch (Exception ignored) {
                    // offline or the service is down: keep showing the cached reading
                }
                try {
                    fetchNearby(c);
                } catch (Exception ignored) {
                    // same: keep the last NEARBY list
                }
                try {
                    fetchAurora(c);
                } catch (Exception ignored) {
                    // keep the last aurora reading
                } finally {
                    if (onDone != null) onDone.run();
                }
            }
        }).start();
    }

    /**
     * All the NEARBY places in one request (Open-Meteo takes a list of coordinates and answers
     * with a list). Packed as  name|temp|code|hi|lo|pop ; name|...  in the "nearby" pref.
     */
    private static void fetchNearby(Context c) throws Exception {
        if (Config.NEARBY.length == 0) return;
        StringBuilder lat = new StringBuilder(), lon = new StringBuilder();
        for (int i = 0; i < Config.NEARBY.length; i++) {
            if (i > 0) { lat.append(','); lon.append(','); }
            lat.append(Config.NEARBY[i].lat);
            lon.append(Config.NEARBY[i].lon);
        }
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&timezone=auto&current=temperature_2m,weather_code"
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=1";
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(12000);
        con.setReadTimeout(12000);
        con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
        if (con.getResponseCode() != 200) return;
        InputStream in = con.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        String body = bos.toString("UTF-8").trim();
        JSONArray all = body.startsWith("[") ? new JSONArray(body) : new JSONArray().put(new JSONObject(body));

        StringBuilder out = new StringBuilder();
        for (int i = 0; i < all.length() && i < Config.NEARBY.length; i++) {
            JSONObject o = all.getJSONObject(i);
            JSONObject cur = o.getJSONObject("current");
            JSONObject day = o.getJSONObject("daily");
            if (out.length() > 0) out.append(';');
            out.append(Config.NEARBY[i].name).append('|')
               .append((int) Math.round(cur.getDouble("temperature_2m"))).append('|')
               .append(cur.optInt("weather_code", -1)).append('|')
               .append((int) Math.round(day.getJSONArray("temperature_2m_max").getDouble(0))).append('|')
               .append((int) Math.round(day.getJSONArray("temperature_2m_min").getDouble(0))).append('|')
               .append(day.getJSONArray("precipitation_probability_max").optInt(0, 0));
        }
        prefs(c).edit().putString("nearby", out.toString()).apply();
    }

    /**
     * Aurora: NOAA's planetary Kp forecast (3-hour steps, UTC). Saves the highest Kp from now to
     * 12 hours ahead as "kp" (x10, e.g. 43 = Kp 4.3). Handles both of NOAA's JSON layouts.
     */
    private static void fetchAurora(Context c) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(
                "https://services.swpc.noaa.gov/products/noaa-planetary-k-index-forecast.json").openConnection();
        con.setConnectTimeout(12000);
        con.setReadTimeout(12000);
        con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
        if (con.getResponseCode() != 200) return;
        InputStream in = con.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        JSONArray rows = new JSONArray(bos.toString("UTF-8"));

        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        long now = System.currentTimeMillis(), until = now + 12L * 3600 * 1000;
        double best = -1;
        for (int i = 0; i < rows.length(); i++) {
            String time;
            double kp;
            Object r = rows.get(i);
            if (r instanceof JSONArray) {
                JSONArray a = (JSONArray) r;
                if (a.length() < 2) continue;
                time = a.optString(0);
                try { kp = Double.parseDouble(a.optString(1)); } catch (NumberFormatException e) { continue; } // header row
            } else if (r instanceof JSONObject) {
                JSONObject o = (JSONObject) r;
                time = o.optString("time_tag");
                kp = o.optDouble("kp", o.optDouble("kp_index", -1));
                if (kp < 0) continue;
            } else continue;
            long t;
            try { t = f.parse(time.replace('T', ' ').replace("Z", "")).getTime(); } catch (Exception e) { continue; }
            if (t + 3L * 3600 * 1000 < now || t > until) continue;   // each value covers 3 hours
            best = Math.max(best, kp);
        }
        if (best >= 0) prefs(c).edit().putInt("kp", (int) Math.round(best * 10)).putLong("kp_at", now).apply();
    }

    private static String tail5(String iso) {
        return iso.length() >= 5 ? iso.substring(iso.length() - 5) : iso;
    }

    // ------------------------------------------------------------------ another city
    /**
     * Look up any city ("tokyo", "paris, texas"): Open-Meteo's place search, then its forecast in that
     * city's own time zone. Saved as JSON in the "city" pref (until cleared); null if no such place.
     * Runs on the calling thread.
     */
    static JSONObject lookupCity(Context c, String query) throws Exception {
        String q = query.trim(), hint = "";
        int comma = q.indexOf(',');
        if (comma > 0) { hint = q.substring(comma + 1).trim().toLowerCase(Locale.US); q = q.substring(0, comma).trim(); }
        String body = fetch("https://geocoding-api.open-meteo.com/v1/search?count=10&language=en&format=json&name="
                + java.net.URLEncoder.encode(q, "UTF-8"));
        if (body == null) throw new java.io.IOException("offline");
        JSONArray res = new JSONObject(body).optJSONArray("results");
        if (res == null || res.length() == 0) return null;
        JSONObject place = res.getJSONObject(0);                   // the biggest match comes first
        if (!hint.isEmpty()) {                                     // "paris, texas": the one in Texas
            for (int i = 0; i < res.length(); i++) {
                JSONObject r = res.getJSONObject(i);
                String where = (r.optString("country") + " " + r.optString("admin1") + " " + r.optString("country_code")).toLowerCase(Locale.US);
                if (where.contains(hint)) { place = r; break; }
            }
        }
        JSONObject out = new JSONObject();
        out.put("q", query.trim());
        out.put("name", place.optString("name"));
        String admin = place.optString("admin1", ""), country = place.optString("country", "");
        out.put("where", (admin.isEmpty() || admin.equals(place.optString("name")) ? "" : admin + ", ") + country);
        out.put("lat", place.optDouble("latitude"));
        out.put("lon", place.optDouble("longitude"));
        out.put("pop", place.optLong("population", 0));
        cityForecast(out);
        prefs(c).edit().putString("city", out.toString()).apply();
        return out;
    }

    /** Refresh the saved city's forecast (e.g. it's an hour old). */
    static void refreshCity(Context c) {
        try {
            String s = prefs(c).getString("city", "");
            if (s.isEmpty()) return;
            JSONObject o = new JSONObject(s);
            if (System.currentTimeMillis() - o.optLong("at", 0) < 30 * 60 * 1000) return;
            cityForecast(o);
            prefs(c).edit().putString("city", o.toString()).apply();
        } catch (Exception ignored) {}
    }

    static JSONObject city(Context c) {
        try {
            String s = prefs(c).getString("city", "");
            return s.isEmpty() ? null : new JSONObject(s);
        } catch (Exception e) { return null; }
    }

    static void clearCity(Context c) {
        prefs(c).edit().remove("city").apply();
    }

    private static void cityForecast(JSONObject o) throws Exception {
        String body = fetch("https://api.open-meteo.com/v1/forecast?latitude=" + o.getDouble("lat") + "&longitude=" + o.getDouble("lon")
                + "&timezone=auto&wind_speed_unit=kmh"
                + "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m"
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code,sunrise,sunset&forecast_days=5"
                + "&hourly=temperature_2m,weather_code,precipitation_probability,wind_speed_10m&forecast_hours=30");
        if (body == null) throw new java.io.IOException("offline");
        JSONObject root = new JSONObject(body);
        JSONObject cur = root.getJSONObject("current"), day = root.getJSONObject("daily");
        o.put("at", System.currentTimeMillis());
        o.put("tz", root.optString("timezone", ""));
        o.put("abbr", root.optString("timezone_abbreviation", ""));
        o.put("offset", root.optInt("utc_offset_seconds", 0));
        o.put("temp", (int) Math.round(cur.getDouble("temperature_2m")));
        o.put("feels", (int) Math.round(cur.getDouble("apparent_temperature")));
        o.put("code", cur.optInt("weather_code", -1));
        o.put("wind", (int) Math.round(cur.getDouble("wind_speed_10m")));
        o.put("from", compass(cur.optDouble("wind_direction_10m", 0)));
        o.put("sunrise", tail5(day.getJSONArray("sunrise").getString(0)));
        o.put("sunset", tail5(day.getJSONArray("sunset").getString(0)));
        // days: date|code|hi|lo|pop ; ...   (the same packing as home's 7 DAYS)
        StringBuilder days = new StringBuilder();
        JSONArray dt = day.getJSONArray("time");
        for (int i = 0; i < dt.length(); i++) {
            if (i > 0) days.append(';');
            days.append(dt.getString(i)).append('|').append(day.getJSONArray("weather_code").optInt(i, -1)).append('|')
                .append((int) Math.round(day.getJSONArray("temperature_2m_max").getDouble(i))).append('|')
                .append((int) Math.round(day.getJSONArray("temperature_2m_min").getDouble(i))).append('|')
                .append(day.getJSONArray("precipitation_probability_max").optInt(i, 0));
        }
        o.put("days", days.toString());
        // the next 6 hours from now, in the city's own time: HH|code|temp|pop|wind ; ...
        StringBuilder hours = new StringBuilder();
        JSONObject hr = root.optJSONObject("hourly");
        String now = cur.optString("time", "");
        String nowHour = now.length() >= 13 ? now.substring(0, 13) : "";
        if (hr != null) {
            JSONArray ht = hr.getJSONArray("time");
            int picked = 0;
            for (int i = 0; i < ht.length() && picked < 6; i++) {
                String t = ht.getString(i);
                if (t.substring(0, 13).compareTo(nowHour) < 0) continue;
                if (hours.length() > 0) hours.append(';');
                hours.append(t.substring(11, 13)).append('|').append(hr.getJSONArray("weather_code").optInt(i, -1)).append('|')
                     .append((int) Math.round(hr.getJSONArray("temperature_2m").getDouble(i))).append('|')
                     .append(hr.getJSONArray("precipitation_probability").optInt(i, 0)).append('|')
                     .append((int) Math.round(hr.getJSONArray("wind_speed_10m").getDouble(i)));
                picked++;
            }
        }
        o.put("hours", hours.toString());
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(12000);
        con.setReadTimeout(12000);
        con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
        if (con.getResponseCode() != 200) return null;
        InputStream in = con.getInputStream();
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toString("UTF-8");
    }
}
