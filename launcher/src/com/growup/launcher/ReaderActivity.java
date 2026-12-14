package com.growup.launcher;

import android.app.Activity;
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
        setContentView(web);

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
        web.loadUrl(full);
        this.web = web;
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
