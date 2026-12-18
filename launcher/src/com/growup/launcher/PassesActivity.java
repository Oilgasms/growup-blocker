package com.growup.launcher;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * PASSES: your cards and tickets as codes on the screen. Add one from a photo or screenshot (the code is
 * read off it) or by typing the number; open it to show the code full-screen, crisp, for the scanner.
 * Everything stays on the phone.
 */
public class PassesActivity extends ToolActivity {
    private static final int PICK = 7;
    private String pendingName = "";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("passes", MODE_PRIVATE); }

    static JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private void save(JSONArray a) { prefs(this).edit().putString("list", a.toString()).apply(); }

    static int count(Context c) { return all(c).length(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        home();
    }

    @Override
    public void onBackPressed() {
        if (showing) { showing = false; plain(); home(); return; }
        super.onBackPressed();
    }

    private boolean showing;

    private void home() {
        top("Passes", "gym · library · tickets");
        final JSONArray a = all(this);
        for (int i = 0; i < a.length(); i++) {
            final int idx = i;
            JSONObject o = a.optJSONObject(i);
            String f = o.optString("f");
            LinearLayout r = row(o.optString("n"), f.equals("QR_CODE") || f.equals("AZTEC") || f.equals("PDF_417") || f.equals("DATA_MATRIX")
                    ? "code ▸" : "show ▸", false, new View.OnClickListener() { public void onClick(View v) { show(idx); } }, "pass:" + i);
            r.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { askDelete(idx); return true; }
            });
        }
        row("+ add a pass", "", true, new View.OnClickListener() { public void onClick(View v) { add(); } }, "add");
        if (a.length() == 0)
            para("Add your gym card, library card or a boarding pass: from a photo or screenshot of its code, "
                    + "or by typing the number under a barcode.", FADE, 10);
        else para("hold a pass to delete it", FADE, 9);
    }

    private void askDelete(final int idx) {
        final JSONArray a = all(this);
        new AlertDialog.Builder(this).setMessage("Delete " + a.optJSONObject(idx).optString("n") + "?")
                .setPositiveButton("Delete", (dlg, w) -> {
                    JSONArray b = new JSONArray();
                    for (int i = 0; i < a.length(); i++) if (i != idx) b.put(a.opt(i));
                    save(b);
                    home();
                })
                .setNegativeButton("Keep", null).show();
    }

    // ---------------------------------------------------------------- add
    private void add() {
        top("Add a pass", "name it, then give it the code");
        final EditText name = field("name (e.g. gym card)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        button("FROM A PHOTO OR SCREENSHOT", v -> {
            pendingName = name.getText().toString().trim();
            Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(Intent.createChooser(i, "A picture of the code"), PICK); }
            catch (Exception e) { toast("Nothing to pick a picture with"); }
        }, "photo");
        label("OR TYPE THE NUMBER UNDER THE BARCODE");
        final EditText num = field("number", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        button("SAVE AS A BARCODE", v -> {
            String n = num.getText().toString().trim();
            if (n.isEmpty()) { toast("Type the number first"); return; }
            store(name.getText().toString().trim(), guessFormat(n), n);
        }, "number");
        para("Boarding passes, tickets and QR codes come from a photo or screenshot. A card with a plain "
                + "barcode can also be typed.", FADE, 9.5f);
        name.requestFocus();
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTypeface(Fonts.mono(this));
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setTextColor(INK);
        e.setHint(hint);
        e.setInputType(type);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setStroke(Math.max(1, (int) (2 * d)), INK);
        e.setBackground(g);
        int pp = (int) (10 * d);
        e.setPadding(pp, pp, pp, pp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (8 * d);
        body.addView(e, lp);
        return e;
    }

    /** All digits of the right length: EAN/UPC; otherwise Code 128, which takes anything. */
    private static String guessFormat(String n) {
        if (n.matches("\\d{13}")) return "EAN_13";
        if (n.matches("\\d{12}")) return "UPC_A";
        if (n.matches("\\d{8}")) return "EAN_8";
        return "CODE_128";
    }

    private void store(String name, String format, String text) {
        try {
            JSONArray a = all(this);
            if (name.isEmpty()) name = "pass " + (a.length() + 1);
            a.put(new JSONObject().put("n", name).put("f", format).put("t", text));
            save(a);
            show(a.length() - 1);
        } catch (Exception e) {
            toast("Couldn't save it");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri u = data.getData();
        toast("Reading the code…");
        new Thread(() -> {
            final Result r = decode(PassesActivity.this, u);
            h.post(() -> {
                if (r == null) { toast("Couldn't find a code in that picture. Try a closer, sharper one."); return; }
                store(pendingName, r.getBarcodeFormat().name(), r.getText());
            });
        }).start();
    }

    static Result decode(Context c, Uri u) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            InputStream in = c.getContentResolver().openInputStream(u);
            BitmapFactory.decodeStream(in, null, o);
            in.close();
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / s > 2400) s *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            in = c.getContentResolver().openInputStream(u);
            Bitmap bm = BitmapFactory.decodeStream(in, null, o);
            in.close();
            if (bm == null) return null;
            int w = bm.getWidth(), hh = bm.getHeight();
            int[] px = new int[w * hh];
            bm.getPixels(px, 0, w, 0, 0, w, hh);
            RGBLuminanceSource src = new RGBLuminanceSource(w, hh, px);
            Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
            hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
            MultiFormatReader reader = new MultiFormatReader();
            try { return reader.decode(new BinaryBitmap(new HybridBinarizer(src)), hints); } catch (Exception ignored) {}
            try { return reader.decode(new BinaryBitmap(new GlobalHistogramBinarizer(src)), hints); } catch (Exception ignored) {}
            try { return reader.decode(new BinaryBitmap(new HybridBinarizer(src.rotateCounterClockwise())), hints); } catch (Exception ignored) {}
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- show
    private void show(int idx) {
        JSONObject o = all(this).optJSONObject(idx);
        if (o == null) { home(); return; }
        showing = true;
        top(o.optString("n"), "show this to the scanner · back to close");
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 1f;                                     // full brightness, where there's a light
        getWindow().setAttributes(lp);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int avail = getResources().getDisplayMetrics().widthPixels - (int) (40 * d);
        Bitmap code = render(o.optString("f"), o.optString("t"), avail);
        if (code != null) {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(code);
            iv.setFocusable(true);                                    // so the d-pad sits here, not on BACK
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ip.topMargin = (int) (24 * d);
            iv.setAdjustViewBounds(true);
            body.addView(iv, ip);
            iv.requestFocus();
        }
        android.widget.TextView t = text(code == null ? 22 : 13, INK, code == null);
        t.setGravity(Gravity.CENTER);
        t.setLetterSpacing(0.15f);
        String val = o.optString("t");
        t.setText(code != null && val.length() > 40 ? "" : val);       // a long QR payload is noise
        t.setPadding(0, (int) (12 * d), 0, 0);
        body.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void plain() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** The code drawn at whole-pixel module sizes, so every bar has a hard edge. */
    static Bitmap render(String format, String text, int width) {
        try {
            BarcodeFormat f = BarcodeFormat.valueOf(format);
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 2);
            BitMatrix m = new MultiFormatWriter().encode(text, f, 0, 0, hints);
            boolean twoD = f == BarcodeFormat.QR_CODE || f == BarcodeFormat.AZTEC || f == BarcodeFormat.DATA_MATRIX;
            int sx = Math.max(1, width / m.getWidth());
            int sy = twoD ? sx : (f == BarcodeFormat.PDF_417 ? sx * 3 : 1);
            int w = m.getWidth() * sx;
            int hh = twoD || f == BarcodeFormat.PDF_417 ? m.getHeight() * sy : Math.max(width / 3, 120);
            Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
            int[] row = new int[w];
            for (int y = 0; y < hh; y++) {
                int my = twoD || f == BarcodeFormat.PDF_417 ? y / sy : m.getHeight() / 2;
                for (int x = 0; x < w; x++) row[x] = m.get(x / sx, Math.min(my, m.getHeight() - 1)) ? 0xFF000000 : 0xFFFFFFFF;
                b.setPixels(row, 0, w, 0, y, w, 1);
            }
            return b;
        } catch (Throwable e) {
            return null;                                               // a format that can only be read: show the text
        }
    }
}
