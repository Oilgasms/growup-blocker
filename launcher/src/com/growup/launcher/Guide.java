package com.growup.launcher;

/**
 * NatureBoy's pictures, printed like a 1970s field guide: four-colour halftone (cyan, magenta, yellow
 * and black dots on screens turned to their usual angles), faded inks, plates a touch out of register,
 * on yellowed paper. Line drawings (the knots) are printed in one brown-black ink instead, so thin lines
 * stay whole. Plain Java on ARGB pixels, so it can be tried on a desktop too.
 */
final class Guide {
    /** The paper, and each ink as how much red, green and blue light it lets through. */
    private static final float[] PAPER = {243, 232, 207};
    private static final float[][] INK = {
            {0.20f, 0.64f, 0.78f},          // cyan, a little teal
            {0.93f, 0.42f, 0.52f},          // magenta, warmed toward red
            {0.99f, 0.88f, 0.36f},          // yellow, ochre
            {0.24f, 0.21f, 0.18f},          // black, a brown-black
    };
    private static final double[] ANGLE = {15, 75, 0, 45};
    /** How far each plate is out of register, in pixels. */
    private static final float[][] SHIFT = {{1.2f, -0.6f}, {-0.8f, 0.9f}, {0f, 0f}, {0f, 0f}};

    private Guide() {}

    /**
     * Prints w x h ARGB pixels; returns the printed pixels, the same size. cell is the dot spacing in
     * pixels: print at the screen's own size with small cells (about 4) for the most detail.
     */
    static int[] print(int[] src, int w, int h, boolean lineArt, float cell) {
        return lineArt ? lines(src, w, h) : halftone(sharpen(src, w, h), w, h, cell);
    }

    /**
     * True when a picture is a drawing: mostly paper-white, the rest nearly all dark line, hardly any
     * colour or in-between greys (a photo of an animal in snow has plenty of those).
     */
    static boolean isDrawing(int[] px, boolean diagram) {
        int white = 0, mid = 0, colour = 0, n = 0;
        for (int i = 0; i < px.length; i += 7, n++) {
            int p = px[i], r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            int y = (3 * r + 6 * g + b) / 10;
            if (y > 225) white++;
            else if (y > 70) mid++;
            if (Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 40) colour++;
        }
        return white > n * 0.55 && mid < n * (diagram ? 0.35f : 0.15f) && colour < n * 0.05;
    }

    private static int[] halftone(int[] src, int w, int h, float cell) {
        // each plate's coverage 0..1, worked out once
        float[][] cov = new float[4][w * h];
        for (int i = 0; i < w * h; i++) {
            int p = src[i];
            float r = ((p >> 16) & 255) / 255f, g = ((p >> 8) & 255) / 255f, b = (p & 255) / 255f;
            // the old look: less colour, warmer, softer contrast, shadows that never go fully black
            float y = 0.3f * r + 0.59f * g + 0.11f * b;
            r = y + (r - y) * 0.8f; g = y + (g - y) * 0.8f; b = y + (b - y) * 0.8f;
            r = 0.06f + 0.9f * r; g = 0.06f + 0.9f * g; b = 0.06f + 0.9f * b;
            r = clamp(r); g = clamp(g); b = clamp(b);
            float k = (1 - Math.max(r, Math.max(g, b))) * 0.75f;            // some black takes over the grey
            float d = 1 - k;
            cov[0][i] = clamp((1 - r - k) / d);
            cov[1][i] = clamp((1 - g - k) / d);
            cov[2][i] = clamp((1 - b - k) / d) * 0.9f;
            cov[3][i] = k;
        }
        for (int c = 0; c < 4; c++) cov[c] = blur(cov[c], w, h, 1);     // a dot shows its patch, not one pixel
        float[] cs = new float[4], sn = new float[4];
        for (int c = 0; c < 4; c++) {
            cs[c] = (float) Math.cos(Math.toRadians(ANGLE[c])) / cell;
            sn[c] = (float) Math.sin(Math.toRadians(ANGLE[c])) / cell;
        }
        int[] out = new int[w * h];
                for (int yy = 0; yy < h; yy++) {
            for (int xx = 0; xx < w; xx++) {
                float tr = 1, tg = 1, tb = 1;
                for (int c = 0; c < 4; c++) {
                    int sx = Math.round(xx - SHIFT[c][0]), sy = Math.round(yy - SHIFT[c][1]);
                    if (sx < 0 || sy < 0 || sx >= w || sy >= h) continue;
                    float v = cov[c][sy * w + sx];
                    if (v <= 0.02f) continue;
                    float u = xx * cs[c] + yy * sn[c], t = -xx * sn[c] + yy * cs[c];
                    // round dots that grow and join: ink where the spot function is under the coverage
                    float f = (1 - (cos(u) + cos(t)) / 2) / 2;
                    if (f < v) { tr *= INK[c][0]; tg *= INK[c][1]; tb *= INK[c][2]; }
                }
                float paper = 1 - grain(yy * w + xx) * 0.05f;                 // the paper's fibre
                out[yy * w + xx] = rgb(PAPER[0] * tr * paper, PAPER[1] * tg * paper, PAPER[2] * tb * paper);
            }
        }
        return out;
    }

    private static int[] lines(int[] src, int w, int h) {
        int[] out = new int[w * h];
                for (int i = 0; i < w * h; i++) {
            int p = src[i];
            float y = (0.3f * ((p >> 16) & 255) + 0.59f * ((p >> 8) & 255) + 0.11f * (p & 255)) / 255f;
            float ink = clamp((0.78f - y) / 0.4f);                          // anything darker than pale is line
            float paper = (1 - grain(i) * 0.05f) * (1 - ink);
            out[i] = rgb(PAPER[0] * paper + 64 * ink, PAPER[1] * paper + 50 * ink, PAPER[2] * paper + 40 * ink);
        }
        return out;
    }

    /** A small box blur, about the size of one dot. */
    private static float[] blur(float[] v, int w, int h, int r) {
        float[] a = new float[v.length], b = new float[v.length];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float s = 0; int n = 0;
            for (int k = -r; k <= r; k++) { int xx = x + k; if (xx >= 0 && xx < w) { s += v[y * w + xx]; n++; } }
            a[y * w + x] = s / n;
        }
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            float s = 0; int n = 0;
            for (int k = -r; k <= r; k++) { int yy = y + k; if (yy >= 0 && yy < h) { s += a[yy * w + x]; n++; } }
            b[y * w + x] = s / n;
        }
        return b;
    }

    /** Unsharp mask, so fur, feathers and needles keep their edges through the dots. */
    private static int[] sharpen(int[] src, int w, int h) {
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) out[i] = 0xff000000;
        float[] ch = new float[w * h];
        for (int c = 0; c < 3; c++) {                             // one colour at a time, to keep memory down
            int sh = 16 - 8 * c;
            for (int i = 0; i < ch.length; i++) ch[i] = (src[i] >> sh) & 255;
            float[] bl = blur(ch, w, h, 2);
            for (int i = 0; i < ch.length; i++) {
                int v = Math.round(ch[i] + 0.9f * (ch[i] - bl[i]));
                out[i] |= (v < 0 ? 0 : v > 255 ? 255 : v) << sh;
            }
        }
        return out;
    }

    /** The paper's fibre: a fixed speckle, 0..1, per pixel. */
    private static float grain(int i) {
        i = (i ^ 61) ^ (i >>> 16); i *= 9; i ^= i >>> 4; i *= 0x27d4eb2d; i ^= i >>> 15;
        return (i & 1023) / 1023f;
    }

    private static final float[] COS = new float[1024];
    static { for (int i = 0; i < 1024; i++) COS[i] = (float) Math.cos(2 * Math.PI * i / 1024); }

    /** cos(2 pi x), from a table. */
    private static float cos(float x) { return COS[(int) (x * 1024) & 1023]; }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    private static int rgb(float r, float g, float b) {
        int R = (int) Math.max(0, Math.min(255, r)), G = (int) Math.max(0, Math.min(255, g)), B = (int) Math.max(0, Math.min(255, b));
        return 0xff000000 | (R << 16) | (G << 8) | B;
    }

    /** Desktop check: java Guide in.png out.png [line] */
    public static void main(String[] a) throws Exception {
        java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(new java.io.File(a[0]));
        int w = im.getWidth(), h = im.getHeight();
        int W = Integer.getInteger("w", 1000);
        {
            int nh = h * W / w;
            java.awt.image.BufferedImage s = new java.awt.image.BufferedImage(W, nh, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = s.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(im, 0, 0, W, nh, null);
            im = s; w = W; h = nh;
        }
        int[] px = im.getRGB(0, 0, w, h, null, 0, w);
        boolean line = isDrawing(px, a.length > 2);
        int[] o = print(px, w, h, line, Float.parseFloat(System.getProperty("cell", "4")));
        java.awt.image.BufferedImage r = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        r.setRGB(0, 0, w, h, o, 0, w);
        javax.imageio.ImageIO.write(r, "png", new java.io.File(a[1]));
        System.out.println((line ? "line " : "halftone ") + w + "x" + h);
    }
}
