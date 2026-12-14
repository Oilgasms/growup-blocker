package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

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
                            + "temperature_2m_max,temperature_2m_min,weather_code&forecast_days=7";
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

                    prefs(c).edit()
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

    private static String tail5(String iso) {
        return iso.length() >= 5 ? iso.substring(iso.length() - 5) : iso;
    }
}
