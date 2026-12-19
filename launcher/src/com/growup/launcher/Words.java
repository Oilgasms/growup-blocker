package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/** Words you looked up and kept: the whole answer, so they read back with no signal. Newest first. */
final class Words {
    private Words() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("words", Context.MODE_PRIVATE); }

    /** Can this answer be kept? Dictionary and Wikipedia answers. */
    static boolean keepable(Ask.Answer a) {
        return a != null && ("DEFINE".equals(a.kind) || "WIKIPEDIA".equals(a.kind)) && !a.title.isEmpty();
    }

    /** "ephemeral  /ɪˈfɛm(ə)ɹəl/" → "ephemeral". */
    static String word(Ask.Answer a) {
        String t = a.title;
        int sp = t.indexOf("  ");
        return (sp > 0 ? t.substring(0, sp) : t).trim();
    }

    private static String key(String w) { return w.toLowerCase(Locale.ROOT).trim(); }

    static JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static int count(Context c) { return all(c).length(); }

    static boolean saved(Context c, Ask.Answer a) { return a != null && find(all(c), key(word(a))) >= 0; }

    private static int find(JSONArray l, String k) {
        for (int i = 0; i < l.length(); i++) if (k.equals(key(l.optJSONObject(i).optString("w")))) return i;
        return -1;
    }

    static void save(Context c, Ask.Answer a) {
        try {
            JSONArray l = all(c);
            String w = word(a);
            int at = find(l, key(w));
            JSONArray out = new JSONArray();
            out.put(new JSONObject().put("w", w).put("at", System.currentTimeMillis()).put("a", a.encode()));
            for (int i = 0; i < l.length(); i++) if (i != at) out.put(l.get(i));
            prefs(c).edit().putString("list", out.toString()).apply();
        } catch (Exception ignored) {}
    }

    static void remove(Context c, String w) {
        JSONArray l = all(c), out = new JSONArray();
        String k = key(w);
        for (int i = 0; i < l.length(); i++) if (!k.equals(key(l.optJSONObject(i).optString("w")))) out.put(l.opt(i));
        prefs(c).edit().putString("list", out.toString()).apply();
    }

    /** The first line of meaning, for the list: "adjective · lasting a very short time". */
    static String gist(Ask.Answer a) {
        for (String l : a.lines) {
            if (l.isEmpty() || "@#~+=>%".indexOf(l.charAt(0)) >= 0) continue;
            return l.replaceAll("\\{([^}|]*)(\\|[^}]*)?\\}", "$1");
        }
        return "";
    }
}
