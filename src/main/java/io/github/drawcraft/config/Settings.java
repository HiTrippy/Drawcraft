package io.github.drawcraft.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/** Server settings, stored in config/drawcraft.properties. "auto" means "whatever the mode says". */
public final class Settings {
    public enum Mode { NORMAL, HARDCORE, PARTY }
    public enum Display { BEST, LATEST }

    public Mode mode = Mode.NORMAL;
    public boolean strict;
    /** Any non-empty drawing is accepted; no accuracy needed. */
    public boolean any = true;
    /** Mob challenges can be switched on and off in game with /drawcraft mobs. */
    public volatile boolean mobChallenges;
    public double threshold = 70;
    public int tolerance = 10;
    public boolean hints = true;
    public boolean undo = true;
    public Display display = Display.LATEST;
    public int mobCanvasMax = 32;
    public boolean lockPlacement = true;
    /** Outside party mode, a texture one player is drawing (or has drawn) is not given to anyone else. */
    public boolean oneDrawerPerTexture = true;
    /** Players with the editor open cannot be hurt and are ignored by mobs. */
    public boolean protectWhileDrawing = true;
    public boolean downloadVanillaAssets = true;
    public Set<String> mobs = Set.of("zombie", "skeleton", "creeper", "spider", "cow", "pig", "sheep", "chicken", "enderman");
    public Set<String> ignoredBlocks = Set.of();

    private static final String TEMPLATE = """
            # DrawCraft server settings. Restart the server after editing.
            # mode: normal | hardcore | party
            mode=normal
            # The next five follow the mode when set to "auto".
            # validation: any (any drawing is accepted) | relaxed | strict (every pixel exactly right)
            # auto = any, except hardcore which is relaxed: roughly the right colours in roughly the right places
            validation=auto
            # percentage of pixels needed in relaxed mode (1-100)
            accuracyThreshold=auto
            # how far each colour channel may be off in relaxed mode (0-255)
            colorTolerance=auto
            # show which pixels were wrong after a failed submission: true | false
            hints=auto
            # allow undo/redo: true | false
            undo=auto
            # which drawing everyone sees in the world: latest | best (highest accuracy)
            displayPolicy=latest
            # mob texture sheets larger than this are drawn at half size (hardcore always uses full size)
            mobCanvasMax=32
            # stop players placing blocks they have not drawn yet
            lockPlacement=true
            # a texture one player is drawing or has drawn is never asked of another (not used in party mode)
            oneDrawerPerTexture=true
            # players with the drawing editor open cannot be hurt and mobs ignore them
            protectWhileDrawing=true
            # let a dedicated server download the official client jar from Mojang to get the textures
            downloadVanillaAssets=true
            # mob challenges on or off. Change in game with: /drawcraft mobs on|off
            mobChallenges=false
            # mobs that trigger challenges (vanilla ids without "minecraft:")
            mobs=zombie,skeleton,creeper,spider,cow,pig,sheep,chicken,enderman
            # blocks that never trigger challenges, e.g. short_grass,tall_grass
            ignoredBlocks=
            """;

    public static Settings load(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            try (Writer w = Files.newBufferedWriter(file)) {
                w.write(TEMPLATE);
            }
        }
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return from(p);
    }

    public static Settings from(Properties p) {
        Settings s = new Settings();
        s.mode = choice(Mode.class, p.getProperty("mode"), Mode.NORMAL);
        boolean hard = s.mode == Mode.HARDCORE;
        s.strict = false;
        s.tolerance = hard ? 60 : 10;
        s.threshold = hard ? 60 : 70;
        s.hints = !hard;
        s.undo = !hard;
        s.any = !hard;
        String v = get(p, "validation");
        if (v != null) {
            s.strict = v.equalsIgnoreCase("strict");
            s.any = v.equalsIgnoreCase("any");
        }
        s.mobChallenges = bool(p, "mobChallenges", false);
        s.threshold = Math.clamp(number(p, "accuracyThreshold", s.threshold), 1, 100);
        s.tolerance = (int) Math.clamp(number(p, "colorTolerance", s.tolerance), 0, 255);
        // Hardcore never gives hints or undo, whatever the file says.
        if (!hard) {
            s.hints = bool(p, "hints", s.hints);
            s.undo = bool(p, "undo", s.undo);
        }
        s.display = choice(Display.class, p.getProperty("displayPolicy"), Display.LATEST);
        s.mobCanvasMax = (int) Math.clamp(number(p, "mobCanvasMax", 32), 16, 128);
        if (hard) s.mobCanvasMax = 128;
        s.lockPlacement = bool(p, "lockPlacement", true);
        s.oneDrawerPerTexture = bool(p, "oneDrawerPerTexture", true);
        s.protectWhileDrawing = bool(p, "protectWhileDrawing", true);
        s.downloadVanillaAssets = bool(p, "downloadVanillaAssets", true);
        if (p.getProperty("mobs") != null) s.mobs = list(p.getProperty("mobs"));
        if (p.getProperty("ignoredBlocks") != null) s.ignoredBlocks = list(p.getProperty("ignoredBlocks"));
        return s;
    }

    /** Rewrites one key in the settings file, keeping the comments. */
    public static void saveKey(Path file, String key, String value) throws IOException {
        java.util.List<String> lines = new java.util.ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).startsWith(key + "=")) {
                lines.set(i, key + "=" + value);
                found = true;
            }
        }
        if (!found) lines.add(key + "=" + value);
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    private static String get(Properties p, String key) {
        String v = p.getProperty(key);
        return v == null || v.isBlank() || v.trim().equalsIgnoreCase("auto") ? null : v.trim();
    }

    private static double number(Properties p, String key, double fallback) {
        String v = get(p, key);
        try {
            return v == null ? fallback : Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        String v = get(p, key);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }

    private static <E extends Enum<E>> E choice(Class<E> type, String v, E fallback) {
        try {
            return v == null ? fallback : Enum.valueOf(type, v.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private static Set<String> list(String v) {
        return Arrays.stream(v.split(",")).map(String::trim).filter(x -> !x.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }
}
