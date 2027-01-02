package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The little blurb under each TODAY item:
 *   bible reading - today's passages, from your M'Cheyne script (its link + &v=brief)
 *   workout       - today's sets, from your workout script (its link + &v=brief)
 *   news brief    - your Morning Paper's top 3 front-page headlines (its web-app link + &v=brief),
 *                   or the NYT front page (Config.NEWS_FEED) if the link is something else
 * Fetched once a day (retried every 30 min if it failed), kept on the phone.
 */
final class Brief {
    private Brief() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("brief", Context.MODE_PRIVATE);
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    /** Today's lines for read:<key>, or an empty list. */
    static List<String> lines(Context c, String key) {
        List<String> out = new ArrayList<String>();
        SharedPreferences p = prefs(c);
        if (!today().equals(p.getString("day_" + key, ""))) return out;
        for (String l : p.getString("text_" + key, "").split("\n")) if (!l.trim().isEmpty()) out.add(l.trim());
        return out;
    }

    static boolean isStale(Context c) {
        SharedPreferences p = prefs(c);
        for (Config.Shortcut s : Config.SHORTCUTS) {
            if (!s.target.startsWith("read:")) continue;
            String key = s.target.substring(5);
            if (!today().equals(p.getString("day_" + key, ""))
                    && System.currentTimeMillis() - p.getLong("try_" + key, 0) > 30 * 60 * 1000L) return true;
        }
        return false;
    }

    static void refresh(final Context c, final Runnable onDone) {
        new Thread(new Runnable() {
            public void run() {
                SharedPreferences p = prefs(c);
                SharedPreferences links = c.getSharedPreferences(ReaderActivity.PREFS, Context.MODE_PRIVATE);
                for (Config.Shortcut s : Config.SHORTCUTS) {
                    if (!s.target.startsWith("read:")) continue;
                    String key = s.target.substring(5);
                    if (today().equals(p.getString("day_" + key, ""))) continue;
                    p.edit().putLong("try_" + key, System.currentTimeMillis()).apply();
                    try {
                        String url = links.getString("url_" + key, "").trim();
                        List<String> got = null;
                        try { got = fromScript(url); } catch (Exception e) { if (!key.equals("news")) throw e; }
                        if ((got == null || got.isEmpty()) && key.equals("news")) got = headlines();
                        if (got != null && !got.isEmpty()) {
                            StringBuilder sb = new StringBuilder();
                            for (String l : got) sb.append(l.replace('\n', ' ')).append('\n');
                            p.edit().putString("text_" + key, sb.toString()).putString("day_" + key, today()).apply();
                        }
                    } catch (Exception ignored) {
                        // offline, or the script doesn't have &v=brief yet: no blurb
                    }
                }
                try { Essays.syncReader(c, links.getString("url_news", "")); } catch (Exception ignored) {}   // the Friday Reader's week
                if (onDone != null) onDone.run();
            }
        }).start();
    }

    /** Your Apps Script link with v=brief: {"lines": ["...", ...]} */
    private static List<String> fromScript(String url) throws Exception {
        if (url.isEmpty() || !url.contains("script.google")) return null;
        url = url.replaceAll("([?&])v=[^&]*&?", "$1").replaceAll("[?&]$", "");
        url += (url.contains("?") ? "&" : "?") + "v=brief&d=" + today();
        String body = get(url);
        if (body == null || !body.trim().startsWith("{")) return null;
        JSONArray a = new JSONObject(body).optJSONArray("lines");
        List<String> out = new ArrayList<String>();
        for (int i = 0; a != null && i < a.length() && i < 4; i++) out.add(a.optString(i));
        return out;
    }

    /** The first 3 <item><title>s of the news feed. */
    private static List<String> headlines() throws Exception {
        String xml = get(Config.NEWS_FEED);
        if (xml == null) return null;
        List<String> out = new ArrayList<String>();
        Matcher items = Pattern.compile("<item[\\s>].*?</item>", Pattern.DOTALL).matcher(xml);
        Pattern title = Pattern.compile("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", Pattern.DOTALL);
        while (items.find() && out.size() < 3) {
            Matcher t = title.matcher(items.group());
            if (t.find()) out.add(unescape(t.group(1).trim()));
        }
        return out;
    }

    private static String unescape(String s) {
        return LbFeed.unhtml(s.replace("&apos;", "'"));                   // every &#8212; &#x27; &nbsp; … too
    }

    static String get(String url) throws Exception {
        for (int hop = 0; hop < 5; hop++) {                 // Apps Script redirects to googleusercontent
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(15000);
            con.setReadTimeout(20000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "GrowUpLauncher/1.0");
            int code = con.getResponseCode();
            try {
                if (code >= 300 && code < 400 && con.getHeaderField("Location") != null) {
                    String next = new URL(new URL(url), con.getHeaderField("Location")).toString();
                    if (url.startsWith("https://") && !next.startsWith("https://")) return null;   // never down to plain http
                    url = next;
                    continue;
                }
                if (code != 200) return null;
                try (InputStream in = con.getInputStream()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    return bos.toString("UTF-8");
                }
            } finally {
                con.disconnect();
            }
        }
        return null;
    }
}
