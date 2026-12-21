package io.github.drawcraft.core;

import java.util.Arrays;

/** An ARGB image. Immutable by convention. */
public record Tex(int width, int height, int[] argb) {
    public static final int MAX_SIDE = 128;

    public Tex {
        if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE || argb.length != width * height) {
            throw new IllegalArgumentException("bad texture size " + width + "x" + height);
        }
    }

    public static Tex blank(int width, int height) {
        return new Tex(width, height, new int[width * height]);
    }

    public int get(int x, int y) {
        return argb[y * width + x];
    }

    /** Nearest-neighbour resize, sampling pixel centres. */
    public Tex scale(int w, int h) {
        if (w == width && h == height) return this;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                out[y * w + x] = get((2 * x + 1) * width / (2 * w), (2 * y + 1) * height / (2 * h));
            }
        }
        return new Tex(w, h, out);
    }

    /** Halves until neither side exceeds max. */
    public Tex fitWithin(int max) {
        int w = width, h = height;
        while (w > max || h > max) {
            w = Math.max(1, w / 2);
            h = Math.max(1, h / 2);
        }
        return scale(w, h);
    }

    public int[] copyPixels() {
        return Arrays.copyOf(argb, argb.length);
    }
}
