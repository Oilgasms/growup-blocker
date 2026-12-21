package com.growup.launcher;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;

import java.util.List;

/** GROCERIES: OK ticks a thing off; ticked things stay crossed out until you clear them. Add here or from the computer. */
public class GroceriesActivity extends ToolActivity {

    @Override protected void onCreate(Bundle b) { super.onCreate(b); render(null); }

    @Override protected void onResume() { super.onResume(); render(focusTag()); }

    private String focusTag() {
        android.view.View f = getCurrentFocus();
        return f != null && f.getTag() instanceof String ? (String) f.getTag() : null;
    }

    private void render(String focus) {
        List<Groceries.Item> l = Groceries.load(this);
        int left = 0, ticked = 0;
        for (Groceries.Item i : l) if (i.done) ticked++; else left++;
        top("Groceries", left == 0 ? (ticked > 0 ? "all got" : "nothing on it") : left + " to get");
        for (int i = 0; i < l.size(); i++) {
            final int at = i;
            Groceries.Item it = l.get(i);
            android.widget.LinearLayout r = row((it.done ? "☑ " : "☐ ") + it.text, "", !it.done, v -> {
                Groceries.toggle(this, at);
                render("g:" + at);
            }, "g:" + i);
            if (it.done) {
                android.widget.TextView t = (android.widget.TextView) r.getChildAt(0);
                t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            }
            r.setOnLongClickListener(v -> { Groceries.remove(this, at); render("g:" + Math.max(0, at - 1)); return true; });
        }
        if (l.isEmpty()) para("Add things here, or from the computer page's LISTS tab.", FADE, 11);
        label("");
        row("+ add", "", false, v -> add(), "add");
        if (ticked > 0) row("clear the ticked ones", String.valueOf(ticked), false, v -> { Groceries.clearTicked(this); render("add"); }, "clear");
        para("OK ticks off · hold to take one off", FADE, 9);
        String f = focus != null && body.findViewWithTag(focus) != null ? focus : l.isEmpty() ? "add" : "g:0";
        if (body.findViewWithTag(f) != null) body.findViewWithTag(f).requestFocus();
    }

    private void add() {
        final EditText e = new EditText(this);
        e.setHint("milk, eggs… (commas for several)");
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setTypeface(Fonts.mono(this));
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Add to groceries").setView(e)
                .setPositiveButton("Add", (d, w) -> {
                    for (String s : e.getText().toString().split(",")) Groceries.add(this, s);
                    render("add");
                })
                .setNegativeButton("Cancel", null).create();
        dlg.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dlg.show();
        Contrast.watch(dlg.getWindow());
        e.requestFocus();
    }
}
