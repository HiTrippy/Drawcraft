package io.github.drawcraft.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.drawcraft.core.Colour;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * A colour picker laid out like Photoshop's: a large colour field, a vertical slider, new/current
 * preview, H S B and R G B values with a radio button choosing the slider's component, a hex box
 * and recent colours.
 */
final class ColourChooser {
    static final int WIDTH = 300, HEIGHT = 184;
    private static final int FIELD = 128, FX = 8, FY = 18, SX = 142, ROW_X = 162;
    private static final char[] ROWS = {'H', 'S', 'V', 'R', 'G', 'U'};
    private static final int[] ROW_Y = {60, 71, 82, 98, 109, 120};
    private static final int HEX_Y = 135, RECENT_Y = 163;

    private static char mode = 'H';

    private final Colour colour;
    private final int current;
    private final IntConsumer accept;
    private final Runnable close;
    private int x, y;
    private char editing;
    private String typed = "";
    private int dragging; // 1 field, 2 slider

    ColourChooser(int start, IntConsumer accept, Runnable close) {
        this.colour = new Colour(start);
        this.current = start;
        this.accept = accept;
        this.close = close;
    }

    int argb() {
        return colour.argb();
    }

    int[] fieldPoint(double fx, double fy) {
        return new int[] {x + FX + (int) (fx * FIELD), y + FY + (int) (fy * FIELD)};
    }

    private void ok() {
        accept.accept(colour.argb());
        RecentColours.add(colour.argb());
        close.run();
    }

    // Which components the field's two axes show for each slider mode.
    private static char across(char m) {
        return switch (m) {
            case 'H' -> 'S';
            case 'S', 'V' -> 'H';
            case 'R', 'G' -> 'U';
            default -> 'R';
        };
    }

    private static char up(char m) {
        return switch (m) {
            case 'H', 'S' -> 'V';
            case 'V' -> 'S';
            case 'G' -> 'R';
            default -> 'G';
        };
    }

    private static String name(char part) {
        return switch (part) {
            case 'V' -> "B";
            case 'U' -> "B";
            default -> String.valueOf(part);
        };
    }

    void draw(GuiGraphicsExtractor g, Font font, int left, int top) {
        x = left;
        y = top;
        g.fill(x - 1, y - 1, x + WIDTH + 1, y + HEIGHT + 1, 0xFF000000);
        g.fill(x, y, x + WIDTH, y + HEIGHT, 0xFF2D2D33);
        g.text(font, "Colour Picker", x + 8, y + 6, 0xFFFFFFFF);

        // Colour field.
        char ax = across(mode), ay = up(mode);
        for (int j = 0; j < FIELD; j += 2) {
            for (int i = 0; i < FIELD; i += 2) {
                Colour c = colour.copy();
                c.set(ax, Math.round(i * Colour.max(ax) / (float) (FIELD - 2)));
                c.set(ay, Math.round((FIELD - 2 - j) * Colour.max(ay) / (float) (FIELD - 2)));
                g.fill(x + FX + i, y + FY + j, x + FX + i + 2, y + FY + j + 2, c.argb());
            }
        }
        int mx = x + FX + colour.get(ax) * (FIELD - 1) / Colour.max(ax);
        int my = y + FY + (FIELD - 1) - colour.get(ay) * (FIELD - 1) / Colour.max(ay);
        ring(g, mx - 3, my - 3, 7, 0xFF000000);
        ring(g, mx - 2, my - 2, 5, 0xFFFFFFFF);

        // Vertical slider.
        for (int j = 0; j < FIELD; j += 2) {
            int value = Math.round((FIELD - 2 - j) * Colour.max(mode) / (float) (FIELD - 2));
            int argb;
            if (mode == 'H') {
                argb = Colour.hsb(value, 100, 100);
            } else {
                Colour c = colour.copy();
                c.set(mode, value);
                argb = c.argb();
            }
            g.fill(x + SX, y + FY + j, x + SX + 12, y + FY + j + 2, argb);
        }
        int sy = y + FY + (FIELD - 1) - colour.get(mode) * (FIELD - 1) / Colour.max(mode);
        g.fill(x + SX - 4, sy - 1, x + SX, sy + 2, 0xFFFFFFFF);
        g.fill(x + SX + 12, sy - 1, x + SX + 16, sy + 2, 0xFFFFFFFF);

        // New and current colour.
        g.fill(x + ROW_X, y + 18, x + ROW_X + 40, y + 36, colour.argb());
        g.fill(x + ROW_X, y + 36, x + ROW_X + 40, y + 54, current);
        g.text(font, "new", x + ROW_X + 44, y + 23, 0xFFAAAAAA);
        g.text(font, "current", x + ROW_X + 44, y + 41, 0xFFAAAAAA);
        button(g, font, x + 248, y + 18, 44, "OK", true);
        button(g, font, x + 248, y + 34, 44, "Cancel", false);

        // Numbers.
        for (int i = 0; i < ROWS.length; i++) {
            char part = ROWS[i];
            int ry = y + ROW_Y[i];
            ring(g, x + ROW_X, ry + 1, 7, 0xFFCCCCCC);
            if (mode == part) g.fill(x + ROW_X + 2, ry + 3, x + ROW_X + 5, ry + 6, 0xFFFFFFFF);
            g.text(font, name(part), x + ROW_X + 11, ry + 1, 0xFFFFFFFF);
            box(g, font, x + ROW_X + 22, ry, 30, editing == part ? typed + "_" : String.valueOf(colour.get(part)), editing == part);
            g.text(font, part == 'H' ? "\u00B0" : part == 'S' || part == 'V' ? "%" : "", x + ROW_X + 55, ry + 1, 0xFFAAAAAA);
            button(g, font, x + ROW_X + 68, ry, 11, "-", false);
            button(g, font, x + ROW_X + 81, ry, 11, "+", false);
        }
        g.text(font, "#", x + ROW_X + 11, y + HEX_Y + 1, 0xFFFFFFFF);
        box(g, font, x + ROW_X + 22, y + HEX_Y, 46,
                editing == '#' ? typed + "_" : String.format("%06x", colour.argb() & 0xFFFFFF), editing == '#');

        g.text(font, "Recent", x + 8, y + RECENT_Y - 11, 0xFFAAAAAA);
        List<Integer> recent = RecentColours.list();
        for (int i = 0; i < RecentColours.LIMIT; i++) {
            int rx = x + 8 + i * 17;
            g.fill(rx, y + RECENT_Y, rx + 15, y + RECENT_Y + 15, i < recent.size() ? recent.get(i) : 0xFF3C3C44);
        }
    }

    private static void ring(GuiGraphicsExtractor g, int left, int top, int size, int argb) {
        g.fill(left, top, left + size, top + 1, argb);
        g.fill(left, top + size - 1, left + size, top + size, argb);
        g.fill(left, top + 1, left + 1, top + size - 1, argb);
        g.fill(left + size - 1, top + 1, left + size, top + size - 1, argb);
    }

    private static void box(GuiGraphicsExtractor g, Font font, int left, int top, int w, String text, boolean active) {
        g.fill(left - 1, top - 1, left + w + 1, top + 10, active ? 0xFF6FA0F0 : 0xFF66666E);
        g.fill(left, top, left + w, top + 9, 0xFF141418);
        g.text(font, text, left + 3, top + 1, 0xFFFFFFFF);
    }

    private static void button(GuiGraphicsExtractor g, Font font, int left, int top, int w, String label, boolean main) {
        int h = w < 20 ? 9 : 13;
        g.fill(left, top, left + w, top + h, main ? 0xFF4070C0 : 0xFF50505A);
        g.centeredText(font, label, left + w / 2, top + (h - 8) / 2, 0xFFFFFFFF);
    }

    private static boolean in(double px, double py, int left, int top, int w, int h) {
        return px >= left && px < left + w && py >= top && py < top + h;
    }

    void click(double px, double py) {
        finishTyping();
        if (in(px, py, x + FX, y + FY, FIELD, FIELD)) {
            dragging = 1;
            drag(px, py);
        } else if (in(px, py, x + SX - 4, y + FY, 20, FIELD)) {
            dragging = 2;
            drag(px, py);
        } else if (in(px, py, x + 248, y + 18, 44, 13)) {
            ok();
        } else if (in(px, py, x + 248, y + 34, 44, 13)) {
            close.run();
        } else if (in(px, py, x + ROW_X, y + 36, 40, 18)) {
            colour.set(current);
        } else if (in(px, py, x + ROW_X + 22, y + HEX_Y, 46, 10)) {
            startTyping('#');
        }
        for (int i = 0; i < ROWS.length; i++) {
            int ry = y + ROW_Y[i];
            if (in(px, py, x + ROW_X - 2, ry, 22, 10)) mode = ROWS[i];
            else if (in(px, py, x + ROW_X + 22, ry, 30, 10)) startTyping(ROWS[i]);
            else if (in(px, py, x + ROW_X + 68, ry, 11, 9)) colour.set(ROWS[i], colour.get(ROWS[i]) - 1);
            else if (in(px, py, x + ROW_X + 81, ry, 11, 9)) colour.set(ROWS[i], colour.get(ROWS[i]) + 1);
        }
        List<Integer> recent = RecentColours.list();
        for (int i = 0; i < recent.size(); i++) {
            if (in(px, py, x + 8 + i * 17, y + RECENT_Y, 15, 15)) colour.set(recent.get(i));
        }
    }

    void drag(double px, double py) {
        double fy = Math.clamp((py - y - FY) / (FIELD - 1), 0, 1);
        if (dragging == 1) {
            double fx = Math.clamp((px - x - FX) / (FIELD - 1), 0, 1);
            char ax = across(mode), ay = up(mode);
            colour.set(ax, (int) Math.round(fx * Colour.max(ax)));
            colour.set(ay, (int) Math.round((1 - fy) * Colour.max(ay)));
        } else if (dragging == 2) {
            colour.set(mode, (int) Math.round((1 - fy) * Colour.max(mode)));
        }
    }

    void release() {
        dragging = 0;
    }

    /** Scrolling fine-tunes the value under the mouse by one step. */
    void scroll(double px, double py, int by) {
        finishTyping();
        if (in(px, py, x + SX - 4, y + FY, 20, FIELD)) colour.set(mode, colour.get(mode) + by);
        for (int i = 0; i < ROWS.length; i++) {
            if (in(px, py, x + ROW_X, y + ROW_Y[i], 94, 10)) colour.set(ROWS[i], colour.get(ROWS[i]) + by);
        }
    }

    private void startTyping(char part) {
        editing = part;
        typed = "";
    }

    private void apply() {
        if (editing == 0 || typed.isEmpty()) return;
        if (editing == '#') {
            String hex = typed.length() == 3
                    ? "" + typed.charAt(0) + typed.charAt(0) + typed.charAt(1) + typed.charAt(1) + typed.charAt(2) + typed.charAt(2)
                    : typed;
            if (hex.length() == 6) colour.set(0xFF000000 | Integer.parseInt(hex, 16));
        } else {
            colour.set(editing, Integer.parseInt(typed));
        }
    }

    private void finishTyping() {
        apply();
        editing = 0;
        typed = "";
    }

    void key(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE) {
            close.run();
        } else if (key == InputConstants.KEY_RETURN) {
            if (editing != 0) finishTyping();
            else ok();
        } else if (key == InputConstants.KEY_BACKSPACE) {
            if (!typed.isEmpty()) typed = typed.substring(0, typed.length() - 1);
        } else if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            char part = editing == 0 || editing == '#' ? mode : editing;
            finishTyping();
            int step = event.hasShiftDown() ? 10 : 1;
            colour.set(part, colour.get(part) + (key == InputConstants.KEY_UP ? step : -step));
        } else if (editing != 0) {
            int digit = digit(key);
            if (digit < 0 || editing != '#' && digit > 9) return;
            if (typed.length() >= (editing == '#' ? 6 : 3)) return;
            typed += Integer.toHexString(digit);
            if (editing != '#' || typed.length() == 6) apply();
        }
    }

    private static int digit(int key) {
        int[] keys = {
            InputConstants.KEY_0, InputConstants.KEY_1, InputConstants.KEY_2, InputConstants.KEY_3,
            InputConstants.KEY_4, InputConstants.KEY_5, InputConstants.KEY_6, InputConstants.KEY_7,
            InputConstants.KEY_8, InputConstants.KEY_9, InputConstants.KEY_A, InputConstants.KEY_B,
            InputConstants.KEY_C, InputConstants.KEY_D, InputConstants.KEY_E, InputConstants.KEY_F,
        };
        for (int i = 0; i < keys.length; i++) if (keys[i] == key) return i;
        return -1;
    }
}
