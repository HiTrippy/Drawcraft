package io.github.drawcraft.mob;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Takes a player "out of the game" while their drawing editor is open. Invulnerable entities cannot be
 * hurt and are not picked as targets. The tag records that we set the flag, so it is always undone,
 * even after a crash, and an invulnerability set by someone else is left alone.
 */
public final class DrawingProtection {
    private static final String TAG = "drawcraft_drawing";

    private static final long CALM_MILLIS = 5000;
    private static final Map<UUID, Long> lastHurt = new HashMap<>();

    private DrawingProtection() {}

    public static void register() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) lastHurt.put(player.getUUID(), System.currentTimeMillis());
            return true;
        });
    }

    /** The editor must not be a way out of a fight, a fall or a fire. */
    private static boolean inDanger(ServerPlayer player) {
        Long hurt = lastHurt.get(player.getUUID());
        return hurt != null && System.currentTimeMillis() - hurt < CALM_MILLIS
                || !player.onGround() || player.isOnFire() || player.isInLava();
    }

    public static void start(ServerPlayer player) {
        if (player.getAbilities().invulnerable) return;
        if (inDanger(player)) {
            player.sendOverlayMessage(Component.literal("You are in danger, so drawing does not protect you this time."));
            return;
        }
        player.addTag(TAG);
        player.getAbilities().invulnerable = true;
        // Mobs already chasing this player give up.
        for (Mob mob : player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(48),
                mob -> mob.getTarget() == player)) {
            mob.setTarget(null);
        }
    }

    public static void stop(ServerPlayer player) {
        if (player.removeTag(TAG)) player.getAbilities().invulnerable = false;
    }
}
