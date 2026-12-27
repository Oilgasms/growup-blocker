package com.growup.launcher;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

import java.util.Iterator;

/**
 * STRAVA: runs recorded in OpenTracks, uploaded to Strava by themselves. Setting up, once: your own Strava API
 * app (its ID and secret, typed here), signing in, and the folder OpenTracks saves finished runs into.
 * Also where the browser comes back to after signing in (growup://localhost/strava).
 */
public class StravaActivity extends ToolActivity {
    private static final int FOLDER = 31;
    private String problem;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    private void handle(Intent i) {
        final Uri back = i == null ? null : i.getData();
        if (back != null && "growup".equals(back.getScheme())) {           // the browser, back from Strava
            top("Strava", "signing in…");
            final android.content.Context app = getApplicationContext();
            new Thread(() -> {
                final String err = StravaUp.finishSignIn(app, back);
                h.post(() -> { problem = err; if (err == null) toast("Strava connected"); render(); });
            }, "strava-signin").start();
            return;
        }
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (getIntent() == null || getIntent().getData() == null) render();
    }

    private void render() {
        top("Strava", StravaUp.ready(this) ? "runs from OpenTracks go up by themselves" : "set up once, then runs go up by themselves");
        if (problem != null) para("! " + problem, INK, 11);
        boolean ot = getPackageManager().getLaunchIntentForPackage(StravaUp.OPENTRACKS) != null;

        if (StravaUp.ready(this)) {
            label("RUNS");
            row(ot ? "record a run" : "get OpenTracks", ot ? "OpenTracks ↗" : "F-Droid ↗", true, v -> openTracks(), "ot");
            int w = StravaUp.waiting(this);
            row(w > 0 ? "upload now" : "look for new runs", w > 0 ? w + " waiting ▸" : "▸", false, v -> uploadNow(), "now");
            JSONObject seen = StravaUp.seen(this);
            java.util.List<JSONObject> list = new java.util.ArrayList<>();
            java.util.List<String> names = new java.util.ArrayList<>();
            for (Iterator<String> it = seen.keys(); it.hasNext(); ) {
                String n = it.next();
                JSONObject s = seen.optJSONObject(n);
                if (s != null && !"old".equals(s.optString("st"))) { list.add(s); names.add(n); }
            }
            Integer[] order = new Integer[list.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            final java.util.List<JSONObject> L = list;
            java.util.Arrays.sort(order, (a, b) -> Long.compare(L.get(b).optLong("at"), L.get(a).optLong("at")));
            for (int k = 0; k < Math.min(8, order.length); k++) {
                JSONObject s = list.get(order[k]);
                String st = s.optString("st");
                String when = new java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.US).format(new java.util.Date(s.optLong("at")));
                String right = "ok".equals(st) ? "✓ " + s.optString("msg") : "err".equals(st) ? "! " + s.optString("msg") : "processing…";
                final long act = s.optLong("act");
                row(when, right, false, act > 0 ? v -> go("https://www.strava.com/activities/" + act) : null, "run" + k);
            }
            if (order.length == 0) para("Nothing uploaded yet. Record a run in OpenTracks and come back to the home screen.", FADE, 10);
            label("SETTINGS");
            row("signed in", StravaUp.p(this).getString("who", "yes"), false, null, "who");
            row("OpenTracks folder", "change ▸", false, v -> pickFolder(), "folder");
            row("sign out of Strava", "", false, v -> { StravaUp.forget(this); render(); }, "out");
            return;
        }

        label("1 · OPENTRACKS");
        para("OpenTracks records the run with GPS, offline, with no account. It comes from F-Droid (f-droid.org), "
                + "not the Play Store.", INK, 10);
        row(ot ? "OpenTracks is installed" : "get OpenTracks", ot ? "✓" : "F-Droid ↗", !ot, v -> openTracks(), "ot");

        label("2 · YOUR STRAVA API APP");
        para("On any browser, sign in at strava.com/settings/api and create an app:\n"
                + "  Application Name: anything (GrowUp)\n  Category: Other\n  Website: http://localhost\n"
                + "  Authorization Callback Domain: localhost\n"
                + "Then copy its Client ID and Client Secret into here. They stay on this phone.", INK, 10);
        row("open strava.com/settings/api", "↗", false, v -> go("https://www.strava.com/settings/api"), "api");
        final EditText id = field("Client ID", InputType.TYPE_CLASS_NUMBER, "id");
        id.setText(StravaUp.p(this).getString("id", ""));
        final EditText secret = field("Client Secret", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, "secret");
        secret.setText(StravaUp.p(this).getString("secret", ""));
        body.addView(id);
        body.addView(secret);
        button("SAVE", v -> {
            StravaUp.p(this).edit().putString("id", id.getText().toString().trim()).putString("secret", secret.getText().toString().trim()).apply();
            problem = null;
            toast(StravaUp.hasKeys(this) ? "Saved" : "Both are needed");
            render();
        }, "save");

        label("3 · SIGN IN");
        if (StravaUp.connected(this)) row("signed in", "✓ " + StravaUp.p(this).getString("who", ""), false, null, "who");
        else if (StravaUp.hasKeys(this)) row("sign in to Strava", "browser ↗", true, v -> go(StravaUp.signInUrl(this).toString()), "signin");
        else para("After step 2.", FADE, 10);

        label("4 · THE FOLDER");
        para("Make a folder for runs (Downloads/Runs is fine). Pick it here, then in OpenTracks: Settings ▸ Import/Export ▸ "
                + "Export format GPX, Instant post-workout export ON, Track export directory: the same folder.", INK, 10);
        row(StravaUp.hasFolder(this) ? "folder chosen" : "choose the folder", StravaUp.hasFolder(this) ? "✓ change ▸" : "▸", !StravaUp.hasFolder(this), v -> pickFolder(), "folder");
    }

    private EditText field(String hint, int type, String tag) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTypeface(Fonts.mono(this));
        e.setTextColor(INK);
        e.setHintTextColor(FADE);
        e.setTag(tag);
        e.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private void openTracks() {
        Intent i = getPackageManager().getLaunchIntentForPackage(StravaUp.OPENTRACKS);
        if (i != null) { startActivity(i); return; }
        go("https://f-droid.org/packages/" + StravaUp.OPENTRACKS + "/");
    }

    private void go(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { toast("No browser on this phone to open " + url); }
    }

    private void pickFolder() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER);
        } catch (Exception e) { toast("This phone has no folder picker"); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != FOLDER || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            int old = StravaUp.chose(this, data.getData());
            toast(old > 0 ? "Folder chosen · the " + old + " run" + (old == 1 ? "" : "s") + " already there are left alone" : "Folder chosen");
        } catch (Exception e) { toast("Couldn't use that folder"); }
        render();
    }

    private void uploadNow() {
        toast("Looking for new runs…");
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            StravaUp.upload(app);
            h.post(this::render);
        }, "strava-now").start();
    }
}
