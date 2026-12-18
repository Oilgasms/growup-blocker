package com.growup.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * NOTES: plain text, newest first. Each note is a .txt file on the phone (files/notes); its first line is
 * its title. Writing saves as you go. Hold a note in the list to throw it away.
 */
public class NotesActivity extends ToolActivity {
    private File open;
    private EditText pad;
    private final Runnable save = this::saveNow;

    static File dir(Context c) {
        File f = new File(c.getFilesDir(), "notes");
        if (!f.exists()) f.mkdirs();
        return f;
    }

    static List<File> all(Context c) {
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".txt"));
        List<File> out = new ArrayList<>(fs == null ? new ArrayList<File>() : Arrays.asList(fs));
        out.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return out;
    }

    static String status(Context c) {
        int n = all(c).size();
        return n == 0 ? "empty" : n + (n == 1 ? " note" : " notes");
    }

    static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int got = 0, r;
            while (got < b.length && (r = in.read(b, got, b.length - got)) > 0) got += r;
            return new String(b, 0, got, StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    static String title(String text) {
        String t = text.trim();
        int nl = t.indexOf('\n');
        if (nl >= 0) t = t.substring(0, nl).trim();
        if (t.isEmpty()) return "(empty)";
        return t.length() > 26 ? t.substring(0, 25) + "…" : t;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        list();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveNow();
    }

    @Override
    public void onBackPressed() {
        if (open != null) { saveNow(); open = null; pad = null; hideKeys(); list(); return; }
        super.onBackPressed();
    }

    private void list() {
        open = null;
        pad = null;
        List<File> fs = all(this);
        top("Notes", fs.isEmpty() ? "nothing written yet" : fs.size() + (fs.size() == 1 ? " note" : " notes") + " · newest first");
        View first = row("+ new note", "▸", true, v -> edit(new File(dir(this), "n" + System.currentTimeMillis() + ".txt")), "new");
        SimpleDateFormat today = new SimpleDateFormat("h:mma", Locale.US), older = new SimpleDateFormat("d MMM", Locale.US);
        if (!fs.isEmpty()) label("ALL NOTES");
        for (final File f : fs) {
            long t = f.lastModified();
            String when = android.text.format.DateUtils.isToday(t) ? today.format(new Date(t)).toLowerCase(Locale.US) : older.format(new Date(t)).toLowerCase(Locale.US);
            LinearLayout r = row(title(read(f)), when, false, v -> edit(f), "note:" + f.getName());
            r.setOnLongClickListener(v -> { bin(f); return true; });
        }
        para("Hold a note to throw it away.", FADE, 10);
        first.requestFocus();
    }

    private void bin(final File f) {
        new AlertDialog.Builder(this)
                .setMessage("Throw away “" + title(read(f)) + "”?")
                .setPositiveButton("Throw away", (dl, w) -> { f.delete(); list(); })
                .setNegativeButton("Keep", null).show();
    }

    /** The page: one big box of mono text that saves itself. */
    private void edit(File f) {
        open = f;
        top(f.exists() ? title(read(f)) : "New note", "saves as you type · back when done");
        pad = new EditText(this);
        pad.setText(f.exists() ? read(f) : "");
        pad.setTypeface(Typeface.MONOSPACE);
        pad.setTextSize(13);
        pad.setTextColor(INK);
        pad.setHintTextColor(FADE);
        pad.setHint("first line is the title…");
        pad.setGravity(Gravity.TOP | Gravity.START);
        pad.setBackground(null);
        pad.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        pad.setSingleLine(false);
        pad.setMinLines(14);
        pad.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        body.addView(pad, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        pad.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { h.removeCallbacks(save); h.postDelayed(save, 800); }
        });
        pad.setSelection(pad.length());
        pad.requestFocus();
        h.postDelayed(() -> {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null && pad != null) im.showSoftInput(pad, 0);
        }, 200);
    }

    private void saveNow() {
        h.removeCallbacks(save);
        if (open == null || pad == null) return;
        String t = pad.getText().toString();
        if (t.trim().isEmpty()) { if (open.exists()) open.delete(); return; }   // an empty note isn't kept
        if (open.exists() && read(open).equals(t)) return;                     // unchanged: leave its date alone
        try (FileOutputStream o = new FileOutputStream(open)) {
            o.write(t.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { toast("Couldn't save"); }
    }

    private void hideKeys() {
        InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(scroll.getWindowToken(), 0);
    }
}
