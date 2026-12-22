package io.github.drawcraft.core;

/**
 * The colour being edited in the chooser. Hue, saturation and brightness are the stored values, so the
 * hue is not lost when the colour passes through grey or black.
 * Components: 'H' 0-359, 'S' and 'V' (brightness) 0-100, 'R', 'G' and 'U' (blue) 0-255.
 */
public final class Colour {
    private double h, s, v;

    public Colour(int argb) {
        set(argb);
    }

    public static int max(char part) {
        return switch (part) {
            case 'H' -> 359;
            case 'S', 'V' -> 100;
            default -> 255;
        };
    }

    public static int hsb(double hue, double saturation, double brightness) {
        double sector = ((hue % 360) + 360) % 360 / 60;
        int i = (int) sector;
        double f = sector - i, vv = brightness / 100, ss = saturation / 100;
        double p = vv * (1 - ss), q = vv * (1 - ss * f), t = vv * (1 - ss * (1 - f));
        double[] c = switch (i) {
            case 0 -> new double[] {vv, t, p};
            case 1 -> new double[] {q, vv, p};
            case 2 -> new double[] {p, vv, t};
            case 3 -> new double[] {p, q, vv};
            case 4 -> new double[] {t, p, vv};
            default -> new double[] {vv, p, q};
        };
        return 0xFF000000 | (int) Math.round(c[0] * 255) << 16 | (int) Math.round(c[1] * 255) << 8
                | (int) Math.round(c[2] * 255);
    }

    public int argb() {
        return hsb(h, s, v);
    }

    public void set(int argb) {
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        int hi = Math.max(r, Math.max(g, b)), lo = Math.min(r, Math.min(g, b));
        double d = hi - lo;
        v = hi * 100.0 / 255;
        if (hi == 0) return; // black keeps the previous hue and saturation
        s = d * 100 / hi;
        if (d == 0) return; // grey keeps the previous hue
        double sector = hi == r ? (g - b) / d : hi == g ? (b - r) / d + 2 : (r - g) / d + 4;
        h = (sector * 60 + 360) % 360;
    }

    public int get(char part) {
        return switch (part) {
            case 'H' -> (int) Math.round(h) % 360;
            case 'S' -> (int) Math.round(s);
            case 'V' -> (int) Math.round(v);
            case 'R' -> argb() >> 16 & 255;
            case 'G' -> argb() >> 8 & 255;
            default -> argb() & 255;
        };
    }

    public void set(char part, int value) {
        int x = Math.clamp(value, 0, max(part));
        switch (part) {
            case 'H' -> h = x;
            case 'S' -> s = x;
            case 'V' -> v = x;
            case 'R' -> set(argb() & 0xFF00FFFF | x << 16);
            case 'G' -> set(argb() & 0xFFFF00FF | x << 8);
            default -> set(argb() & 0xFFFFFF00 | x);
        }
    }

    public Colour copy() {
        Colour c = new Colour(0xFF000000);
        c.h = h;
        c.s = s;
        c.v = v;
        return c;
    }
}
