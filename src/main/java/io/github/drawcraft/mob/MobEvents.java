package io.github.drawcraft.mob;

import io.github.drawcraft.DrawCraft;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

public final class MobEvents {
    private MobEvents() {}

    public static void register() {
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (DrawCraft.game() == null || !(source.getEntity() instanceof ServerPlayer p) || p.isCreative()) return;
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            if (id.getNamespace().equals("minecraft")) DrawCraft.game().mobKilled(p.getUUID(), id.getPath());
        });
    }
}
