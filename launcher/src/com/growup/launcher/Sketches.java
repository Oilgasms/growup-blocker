package com.growup.launcher;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Drawing, a little every day. A sketch in your notebook counts whether or not you photograph it; if you do,
 * pick the photo (the check-in shows that day's) and a copy goes in the diary, kept on the phone, so your year of
 * sketches is there even if the camera roll isn't. A prompt a day for when you don't know what to draw.
 */
final class Sketches {
    private Sketches() {}

    static final String[] PROMPTS = {
            "your coffee cup", "your left hand", "a doorway", "the view from a window", "your shoes", "a tree, just its outline",
            "something on your desk", "a stranger's posture", "your keys", "a chair", "a bird", "the sky, in five lines",
            "something you ate today", "a plant", "the mountains, from memory", "a face in three minutes", "your bike",
            "a corner of the room", "a building across the street", "the dog (any dog)", "a cloud", "something old",
            "a light switch", "your favourite mug", "a stack of books", "a sock, crumpled", "a pine cone", "the moon",
            "your reflection", "a street sign", "a teapot", "a leaf, up close", "something round", "a shadow",
            "a ticket or receipt", "your jacket on a hook", "a car, from the side", "the kettle", "a hand holding something",
            "the bottom of a staircase", "a snowbank", "a fence", "your notebook, drawn in your notebook", "a lamp",
            "an onion cut in half", "a person reading", "a rock", "a raven", "the top of your head (good luck)",
            "a tool", "something blue (in pencil)", "a window at night", "a coat on a chair", "your phone, face down",
            "a river, in ten lines", "a bowl of fruit", "the thing you're worried about, as a small creature",
            "the church across town", "a candle", "the first thing you see when you look up"};

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("sketches", Context.MODE_PRIVATE); }

    static String iso(Calendar k) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(k.getTime()); }

    /** The day's prompt: the same all day, a different one each day, all 60 before any comes round again. */
    static String prompt(Calendar k) {
        long local = k.getTimeInMillis() + k.getTimeZone().getOffset(k.getTimeInMillis());
        long day = Math.floorDiv(local, 86400_000L);                      // days since 1970, here: no jump at New Year
        return PROMPTS[(int) Math.floorMod(day * 37L, (long) PROMPTS.length)];
    }

    static String prompt() { return prompt(Calendar.getInstance()); }

    static synchronized JSONObject all(Context c) {
        try { return new JSONObject(p(c).getString("kept", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static JSONArray on(Context c, String d) {
        JSONArray a = all(c).optJSONArray(d);
        return a == null ? new JSONArray() : a;
    }

    static File file(Context c, String id) { return new File(new File(c.getFilesDir(), "sketches"), id.replaceAll("[^a-z0-9]", "") + ".jpg"); }

    /** Drew (or didn't) on day d: the habit. */
    static void drew(Context c, String d, boolean yes) {
        Habits.said(c, d, "draw", yes ? "y" : "n");
        if (yes) Streaks.markOn(c, "draw", d);
    }

    /** Camera photos taken on day d, newest first (their MediaStore ids), at most 12. */
    static List<Long> photosOn(Context c, String d) {
        List<Long> out = new ArrayList<>();
        if (!Roll.allowed(c)) return out;
        Cursor q = null;
        try {
            Calendar k = Calendar.getInstance();
            k.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d));
            long from = k.getTimeInMillis();
            k.add(Calendar.DAY_OF_YEAR, 1);
            long to = k.getTimeInMillis();
            q = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, new String[]{"_id", "datetaken", "date_added"},
                    "(datetaken >= ? AND datetaken < ?) OR (datetaken IS NULL AND date_added >= ? AND date_added < ?)",
                    new String[]{String.valueOf(from), String.valueOf(to), String.valueOf(from / 1000), String.valueOf(to / 1000)}, "date_added DESC");
            while (q != null && q.moveToNext() && out.size() < 12) out.add(q.getLong(0));
        } catch (Exception ignored) {
        } finally { if (q != null) q.close(); }
        return out;
    }

    static Uri uri(long id) { return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id); }

    /** A photo, scaled to at most `max` px across (EXIF turn honoured). Null if it can't be read. */
    static Bitmap load(Context c, Uri u, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = c.getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(in, null, o); }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap b;
            try (InputStream in = c.getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(in, null, o2); }
            if (b == null) return null;
            int turn = 0;
            try (InputStream in = c.getContentResolver().openInputStream(u)) {
                int or = new android.media.ExifInterface(in).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
                turn = or == 6 ? 90 : or == 3 ? 180 : or == 8 ? 270 : 0;
            } catch (Exception ignored) {}
            float f = Math.min(1f, max / (float) Math.max(b.getWidth(), b.getHeight()));
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.postScale(f, f);
            m.postRotate(turn);
            return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        } catch (Exception e) { return null; }
    }

    /** Keep photo `mediaId` as day d's sketch: a copy (1400 px) into the phone's files, and the habit marked. */
    static synchronized JSONObject keep(Context c, String d, long mediaId) {
        try {
            JSONArray day = on(c, d);
            for (int i = 0; i < day.length(); i++) if (day.getJSONObject(i).optLong("m") == mediaId) { drew(c, d, true); return Desk.ok(); }
            Bitmap b = load(c, uri(mediaId), 1400);
            if (b == null) return Desk.err("Couldn't read that photo.");
            String id = Long.toString(System.currentTimeMillis(), 36);
            File f = file(c, id);
            f.getParentFile().mkdirs();
            try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.JPEG, 88, o); }
            JSONObject all = all(c);
            JSONArray a = all.optJSONArray(d);
            if (a == null) all.put(d, a = new JSONArray());
            Calendar k = Calendar.getInstance();
            k.setTime(new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d));
            a.put(new JSONObject().put("id", id).put("m", mediaId).put("prompt", prompt(k)));
            p(c).edit().putString("kept", all.toString()).apply();
            drew(c, d, true);
            return Desk.ok().put("id", id);
        } catch (Exception e) { return Desk.err("Couldn't keep that."); }
    }

    static synchronized JSONObject remove(Context c, String d, String id) {
        try {
            JSONObject all = all(c);
            JSONArray a = all.optJSONArray(d), out = new JSONArray();
            for (int i = 0; a != null && i < a.length(); i++) {
                if (a.getJSONObject(i).optString("id").equals(id)) { file(c, id).delete(); continue; }
                out.put(a.getJSONObject(i));
            }
            if (out.length() == 0) all.remove(d); else all.put(d, out);
            p(c).edit().putString("kept", all.toString()).apply();
            return Desk.ok();
        } catch (Exception e) { return Desk.err("Couldn't take that off."); }
    }

    /** Every kept sketch, newest first: [{d, id, prompt}]. */
    static JSONArray book(Context c) {
        JSONObject all = all(c);
        List<String> days = new ArrayList<>();
        for (java.util.Iterator<String> it = all.keys(); it.hasNext(); ) days.add(it.next());
        java.util.Collections.sort(days, java.util.Collections.reverseOrder());
        JSONArray out = new JSONArray();
        try {
            for (String d : days) {
                JSONArray a = all.getJSONArray(d);
                for (int i = a.length() - 1; i >= 0; i--) out.put(new JSONObject(a.getJSONObject(i).toString()).put("d", d));
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** A JPEG for the computer: a kept sketch (k=id), or a camera thumbnail (m=mediaId) to pick from. */
    static byte[] jpeg(Context c, java.util.Map<String, String> q) {
        try {
            if (q.get("k") != null) {
                File f = file(c, q.get("k"));
                return f.exists() ? java.nio.file.Files.readAllBytes(f.toPath()) : null;
            }
            long m = Long.parseLong(q.get("m"));
            Bitmap b = load(c, uri(m), 360);
            if (b == null) return null;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 80, bo);
            return bo.toByteArray();
        } catch (Exception e) { return null; }
    }
}
