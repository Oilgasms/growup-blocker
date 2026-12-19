import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Renders Art frames in a few print styles: java Render kind n style frames outdir */
public class Render {
    // dark to light, one ramp per kind: 0 fire, 1 rain, 2 beach, 3 river, 4 aurora, 5 train, 6 library

    static void draw(Graphics2D g, Art a, String style, int size) {
        int N = a.N;
        float cell = size / (float) N;
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size, size);
        g.setColor(new Color(17, 17, 17));
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float[] ink = new float[N * N];
        for (int i = 0; i < ink.length; i++) ink[i] = 1 - a.b[i];
        switch (style) {
            case "stipple": {                                     // error-diffused dots
                float rad = cell * 0.5f;
                for (int y = 0; y < N; y++)
                    for (int x = 0; x < N; x++) {
                        int i = y * N + x;
                        float n = ink[i] > 0.5f ? 1 : 0, err = ink[i] - n;
                        if (n > 0) g.fill(new java.awt.geom.Ellipse2D.Float((x + 0.5f) * cell - rad, (y + 0.5f) * cell - rad, 2 * rad, 2 * rad));
                        if (x + 1 < N) ink[i + 1] += err * 7 / 16;
                        if (y + 1 < N) {
                            if (x > 0) ink[i + N - 1] += err * 3 / 16;
                            ink[i + N] += err * 5 / 16;
                            if (x + 1 < N) ink[i + N + 1] += err / 16;
                        }
                    }
                break;
            }
            case "halftone": {                                    // dot size follows the dark
                for (int y = 0; y < N; y++)
                    for (int x = 0; x < N; x++) {
                        float v = Art.cl(ink[y * N + x]);
                        if (v < 0.04f) continue;
                        float rad = cell * 0.72f * (float) Math.sqrt(v);
                        float ox = (y % 2) * cell * 0.5f;
                        g.fill(new java.awt.geom.Ellipse2D.Float((x + 0.5f) * cell + ox - rad, (y + 0.5f) * cell - rad, 2 * rad, 2 * rad));
                    }
                break;
            }
            case "receipt": {                                     // a thermal print: lighter, a wobble per line
                java.util.Random jr = new java.util.Random(7);
                float[] jit = new float[N];
                for (int y = 0; y < N; y++) jit[y] = (jr.nextFloat() - 0.5f) * cell * 0.35f;
                for (int y = 0; y < N; y++)
                    for (int x = 0; x < N; x++) {
                        float v = Art.cl(ink[y * N + x]);
                        v = 0.04f + 0.82f * (float) Math.pow(v, 1.25f);
                        if (v < 0.06f) continue;
                        float rad = cell * 0.66f * (float) Math.sqrt(v);
                        g.fill(new java.awt.geom.Ellipse2D.Float((x + 0.5f) * cell + jit[y] - rad, (y + 0.5f) * cell - rad, 2 * rad, 2 * rad));
                    }
                break;
            }
            default: {                                            // engraving: lines that swell with the dark
                for (int y = 0; y < N; y++)
                    for (int x = 0; x < N; x++) {
                        float v = Art.cl(ink[y * N + x]);
                        if (v < 0.05f) continue;
                        float th = cell * 0.95f * v;
                        g.fill(new java.awt.geom.Rectangle2D.Float(x * cell, (y + 0.5f) * cell - th / 2, cell + 0.6f, th));
                    }
            }
        }
    }

    public static void main(String[] s) throws Exception {
        int kind = Integer.parseInt(s[0]), n = Integer.parseInt(s[1]), frames = Integer.parseInt(s[3]), size = 420;
        Art a = new Art(kind, n);
        for (int i = 0; i < 25; i++) a.step();
        for (int f = 0; f < frames; f++) {
            a.step();
            BufferedImage im = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
            draw(im.createGraphics(), a, s[2], size);
            ImageIO.write(im, "png", new File(s[4] + "/f" + String.format("%03d", f) + ".png"));
        }
    }
}
