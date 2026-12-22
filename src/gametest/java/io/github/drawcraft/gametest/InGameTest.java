package io.github.drawcraft.gametest;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.drawcraft.client.ClientState;
import io.github.drawcraft.client.gui.EditorScreen;
import io.github.drawcraft.core.Tex;
import io.github.drawcraft.network.Wire;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;

/** Plays a block and a mob challenge in a real client, in singleplayer and on a dedicated server. */
public class InGameTest implements FabricClientGameTest {
    private static final Logger LOG = LoggerFactory.getLogger("drawcraft-test");
    private static final int MAGENTA = 0xFFFF00FF, CYAN = 0xFF00FFFF;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("soundmimic")) {
            throw new AssertionError("Sound Mimic is not loaded, so this test would not prove the two work together");
        }
        LOG.info("Sound Mimic and DrawCraft are both loaded");
        LOG.info("--- singleplayer ---");
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            play(context, world.getServer());
        }

        // The same again over a real network connection to a dedicated server.
        LOG.info("--- dedicated server ---");
        Properties properties = new Properties();
        properties.setProperty("level-type", "minecraft:flat");
        try (TestDedicatedServerContext server = context.worldBuilder().createServer(properties)) {
            try (TestDedicatedServerConnection connection = server.connect()) {
                connection.waitForChunksRender();
                play(context, server);
            }
            // Joining later (as a friend would) must deliver everyone's drawings, with nothing left locked.
            LOG.info("--- rejoin ---");
            try (TestDedicatedServerConnection connection = server.connect()) {
                connection.waitForChunksDownload();
                await(context, "drawings delivered on join", () -> ClientState.art.containsKey("block/stone")
                        && ClientState.art.containsKey("entity/pig/pig_temperate") && ClientState.locked.isEmpty());
            }
        }
        LOG.info("DrawCraft in-game test passed");
    }

    private static void play(ClientGameTestContext context, TestServerContext server) {
        server.runCommand("gamemode survival @a");
        server.runCommand("execute as @a at @s run tp @s ~ ~ ~ 0 10");
        server.runCommand("execute at @p run fill ~-4 ~ ~4 ~4 ~4 ~4 minecraft:stone");
        server.runCommand("execute at @p run setblock ~2 ~ ~ minecraft:stone");
        context.waitTicks(20);

        // Breaking stone locks it and opens the editor.
        server.runOnServer(minecraft -> {
            ServerPlayer player = minecraft.getPlayerList().getPlayers().get(0);
            player.gameMode.destroyBlock(player.blockPosition().offset(2, 0, 0));
        });
        await(context, "stone locked", () -> ClientState.locked.contains("block/stone"));
        context.waitForScreen(EditorScreen.class);
        await(context, "challenge received", () -> ClientState.challenges.containsKey("block/stone"));
        context.waitTicks(5);
        context.takeScreenshot("1-editor");

        // A real click on the middle of the canvas must paint a pixel.
        double[] at = context.computeOnClient(client -> {
            int width = client.getWindow().getGuiScaledWidth(), height = client.getWindow().getGuiScaledHeight();
            int areaWidth = width - Math.clamp(width / 4, 80, 140) - 6 - 56 - 8;
            int cell = Math.max(1, Math.min(areaWidth / 16, (height - 72) / 16));
            double scale = (double) client.getWindow().getScreenWidth() / width;
            return new double[] {(56 + areaWidth / 2.0) * scale, (42 + 8.5 * cell) * scale};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        await(context, "click paints a pixel", () -> {
            int[] draft = ClientState.drafts.get("block/stone");
            if (draft != null) for (int p : draft) if (p != 0) return true;
            return false;
        });

        context.runOnClient(client -> ((EditorScreen) client.gui.screen()).openChooser());
        context.waitTicks(3);
        int before = context.computeOnClient(client -> ((EditorScreen) client.gui.screen()).chooserColour());
        double[] field = context.computeOnClient(client -> {
            int[] p = ((EditorScreen) client.gui.screen()).chooserPoint(0.8, 0.2);
            double scale = (double) client.getWindow().getScreenWidth() / client.getWindow().getGuiScaledWidth();
            return new double[] {p[0] * scale, p[1] * scale};
        });
        context.getInput().setCursorPos(field[0], field[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        await(context, "clicking the colour field changes the colour", () ->
                Minecraft.getInstance().gui.screen() instanceof EditorScreen e && e.chooserColour() != before);
        context.waitTicks(3);
        context.takeScreenshot("1b-colour-chooser");

        context.setScreen(() -> null);
        context.waitTicks(10);
        int[] locked = count(context.takeScreenshot("2-stone-locked"));
        LOG.info("locked stone: bright={} magenta={}", locked[2], locked[0]);
        check(locked[2] > 2000, "locked stone should look like a white checkerboard");

        submit(context, "block/stone", MAGENTA);
        context.waitTicks(20);
        context.setScreen(() -> null);
        context.waitTicks(10);
        int[] drawn = count(context.takeScreenshot("3-stone-drawn"));
        LOG.info("drawn stone: bright={} magenta={}", drawn[2], drawn[0]);
        check(drawn[0] > 500, "the drawing should be visible on stone blocks");

        // Same for a mob.
        server.runCommand("drawcraft mobs on");
        server.runCommand("execute at @p run summon minecraft:pig ~ ~ ~2 {NoAI:1b,Silent:1b}");
        context.waitTicks(10);
        server.runCommand("damage @e[type=minecraft:pig,limit=1] 1000 minecraft:player_attack by @p");
        await(context, "pig locked", () -> ClientState.locked.stream().anyMatch(t -> t.startsWith("entity/pig/")));
        String pig = context.computeOnClient(client -> ClientState.locked.iterator().next());
        LOG.info("pig texture: {}", pig);
        context.setScreen(() -> null);
        context.waitTicks(5);
        context.setScreen(EditorScreen::new);
        await(context, "pig challenge received", () -> ClientState.challenges.containsKey(pig));
        context.waitTicks(5);
        context.takeScreenshot("4-pig-editor");
        submit(context, pig, CYAN);
        context.setScreen(() -> null);
        server.runCommand("execute at @p run summon minecraft:pig ~ ~ ~2 {NoAI:1b,Silent:1b,Rotation:[180f,0f]}");
        context.waitTicks(30);
        int[] mob = count(context.takeScreenshot("5-pig-drawn"));
        LOG.info("drawn pig: cyan={}", mob[1]);
        check(mob[1] > 100, "the drawing should be visible on the pig");

        context.setScreen(EditorScreen::new);
        context.waitTicks(5);
        context.takeScreenshot("6-nothing-left");
        context.setScreen(() -> null);

        // Grass has a fringe overlay: it must not be a drawing of its own.
        server.runCommand("execute at @p run setblock ~2 ~ ~ minecraft:grass_block");
        context.waitTicks(10);
        server.runOnServer(minecraft -> {
            ServerPlayer player = minecraft.getPlayerList().getPlayers().get(0);
            player.gameMode.destroyBlock(player.blockPosition().offset(2, 0, 0));
        });
        await(context, "grass side locked", () -> ClientState.locked.contains("block/grass_block_side"));
        context.waitTicks(10);
        check(context.computeOnClient(client -> ClientState.locked.stream().noneMatch(t -> t.endsWith("_overlay"))),
                "no overlay challenge");
        context.setScreen(() -> null);
        server.runCommand("execute at @p run fill ~-2 ~ ~2 ~2 ~1 ~2 minecraft:grass_block");
        context.waitTicks(20);
        context.takeScreenshot("7-grass-locked");
        for (String texture : context.computeOnClient(client -> java.util.List.copyOf(ClientState.locked))) {
            context.runOnClient(client -> ClientState.send(Wire.OPEN, out -> out.writeUTF(texture)));
            await(context, texture + " opened", () -> ClientState.challenges.containsKey(texture));
            if (texture.equals("block/grass_block_top")) {
                int first = context.computeOnClient(client -> ClientState.challenges.get(texture).reference().argb()[0]);
                check((first >> 8 & 255) > (first >> 16 & 255) && (first >> 8 & 255) > (first & 255),
                        "the grass original must be shown green, not grey");
            }
            submit(context, texture, MAGENTA);
        }
        context.setScreen(() -> null);
        context.waitTicks(20);
        context.takeScreenshot("8-grass-drawn");

        // A player with the editor open is left alone by monsters.
        server.runCommand("difficulty normal");
        server.runCommand("execute at @p run setblock ~2 ~ ~ minecraft:cobblestone");
        context.waitTicks(10);
        server.runOnServer(minecraft -> {
            ServerPlayer player = minecraft.getPlayerList().getPlayers().get(0);
            player.gameMode.destroyBlock(player.blockPosition().offset(2, 0, 0));
        });
        await(context, "cobblestone locked", () -> ClientState.locked.contains("block/cobblestone"));
        context.waitTicks(10);
        context.setScreen(() -> null);
        server.runCommand("execute at @p run summon minecraft:husk ~1 ~ ~ {PersistenceRequired:1b,NoAI:1b}");
        context.waitTicks(10);
        check(monster(server, (husk, player) -> husk.canAttack(player)), "control: a husk may attack the player");
        monster(server, (husk, player) -> {
            husk.setTarget(player);
            return true;
        });
        context.setScreen(EditorScreen::new);
        context.waitTicks(10);
        check(monster(server, (husk, player) -> husk.getTarget() == null), "a chasing monster gives up");
        check(monster(server, (husk, player) -> !husk.canAttack(player)), "monsters may not attack a drawing player");
        float health = health(server);
        server.runCommand("damage @p 4 minecraft:mob_attack by @e[type=minecraft:husk,limit=1]");
        context.waitTicks(20);
        check(health(server) == health, "a drawing player must not be hurt");
        context.setScreen(() -> null);
        context.waitTicks(20);
        check(monster(server, (husk, player) -> husk.canAttack(player)), "monsters may attack again after closing");
        server.runCommand("damage @p 4 minecraft:mob_attack by @e[type=minecraft:husk,limit=1]");
        context.waitTicks(5);
        check(health(server) < health, "damage works again after closing");
        context.setScreen(EditorScreen::new);
        context.waitTicks(10);
        check(monster(server, (husk, player) -> husk.canAttack(player)), "no protection straight after being hurt");
        context.setScreen(() -> null);
        server.runCommand("kill @e[type=minecraft:husk]");
        server.runCommand("difficulty peaceful");
        LOG.info("ok: protected while drawing");
        context.runOnClient(client -> ClientState.send(Wire.OPEN, out -> out.writeUTF("block/cobblestone")));
        await(context, "cobblestone opened", () -> ClientState.challenges.containsKey("block/cobblestone"));
        submit(context, "block/cobblestone", MAGENTA);
    }

    private static float health(TestServerContext server) {
        return server.computeOnServer(minecraft -> minecraft.getPlayerList().getPlayers().get(0).getHealth());
    }

    private static boolean monster(TestServerContext server, BiPredicate<Mob, ServerPlayer> test) {
        return server.computeOnServer(minecraft -> {
            ServerPlayer player = minecraft.getPlayerList().getPlayers().get(0);
            return test.test(player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(16),
                    mob -> mob.getType().toString().contains("husk")).get(0), player);
        });
    }

    /** Submits the reference with every fourth opaque pixel recoloured: 75% accurate, so it passes. */
    private static void submit(ClientGameTestContext context, String texture, int mark) {
        context.runOnClient(client -> {
            Tex reference = ClientState.challenges.get(texture).reference();
            int[] pixels = reference.copyPixels();
            int opaque = 0;
            for (int i = 0; i < pixels.length; i++) {
                if ((pixels[i] >>> 24) != 0 && opaque++ % 4 == 0) pixels[i] = mark;
            }
            ClientState.send(Wire.SUBMIT, out -> {
                out.writeUTF(texture);
                Wire.writeTex(out, new Tex(reference.width(), reference.height(), pixels));
            });
        });
        await(context, texture + " accepted", () -> !ClientState.locked.contains(texture) && ClientState.art.containsKey(texture));
    }

    private static void await(ClientGameTestContext context, String what, BooleanSupplier condition) {
        try {
            context.waitFor(client -> condition.getAsBoolean(), 400);
        } catch (AssertionError e) {
            LOG.error("Failed waiting for '{}'. locked={} challenges={} art={} last={}", what,
                    ClientState.locked, ClientState.challenges.keySet(), ClientState.art.keySet(), ClientState.lastResult);
            throw e;
        }
        LOG.info("ok: {}", what);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    /** Pixel counts in a screenshot: {magenta, cyan, near-white}. */
    private static int[] count(Path file) {
        try {
            BufferedImage image = ImageIO.read(file.toFile());
            int[] n = new int[3];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int p = image.getRGB(x, y), r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
                    if (r > 80 && b > 80 && g * 2 < Math.min(r, b)) n[0]++;
                    if (g > 80 && b > 80 && r * 2 < Math.min(g, b)) n[1]++;
                    if (r > 130 && g > 130 && b > 130) n[2]++;
                }
            }
            return n;
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
