package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The TODAY page's to-do list. Kept on the phone only. Ticked items are cleared the next day,
 * unticked ones carry over.
 */
final class Todos {
    private Todos() {}

    static final class Item {
        final String text;
        final boolean done;
        Item(String text, boolean done) { this.text = text; this.done = done; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("todos", Context.MODE_PRIVATE);
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    static List<Item> load(Context c) {
        SharedPreferences p = prefs(c);
        List<Item> out = new ArrayList<Item>();
        boolean newDay = !today().equals(p.getString("day", ""));
        for (String line : p.getString("items", "").split("\n")) {
            if (line.length() < 2) continue;
            boolean done = line.charAt(0) == 'x';
            if (done && newDay) continue;                 // yesterday's ticked items are gone
            out.add(new Item(line.substring(2), done));
        }
        if (newDay) save(c, out);
        return out;
    }

    static void save(Context c, List<Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Item i : items) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(i.done ? "x " : "- ").append(i.text.replace('\n', ' '));
        }
        prefs(c).edit().putString("items", sb.toString()).putString("day", today()).apply();
    }

    static void add(Context c, String text) {
        text = text.trim();
        if (text.isEmpty()) return;
        List<Item> l = load(c);
        l.add(new Item(text, false));
        save(c, l);
    }

    static void toggle(Context c, int index) {
        List<Item> l = load(c);
        if (index < 0 || index >= l.size()) return;
        Item i = l.get(index);
        l.set(index, new Item(i.text, !i.done));
        save(c, l);
    }

    static void remove(Context c, int index) {
        List<Item> l = load(c);
        if (index < 0 || index >= l.size()) return;
        l.remove(index);
        save(c, l);
    }
}
