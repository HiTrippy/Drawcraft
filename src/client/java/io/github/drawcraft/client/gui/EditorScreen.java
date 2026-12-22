package io.github.drawcraft.client.gui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.drawcraft.client.ClientState;
import io.github.drawcraft.core.Game;
import io.github.drawcraft.core.Tex;
import io.github.drawcraft.network.Wire;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The pixel editor. Everything is drawn with plain rectangles and text, and buttons are hit-tested
 * here, so the screen depends on very little of Minecraft's GUI code.
 */
public final class EditorScreen extends Screen {
    private enum Tab { DRAW, GALLERY, BOARD }
    private enum Tool { PENCIL, ERASER, FILL }

    private record Button(int x, int y, int w, int h, String label, boolean active, Runnable action) {
        boolean over(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static Tool tool = Tool.PENCIL;
    private static int colour = 0xFF7F7F7F;
    private static int background = 0xFFFFFFFF;
    private static int brush = 1;
    private static final int MAX_BRUSH = 8;
    private static String selected;

    private Tab tab = Tab.DRAW;
    private final List<Button> buttons = new ArrayList<>();
    private final Deque<int[]> undo = new ArrayDeque<>();
    private final Deque<int[]> redo = new ArrayDeque<>();
    private String historyFor;
    private String requested;
    private boolean confirmClear;
    private int zoom = 1;
    private int viewX, viewY;
    private ColourChooser chooser;
    private int galleryIndex;
    // canvas geometry from the last frame
    private int cx, cy, cell, visibleW, visibleH;
    private int refX, refY, refCell;
    private int sliderX, sliderY, sliderW, recentY;
    private boolean sliding;
    private int painting = -1;
    private int lastCellX, lastCellY;

    public EditorScreen() {
        super(Component.literal("DrawCraft"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- state ----

    private List<String> subjects() {
        return new ArrayList<>(tab == Tab.GALLERY
                ? ClientState.completed.stream().filter(t -> !ClientState.locked.contains(t)).toList()
                : ClientState.locked);
    }

    private ClientState.Challenge challenge() {
        List<String> list = subjects();
        if (list.isEmpty()) return null;
        if (!list.contains(selected)) selected = list.get(0);
        ClientState.Challenge c = ClientState.challenges.get(selected);
        if (c == null && !selected.equals(requested)) {
            requested = selected;
            String t = selected;
            ClientState.send(Wire.OPEN, out -> out.writeUTF(t));
        }
        return c;
    }

    private int[] pixels(ClientState.Challenge c) {
        if (!c.texture().equals(historyFor)) {
            historyFor = c.texture();
            undo.clear();
            redo.clear();
            zoom = 1;
            viewX = viewY = 0;
            confirmClear = false;
        }
        return ClientState.drafts.computeIfAbsent(c.texture(),
                k -> new int[c.reference().width() * c.reference().height()]);
    }

    private void remember(int[] px) {
        undo.push(px.clone());
        if (undo.size() > 100) undo.removeLast();
        redo.clear();
        ClientState.lastResult = null;
    }

    private void step(Deque<int[]> from, Deque<int[]> to) {
        ClientState.Challenge c = challenge();
        if (c == null || !c.undo() || from.isEmpty()) return;
        int[] px = pixels(c);
        to.push(px.clone());
        System.arraycopy(from.pop(), 0, px, 0, px.length);
        ClientState.lastResult = null;
    }

    private void cycle(int by) {
        List<String> list = subjects();
        if (list.isEmpty()) return;
        selected = list.get(Math.floorMod(list.indexOf(selected) + by, list.size()));
        requested = null;
        galleryIndex = 0;
        if (tab == Tab.GALLERY) requestGallery();
    }

    private void show(Tab next) {
        tab = next;
        requested = null;
        confirmClear = false;
        if (next == Tab.GALLERY) {
            List<String> list = subjects();
            if (!list.isEmpty()) {
                if (!list.contains(selected)) selected = list.get(0);
                requestGallery();
            }
        } else if (next == Tab.BOARD) {
            ClientState.send(Wire.LEADERBOARD, out -> {});
        }
    }

    private void requestGallery() {
        String t = selected;
        ClientState.send(Wire.GALLERY, out -> out.writeUTF(t));
    }

    // ---- drawing ----

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        buttons.clear();
        g.fill(0, 0, width, height, 0xF0181820);
        button(g, 6, 4, 50, "Draw", tab == Tab.DRAW, () -> show(Tab.DRAW));
        button(g, 58, 4, 50, "Gallery", tab == Tab.GALLERY, () -> show(Tab.GALLERY));
        button(g, 110, 4, 70, "Leaderboard", tab == Tab.BOARD, () -> show(Tab.BOARD));
        button(g, width - 46, 4, 40, "Close", false, this::onClose);
        switch (tab) {
            case DRAW -> drawEditor(g);
            case GALLERY -> drawGallery(g);
            case BOARD -> drawBoard(g);
        }
        if (chooser != null) {
            // Left of the reference picture, so it stays visible while matching a colour.
            int left = Math.clamp(refX - ColourChooser.WIDTH - 6, 2, Math.max(2, width - ColourChooser.WIDTH - 2));
            int top = Math.max(2, Math.min(40, height - ColourChooser.HEIGHT - 2));
            chooser.draw(g, font, left, top);
        }
    }

    public void openChooser() {
        openChooser(false);
    }

    private void openChooser(boolean forBackground) {
        chooser = new ColourChooser(forBackground ? background : colour, picked -> {
            if (forBackground) {
                background = picked;
            } else {
                colour = picked;
                if (tool == Tool.ERASER) tool = Tool.PENCIL;
            }
        }, () -> chooser = null);
    }

    /** Screen position of a point in the open chooser's colour field (fractions of its size). */
    public int[] chooserPoint(double fx, double fy) {
        return chooser == null ? null : chooser.fieldPoint(fx, fy);
    }

    public int chooserColour() {
        return chooser == null ? 0 : chooser.argb();
    }

    private void swapColours() {
        int t = colour;
        colour = background;
        background = t;
    }

    private void header(GuiGraphicsExtractor g, String text) {
        button(g, 6, 22, 16, "<", false, () -> cycle(-1));
        button(g, 24, 22, 16, ">", false, () -> cycle(1));
        g.text(font, text, 46, 26, 0xFFFFFFFF);
    }

    private void drawEditor(GuiGraphicsExtractor g) {
        ClientState.Result result = ClientState.lastResult;
        ClientState.Challenge c = challenge();
        if (c == null) {
            String message = !subjects().isEmpty() ? "Loading..."
                    : result != null && result.passed() ? "Accepted! Nothing left to draw."
                    : "Nothing to draw. Break a new block or defeat a new mob.";
            g.centeredText(font, message, width / 2, height / 2, 0xFFFFFFFF);
            cell = 0;
            return;
        }
        List<String> list = subjects();
        header(g, Game.pretty(c.texture()) + "  (" + (list.indexOf(selected) + 1) + "/" + list.size() + ")");
        int[] px = pixels(c);
        Tex ref = c.reference();
        int w = ref.width(), h = ref.height();

        // Left column: tools. Right column: reference and palette.
        int y = 42;
        for (Tool t : Tool.values()) {
            String label = switch (t) {
                case PENCIL -> "Pencil";
                case ERASER -> "Eraser";
                case FILL -> "Fill";
            };
            button(g, 6, y, 44, label, tool == t, () -> tool = t);
            y += 16;
        }
        if (c.undo()) {
            button(g, 6, y, 44, "Undo", false, () -> step(undo, redo));
            button(g, 6, y + 16, 44, "Redo", false, () -> step(redo, undo));
            y += 32;
        }
        button(g, 6, y, 44, confirmClear ? "Sure?" : "Clear", confirmClear, () -> {
            if (confirmClear) {
                remember(px);
                Arrays.fill(px, 0);
            }
            confirmClear = !confirmClear;
        });
        button(g, 6, y + 20, 44, "Submit", true, () -> ClientState.send(Wire.SUBMIT, out -> {
            out.writeUTF(c.texture());
            Wire.writeTex(out, new Tex(w, h, px.clone()));
        }));

        int side = Math.clamp(width / 4, 80, 140);
        refCell = Math.max(1, side / Math.max(w, h));
        refX = width - side - 6;
        refY = 42;
        g.text(font, "Original", refX, refY - 10, 0xFFAAAAAA);
        image(g, ref, refX, refY, refCell);

        sliderX = refX;
        sliderW = side;
        int below = refY + h * refCell + 6;
        g.text(font, "Brush size: " + brush, refX, below, 0xFFFFFFFF);
        sliderY = below + 11;
        g.fill(sliderX, sliderY + 3, sliderX + sliderW, sliderY + 5, 0xFF66666E);
        int knob = sliderX + (brush - 1) * (sliderW - 5) / (MAX_BRUSH - 1);
        g.fill(knob, sliderY, knob + 5, sliderY + 8, 0xFFFFFFFF);

        g.text(font, "Recent colours", refX, sliderY + 13, 0xFFAAAAAA);
        recentY = sliderY + 24;
        List<Integer> recent = RecentColours.list();
        for (int i = 0; i < recent.size(); i++) {
            int cols = sliderW / 12;
            int x0 = sliderX + i % cols * 12, y0 = recentY + i / cols * 12;
            g.fill(x0, y0, x0 + 11, y0 + 11, recent.get(i));
        }

        // Foreground and background colours, as in Photoshop: click to change.
        g.fill(17, height - 29, 41, height - 5, 0xFFFFFFFF);
        g.fill(18, height - 28, 40, height - 6, background);
        g.fill(5, height - 41, 29, height - 17, 0xFFFFFFFF);
        g.fill(6, height - 40, 28, height - 18, colour);
        button(g, 32, height - 44, 14, "X", false, this::swapColours);

        // Canvas in the middle. Zoom shows fewer cells, larger.
        int areaX = 56, areaY = 42, areaW = refX - areaX - 8, areaH = height - areaY - 30;
        int fit = Math.max(1, Math.min(areaW / w, areaH / h));
        cell = fit * zoom;
        visibleW = Math.clamp(areaW / cell, 1, w);
        visibleH = Math.clamp(areaH / cell, 1, h);
        viewX = Math.clamp(viewX, 0, w - visibleW);
        viewY = Math.clamp(viewY, 0, h - visibleH);
        cx = areaX + (areaW - visibleW * cell) / 2;
        cy = areaY;
        g.fill(cx - 1, cy - 1, cx + visibleW * cell + 1, cy + visibleH * cell + 1, 0xFF000000);
        boolean marks = result != null && !result.passed() && result.texture().equals(c.texture())
                && result.wrong().length == px.length;
        for (int y0 = 0; y0 < visibleH; y0++) {
            for (int x0 = 0; x0 < visibleW; x0++) {
                int i = (viewY + y0) * w + viewX + x0;
                int sx = cx + x0 * cell, sy = cy + y0 * cell;
                int size = cell > 3 ? cell - 1 : cell;
                swatch(g, sx, sy, size, px[i]);
                if (marks && result.wrong()[i]) {
                    int dot = Math.max(1, cell / 4);
                    g.fill(sx, sy, sx + dot, sy + dot, 0xFFFF00FF);
                }
            }
        }
        int[] hover = chooser == null ? cellAt(g.mouseX(), g.mouseY()) : null;
        if (hover != null) {
            int size = tool == Tool.FILL ? 1 : brush;
            int bx = hover[0] - (size - 1) / 2 - viewX, by = hover[1] - (size - 1) / 2 - viewY;
            int x1 = cx + Math.max(0, bx) * cell, y1 = cy + Math.max(0, by) * cell;
            int x2 = cx + Math.min(visibleW, bx + size) * cell, y2 = cy + Math.min(visibleH, by + size) * cell;
            g.fill(x1, y1, x2, y1 + 1, 0xFFFFFF00);
            g.fill(x1, y2 - 1, x2, y2, 0xFFFFFF00);
            g.fill(x1, y1, x1 + 1, y2, 0xFFFFFF00);
            g.fill(x2 - 1, y1, x2, y2, 0xFFFFFF00);
        }
        String status = result != null && result.texture().equals(c.texture())
                ? (c.threshold() <= 0 && !c.strict()
                        ? (result.passed() ? "Accepted!" : "Draw something first!")
                        : "Accuracy " + Math.round(result.accuracy() * 10) / 10.0 + "%" + (result.passed() ? " - accepted!" : " - not yet"))
                : c.strict() ? "Every pixel must match" : c.threshold() <= 0 ? "Any drawing works - then press Submit" : "Need " + Math.round(c.threshold()) + "%";
        g.text(font, status, 56, height - 24, result != null && !result.passed() ? 0xFFFF8080 : 0xFFFFFFFF);
        g.text(font, "Scroll: zoom  [ ]: brush  Right-drag: erase", 56, height - 12, 0xFF808090);
    }

    private void drawGallery(GuiGraphicsExtractor g) {
        List<String> list = subjects();
        if (list.isEmpty()) {
            g.centeredText(font, "No finished drawings yet.", width / 2, height / 2, 0xFFFFFFFF);
            return;
        }
        if (!list.contains(selected)) {
            selected = list.get(0);
            requestGallery();
        }
        header(g, Game.pretty(selected) + "  (" + (list.indexOf(selected) + 1) + "/" + list.size() + ")");
        if (!selected.equals(ClientState.galleryTexture) || ClientState.gallery.isEmpty()) {
            g.centeredText(font, "Loading...", width / 2, height / 2, 0xFFFFFFFF);
            return;
        }
        galleryIndex = Math.floorMod(galleryIndex, ClientState.gallery.size());
        ClientState.GalleryEntry e = ClientState.gallery.get(galleryIndex);
        int size = Math.max(1, Math.min((width - 80) / e.tex().width(), (height - 90) / e.tex().height()));
        int x = (width - size * e.tex().width()) / 2;
        image(g, e.tex(), x, 44, size);
        g.centeredText(font, "#" + (galleryIndex + 1) + " " + e.name() + "  " + Math.round(e.accuracy()) + "%  "
                + e.millis() / 1000 + "s", width / 2, height - 36, 0xFFFFFFFF);
        button(g, width / 2 - 62, height - 22, 60, "Previous", false, () -> galleryIndex--);
        button(g, width / 2 + 2, height - 22, 60, "Next", false, () -> galleryIndex++);
    }

    private void drawBoard(GuiGraphicsExtractor g) {
        g.centeredText(font, "Most textures, then accuracy, then speed", width / 2, 28, 0xFFAAAAAA);
        int y = 44;
        for (int i = 0; i < ClientState.board.size() && y < height - 12; i++) {
            ClientState.BoardRow r = ClientState.board.get(i);
            g.centeredText(font, (i + 1) + ".  " + r.name() + "   " + r.count() + " drawn   "
                    + Math.round(r.accuracy()) + "% avg   " + r.millis() / 1000 + "s avg", width / 2, y, 0xFFFFFFFF);
            y += 12;
        }
    }

    private void button(GuiGraphicsExtractor g, int x, int y, int w, String label, boolean active, Runnable action) {
        Button b = new Button(x, y, w, 14, label, active, action);
        buttons.add(b);
        boolean hover = b.over(g.mouseX(), g.mouseY());
        g.fill(x, y, x + w, y + 14, active ? 0xFF4070C0 : hover ? 0xFF606070 : 0xFF404048);
        g.centeredText(font, label, x + w / 2, y + 3, 0xFFFFFFFF);
    }

    /** A colour square; transparency shows as a checkerboard. */
    private static void swatch(GuiGraphicsExtractor g, int x, int y, int size, int argb) {
        if ((argb >>> 24) < 255) {
            int half = size / 2;
            g.fill(x, y, x + size, y + size, 0xFF55555F);
            g.fill(x, y, x + half, y + half, 0xFF70707A);
            g.fill(x + half, y + half, x + size, y + size, 0xFF70707A);
        }
        if ((argb >>> 24) != 0) g.fill(x, y, x + size, y + size, argb);
    }

    private static void image(GuiGraphicsExtractor g, Tex t, int x, int y, int size) {
        for (int j = 0; j < t.height(); j++) {
            for (int i = 0; i < t.width(); i++) {
                swatch(g, x + i * size, y + j * size, size, t.get(i, j));
            }
        }
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        boolean left = event.button() == InputConstants.MOUSE_BUTTON_LEFT;
        if (chooser != null) {
            if (left) chooser.click(mx, my);
            return true;
        }
        if (left) {
            for (Button b : List.copyOf(buttons)) {
                if (b.over(mx, my)) {
                    if (!b.label().equals("Clear") && !b.label().equals("Sure?")) confirmClear = false;
                    b.action().run();
                    return true;
                }
            }
        }
        ClientState.Challenge c = tab == Tab.DRAW ? challenge() : null;
        if (c == null) return false;
        if (left && mx >= 6 && mx < 28 && my >= height - 40 && my < height - 18) {
            openChooser(false);
            return true;
        }
        if (left && mx >= 18 && mx < 40 && my >= height - 28 && my < height - 6) {
            openChooser(true);
            return true;
        }
        if (left && mx >= sliderX && mx < sliderX + sliderW && my >= sliderY && my < sliderY + 8) {
            sliding = true;
            slide(mx);
            return true;
        }
        int cols = Math.max(1, sliderW / 12);
        List<Integer> recent = RecentColours.list();
        for (int i = 0; i < recent.size(); i++) {
            int x0 = sliderX + i % cols * 12, y0 = recentY + i / cols * 12;
            if (left && mx >= x0 && mx < x0 + 11 && my >= y0 && my < y0 + 11) {
                colour = recent.get(i);
                if (tool == Tool.ERASER) tool = Tool.PENCIL;
                return true;
            }
        }
        int[] at = cellAt(mx, my);
        if (at == null) return false;
        boolean right = event.button() == InputConstants.MOUSE_BUTTON_RIGHT;
        if (!left && !right) return false;
        Tex ref = c.reference();
        int[] px = pixels(c);
        remember(px);
        int paint = right || tool == Tool.ERASER ? 0 : colour;
        if (paint != 0) RecentColours.add(paint);
        if (left && tool == Tool.FILL) {
            fill(px, ref.width(), ref.height(), at[0], at[1], paint);
        } else {
            stamp(px, ref.width(), ref.height(), at[0], at[1], paint);
            painting = event.button();
            lastCellX = at[0];
            lastCellY = at[1];
        }
        return true;
    }

    private void slide(double mx) {
        brush = Math.clamp(1 + Math.round((mx - sliderX - 2) * (MAX_BRUSH - 1) / (sliderW - 5)), 1, MAX_BRUSH);
    }

    private static void stamp(int[] px, int w, int h, int x, int y, int paint) {
        int x0 = x - (brush - 1) / 2, y0 = y - (brush - 1) / 2;
        for (int j = Math.max(0, y0); j < Math.min(h, y0 + brush); j++) {
            for (int i = Math.max(0, x0); i < Math.min(w, x0 + brush); i++) px[j * w + i] = paint;
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (chooser != null) {
            chooser.drag(event.x(), event.y());
            return true;
        }
        if (sliding) {
            slide(event.x());
            return true;
        }
        ClientState.Challenge c = tab == Tab.DRAW ? challenge() : null;
        int[] at = c == null ? null : cellAt(event.x(), event.y());
        if (painting < 0 || at == null) return false;
        int[] px = pixels(c);
        int paint = painting == InputConstants.MOUSE_BUTTON_RIGHT || tool == Tool.ERASER ? 0 : colour;
        // Fill in the gap so fast strokes stay continuous.
        int steps = Math.max(1, Math.max(Math.abs(at[0] - lastCellX), Math.abs(at[1] - lastCellY)));
        for (int s = 1; s <= steps; s++) {
            int x = lastCellX + Math.round((at[0] - lastCellX) * s / (float) steps);
            int y = lastCellY + Math.round((at[1] - lastCellY) * s / (float) steps);
            stamp(px, c.reference().width(), c.reference().height(), x, y, paint);
        }
        lastCellX = at[0];
        lastCellY = at[1];
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        painting = -1;
        sliding = false;
        if (chooser != null) chooser.release();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (chooser != null) {
            if (scrollY != 0) chooser.scroll(mouseX, mouseY, scrollY > 0 ? 1 : -1);
            return true;
        }
        if (tab != Tab.DRAW || cell == 0 || scrollY == 0) return false;
        int[] at = cellAt(mouseX, mouseY);
        zoom = Math.clamp(zoom + (scrollY > 0 ? 1 : -1), 1, 8);
        if (at != null) {
            viewX = at[0] - visibleW / 2;
            viewY = at[1] - visibleH / 2;
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (chooser != null) {
            chooser.key(event);
            return true;
        }
        int key = event.key();
        if (event.hasControlDown() && key == InputConstants.KEY_Z) {
            step(undo, redo);
            return true;
        }
        if (event.hasControlDown() && key == InputConstants.KEY_Y) {
            step(redo, undo);
            return true;
        }
        if (key == InputConstants.KEY_LEFT) viewX--;
        else if (key == InputConstants.KEY_RIGHT) viewX++;
        else if (key == InputConstants.KEY_UP) viewY--;
        else if (key == InputConstants.KEY_DOWN) viewY++;
        else if (key == InputConstants.KEY_LBRACKET) brush = Math.max(1, brush - 1);
        else if (key == InputConstants.KEY_RBRACKET) brush = Math.min(MAX_BRUSH, brush + 1);
        else if (key == InputConstants.KEY_B) tool = Tool.PENCIL;
        else if (key == InputConstants.KEY_E) tool = Tool.ERASER;
        else if (key == InputConstants.KEY_G) tool = Tool.FILL;
        else if (key == InputConstants.KEY_X) swapColours();
        else return super.keyPressed(event);
        return true;
    }

    private int[] cellAt(double mx, double my) {
        if (cell == 0 || mx < cx || my < cy || mx >= cx + visibleW * cell || my >= cy + visibleH * cell) return null;
        return new int[] {viewX + (int) (mx - cx) / cell, viewY + (int) (my - cy) / cell};
    }

    private static void fill(int[] px, int w, int h, int x, int y, int paint) {
        int target = px[y * w + x];
        if (target == paint) return;
        Deque<Integer> todo = new ArrayDeque<>();
        todo.push(y * w + x);
        while (!todo.isEmpty()) {
            int i = todo.pop();
            if (px[i] != target) continue;
            px[i] = paint;
            if (i % w > 0) todo.push(i - 1);
            if (i % w < w - 1) todo.push(i + 1);
            if (i >= w) todo.push(i - w);
            if (i < w * (h - 1)) todo.push(i + w);
        }
    }
}
