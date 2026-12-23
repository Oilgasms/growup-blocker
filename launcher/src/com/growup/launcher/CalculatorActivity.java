package com.growup.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CALCULATOR as an adding-machine tape: every number and sign you enter is printed on the tape, so you can
 * check your working; the running answer is printed big under it. Exact decimals (no 0.1 + 0.2 surprises).
 * Number keys and + - * / = on a keyboard work too; hold C to tear off the tape.
 */
public class CalculatorActivity extends ToolActivity {
    private static final int KEEP = 40;                    // lines of tape kept between visits
    private final List<String> tape = new ArrayList<>();
    private BigDecimal acc;                                // the running total
    private char op;                                       // the sign waiting for the next number
    private String entry = "";                             // what you're typing
    private boolean justEquals;
    private LinearLayout tapeBox;
    private TextView big;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("calc", MODE_PRIVATE); }

    static String status(Context c) {
        String last = prefs(c).getString("last", "");
        return last.isEmpty() ? "tape" : last;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String t = prefs(this).getString("tape", "");
        if (!t.isEmpty()) tape.addAll(Arrays.asList(t.split("\n")));
        top("Calculator", "hold C to clear");
        tapeBox = new LinearLayout(this);
        tapeBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(tapeBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View rule = new View(this);
        rule.setBackgroundColor(INK);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(2, (int) (2 * d)));
        rl.topMargin = (int) (4 * d);
        body.addView(rule, rl);
        big = text(34, INK, false);
        big.setTypeface(Fonts.display(this));
        big.setGravity(Gravity.END);
        big.setSingleLine(true);
        body.addView(big, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        String[][] keys = {{"C", "⌫", "%", "÷"}, {"7", "8", "9", "×"}, {"4", "5", "6", "−"}, {"1", "2", "3", "+"}, {"0", ".", "±", "="}};
        TextView five = null;
        for (String[] row : keys) {
            LinearLayout r = new LinearLayout(this);
            for (final String k : row) {
                TextView key = key(k);
                if (k.equals("5")) five = key;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (40 * d), 1f);
                lp.setMargins((int) (2 * d), (int) (2 * d), (int) (2 * d), (int) (2 * d));
                r.addView(key, lp);
            }
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            body.addView(r, rp);
        }
        paint();
        if (five != null) five.requestFocus();
    }

    private TextView key(final String k) {
        TextView t = text(15, INK, true);
        t.setGravity(Gravity.CENTER);
        t.setText(k);
        t.setFocusable(true);
        t.setTag("key:" + k);
        boolean eq = k.equals("=");
        StateListDrawable bg = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(eq ? PAPER : INK);
        on.setStroke((int) (2.5f * d), INK);
        GradientDrawable off = new GradientDrawable();
        off.setColor(eq ? INK : PAPER);
        off.setStroke(Math.max(1, (int) d), INK);
        bg.addState(new int[]{android.R.attr.state_focused}, on);
        bg.addState(new int[]{android.R.attr.state_pressed}, on);
        bg.addState(new int[]{}, off);
        t.setBackground(bg);
        int a = eq ? INK : PAPER, z = eq ? PAPER : INK;
        t.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
                new int[]{a, a, z}));
        t.setOnClickListener(v -> press(k));
        if (k.equals("C")) t.setOnLongClickListener(v -> { tape.clear(); acc = null; op = 0; entry = ""; paint(); toast("Cleared"); return true; });
        return t;
    }

    // ---------------------------------------------------------------- the adding machine
    private void press(String k) {
        switch (k) {
            case "C": entry = ""; if (justEquals || op == 0) { acc = null; op = 0; } break;
            case "⌫": if (!entry.isEmpty()) entry = entry.substring(0, entry.length() - 1); if (entry.equals("-")) entry = ""; break;
            case "±": entry = entry.startsWith("-") ? entry.substring(1) : "-" + (entry.isEmpty() ? "0" : entry); break;
            case ".": if (justEquals) { acc = null; justEquals = false; } if (!entry.contains(".")) entry = (entry.isEmpty() ? "0" : entry) + "."; break;
            case "%":                                       // 64.25 × 15 % → 9.64; 80 + 15 % → 92
                if (entry.isEmpty() || acc == null) break;
                BigDecimal pc = new BigDecimal(entry).divide(BigDecimal.valueOf(100));
                entry = plain(op == '+' || op == '−' ? acc.multiply(pc) : pc);
                break;
            case "=": equals(); break;
            case "+": case "−": case "×": case "÷": sign(k.charAt(0)); break;
            default:                                        // a digit
                if (justEquals) { acc = null; op = 0; justEquals = false; }
                if (entry.replace("-", "").replace(".", "").length() < 15) entry = entry.equals("0") ? k : entry + k;
        }
        paint();
    }

    private void sign(char s) {
        if (entry.isEmpty() && acc != null) {
            if (justEquals) print(plain(acc) + " " + s);    // carry on from the answer
            else if (!tape.isEmpty()) {                     // changed your mind about the sign
                String last = tape.get(tape.size() - 1);
                tape.set(tape.size() - 1, last.substring(0, last.length() - 1) + s);
            }
            op = s;
            justEquals = false;
            return;
        }
        if (entry.isEmpty()) return;
        BigDecimal n = new BigDecimal(entry);
        print(plain(n) + " " + s);
        acc = acc == null || op == 0 ? n : apply(acc, op, n);
        if (acc == null) { error(); return; }
        op = s;
        entry = "";
        justEquals = false;
    }

    private void equals() {
        if (op == 0 || acc == null) return;
        BigDecimal n = entry.isEmpty() ? acc : new BigDecimal(entry);
        print(plain(n) + " =");
        BigDecimal r = apply(acc, op, n);
        if (r == null) { error(); return; }
        print(plain(r) + " ◆");
        print("");
        acc = r;
        op = 0;
        entry = "";
        justEquals = true;
        prefs(this).edit().putString("last", plain(r)).apply();
    }

    private static BigDecimal apply(BigDecimal a, char s, BigDecimal b) {
        switch (s) {
            case '+': return a.add(b);
            case '−': return a.subtract(b);
            case '×': return a.multiply(b);
            case '÷': return b.signum() == 0 ? null : a.divide(b, new MathContext(14, RoundingMode.HALF_EVEN));
        }
        return b;
    }

    private void error() {
        print("÷ 0 · can't");
        acc = null;
        op = 0;
        entry = "";
    }

    private static String plain(BigDecimal b) {
        BigDecimal s = b.round(new MathContext(14, RoundingMode.HALF_EVEN)).stripTrailingZeros();
        if (s.scale() > 10) s = s.setScale(10, RoundingMode.HALF_EVEN).stripTrailingZeros();
        if (s.signum() != 0 && (s.precision() - s.scale() > 18 || s.scale() > 10))   // huge: 1.2345E+40, not 40 zeros
            return s.toString().replace("E+", "E");
        String t = s.toPlainString();
        return t.equals("-0") ? "0" : t;
    }

    private void print(String line) {
        tape.add(line);
        while (tape.size() > KEEP) tape.remove(0);
        StringBuilder sb = new StringBuilder();
        for (String l : tape) sb.append(sb.length() == 0 ? "" : "\n").append(l);
        prefs(this).edit().putString("tape", sb.toString()).apply();
    }

    /** The tape (last 9 lines, so the keys stay on screen) and the big number. */
    private void paint() {
        tapeBox.removeAllViews();
        int from = Math.max(0, tape.size() - 9);
        for (int i = from; i < tape.size(); i++) {
            String l = tape.get(i);
            TextView t = text(13.5f, l.endsWith("◆") ? INK : FADE, l.endsWith("◆"));
            t.setGravity(Gravity.END);
            t.setText(l.isEmpty() ? " " : l.replace(" ◆", "  ◆"));
            t.setPadding(0, (int) d, 0, (int) d);
            tapeBox.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        if (tape.isEmpty()) {
            TextView t = text(10, FADE, false);
            t.setGravity(Gravity.END);
            t.setText("a clean tape");
            tapeBox.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        String show = !entry.isEmpty() ? entry : acc != null ? plain(acc) : "0";
        big.setText(show + (op != 0 && entry.isEmpty() ? " " + op : ""));
    }

    /** A keyboard works too: digits, . + - * / % and Enter or =. */
    @Override
    public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_EQUALS) { press("="); return true; }
        if (k == KeyEvent.KEYCODE_DEL) { press("⌫"); return true; }
        int ch = e.getUnicodeChar();
        if (ch >= '0' && ch <= '9') { press(String.valueOf((char) ch)); return true; }
        switch (ch) {
            case '.': case ',': press("."); return true;
            case '+': press("+"); return true;
            case '-': press("−"); return true;
            case '*': case 'x': press("×"); return true;
            case '/': press("÷"); return true;
            case '%': press("%"); return true;
            case '=': press("="); return true;
        }
        return super.onKeyDown(k, e);
    }
}
