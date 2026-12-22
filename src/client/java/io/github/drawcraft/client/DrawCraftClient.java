package io.github.drawcraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.drawcraft.client.gui.EditorScreen;
import io.github.drawcraft.client.render.TextureReplacer;
import io.github.drawcraft.network.Payloads;
import io.github.drawcraft.network.Wire;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class DrawCraftClient implements ClientModInitializer {
    private static KeyMapping openKey;
    private static boolean autoOpen = true;
    private static int quietTicks;
    private static boolean helloSent;
    private static boolean busy;

    @Override
    public void onInitializeClient() {
        loadPreferences();
        openKey = KeyMappingHelper.registerKeyMapping(
                new KeyMapping("key.drawcraft.open", InputConstants.KEY_J, KeyMapping.Category.MISC));

        ClientPlayNetworking.registerGlobalReceiver(Payloads.ToClient.TYPE,
                (payload, context) -> ClientState.receive(payload.data()));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> {
            ClientState.reset();
            helloSent = false;
            busy = false;
        }));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            TextureReplacer.tick();
            // Ask the server for the current locks and drawings once we are really in the world.
            if (!helloSent && client.player != null && ClientPlayNetworking.canSend(Payloads.ToServer.TYPE)) {
                helloSent = true;
                ClientState.send(Wire.HELLO, out -> { });
            }
            // Tell the server while we are drawing, so it can keep us safe until the editor is closed.
            boolean drawing = client.gui.screen() instanceof EditorScreen && (busy || !ClientState.locked.isEmpty());
            if (drawing != busy && helloSent) {
                busy = drawing;
                ClientState.send(Wire.BUSY, out -> out.writeBoolean(drawing));
            }
            // Once the editor has been seen, do not pop it up again for the same challenges.
            if (client.gui.screen() instanceof EditorScreen) ClientState.newChallenge = false;
            while (openKey.consumeClick()) {
                if (client.gui.screen() == null) client.gui.setScreen(new EditorScreen());
            }
            // Wait a moment with nothing else on screen, so we never cover another mod's panel.
            if (client.player == null || client.gui.screen() != null || client.player.hurtTime > 0) {
                quietTicks = 0;
            } else if (++quietTicks > 30 && ClientState.newChallenge && autoOpen) {
                ClientState.newChallenge = false;
                client.gui.setScreen(new EditorScreen());
            }
        });
    }

    private static void loadPreferences() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("drawcraft-client.properties");
        Properties p = new Properties();
        try {
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    p.load(in);
                }
                autoOpen = Boolean.parseBoolean(p.getProperty("autoOpen", "true"));
            } else {
                p.setProperty("autoOpen", "true");
                try (OutputStream out = Files.newOutputStream(file)) {
                    p.store(out, "autoOpen: pop up the drawing editor when a new texture is locked");
                }
            }
        } catch (IOException ignored) {
            // defaults apply
        }
    }
}
