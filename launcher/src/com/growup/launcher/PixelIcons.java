package com.growup.launcher;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * Receipt-printer weather + moon icons: 9x9 one-bit pixel art that replaces the Unicode symbols
 * (☀ ⛅ ☁ ≈ ‧ ☂ ❄ ☔ ⚡ and the moon phases) wherever they appear in a TextView, at the text's size.
 */
final class PixelIcons {
    private PixelIcons() {}

    private static final Map<String, String[]> ART = new HashMap<String, String[]>();
    private static final String[] CLOUD_TOP = {
            "...###...",
            "..#...#..",
            ".#.....#.",
            "#.......#",
            ".#######."};

    private static String[] cloudWith(String... below) {
        String[] out = new String[9];
        System.arraycopy(CLOUD_TOP, 0, out, 0, 5);
        System.arraycopy(below, 0, out, 5, 4);
        return out;
    }

    static {
        ART.put("☀", new String[]{
                "....#....",
                ".#.....#.",
                "...###...",
                "..#####..",
                "#.#####.#",
                "..#####..",
                "...###...",
                ".#.....#.",
                "....#...."});
        ART.put("⛅", new String[]{
                "..#......",
                "#.#.#....",
                ".###.....",
                "##.####..",
                ".#.#...#.",
                "..#.....#",
                "..#.....#",
                "...#####.",
                "........."});
        ART.put("☁", new String[]{
                ".........",
                ".........",
                "...###...",
                "..#...#..",
                ".##....#.",
                "#.......#",
                "#.......#",
                ".#######.",
                "........."});
        ART.put("≈", new String[]{
                ".........",
                "######...",
                ".........",
                "..#######",
                ".........",
                "#######..",
                ".........",
                "...######",
                "........."});
        ART.put("‧", cloudWith(".........", "..#...#..", ".........", "....#...."));
        ART.put("☂", cloudWith("..#..#..#", ".#..#..#.", "#..#..#..", "........."));
        ART.put("☔", cloudWith("..#...#..", ".#...#...", "...#...#.", "..#...#.."));
        ART.put("⚡", cloudWith("...#.....", "..####...", "....#....", "...#....."));
        ART.put("❄", new String[]{
                "....#....",
                ".#..#..#.",
                "..#.#.#..",
                "...###...",
                "#########",
                "...###...",
                "..#.#.#..",
                ".#..#..#.",
                "....#...."});
        // the moon, drawn from a circle: lit part filled, the rest an outline
        ART.put("○", moon(0));
        ART.put("●", moon(1));
        ART.put("◑", moon(2));
        ART.put("◐", moon(3));
        ART.put("☽", moon(4));
        ART.put("☾", moon(5));
    }

    /** 0 new · 1 full · 2 first quarter · 3 last quarter · 4 waxing (right lit) · 5 waning (left lit). */
    private static String[] moon(int phase) {
        String[] out = new String[9];
        for (int y = 0; y < 9; y++) {
            StringBuilder b = new StringBuilder();
            for (int x = 0; x < 9; x++) {
                double r = Math.hypot(x - 4, y - 4);
                boolean in = r <= 4.3, edge = in && r >= 3.3;
                boolean lit = phase == 1 || (phase == 2 && x >= 4) || (phase == 3 && x <= 4)
                        || (phase == 4 && Math.hypot(x - 1.5, y - 4) > 3.6)
                        || (phase == 5 && Math.hypot(x - 6.5, y - 4) > 3.6);
                b.append(in && (edge || lit) ? '#' : '.');
            }
            out[y] = b.toString();
        }
        return out;
    }

    private static final Map<String, Bitmap> CACHE = new HashMap<String, Bitmap>();

    private static Bitmap bitmap(String key, int color) {
        String id = key + color;
        Bitmap b = CACHE.get(id);
        if (b != null) return b;
        String[] rows = ART.get(key);
        int w = rows[0].length(), h = rows.length;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) px[y * w + x] = rows[y].charAt(x) == '#' ? color : 0;
        b = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
        CACHE.put(id, b);
        return b;
    }

    /** Swap any weather / moon symbols in this TextView for pixel icons. */
    static void apply(TextView t) {
        CharSequence text = t.getText();
        if (text == null || text.length() == 0) return;
        SpannableStringBuilder sb = null;
        for (int i = 0; i < text.length(); i++) {
            String ch = String.valueOf(text.charAt(i));
            if (!ART.containsKey(ch)) continue;
            if (text instanceof Spanned && ((Spanned) text).getSpans(i, i + 1, ImageSpan.class).length > 0) continue;
            if (sb == null) sb = new SpannableStringBuilder(text);
            Resources res = t.getResources();
            BitmapDrawable dr = new BitmapDrawable(res, bitmap(ch, t.getCurrentTextColor()));
            dr.setFilterBitmap(false);                                  // crisp printed dots
            dr.setAntiAlias(false);
            int size = Math.round(t.getTextSize() * 0.9f / 9) * 9;      // a whole number of screen pixels per dot
            if (size < 9) size = 9;
            dr.setBounds(0, 0, size, size);
            sb.setSpan(new ImageSpan(dr, ImageSpan.ALIGN_BASELINE), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (sb != null) t.setText(sb);
    }

    /** apply() to every TextView under root. */
    static void applyTree(View root) {
        if (root instanceof TextView) apply((TextView) root);
        else if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) applyTree(g.getChildAt(i));
        }
    }
}
