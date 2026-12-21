package com.growup.launcher;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * FROM YOUR COMPUTER: what the computer page sent. Words can become a note, a to do or groceries; pictures show
 * here (and are in Photos), PDFs open in the reader, sound plays, and anything else waits in Downloads.
 */
public class DropsActivity extends ToolActivity {
    private long open = -1;
    private MediaPlayer player;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); list(null); }

    @Override protected void onResume() { super.onResume(); if (open < 0) list(currentTag()); }

    @Override protected void onPause() { super.onPause(); stopPlaying(); }

    @Override public void onBackPressed() {
        if (open >= 0) { long id = open; open = -1; stopPlaying(); list("d:" + id); }
        else super.onBackPressed();
    }

    private String currentTag() {
        android.view.View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private void list(String focus) {
        JSONArray l = Drops.all(this);
        top("From computer", l.length() == 0 ? "nothing yet" : l.length() + (l.length() == 1 ? " thing" : " things"));
        if (l.length() == 0) {
            para("Turn on texts on computer (TOOLS ▸ people), open the address on the computer, and use its DROP tab: "
                    + "type or paste words, or drag files in. They land here.", FADE, 11);
            row("open texts on computer", "▸", false, v -> startActivity(new Intent(this, TextsActivity.class)), "texts");
            return;
        }
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            final long id = o.optLong("id");
            boolean file = "file".equals(o.optString("k"));
            String left = file ? icon(o) + " " + o.optString("name") : firstLine(o.optString("text"));
            LinearLayout r = row(left, (o.optBoolean("seen") ? "" : "new · ") + when(o.optLong("at")) + " ▸", !o.optBoolean("seen"), v -> read(id), "d:" + id);
            r.setOnLongClickListener(v -> { forget(id); return true; });
        }
        para("hold one to let it go", FADE, 9);
        if (focus != null && body.findViewWithTag(focus) != null) body.findViewWithTag(focus).requestFocus();
        else {
            android.view.View first = body.findViewWithTag("d:" + l.optJSONObject(0).optLong("id"));
            if (first != null) first.requestFocus();
        }
    }

    private void read(long id) {
        JSONObject o = Drops.get(this, id);
        if (o == null) { list(null); return; }
        Drops.seen(this, id);
        open = id;
        boolean file = "file".equals(o.optString("k"));
        String mime = o.optString("mime");
        top(file ? o.optString("name") : "Words", "sent " + when(o.optLong("at")) + (file ? " · " + size(o.optLong("size")) : ""));
        String focus = null;
        if (!file) {
            final String text = o.optString("text");
            para(text, INK, 13).setTextIsSelectable(false);
            label("KEEP IT AS");
            row("a note", "▸", false, v -> { saveNote(text); toast("Saved as a note"); }, "note");
            row("to do" + (text.contains("\n") ? " (a line each)" : ""), "▸", false, v -> {
                for (String line : text.split("\n")) Todos.add(this, line);
                toast("Added to to do");
            }, "todo");
            row("groceries" + (text.contains("\n") ? " (a line each)" : ""), "▸", false, v -> {
                for (String line : text.split("\n")) Groceries.add(this, line);
                toast("Added to groceries");
            }, "groc");
            row("copy it", "▸", false, v -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("from computer", text));
                toast("Copied");
            }, "copy");
            focus = "note";
        } else if ("note".equals(mime)) {
            para("This text file is now a note.", FADE, 11);
            row("open notes", "▸", false, v -> startActivity(new Intent(this, NotesActivity.class)), "notes");
            focus = "notes";
        } else if (mime.startsWith("image/")) {
            final Uri u = Uri.parse(o.optString("uri"));
            ImageView iv = new ImageView(this);
            iv.setAdjustViewBounds(true);
            body.addView(iv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            new Thread(() -> {
                Bitmap b = picture(u, getResources().getDisplayMetrics().widthPixels);
                h.post(() -> { if (b != null) iv.setImageBitmap(b); else para("The picture isn't there any more.", FADE, 11); });
            }).start();
            small("It's in Photos too (Pictures ▸ From computer).");
            row("open photos", "▸", false, v -> startActivity(new Intent(this, PhotosActivity.class)), "photos");
            focus = "photos";
        } else if (mime.equals("application/pdf")) {
            final String uri = o.optString("uri");
            row("read it", "▸", true, v -> startActivity(new Intent(this, PdfActivity.class).putExtra("uri", uri)
                    .putExtra("title", o.optString("name"))), "pdf");
            small("Saved in Downloads ▸ From computer.");
            focus = "pdf";
        } else if (mime.startsWith("audio/")) {
            final Uri u = Uri.parse(o.optString("uri"));
            row(player != null ? "stop" : "play it", player != null ? "■" : "▶", true, v -> { toggle(u); read(id); }, "play");
            small("Saved in Music ▸ From computer.");
            focus = "play";
        } else {
            para("The launcher can't open this kind of file. It's saved in Downloads ▸ From computer.", FADE, 11);
        }
        label("");
        row("let it go", "", false, v -> forget(id), "forget");
        if (focus == null) focus = "forget";
        if (body.findViewWithTag(focus) != null) body.findViewWithTag(focus).requestFocus();
    }

    private void forget(long id) {
        JSONObject o = Drops.get(this, id);
        if (o == null) return;
        boolean file = "file".equals(o.optString("k")) && !"note".equals(o.optString("mime")) && !o.optString("uri").isEmpty();
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setMessage(file ? "Take “" + o.optString("name") + "” off this list? The file can stay on the phone or go." : "Let this go?")
                .setNegativeButton("Keep", null);
        if (file) {
            b.setPositiveButton("Off the list", (d, w) -> done(id));
            b.setNeutralButton("Delete the file too", (d, w) -> {
                try { getContentResolver().delete(Uri.parse(o.optString("uri")), null, null); } catch (Exception ignored) {}
                done(id);
            });
        } else b.setPositiveButton("Let it go", (d, w) -> done(id));
        android.app.AlertDialog dlg = b.show();
        Contrast.watch(dlg.getWindow());
    }

    private void done(long id) {
        Drops.remove(this, id);
        stopPlaying();
        open = -1;
        list(null);
    }

    private void saveNote(String text) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(NotesActivity.dir(this), "n" + System.currentTimeMillis() + ".txt"))) {
            o.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) { toast("Couldn't save it"); }
    }

    private void toggle(Uri u) {
        if (player != null) { stopPlaying(); return; }
        try {
            player = new MediaPlayer();
            player.setDataSource(this, u);
            player.setOnCompletionListener(mp -> { stopPlaying(); if (open >= 0) read(open); });
            player.prepare();
            player.start();
        } catch (Exception e) {
            stopPlaying();
            toast("Couldn't play it");
        }
    }

    private void stopPlaying() {
        if (player == null) return;
        try { player.release(); } catch (Exception ignored) {}
        player = null;
    }

    private Bitmap picture(Uri u, int w) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (o.outWidth / (s * 2) >= w) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            try (InputStream in = getContentResolver().openInputStream(u)) { return BitmapFactory.decodeStream(in, null, o2); }
        } catch (Exception e) { return null; }
    }

    private void small(String s) { para(s, FADE, 9.5f); }

    private static String icon(JSONObject o) {
        String m = o.optString("mime");
        return m.equals("note") ? "✎" : m.startsWith("image/") ? "▣" : m.startsWith("audio/") ? "♪" : m.equals("application/pdf") ? "▤" : "▢";
    }

    private static String firstLine(String t) {
        String f = t.trim().split("\n")[0];
        return f.length() > 40 ? f.substring(0, 39) + "…" : f;
    }

    private static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return Math.round(b / 1024.0) + " KB";
        return String.format(Locale.US, "%.1f MB", b / 1048576.0);
    }

    private static String when(long t) {
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "just now";
        if (m < 60) return m + " min ago";
        if (m < 24 * 60) return (m / 60) + " h ago";
        return new SimpleDateFormat("d MMM", Locale.US).format(new Date(t)).toLowerCase(Locale.US);
    }
}
