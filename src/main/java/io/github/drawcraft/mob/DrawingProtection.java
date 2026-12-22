package io.github.drawcraft.mob;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/**
 * Takes a player "out of the game" while their drawing editor is open. Invulnerable entities cannot be
 * hurt and are not picked as targets. The tag records that we set the flag, so it is always undone,
 * even after a crash, and an invulnerability set by someone else is left alone.
 */
public final class DrawingProtection {
    private static final String TAG = "drawcraft_drawing";

    private DrawingProtection() {}

    public static void start(ServerPlayer player) {
        if (player.getAbilities().invulnerable) return;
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
