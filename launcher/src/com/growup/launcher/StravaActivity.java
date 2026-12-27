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

    private boolean showAuto;

    private void render() {
        boolean auto = StravaUp.ready(this), folder = StravaUp.hasFolder(this);
        top("Strava", auto ? "runs from OpenTracks go up by themselves" : folder ? "runs from OpenTracks, taken to Strava from the computer" : "record with OpenTracks, then on to Strava");
        if (problem != null) para("! " + problem, INK, 11);
        boolean ot = getPackageManager().getLaunchIntentForPackage(StravaUp.OPENTRACKS) != null;

        if (folder && ot) {
            label("RUNS");
            row("record a run", "OpenTracks ↗", true, v -> openTracks(), "ot");
            if (auto) {
                int w = StravaUp.waiting(this);
                row(w > 0 ? "upload now" : "look for new runs", w > 0 ? w + " waiting ▸" : "▸", false, v -> uploadNow(), "now");
                uploads();
            } else {
                String st = StravaUp.status(this);
                para((st.isEmpty() ? "Nothing waiting. " : st.replace(" · on the computer", "") + ". ")
                        + "On the computer page: SEND ▸ FROM THE PHONE ▸ RUNS. Download the run, then drop it on Strava's upload page. Free.", INK, 10);
            }
        } else {
            label("1 · OPENTRACKS");
            para("OpenTracks records the run with the phone's GPS, offline, with no account and no watch. It comes from F-Droid "
                    + "(f-droid.org), not the Play Store.", INK, 10);
            row(ot ? "OpenTracks is installed" : "get OpenTracks", ot ? "✓" : "F-Droid ↗", !ot, v -> openTracks(), "ot");
        }

        label(folder ? "THE FOLDER" : "2 · THE FOLDER");
        if (!folder) para("Make a folder for runs (Downloads/Runs is fine) and pick it here. Then in OpenTracks: Settings ▸ Import/Export ▸ "
                + "Export format GPX, Instant post-workout export ON, Track export directory: the same folder.", INK, 10);
        row(folder ? "OpenTracks folder" : "choose the folder", folder ? "✓ change ▸" : "▸", !folder, v -> pickFolder(), "folder");

        label(folder ? "THE YUKON TOWN" : "3 · THE YUKON TOWN");
        para(StravaUp.townLine(this), FADE, 9.5f);
        if (Relay.url(this) == null)                                         // a side phone: a link only for runs
            row(StravaUp.ownLink(this) ? "relay link for runs" : "add your relay link", StravaUp.ownLink(this) ? "✓ change ▸" : "▸", !StravaUp.ownLink(this), v -> linkDialog(), "link");
        else row("relay link", "✓ the launcher's own", false, null, "link");

        label("UPLOADING BY THEMSELVES");
        if (auto) {
            row("signed in", StravaUp.p(this).getString("who", "yes"), false, null, "who");
            row("sign out of Strava", "back to the computer way", false, v -> { StravaUp.forget(this); render(); }, "out");
            return;
        }
        para("Optional. Since June 2026 Strava only lets people with a paid subscription use its API. With one, runs "
                + "can go up from the phone by themselves.", FADE, 9.5f);
        if (!showAuto && !StravaUp.hasKeys(this)) { row("set it up", "needs Strava subscription ▸", false, v -> { showAuto = true; render(); }, "auto"); return; }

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
        if (StravaUp.hasKeys(this)) row("sign in to Strava", "browser ↗", true, v -> go(StravaUp.signInUrl(this).toString()), "signin");
    }

    /** The last few uploads and how they went. */
    private void uploads() {
        JSONObject seen = StravaUp.seen(this);
        java.util.List<JSONObject> list = new java.util.ArrayList<>();
        for (Iterator<String> it = seen.keys(); it.hasNext(); ) {
            JSONObject s = seen.optJSONObject(it.next());
            if (s != null && !"old".equals(s.optString("st"))) list.add(s);
        }
        java.util.Collections.sort(list, (a, b) -> Long.compare(b.optLong("at"), a.optLong("at")));
        for (int k = 0; k < Math.min(8, list.size()); k++) {
            JSONObject s = list.get(k);
            String st = s.optString("st");
            String when = new java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.US).format(new java.util.Date(s.optLong("at")));
            String right = "ok".equals(st) || "pc".equals(st) ? "✓ " + s.optString("msg") : "err".equals(st) ? "! " + s.optString("msg") : "processing…";
            final long act = s.optLong("act");
            row(when, right, false, act > 0 ? v -> go("https://www.strava.com/activities/" + act) : null, "run" + k);
        }
        if (list.isEmpty()) para("Nothing uploaded yet. Record a run in OpenTracks and come back to the home screen.", FADE, 10);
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

    /** The relay link, kept here for runs only: this phone sends runs and nothing else through it. */
    private void linkDialog() {
        final EditText e = new EditText(this);
        e.setHint("https://script.google.com/…/exec?t=…");
        e.setTypeface(Fonts.mono(this));
        e.setText(StravaUp.p(this).getString("link", ""));
        new android.app.AlertDialog.Builder(this).setTitle("Relay link, for runs")
                .setMessage("The same link as on your main phone. Here it only sends runs to the Yukon town: this phone won't answer the computer page or send its music.")
                .setView(e)
                .setPositiveButton("Save", (dl, w) -> {
                    String t = e.getText().toString().trim();
                    if (!t.isEmpty() && !Relay.looksLikeOne(t)) { toast("That isn't a relay link. It starts https://script.google.com/ and has ?t= in it."); return; }
                    StravaUp.p(this).edit().putString("link", t).apply();
                    render();
                    if (!t.isEmpty()) { final android.content.Context app = getApplicationContext(); new Thread(() -> { int n = StravaUp.sendTown(app); h.post(() -> { if (n > 0) toast(n + " run" + (n == 1 ? "" : "s") + " sent to the town"); render(); }); }, "town-now").start(); }
                })
                .setNegativeButton("Cancel", null).show();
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
