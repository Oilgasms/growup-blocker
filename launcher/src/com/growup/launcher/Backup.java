package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Everything the launcher remembers, in one file to keep on the computer: every settings file (French cards and
 * hours, alarms, lists, streaks, links) and every note. Voice memos and photos aren't in it (they're big, and the
 * computer page already saves them one by one).
 *
 * Left out on purpose: computer sign-ins (texts_server) and the Spotify sign-in, which are keys, not your data.
 * Sign in again after a restore.
 */
final class Backup {
    private Backup() {}

    private static final Set<String> SKIP = new HashSet<>(java.util.Arrays.asList("texts_server", "spotify"));

    private static File prefsDir(Context c) { return new File(c.getApplicationInfo().dataDir, "shared_prefs"); }

    static String make(Context c) throws Exception {
        JSONObject prefs = new JSONObject();
        java.util.List<File> files = new java.util.ArrayList<>();
        for (File dir : new File[]{prefsDir(c), Clock.deviceDir(c)}) {   // the clock's file sits in device storage
            File[] fs = dir.listFiles();
            if (fs != null) files.addAll(java.util.Arrays.asList(fs));
        }
        for (File f : files) {
            String n = f.getName();
            if (!n.endsWith(".xml")) continue;
            n = n.substring(0, n.length() - 4);
            if (SKIP.contains(n)) continue;
            JSONObject one = new JSONObject();
            for (Map.Entry<String, ?> e : Clock.prefs(c, n).getAll().entrySet()) {
                Object v = e.getValue();
                String t = v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l"
                        : v instanceof Float ? "f" : v instanceof String ? "s" : v instanceof Set ? "set" : null;
                if (t == null) continue;
                Object out = v instanceof Set ? new JSONArray((Set<?>) v) : v instanceof Float ? (double) (Float) v : v;
                one.put(e.getKey(), new JSONArray().put(t).put(out));
            }
            prefs.put(n, one);
        }
        JSONObject notes = new JSONObject();
        File[] ns = NotesActivity.dir(c).listFiles();
        if (ns != null) for (File f : ns) {
            if (!f.isFile() || !f.getName().endsWith(".txt")) continue;
            try (FileInputStream in = new FileInputStream(f)) {
                notes.put(f.getName(), new String(Desk.readAll(in, f.length()), StandardCharsets.UTF_8));
            }
        }
        return new JSONObject().put("app", "GrowUpLauncher").put("v", 1).put("at", System.currentTimeMillis())
                .put("prefs", prefs).put("notes", notes).toString();
    }

    /** Puts a backup back: each settings file is replaced whole; notes are added (same name: replaced). */
    static JSONObject restore(Context c, String json) throws Exception {
        JSONObject b;
        try { b = new JSONObject(json); } catch (Exception e) { return Desk.err("That isn't a backup file."); }
        if (!"GrowUpLauncher".equals(b.optString("app"))) return Desk.err("That isn't a phonesmart backup file.");
        JSONObject prefs = b.optJSONObject("prefs"), notes = b.optJSONObject("notes");
        int files = 0, keys = 0, wrote = 0;
        if (prefs != null) for (Iterator<String> it = prefs.keys(); it.hasNext(); ) {
            String n = it.next();
            if (SKIP.contains(n) || !n.matches("[A-Za-z0-9_.\\-]{1,80}")) continue;
            JSONObject one = prefs.optJSONObject(n);
            if (one == null) continue;
            SharedPreferences.Editor ed = Clock.prefs(c, n).edit().clear();
            for (Iterator<String> ks = one.keys(); ks.hasNext(); ) {
                String k = ks.next();
                JSONArray tv = one.optJSONArray(k);
                if (tv == null || tv.length() < 2) continue;
                switch (tv.optString(0)) {
                    case "b": ed.putBoolean(k, tv.optBoolean(1)); break;
                    case "i": ed.putInt(k, tv.optInt(1)); break;
                    case "l": ed.putLong(k, tv.optLong(1)); break;
                    case "f": ed.putFloat(k, (float) tv.optDouble(1)); break;
                    case "s": ed.putString(k, tv.optString(1)); break;
                    case "set": {
                        JSONArray a = tv.optJSONArray(1);
                        Set<String> s = new HashSet<>();
                        if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
                        ed.putStringSet(k, s);
                        break;
                    }
                    default: continue;
                }
                keys++;
            }
            if (n.equals(Clock.PREFS)) ed.putBoolean("moved", true);   // it lives in device storage already
            ed.commit();
            files++;
        }
        try { Clock.schedule(c); } catch (Exception ignored) {}         // the restored alarms, set
        if (notes != null) for (Iterator<String> it = notes.keys(); it.hasNext(); ) {
            String n = it.next();
            if (!n.matches("[A-Za-z0-9_.\\-]{1,80}\\.txt")) continue;
            try (FileOutputStream o = new FileOutputStream(new File(NotesActivity.dir(c), n))) {
                o.write(notes.optString(n).getBytes(StandardCharsets.UTF_8));
            }
            wrote++;
        }
        return Desk.ok().put("files", files).put("keys", keys).put("notes", wrote);
    }
}
