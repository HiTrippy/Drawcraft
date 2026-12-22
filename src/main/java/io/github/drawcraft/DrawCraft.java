package io.github.drawcraft;

import io.github.drawcraft.assets.AssetLocator;
import io.github.drawcraft.assets.VanillaAssets;
import io.github.drawcraft.block.BlockEvents;
import io.github.drawcraft.config.Settings;
import io.github.drawcraft.core.Game;
import io.github.drawcraft.mob.DrawingProtection;
import io.github.drawcraft.mob.MobEvents;
import io.github.drawcraft.network.Payloads;
import io.github.drawcraft.network.Wire;
import io.github.drawcraft.storage.Progress;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class DrawCraft implements ModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("drawcraft");

    private static Game game;
    private static Progress progress;
    private static Path saveFile;
    private static Path settingsFile;
    private static Settings settings;
    private static int ticks;

    /** Null when no server is running or setup failed (see the log). */
    public static Game game() {
        return game;
    }

    @Override
    public void onInitialize() {
        Payloads.register();
        BlockEvents.register();
        MobEvents.register();
        DrawingProtection.register();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("drawcraft")
                        .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("mobs")
                                .executes(c -> report(c.getSource()))
                                .then(Commands.literal("on").executes(c -> setMobs(c.getSource(), true)))
                                .then(Commands.literal("off").executes(c -> setMobs(c.getSource(), false))))));

        ServerLifecycleEvents.SERVER_STARTED.register(DrawCraft::start);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            save();
            game = null;
            progress = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % 600 == 0) save();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> DrawingProtection.stop(handler.getPlayer()));
        ServerPlayNetworking.registerGlobalReceiver(Payloads.ToServer.TYPE, (payload, context) -> {
            if (game == null) return;
            ServerPlayer player = context.player();
            // The client says hello once it is really in the world; sending at join time is too early.
            if (payload.data().length > 0 && payload.data()[0] == Wire.HELLO) {
                DrawingProtection.stop(player);
                game.join(player.getUUID(), player.getName().getString());
            } else if (payload.data().length > 1 && payload.data()[0] == Wire.BUSY) {
                if (payload.data()[1] != 0 && settings.protectWhileDrawing) DrawingProtection.start(player);
                else DrawingProtection.stop(player);
            } else {
                game.receive(player.getUUID(), payload.data());
            }
        });
    }

    private static void start(MinecraftServer server) {
        try {
            settingsFile = FabricLoader.getInstance().getConfigDir().resolve("drawcraft.properties");
            settings = Settings.load(settingsFile);
            saveFile = server.getWorldPath(LevelResource.DATA).resolve("drawcraft/progress.dat");
            progress = Progress.load(saveFile);
            VanillaAssets assets = new VanillaAssets(AssetLocator.locate(settings.downloadVanillaAssets, LOG));
            game = new Game(settings, assets, progress, host(server));
            LOG.info("DrawCraft ready in {} mode", settings.mode);
        } catch (IOException | RuntimeException e) {
            game = null;
            progress = null;
            LOG.error("DrawCraft is disabled for this session", e);
        }
    }

    private static int report(CommandSourceStack source) {
        boolean on = settings != null && settings.mobChallenges;
        source.sendSuccess(() -> Component.literal("DrawCraft mob challenges are " + (on ? "ON" : "OFF")
                + ". Use /drawcraft mobs on|off"), false);
        return 1;
    }

    private static int setMobs(CommandSourceStack source, boolean on) {
        if (game == null || settings == null) {
            source.sendFailure(Component.literal("DrawCraft is not running (see the server log)."));
            return 0;
        }
        game.setMobChallenges(on);
        try {
            Settings.saveKey(settingsFile, "mobChallenges", Boolean.toString(on));
        } catch (IOException e) {
            LOG.error("Could not save the setting", e);
        }
        source.sendSuccess(() -> Component.literal("DrawCraft mob challenges are now " + (on ? "ON" : "OFF")
                + (on ? "" : ". Locked mob textures were freed.")), true);
        return 1;
    }

    private static Game.Host host(MinecraftServer server) {
        return new Game.Host() {
            @Override
            public void send(UUID id, byte[] message) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null && ServerPlayNetworking.canSend(p, Payloads.ToClient.TYPE)) {
                    ServerPlayNetworking.send(p, new Payloads.ToClient(message));
                }
            }

            @Override
            public Set<UUID> online() {
                Set<UUID> ids = new HashSet<>();
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (ServerPlayNetworking.canSend(p, Payloads.ToClient.TYPE)) ids.add(p.getUUID());
                }
                return ids;
            }

            @Override
            public void tell(UUID id, String text) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) p.sendSystemMessage(Component.literal(text));
            }

            @Override
            public long now() {
                return System.currentTimeMillis();
            }
        };
    }

    private static void save() {
        if (progress == null) return;
        try {
            progress.saveIfDirty(saveFile);
        } catch (IOException e) {
            LOG.error("Could not save DrawCraft progress", e);
        }
    }
}
