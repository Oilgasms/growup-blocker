package com.growup.blocker;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Setup screen: switch the blocker on, test the popup, and tune what it looks for. */
public class MainActivity extends Activity {

    private TextView status, log;
    private EditText reelWords, labelWords, fbWords;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p = Prefs.get(this);
        int pad = (int) (10 * getResources().getDisplayMetrics().density);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        TextView title = text("GROW UP", 22);
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        col.addView(title);

        status = text("", 14);
        col.addView(status);

        col.addView(button("Turn blocker on/off", v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));

        col.addView(button("Test the popup", v -> {
            BlockerService s = BlockerService.instance;
            if (s == null) toast("Turn the blocker on first");
            else s.showPopup();
        }));

        CheckBox inspector = new CheckBox(this);
        inspector.setText("Inspector mode (records what Messenger screens contain, so you can tune the words below)");
        inspector.setChecked(p.getBoolean(Prefs.KEY_INSPECTOR, false));
        inspector.setOnCheckedChangeListener((v, on) ->
                Prefs.get(this).edit().putBoolean(Prefs.KEY_INSPECTOR, on).apply());
        col.addView(inspector);

        col.addView(text("Words in screen/view names that mean Reels:", 12));
        reelWords = edit(p.getString(Prefs.KEY_REEL_WORDS, Prefs.DEFAULT_REEL_WORDS));
        col.addView(reelWords);
        col.addView(text("Words in button labels that mean Reels:", 12));
        labelWords = edit(p.getString(Prefs.KEY_LABEL_WORDS, Prefs.DEFAULT_LABEL_WORDS));
        col.addView(labelWords);
        col.addView(text("Web addresses that mean Facebook (Messenger's browser only):", 12));
        fbWords = edit(p.getString(Prefs.KEY_FB_WORDS, Prefs.DEFAULT_FB_WORDS));
        col.addView(fbWords);

        col.addView(button("Save words", v -> {
            Prefs.get(this).edit()
                    .putString(Prefs.KEY_REEL_WORDS, reelWords.getText().toString())
                    .putString(Prefs.KEY_LABEL_WORDS, labelWords.getText().toString())
                    .putString(Prefs.KEY_FB_WORDS, fbWords.getText().toString())
                    .apply();
            toast("Saved");
        }));
        col.addView(button("Reset words to defaults", v -> {
            reelWords.setText(Prefs.DEFAULT_REEL_WORDS);
            labelWords.setText(Prefs.DEFAULT_LABEL_WORDS);
            fbWords.setText(Prefs.DEFAULT_FB_WORDS);
            toast("Reset (press Save to keep)");
        }));

        col.addView(button("Clear log", v -> {
            Prefs.get(this).edit().remove(Prefs.KEY_LOG).remove(Prefs.KEY_SCREEN).apply();
            refresh();
        }));

        log = text("", 11);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        col.addView(log);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        status.setText(BlockerService.instance != null
                ? "Blocker is ON"
                : "Blocker is OFF. Press the button below, find \"Grow Up blocker\" and switch it on.");
        SharedPreferences p = Prefs.get(this);
        String screen = p.getString(Prefs.KEY_SCREEN, "");
        log.setText("-- Log --\n" + p.getString(Prefs.KEY_LOG, "")
                + (screen.isEmpty() ? "" : "\n-- Last Messenger screen (inspector) --\n" + screen));
    }

    private TextView text(String s, int sp) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        return t;
    }

    private EditText edit(String s) {
        EditText e = new EditText(this);
        e.setText(s);
        e.setTextSize(13);
        return e;
    }

    private Button button(String s, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setOnClickListener(l);
        return btn;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
