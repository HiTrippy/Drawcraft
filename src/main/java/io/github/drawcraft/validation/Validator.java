package io.github.drawcraft.validation;

import io.github.drawcraft.core.Tex;

/**
 * Pixel-by-pixel comparison. Pixels transparent in both images are ignored, so an empty canvas
 * scores 0% even on a mostly transparent texture.
 */
public final class Validator {
    private Validator() {}

    public record Result(double accuracy, boolean passed, boolean[] wrong) {}

    public static Result compare(Tex reference, Tex drawing, int tolerance, double threshold, boolean strict) {
        if (reference.width() != drawing.width() || reference.height() != drawing.height()) {
            throw new IllegalArgumentException("size mismatch");
        }
        int n = reference.argb().length;
        boolean[] wrong = new boolean[n];
        int counted = 0, right = 0;
        for (int i = 0; i < n; i++) {
            int a = reference.argb()[i], b = drawing.argb()[i];
            boolean clearA = (a >>> 24) == 0, clearB = (b >>> 24) == 0;
            if (clearA && clearB) continue;
            counted++;
            boolean ok = clearA == clearB && (strict ? a == b : close(a, b, tolerance));
            if (ok) right++;
            else wrong[i] = true;
        }
        double accuracy = counted == 0 ? 0 : 100.0 * right / counted;
        boolean passed = strict ? counted > 0 && right == counted : accuracy + 1e-9 >= threshold;
        return new Result(accuracy, passed, wrong);
    }

    /** Accepts any drawing that is not empty. The accuracy is still worked out for the leaderboard. */
    public static Result anything(Tex reference, Tex drawing, int tolerance) {
        Result measured = compare(reference, drawing, tolerance, 0, false);
        boolean drawn = false;
        for (int p : drawing.argb()) if ((p >>> 24) != 0) { drawn = true; break; }
        return new Result(measured.accuracy(), drawn, new boolean[0]);
    }

    private static boolean close(int a, int b, int tolerance) {
        for (int shift = 0; shift <= 24; shift += 8) {
            if (Math.abs((a >>> shift & 255) - (b >>> shift & 255)) > tolerance) return false;
        }
        return true;
    }
}
