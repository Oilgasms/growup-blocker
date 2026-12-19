package com.growup.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.Html;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MOUNT SIMA: the hill's live conditions, from its own website. Temperature and wind from the weather station by
 * the top chair, which runs are open, today's hours and a still from the top-of-the-hill camera. The last copy is
 * kept, so it still shows with no signal, marked with how old it is.
 */
public class SimaActivity extends ToolActivity {
    private static final String PAGE = "https://mountsima.com/mountain-conditions/";
    private static final String RUNS = "https://script.google.com/macros/s/AKfycbySzgSuHKfYECyYaSpjCDP2Tzlthmt6trVUW7ICmxSBbesW9XpKsbK3jjOyEVojlPrL/exec?format=json";
    private static final String CAM = "https://ipcamlive.com/player/snapshot.php?alias=66bf78b851bb0";
    private static final String SNOW_LINE = "8676677547", HILL = "8676684557";
    private static final long FRESH = 10 * 60 * 1000L;

    private boolean loading, showClosed;
    private String error;
    private Bitmap cam;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sima", MODE_PRIVATE); }

    /** For the TOOLS row: "−10° · 11 runs open", from the last look. */
    static String status(Context c) {
        String s = prefs(c).getString("status", "");
        return s.isEmpty() ? "live conditions ▸" : s;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        render("refresh");
        loadCam();
        if (System.currentTimeMillis() - prefs(this).getLong("at", 0) > FRESH) refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        h.postDelayed(tick, 7 * 60 * 1000L);
    }

    @Override protected void onPause() {
        super.onPause();
        h.removeCallbacks(tick);
    }

    private final Runnable tick = new Runnable() {
        public void run() { refresh(); h.postDelayed(this, 7 * 60 * 1000L); }
    };

    // ---- the page ----

    private void render(String focus) {
        JSONObject d0 = data(this);
        long at = prefs(this).getLong("at", 0);
        top("Mount Sima", loading ? "checking the hill…" : at == 0 ? "live conditions" : "pulled " + ago(at));

        if (d0 == null) {
            para(error != null ? "Couldn't reach Mount Sima: " + error + "." : loading ? "Asking the hill…" : "Nothing yet.", FADE, 12);
            row("try again", "↻", false, v -> refresh(), "refresh");
            focus(focus);
            return;
        }

        // the weather at the top chair, right now
        JSONArray wx = d0.optJSONArray("weather");
        JSONArray now = wx != null && wx.length() > 0 ? wx.optJSONArray(0) : null;
        TextView big = text(40, INK, false);
        big.setTypeface(Fonts.display(this));
        big.setText(d0.optString("temp", now != null ? now.optString(1) : "—").replace("℃", "°"));
        body.addView(big);
        StringBuilder w = new StringBuilder();
        String chill = d0.optString("chill", "");
        if (!chill.isEmpty()) w.append("feels ").append(chill.replace("℃", "°"));
        if (now != null) {
            if (w.length() > 0) w.append("  ·  ");
            w.append("wind ").append(now.optString(2)).append(" ").append(num(now.optString(3)))
                    .append("–").append(num(now.optString(4))).append(" km/h");
        }
        if (w.length() > 0) para(w.toString(), INK, 12);
        para("at the top chair" + (now != null ? ", " + clock(now.optString(0)) : ""), FADE, 9.5f);

        // open today?
        JSONArray hours = d0.optJSONArray("hours");
        para(today(hours), INK, 13).setTypeface(Fonts.monoBold(this));

        // the runs
        JSONObject terr = d0.optJSONObject("terrain");
        JSONArray items = terr != null ? terr.optJSONArray("items") : null;
        if (items != null) {
            int open = 0, edge = 0, shut = 0;
            for (int i = 0; i < items.length(); i++) {
                String s = items.optJSONObject(i).optString("status");
                if ("OPEN".equals(s)) open++; else if ("BOUNDARY".equals(s)) edge++; else shut++;
            }
            label("RUNS  ·  " + open + " OPEN" + (edge > 0 ? "  ·  " + edge + " BOUNDARY" : ""));
            for (String want : new String[]{"OPEN", "BOUNDARY"})
                for (int i = 0; i < items.length(); i++) {
                    JSONObject r = items.optJSONObject(i);
                    if (!want.equals(r.optString("status"))) continue;
                    run(r, want.equals("BOUNDARY") ? "boundary · " : "");
                }
            if (open == 0 && edge == 0) para("No runs open.", FADE, 11);
            if (shut > 0) {
                row(showClosed ? "hide the closed ones" : shut + " closed", showClosed ? "▴" : "show ▸", false,
                        v -> { showClosed = !showClosed; render("closed"); }, "closed");
                if (showClosed)
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject r = items.optJSONObject(i);
                        String s = r.optString("status");
                        if (!"OPEN".equals(s) && !"BOUNDARY".equals(s)) run(r, "closed · ");
                    }
            }
            String up = terr.optString("updatedAt", "");
            if (!up.isEmpty()) para("runs updated " + clock(up) + "  ·  ● green  ■ blue  ◆ black  ◆◆ double", FADE, 9);
            para("Boundary: not controlled or patrolled, ride at your own risk. Closed runs are off limits.", FADE, 9);
        }

        // the camera
        label("TOP OF THE HILL");
        if (cam != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(cam);
            iv.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (8 * d);
            body.addView(iv, lp);
            long ct = prefs(this).getLong("camAt", 0);
            if (ct > 0) para("still from the live camera, " + ago(ct), FADE, 9);
        } else para(loading ? "getting a picture…" : "No picture from the camera.", FADE, 11);

        // the last hours at the top
        if (wx != null && wx.length() > 1) {
            label("LAST HOURS AT THE TOP");
            row("time   temp  wind", "gust  feels", true, null, null);
            for (int i = 0; i < Math.min(8, wx.length()); i++) {
                JSONArray r = wx.optJSONArray(i);
                row(pad(clock(r.optString(0)), 7) + pad(r.optString(1).replace("℃", "°"), 6) + r.optString(2) + " " + num(r.optString(3)),
                        num(r.optString(4)) + "   " + r.optString(5) + "°", false, null, null);
            }
        }

        // the week
        if (hours != null && hours.length() > 0) {
            label("HOURS");
            for (int i = 0; i < hours.length(); i++) {
                JSONArray r = hours.optJSONArray(i);
                row(r.optString(0), r.optString(1).toLowerCase(java.util.Locale.US).replace(" - ", " – "),
                        r.optString(0).equals(dayName()), null, null);
            }
        }

        label("CALL");
        row("snow line", "867-667-7547 ▸", false, v -> dial(SNOW_LINE), "snowline");
        row("the hill", "867-668-4557 ▸", false, v -> dial(HILL), "hill");
        label("");
        row(loading ? "checking…" : "check again", "↻", false, v -> refresh(), "refresh");
        if (error != null) para("Last try failed: " + error + ". Showing what came in " + ago(at) + ".", FADE, 9.5f);
        para("From mountsima.com: the Yukon Wildland Fire weather station by the top chair, the hill's run board and its camera.", FADE, 9);
        focus(focus);
    }

    private void run(JSONObject r, String pre) {
        String lv = r.optString("level", "");
        String sym = lv.startsWith("Double") ? "◆◆" : lv.startsWith("Black") ? "◆" : lv.startsWith("Blue") ? "■" : lv.startsWith("Green") ? "●" : "";
        String cat = r.optString("category", "");
        row(sym + " " + r.optString("run"), pre + (cat.isEmpty() ? "" : cat.toLowerCase(java.util.Locale.US)), false, null, null);
    }

    private void focus(String tag) {
        View v = tag == null ? null : body.findViewWithTag(tag);
        if (v != null) v.requestFocus();
    }

    private void dial(String n) {
        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + n))); }
        catch (Exception e) { toast("No phone app to call with"); }
    }

    // ---- fetching ----

    private void refresh() {
        if (loading) return;
        loading = true;
        render(currentTag());
        new Thread(() -> {
            String err = null;
            try {
                JSONObject d1 = fetch();
                prefs(this).edit().putString("data", d1.toString()).putLong("at", System.currentTimeMillis())
                        .putString("status", summary(d1)).apply();
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            Bitmap b = null;
            try {
                byte[] img = get(CAM);
                Bitmap raw = BitmapFactory.decodeByteArray(img, 0, img.length);
                if (raw != null) {
                    FileOutputStream fo = new FileOutputStream(camFile(this));
                    fo.write(img);
                    fo.close();
                    prefs(this).edit().putLong("camAt", System.currentTimeMillis()).apply();
                    b = print(raw);
                }
            } catch (Exception ignored) {}
            final String fe = err;
            final Bitmap fb = b;
            h.post(() -> {
                loading = false;
                error = fe;
                if (fb != null) cam = fb;
                if (!isFinishing()) render(currentTag());
            });
        }).start();
    }

    private String currentTag() {
        View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : "refresh";
    }

    /** The saved picture, printed like the guide's photos. */
    private void loadCam() {
        final File f = camFile(this);
        if (!f.exists()) return;
        new Thread(() -> {
            Bitmap raw = BitmapFactory.decodeFile(f.getPath());
            final Bitmap b = raw == null ? null : print(raw);
            h.post(() -> { if (b != null && cam == null) { cam = b; if (!isFinishing()) render(currentTag()); } });
        }).start();
    }

    private Bitmap print(Bitmap b) {
        int w = Math.min(1200, getResources().getDisplayMetrics().widthPixels - body.getPaddingLeft() - body.getPaddingRight());
        if (w < 100) w = b.getWidth();
        int hh = Math.max(1, Math.round(b.getHeight() * (float) w / b.getWidth()));
        Bitmap s = Bitmap.createScaledBitmap(b, w, hh, true);
        int[] px = new int[w * hh];
        s.getPixels(px, 0, w, 0, 0, w, hh);
        float cell = Math.max(3.2f, Math.min(5f, w / 190f));
        Bitmap out = Bitmap.createBitmap(Guide.print(px, w, hh, false, cell), w, hh, Bitmap.Config.ARGB_8888);
        out.setDensity(getResources().getDisplayMetrics().densityDpi);
        return out;
    }

    private static File camFile(Context c) { return new File(c.getFilesDir(), "sima_cam.jpg"); }

    static JSONObject data(Context c) {
        try {
            String s = prefs(c).getString("data", null);
            return s == null ? null : new JSONObject(s);
        } catch (Exception e) { return null; }
    }

    /** Reads the conditions page and the run board into one small record. */
    static JSONObject fetch() throws Exception {
        String html = new String(get(PAGE), "UTF-8");
        JSONObject o = new JSONObject();
        Matcher m = Pattern.compile("class=\"temp\">.*?/>\\s*([^<]+?)\\s*</span>", Pattern.DOTALL).matcher(html);
        if (m.find()) o.put("temp", clean(m.group(1)));
        m = Pattern.compile("class=\"windchill\">.*?/>\\s*([^<]+?)\\s*</span>", Pattern.DOTALL).matcher(html);
        if (m.find()) o.put("chill", clean(m.group(1)));

        JSONArray hours = new JSONArray();
        m = Pattern.compile("ekit-business-day\">([^<]+)</span>\\s*<span class=\"ekit-business-time\">([^<]+)</span>").matcher(html);
        while (m.find() && hours.length() < 7) hours.put(new JSONArray().put(clean(m.group(1))).put(clean(m.group(2))));
        o.put("hours", hours);

        JSONArray wx = new JSONArray();
        int t = html.indexOf("tablepress-id-weather");
        if (t >= 0) {
            Matcher row = Pattern.compile("<tr class=\"row-\\d+\">(.*?)</tr>", Pattern.DOTALL).matcher(html.substring(t));
            while (row.find() && wx.length() < 24) {
                Matcher cell = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL).matcher(row.group(1));
                JSONArray r = new JSONArray();
                while (cell.find()) r.put(clean(cell.group(1)));
                if (r.length() >= 6) wx.put(r);
            }
        }
        o.put("weather", wx);
        if (!o.has("temp") && wx.length() == 0) throw new Exception("the page has changed");

        try { o.put("terrain", new JSONObject(new String(get(RUNS), "UTF-8"))); }
        catch (Exception e) { /* the run board is a separate service: show the rest */ }
        return o;
    }

    private static String summary(JSONObject o) {
        String temp = o.optString("temp", "");
        JSONObject terr = o.optJSONObject("terrain");
        int open = 0;
        JSONArray items = terr != null ? terr.optJSONArray("items") : null;
        if (items != null) for (int i = 0; i < items.length(); i++) if ("OPEN".equals(items.optJSONObject(i).optString("status"))) open++;
        String s = temp.replace("℃", "°");
        if (items != null) s += (s.isEmpty() ? "" : " · ") + open + (open == 1 ? " run open" : " runs open");
        return s;
    }

    private static String clean(String s) {
        return Html.fromHtml(s.replaceAll("&#176(?!;)", "&#176;")).toString().replace('\u00a0', ' ').trim();
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) GrowUpLauncher");
        try {
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new Exception("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toByteArray();
        } finally { c.disconnect(); }
    }

    // ---- words ----

    private static final String[] DAYS = {"Sun", "Mon", "Tues", "Wed", "Thurs", "Fri", "Sat"};

    private static String dayName() { return DAYS[Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1]; }

    /** "Open today 11 am – 4 pm", or when it next opens. */
    private static String today(JSONArray hours) {
        if (hours == null || hours.length() == 0) return "";
        int dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1;
        for (int k = 0; k < 7; k++) {
            String day = DAYS[(dow + k) % 7];
            for (int i = 0; i < hours.length(); i++) {
                JSONArray r = hours.optJSONArray(i);
                if (!day.equals(r.optString(0))) continue;
                String time = r.optString(1);
                if (time.toUpperCase(java.util.Locale.US).contains("CLOSED")) continue;
                time = time.toLowerCase(java.util.Locale.US).replace(" - ", " – ");
                return k == 0 ? "Open today " + time : (k == 1 ? "Closed today · open tomorrow " : "Closed today · next open " + day + " ") + time;
            }
        }
        return "Closed all week";
    }

    /** "2026-12-19 09:00:00" → "9:00". */
    private static String clock(String s) {
        Matcher m = Pattern.compile("(\\d{1,2}):(\\d\\d)").matcher(s);
        if (!m.find()) return s;
        return Integer.parseInt(m.group(1)) + ":" + m.group(2);
    }

    private static String num(String s) { return s.replaceAll("[^0-9.\\-]", ""); }

    private static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    private static String ago(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        if (m < 48 * 60) return (m / 60) + " h ago";
        return (m / 1440) + " days ago";
    }
}
