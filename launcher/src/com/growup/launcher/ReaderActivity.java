package com.growup.launcher;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Shows today's reading / workout inside the launcher, so it works on a phone with no browser.
 * It loads the Apps Script web-app link you saved on the setup screen, adding today's date.
 * The page is cached, so the last one you opened still shows when you're offline (on the bike).
 */
public class ReaderActivity extends Activity {

    static final String PREFS = "launcher";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String key = getIntent().getStringExtra("key");          // "bible" / "workout" / "news"
        if (key == null) key = "";

        WebView web = new WebView(this);
        web.setBackgroundColor(0xFFFFFFFF);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);                            // the Bible reader reads aloud with JS
        s.setDomStorageEnabled(true);
        s.setTextZoom(82);                                     // smaller text to suit the small screen
        s.setCacheMode(online() ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);
        web.setWebViewClient(new WebViewClient());               // keep links inside this screen
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); } catch (Exception ignored) {}
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setBackgroundColor(0xFFFFFFFF);
        col.addView(web, new android.widget.LinearLayout.LayoutParams(-1, 0, 1f));
        col.addView(listenBar());
        setContentView(col);

        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String url = p.getString("url_" + key, "").trim();
        if (url.isEmpty()) {
            web.loadDataWithBaseURL(null, hint(key), "text/html", "utf-8", null);
            return;
        }
        // Our own Apps Script pages get today's date; any other link (e.g. a news site) loads as-is.
        String full = url;
        if (url.contains("script.google.com")) {
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            full = url + (url.contains("?") ? "&" : "?") + "d=" + today;
        }
        this.web = web;
        this.pageUrl = full;
        String saved = url.contains("script.google.com") ? saved(this, key) : null;
        if (saved != null) {                                      // fetched ahead of time: shows at once
            web.loadDataWithBaseURL(BASE + key + "/", saved, "text/html", "utf-8", null);
            prefetch(getApplicationContext(), key, true);         // and fresh again for next time
        } else {
            web.loadUrl(full);
            if (url.contains("script.google.com")) prefetch(getApplicationContext(), key, true);
        }
    }

    // ------------------------------------------------------------------ fetched ahead of time
    /**
     * An Apps Script page is slow to open: Google's wrapper loads first, then the page inside a frame.
     * So the launcher fetches today's page in the background (when you come back to the home screen),
     * takes the page out of the wrapper and keeps it; opening it then shows it straight away.
     */
    private static final String BASE = "https://growup.reader/";

    private static java.io.File file(Context c, String key) {
        java.io.File dir = new java.io.File(c.getFilesDir(), "reader");
        dir.mkdirs();
        return new java.io.File(dir, key + ".html");
    }

    private static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    /** Today's page, if it has been fetched already. */
    static String saved(Context c, String key) {
        SharedPreferences p = c.getSharedPreferences("reader_cache", MODE_PRIVATE);
        if (!today().equals(p.getString("day_" + key, ""))) return null;
        try {
            java.io.File f = file(c, key);
            if (!f.exists()) return null;
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = 0;
            while (n < b.length) { int r = in.read(b, n, b.length - n); if (r < 0) break; n += r; }
            in.close();
            return new String(b, 0, n, "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /** Fetch every reading page that isn't saved for today yet (at most every 20 min per page). */
    static void prefetchAll(Context c) {
        for (Config.Shortcut s : Config.SHORTCUTS)
            if (s.target.startsWith("read:")) prefetch(c, s.target.substring(5), false);
    }

    static void prefetch(final Context c, final String key, boolean force) {
        final SharedPreferences links = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        final String url = links.getString("url_" + key, "").trim();
        if (!url.contains("script.google.com")) return;
        final SharedPreferences p = c.getSharedPreferences("reader_cache", MODE_PRIVATE);
        final String day = today();
        if (!force && (day.equals(p.getString("day_" + key, ""))
                || System.currentTimeMillis() - p.getLong("try_" + key, 0) < 20 * 60 * 1000L)) return;
        p.edit().putLong("try_" + key, System.currentTimeMillis()).apply();
        new Thread(new Runnable() {
            public void run() {
                try {
                    String full = url + (url.contains("?") ? "&" : "?") + "d=" + day;
                    java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(full).openConnection();
                    h.setInstanceFollowRedirects(true);
                    h.setConnectTimeout(15000);
                    h.setReadTimeout(60000);
                    if (h.getResponseCode() != 200) return;
                    java.io.InputStream in = h.getInputStream();
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
                    in.close();
                    String raw = b.toString("UTF-8");
                    if (!raw.contains("userHtml")) return;                 // a sign-in page or an error: keep the last
                    String page = unwrap(raw);
                    if (page.length() < 200 || !page.contains("<")) return;
                    java.io.FileOutputStream o = new java.io.FileOutputStream(file(c, key));
                    o.write(page.getBytes("UTF-8"));
                    o.close();
                    p.edit().putString("day_" + key, day).apply();
                } catch (Exception ignored) {
                    // offline: it opens the slow way, as before
                }
            }
        }).start();
    }

    // ------------------------------------------------------------------ read it to me
    private String pageUrl;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady, playing;
    private final java.util.List<String> paras = new java.util.ArrayList<String>();
    private int at;
    private float rate = 1f;
    private android.widget.TextView status, play, speed;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    /** A receipt-style strip at the bottom: what's being read, then  ◂  ▶ listen  ▸  1×. */
    private android.view.View listenBar() {
        float d = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout bar = new android.widget.LinearLayout(this);
        bar.setOrientation(android.widget.LinearLayout.VERTICAL);
        bar.setPadding((int) (10 * d), 0, (int) (10 * d), (int) (6 * d));
        android.view.View rule = new android.view.View(this) {
            final android.graphics.Paint pt = new android.graphics.Paint();
            { pt.setColor(0xFF7A7A7A); pt.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
              pt.setPathEffect(new android.graphics.DashPathEffect(new float[]{4 * getResources().getDisplayMetrics().density, 4 * getResources().getDisplayMetrics().density}, 0)); }
            @Override protected void onDraw(android.graphics.Canvas c) { c.drawLine(0, getHeight() / 2f, getWidth(), getHeight() / 2f, pt); }
        };
        bar.addView(rule, new android.widget.LinearLayout.LayoutParams(-1, (int) (8 * d)));
        status = label(9, 0xFF7A7A7A);
        status.setLetterSpacing(0.12f);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setText("READ IT TO ME");
        bar.addView(status);
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        android.widget.TextView back = key("◂"), next = key("▸");
        play = key("▶ listen");
        speed = key("1×");
        back.setOnClickListener(new android.view.View.OnClickListener() { public void onClick(android.view.View v) { step(-1); } });
        next.setOnClickListener(new android.view.View.OnClickListener() { public void onClick(android.view.View v) { step(1); } });
        play.setOnClickListener(new android.view.View.OnClickListener() { public void onClick(android.view.View v) { toggle(); } });
        speed.setOnClickListener(new android.view.View.OnClickListener() {
            public void onClick(android.view.View v) {
                rate = rate == 1f ? 1.25f : rate == 1.25f ? 1.5f : rate == 1.5f ? 0.85f : 1f;
                speed.setText((rate == 1.25f ? "1.25" : rate == 1.5f ? "1.5" : rate == 0.85f ? "0.85" : "1") + "×");
                if (tts != null) tts.setSpeechRate(rate);
                if (playing) speak();
            }
        });
        row.addView(back, new android.widget.LinearLayout.LayoutParams(0, (int) (40 * d), 1f));
        row.addView(play, new android.widget.LinearLayout.LayoutParams(0, (int) (40 * d), 2.4f));
        row.addView(next, new android.widget.LinearLayout.LayoutParams(0, (int) (40 * d), 1f));
        row.addView(speed, new android.widget.LinearLayout.LayoutParams(0, (int) (40 * d), 1f));
        bar.addView(row);
        return bar;
    }

    private android.widget.TextView label(float sp, int color) {
        android.widget.TextView t = new android.widget.TextView(this);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Fonts.mono(this));
        return t;
    }

    private android.widget.TextView key(String s) {
        android.widget.TextView t = label(12, 0xFF111111);
        t.setText(s);
        t.setGravity(android.view.Gravity.CENTER);
        t.setFocusable(true);
        t.setClickable(true);
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, new android.graphics.drawable.ColorDrawable(0xFF111111));
        bg.addState(new int[]{android.R.attr.state_pressed}, new android.graphics.drawable.ColorDrawable(0xFF111111));
        bg.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0));
        t.setBackground(bg);
        t.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0xFF111111}));
        return t;
    }

    private void toggle() {
        if (playing) {
            playing = false;
            if (tts != null) tts.stop();
            play.setText("▶ listen");
            return;
        }
        playing = true;
        play.setText("❚❚ pause");
        if (paras.isEmpty()) { gather(); return; }
        if (!ttsReady) { voice(); return; }
        speak();
    }

    private void step(int by) {
        if (paras.isEmpty()) return;
        at = Math.max(0, Math.min(paras.size() - 1, at + by));
        show();
        if (playing) speak(); else if (tts != null) tts.stop();
    }

    private void show() {
        if (paras.isEmpty()) return;
        String p = paras.get(at);
        status.setText("¶ " + (at + 1) + " / " + paras.size() + "  ·  " + p);
    }

    /** The page's words: our own page in the WebView, else (an Apps Script page, walled off in a frame) fetched. */
    private void gather() {
        status.setText("GETTING THE PAGE'S WORDS…");
        if (web == null) { status.setText("NOTHING TO READ"); stopped(); return; }
        web.evaluateJavascript("(function(){return document.body ? document.body.innerText : ''})()",
                new android.webkit.ValueCallback<String>() {
                    public void onReceiveValue(String js) {
                        String text = "";
                        try { text = new org.json.JSONArray("[" + js + "]").getString(0); } catch (Exception ignored) {}
                        if (text.trim().length() > 300) { words(text); return; }
                        final String url = pageUrl;
                        new Thread(new Runnable() {
                            public void run() {
                                final String t = url == null ? "" : fetchText(url);
                                ui.post(new Runnable() { public void run() { words(t); } });
                            }
                        }).start();
                    }
                });
    }

    private void words(String text) {
        paras.clear();
        for (String p : text.split("\\n\\s*\\n|\\n")) {
            p = p.replaceAll("\\s+", " ").trim();
            if (p.length() < 2 || p.matches("^[\\p{Punct}\\s·•|]+$")) continue;
            while (p.length() > 3500) {                                  // too long for one breath of the voice
                int cut = p.lastIndexOf(". ", 3400);
                if (cut < 500) cut = 3400;
                paras.add(p.substring(0, cut + 1));
                p = p.substring(cut + 1).trim();
            }
            paras.add(p);
        }
        if (paras.isEmpty()) {
            status.setText("COULDN'T GET THE WORDS FROM THIS PAGE");
            stopped();
            return;
        }
        at = 0;
        show();
        if (!ttsReady) voice(); else if (playing) speak();
    }

    private void voice() {
        if (tts != null) return;
        status.setText("WAKING THE VOICE…");
        tts = new android.speech.tts.TextToSpeech(this, new android.speech.tts.TextToSpeech.OnInitListener() {
            public void onInit(int ok) {
                if (ok != android.speech.tts.TextToSpeech.SUCCESS) {
                    status.setText("NO VOICE ON THIS PHONE · INSTALL A TEXT-TO-SPEECH APP");
                    tts = null;
                    stopped();
                    return;
                }
                int lang = tts.setLanguage(Locale.getDefault());
                if (lang < 0) lang = tts.setLanguage(Locale.US);
                if (lang < 0) {
                    status.setText("THE VOICE HAS NO ENGLISH · ADD IT IN ITS SETTINGS");
                    stopped();
                    return;
                }
                tts.setSpeechRate(rate);
                tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    public void onStart(String id) {}
                    public void onError(String id) {}
                    public void onDone(final String id) {
                        ui.post(new Runnable() {
                            public void run() {
                                if (!playing || !id.equals("p" + at)) return;
                                if (at + 1 >= paras.size()) { status.setText("THE END"); at = 0; stopped(); return; }
                                at++;
                                speak();
                            }
                        });
                    }
                });
                ttsReady = true;
                show();
                if (playing) speak();
            }
        });
    }

    private void speak() {
        if (tts == null || paras.isEmpty()) return;
        show();
        Bundle params = new Bundle();
        tts.speak(paras.get(at), android.speech.tts.TextToSpeech.QUEUE_FLUSH, params, "p" + at);
    }

    private void stopped() {
        playing = false;
        if (play != null) play.setText("▶ listen");
    }

    @Override
    protected void onDestroy() {
        if (tts != null) { tts.stop(); tts.shutdown(); }
        super.onDestroy();
    }

    /**
     * An Apps Script page arrives wrapped: the real page is inside, as a string ("userHtml").
     * Fetch it, unwrap it, and boil the HTML down to plain paragraphs.
     */
    static String fetchText(String url) {
        try {
            java.net.HttpURLConnection h = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            h.setInstanceFollowRedirects(true);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) GrowUpLauncher");
            java.io.InputStream in = h.getInputStream();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            in.close();
            return textOf(unwrap(b.toString("UTF-8")));
        } catch (Exception e) {
            return "";
        }
    }

    static String unwrap(String html) {
        int j = html.indexOf("\\x22userHtml\\x22:\\x22");          // the JSON may itself sit in a JS string
        if (j >= 0) html = jsString(html, j);
        int i = html.indexOf("\"userHtml\":\"");
        if (i < 0) return html;
        return jsString(html, i + 12);
    }

    /** One layer of JS / JSON string escapes undone, from i up to the closing quote. */
    static String jsString(String s, int i) {
        StringBuilder o = new StringBuilder();
        for (; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') break;
            if (ch != '\\' || i + 1 >= s.length()) { o.append(ch); continue; }
            char e = s.charAt(++i);
            try {
                switch (e) {
                    case 'n': o.append('\n'); break;
                    case 't': o.append(' '); break;
                    case 'r': break;
                    case 'u': o.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; break;
                    case 'x': o.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16)); i += 2; break;
                    default: o.append(e);
                }
            } catch (Exception bad) { o.append(e); }
        }
        return o.toString();
    }

    static String textOf(String html) {
        String s = html.replaceAll("(?is)<(script|style|head|noscript|svg)[^>]*>.*?</\\1>", " ");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</(p|div|h[1-6]|li|section|article|blockquote|tr|header|footer)>", "\n\n");
        s = s.replaceAll("(?i)<(h[1-6]|li)[^>]*>", "\n\n");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = android.text.Html.fromHtml(s.replace("\n", "<br>")).toString();
        return s.replaceAll("[ \\t\\u00A0]+", " ").replaceAll(" *\n *", "\n");
    }

    private WebView web;

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private boolean online() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) { return true; }
    }

    private String hint(String key) {
        String name = "workout".equals(key) ? "workout" : "news".equals(key) ? "news brief" : "reading";
        return "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<style>body{font-family:Georgia,serif;background:#fff;color:#222;margin:0;padding:28px;line-height:1.6}"
                + "code{background:#eee;padding:1px 4px;border-radius:3px}</style></head><body>"
                + "<h2>No " + name + " link set yet</h2>"
                + "<p>Open <b>APPS &rsaquo; setup</b> and paste the web-app link for your " + name + ".</p>"
                + "</body></html>";
    }
}
