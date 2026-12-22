package io.github.drawcraft;

import io.github.drawcraft.assets.PngDecoder;
import io.github.drawcraft.assets.VanillaAssets;
import io.github.drawcraft.config.Settings;
import io.github.drawcraft.core.Game;
import io.github.drawcraft.core.Tex;
import io.github.drawcraft.network.Wire;
import io.github.drawcraft.storage.Progress;
import io.github.drawcraft.validation.Validator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

/** Plain-Java tests; run with `gradlew coreTest` (also part of `gradlew build`). */
public final class CoreTests {
    static int checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    static final UUID ALICE = new UUID(0, 1), BOB = new UUID(0, 2);
    static final int RED = 0xFFC02020, GREY = 0xFF808080;

    static final class FakeHost implements Game.Host {
        final Map<UUID, List<byte[]>> sent = new HashMap<>();
        final Set<UUID> online = new LinkedHashSet<>();
        long time = 1000;
        public void send(UUID p, byte[] m) { sent.computeIfAbsent(p, k -> new ArrayList<>()).add(m); }
        public Set<UUID> online() { return online; }
        public void tell(UUID p, String text) {}
        public long now() { return time += 500; }
        long count(UUID p, byte type) { return sent.getOrDefault(p, List.of()).stream().filter(m -> m[0] == type).count(); }
    }

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("drawcraft-test");
        fixtures(root);
        validator();
        colour();
        tints();
        overlays(root);
        png();
        assets(root);
        settings(root);
        normalFlow(root);
        partyFlow(root);
        hardcoreFlow(root);
        anyFlow(root);
        oneDrawer(root);
        System.out.println("All " + checks + " checks passed");
    }

    static void colour() {
        for (int rgb = 0; rgb <= 0xFFFFFF; rgb += 4099) {
            int argb = 0xFF000000 | rgb;
            check(new io.github.drawcraft.core.Colour(argb).argb() == argb, "colour round trip " + rgb);
        }
        var c = new io.github.drawcraft.core.Colour(0xFF0000FF);
        check(c.get('H') == 240 && c.get('S') == 100 && c.get('V') == 100 && c.get('U') == 255, "blue");
        c.set('V', 0);
        c.set('V', 100);
        check(c.argb() == 0xFF0000FF, "hue survives black");
        c.set('R', 999);
        check(c.argb() == 0xFFFF00FF, "clamped channel");
    }

    static void overlays(Path root) throws IOException {
        Path dir = Files.createTempDirectory("drawcraft-overlay");
        fixtures(dir);
        json(dir, "blockstates/grass_block.json", "{\"variants\":{\"snowy=false\":{\"model\":\"block/grass_block\"}}}");
        json(dir, "models/block/grass_block.json", "{\"textures\":{\"top\":\"block/g_top\",\"side\":\"block/g_side\",\"overlay\":\"block/g_side_overlay\",\"bottom\":\"block/dirt\"}}");
        for (String t : new String[] {"g_top", "g_side", "g_side_overlay", "dirt"}) image(dir, "block/" + t, 16, 16);
        var textures = new VanillaAssets(dir).blockTextures("grass_block");
        check(textures.equals(List.of("block/g_top", "block/g_side", "block/dirt")), "no overlay challenge: " + textures);
        FakeHost host = new FakeHost();
        Progress progress = new Progress();
        progress.player(ALICE).locked.add("block/g_side_overlay");
        new Game(new Settings(), new VanillaAssets(dir), progress, host).join(ALICE, "alice");
        check(progress.player(ALICE).locked.isEmpty(), "old overlay locks are dropped");
    }

    static void validator() {
        Tex ref = new Tex(2, 2, new int[] {GREY, GREY, RED, 0});
        check(Validator.compare(ref, Tex.blank(2, 2), 10, 70, false).accuracy() == 0, "blank scores 0");
        check(Validator.compare(ref, ref, 0, 100, true).passed(), "exact passes strict");
        Tex near = new Tex(2, 2, new int[] {0xFF858585, GREY, RED, 0});
        check(!Validator.compare(ref, near, 10, 100, true).passed(), "strict rejects near colour");
        check(Validator.compare(ref, near, 10, 100, false).passed(), "relaxed accepts near colour");
        Tex third = new Tex(2, 2, new int[] {GREY, GREY, 0, 0});
        Validator.Result r = Validator.compare(ref, third, 0, 60, false);
        check(Math.abs(r.accuracy() - 66.67) < 0.1 && r.passed() && r.wrong()[2] && !r.wrong()[3], "percentage and mask");
        Tex extra = new Tex(2, 2, new int[] {GREY, GREY, RED, RED});
        check(Validator.compare(ref, extra, 0, 100, false).accuracy() == 75, "painting transparent pixels counts");
    }

    static void png() throws IOException {
        int[] px = {RED, 0x80123456, GREY, 0};
        Tex t = PngDecoder.decode(new ByteArrayInputStream(rgbaPng(2, 2, px)));
        check(Arrays.equals(t.argb(), px), "RGBA round trip");
        // Optional: files written by another encoder, listed with their expected pixels.
        String dir = System.getProperty("pngFixtures");
        if (dir == null) return;
        for (String line : Files.readAllLines(Path.of(dir, "expected.txt"))) {
            String[] f = line.split(" ");
            Tex got = PngDecoder.decode(Files.newInputStream(Path.of(dir, f[0])));
            for (int i = 1; i < f.length; i++) {
                int want = (int) Long.parseLong(f[i], 16);
                int have = got.argb()[i - 1];
                check(have == want || (want >>> 24) == 0 && (have >>> 24) == 0, f[0] + " pixel " + (i - 1));
            }
        }
    }

    static void assets(Path root) {
        VanillaAssets a = new VanillaAssets(root);
        check(a.blockTextures("stone").equals(List.of("block/stone")), "cube_all");
        check(a.blockTextures("oak_log").equals(List.of("block/oak_log_top", "block/oak_log")), "multi face: " + a.blockTextures("oak_log"));
        check(a.blockTextures("water").isEmpty(), "animated or unknown skipped");
        check(a.mobTextures("zombie").equals(List.of("entity/zombie/zombie")), "plain mob");
        check(a.mobTextures("pig").equals(List.of("entity/pig/pig_temperate")), "variant mob");
        check(a.mobTextures("sheep").equals(List.of("entity/sheep/sheep", "entity/sheep/sheep_wool")), "sheep wool");
    }

    static void settings(Path root) throws IOException {
        Settings s = Settings.load(root.resolve("cfg/drawcraft.properties"));
        check(s.mode == Settings.Mode.NORMAL && s.any && !s.strict && !s.mobChallenges && s.mobs.size() == 9, "defaults");
        Properties p = new Properties();
        p.setProperty("mode", "hardcore");
        p.setProperty("undo", "true");
        Settings h = Settings.from(p);
        check(!h.strict && !h.any && h.tolerance == 60 && !h.undo && !h.hints && h.mobCanvasMax == 128, "hardcore");
    }

    static byte[] open(String t) { return Wire.message(Wire.OPEN, o -> o.writeUTF(t)); }

    static byte[] submit(String t, Tex tex) {
        return Wire.message(Wire.SUBMIT, o -> { o.writeUTF(t); Wire.writeTex(o, tex); });
    }

    static void normalFlow(Path root) throws IOException {
        FakeHost host = new FakeHost();
        Progress progress = new Progress();
        VanillaAssets a = new VanillaAssets(root);
        Settings relaxed = new Settings();
        relaxed.any = false;
        relaxed.display = Settings.Display.BEST;
        relaxed.mobChallenges = true;
        relaxed.oneDrawerPerTexture = false;
        Game g = new Game(relaxed, a, progress, host);
        host.online.add(ALICE);
        host.online.add(BOB);
        g.join(ALICE, "alice");
        g.join(BOB, "bob");
        g.blockBroken(ALICE, "stone");
        g.blockBroken(ALICE, "stone");
        check(host.count(ALICE, Wire.LOCK) == 1 && host.count(BOB, Wire.LOCK) == 0, "own challenge, once");
        check(g.isPlacementLocked(ALICE, "stone") && !g.isPlacementLocked(BOB, "stone"), "placement lock");

        Tex stone = a.texture("block/stone");
        g.receive(ALICE, submit("block/stone", stone));
        check(progress.player(ALICE).done.isEmpty(), "must open before submitting");
        g.receive(ALICE, open("block/stone"));
        check(host.count(ALICE, Wire.CHALLENGE) == 1, "challenge sent");
        g.receive(ALICE, submit("block/stone", Tex.blank(16, 16)));
        check(progress.player(ALICE).locked.contains("block/stone"), "fail stays locked");
        g.receive(ALICE, submit("block/stone", Tex.blank(8, 8)));
        g.receive(ALICE, new byte[] {Wire.SUBMIT, 1});
        g.receive(ALICE, submit("block/stone", stone));
        check(progress.player(ALICE).locked.isEmpty() && !g.isPlacementLocked(ALICE, "stone"), "unlocked");
        check(host.count(ALICE, Wire.ART) == 1 && host.count(BOB, Wire.ART) == 1, "art synced to all");

        g.blockBroken(BOB, "stone");
        g.receive(BOB, Wire.message(Wire.GALLERY, o -> o.writeUTF("block/stone")));
        check(host.count(BOB, Wire.GALLERY_LIST) == 0, "no peeking while locked");
        g.receive(BOB, open("block/stone"));
        int[] worse = stone.copyPixels();
        for (int i = 0; i < 40; i++) worse[i] = RED;
        g.receive(BOB, submit("block/stone", new Tex(16, 16, worse)));
        check(progress.player(BOB).done.containsKey("block/stone"), "bob passed relaxed");
        check(g.champion("block/stone").accuracy() == 100 && host.count(ALICE, Wire.ART) == 1, "best stays on display");
        check(g.rows().get(0).name().equals("alice"), "leaderboard order");

        g.mobKilled(ALICE, "cow_not_listed");
        g.mobKilled(ALICE, "zombie");
        g.receive(ALICE, open("entity/zombie/zombie"));
        g.receive(ALICE, submit("entity/zombie/zombie", a.texture("entity/zombie/zombie").fitWithin(32)));
        check(progress.player(ALICE).done.containsKey("entity/zombie/zombie"), "mob drawn at half size");

        Path save = root.resolve("save/progress.dat");
        progress.save(save);
        Progress again = Progress.load(save);
        check(again.player(ALICE).done.size() == 2 && again.player(BOB).name.equals("bob"), "save round trip");
        check(Arrays.equals(again.player(ALICE).done.get("block/stone").tex().argb(), stone.argb()), "pixels survive");
    }

    static void partyFlow(Path root) {
        FakeHost host = new FakeHost();
        Settings s = new Settings();
        s.mode = Settings.Mode.PARTY;
        Progress progress = new Progress();
        Game g = new Game(s, new VanillaAssets(root), progress, host);
        host.online.add(ALICE);
        g.join(ALICE, "alice");
        g.blockBroken(ALICE, "oak_log");
        check(progress.player(ALICE).locked.size() == 2, "both faces locked");
        host.online.add(BOB);
        g.join(BOB, "bob");
        check(host.count(BOB, Wire.LOCK) == 2, "late joiner shares challenges");
        g.blockBroken(BOB, "stone");
        check(progress.player(ALICE).locked.contains("block/stone"), "shared with everyone online");
    }

    static void oneDrawer(Path root) {
        FakeHost host = new FakeHost();
        Progress progress = new Progress();
        VanillaAssets a = new VanillaAssets(root);
        Game g = new Game(new Settings(), a, progress, host);
        host.online.add(ALICE);
        host.online.add(BOB);
        g.blockBroken(ALICE, "stone");
        g.blockBroken(BOB, "stone");
        check(progress.player(BOB).locked.isEmpty(), "friend is not asked while it is being drawn");
        host.online.remove(ALICE);
        g.blockBroken(BOB, "stone");
        check(progress.player(BOB).locked.contains("block/stone"), "an absent player's claim passes on");
        host.online.add(ALICE);
        g.join(ALICE, "alice");
        check(progress.player(ALICE).locked.isEmpty(), "and is not duplicated on return");
        g.receive(BOB, open("block/stone"));
        g.receive(BOB, submit("block/stone", a.texture("block/stone")));
        g.blockBroken(ALICE, "stone");
        check(progress.player(ALICE).locked.isEmpty(), "a finished texture is never asked again");
    }

    static void anyFlow(Path root) {
        FakeHost host = new FakeHost();
        Progress progress = new Progress();
        VanillaAssets a = new VanillaAssets(root);
        Settings s = new Settings();
        Game g = new Game(s, a, progress, host);
        host.online.add(ALICE);
        g.join(ALICE, "alice");
        g.mobKilled(ALICE, "zombie");
        check(progress.player(ALICE).locked.isEmpty(), "mob challenges are off by default");
        g.blockBroken(ALICE, "stone");
        g.receive(ALICE, open("block/stone"));
        g.receive(ALICE, submit("block/stone", Tex.blank(16, 16)));
        check(progress.player(ALICE).locked.contains("block/stone"), "an empty canvas is not a drawing");
        int[] scribble = new int[256];
        scribble[5] = RED;
        g.receive(ALICE, submit("block/stone", new Tex(16, 16, scribble)));
        check(progress.player(ALICE).locked.isEmpty(), "a single scribble is accepted");
        check(g.champion("block/stone").tex().argb()[5] == RED, "scribble is what everyone sees");

        g.setMobChallenges(true);
        g.mobKilled(ALICE, "zombie");
        check(progress.player(ALICE).locked.contains("entity/zombie/zombie"), "mob challenges can be switched on");
        long locks = host.count(ALICE, Wire.LOCK);
        g.setMobChallenges(false);
        check(progress.player(ALICE).locked.isEmpty() && host.count(ALICE, Wire.RESET) == 2, "switching off frees locked mobs and resyncs");
        check(host.count(ALICE, Wire.LOCK) == locks, "nothing re-locked");
        g.mobKilled(ALICE, "pig");
        check(progress.player(ALICE).locked.isEmpty(), "off again");
    }

    static void hardcoreFlow(Path root) {
        FakeHost host = new FakeHost();
        Properties p = new Properties();
        p.setProperty("mode", "hardcore");
        Progress progress = new Progress();
        VanillaAssets a = new VanillaAssets(root);
        Game g = new Game(Settings.from(p), a, progress, host);
        host.online.add(ALICE);
        g.blockBroken(ALICE, "stone");
        g.receive(ALICE, open("block/stone"));
        g.receive(ALICE, submit("block/stone", Tex.blank(16, 16)));
        check(progress.player(ALICE).locked.contains("block/stone"), "hardcore still needs a real drawing");
        int[] rough = a.texture("block/stone").copyPixels();
        for (int i = 0; i < rough.length; i++) rough[i] += 0x282828;
        g.receive(ALICE, submit("block/stone", new Tex(16, 16, rough)));
        check(progress.player(ALICE).locked.isEmpty(), "colours only need to be roughly right");
    }

    static void tints() {
        var tint = io.github.drawcraft.core.Tints.of("block/grass_block_top");
        Tex green = io.github.drawcraft.core.Tints.apply(new Tex(1, 1, new int[] {0x80FFFFFF}), tint.colour());
        check(green.argb()[0] == 0x8091BD59, "grey becomes grass green, alpha kept");
        check(io.github.drawcraft.core.Tints.of("block/stone") == null, "stone is not tinted");
        Tex mixed = io.github.drawcraft.core.Tints.over(new Tex(2, 1, new int[] {RED, RED}), new Tex(2, 1, new int[] {GREY, 0}));
        check(mixed.argb()[0] == GREY && mixed.argb()[1] == RED, "fringe over side");
    }

    // ---- synthetic asset tree (no Mojang files needed) ----

    static void fixtures(Path r) throws IOException {
        json(r, "blockstates/stone.json", "{\"variants\":{\"\":[{\"model\":\"minecraft:block/stone\"}]}}");
        json(r, "models/block/stone.json", "{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"minecraft:block/stone\"}}");
        json(r, "models/block/cube_all.json", "{\"textures\":{\"particle\":\"#all\",\"up\":\"#all\",\"north\":\"#all\"}}");
        json(r, "blockstates/oak_log.json", "{\"variants\":{\"axis=y\":{\"model\":\"block/oak_log\"}}}");
        json(r, "models/block/oak_log.json", "{\"parent\":\"block/column\",\"textures\":{\"end\":\"block/oak_log_top\",\"side\":\"block/oak_log\"}}");
        json(r, "models/block/column.json", "{\"textures\":{\"particle\":\"#side\",\"up\":\"#end\",\"north\":\"#side\"}}");
        json(r, "blockstates/water.json", "{\"variants\":{\"\":{\"model\":\"block/water\"}}}");
        json(r, "models/block/water.json", "{\"textures\":{\"particle\":\"block/water_still\"}}");
        image(r, "block/stone", 16, 16);
        image(r, "block/oak_log", 16, 16);
        image(r, "block/oak_log_top", 16, 16);
        image(r, "block/water_still", 16, 64);
        image(r, "entity/zombie/zombie", 64, 64);
        image(r, "entity/pig/pig_temperate", 64, 64);
        image(r, "entity/pig/pig_cold", 64, 64);
        image(r, "entity/sheep/sheep", 64, 32);
        image(r, "entity/sheep/sheep_wool", 64, 32);
    }

    static void json(Path r, String path, String text) throws IOException {
        Files.createDirectories(r.resolve(path).getParent());
        Files.writeString(r.resolve(path), text);
    }

    static void image(Path r, String id, int w, int h) throws IOException {
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = (i / 2 + i / w) % 3 == 0 ? 0xFF606060 : GREY;
        Path f = r.resolve("textures/" + id + ".png");
        Files.createDirectories(f.getParent());
        Files.write(f, rgbaPng(w, h, px));
    }

    static byte[] rgbaPng(int w, int h, int[] px) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(raw)) {
            for (int y = 0; y < h; y++) {
                z.write(0);
                for (int x = 0; x < w; x++) {
                    int p = px[y * w + x];
                    z.write(p >> 16); z.write(p >> 8); z.write(p); z.write(p >>> 24);
                }
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(out);
        d.writeLong(0x89504E470D0A1A0AL);
        ByteArrayOutputStream hdr = new ByteArrayOutputStream();
        DataOutputStream hd = new DataOutputStream(hdr);
        hd.writeInt(w); hd.writeInt(h); hd.write(new byte[] {8, 6, 0, 0, 0});
        chunk(d, "IHDR", hdr.toByteArray());
        chunk(d, "IDAT", raw.toByteArray());
        chunk(d, "IEND", new byte[0]);
        return out.toByteArray();
    }

    static void chunk(DataOutputStream d, String type, byte[] data) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(type.getBytes());
        crc.update(data);
        d.writeInt(data.length);
        d.writeBytes(type);
        d.write(data);
        d.writeInt((int) crc.getValue());
    }
}
