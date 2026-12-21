package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The grocery list: added from the computer or the phone, ticked off in the shop. Ticked items stay (crossed out)
 *  until "clear the ticked ones", so a list half-done at the store survives the night. */
final class Groceries {
    private Groceries() {}

    static final class Item {
        final String text;
        final boolean done;
        Item(String text, boolean done) { this.text = text; this.done = done; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("groceries", Context.MODE_PRIVATE); }

    static synchronized List<Item> load(Context c) {
        List<Item> out = new ArrayList<>();
        for (String line : prefs(c).getString("items", "").split("\n")) {
            if (line.length() < 2) continue;
            out.add(new Item(line.substring(2), line.charAt(0) == 'x'));
        }
        return out;
    }

    static synchronized void save(Context c, List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(i.done ? "x " : "- ").append(i.text.replace('\n', ' '));
        }
        prefs(c).edit().putString("items", sb.toString()).apply();
    }

    static synchronized void add(Context c, String text) {
        text = text.trim().replaceFirst("^[-*•]\\s*", "");
        if (text.isEmpty()) return;
        List<Item> l = load(c);
        for (Item i : l) if (!i.done && i.text.equalsIgnoreCase(text)) return;     // already on it
        l.add(new Item(text, false));
        save(c, l);
    }

    static synchronized void toggle(Context c, int index) {
        List<Item> l = load(c);
        if (index < 0 || index >= l.size()) return;
        Item i = l.get(index);
        l.set(index, new Item(i.text, !i.done));
        save(c, l);
    }

    static synchronized void remove(Context c, int index) {
        List<Item> l = load(c);
        if (index < 0 || index >= l.size()) return;
        l.remove(index);
        save(c, l);
    }

    static synchronized void clearTicked(Context c) {
        List<Item> l = load(c), out = new ArrayList<>();
        for (Item i : l) if (!i.done) out.add(i);
        save(c, out);
    }

    static String status(Context c) {
        int left = 0;
        for (Item i : load(c)) if (!i.done) left++;
        return left == 0 ? "empty" : left + " to get";
    }
}
