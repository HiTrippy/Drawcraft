package io.github.drawcraft.block;

import io.github.drawcraft.DrawCraft;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;

public final class BlockEvents {
    private BlockEvents() {}

    public static void register() {
        // AFTER, so anything that cancels the break (such as Sound Mimic) wins and no challenge starts.
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            String name = vanillaName(state.getBlock());
            if (name != null && DrawCraft.game() != null && player instanceof ServerPlayer p && !p.isCreative()) {
                DrawCraft.game().blockBroken(p.getUUID(), name);
            }
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            // Only the server decides; a refused placement is rolled back on the client automatically.
            if (level.isClientSide() || player.isCreative() || player.isSpectator()) return InteractionResult.PASS;
            if (!(player.getItemInHand(hand).getItem() instanceof BlockItem item)) return InteractionResult.PASS;
            // Opening chests, furnaces and the like stays possible while holding a locked block.
            if (!player.isShiftKeyDown() && level.getBlockState(hit.getBlockPos()).getMenuProvider(level, hit.getBlockPos()) != null) {
                return InteractionResult.PASS;
            }
            String name = vanillaName(item.getBlock());
            if (name == null) return InteractionResult.PASS;
            if (DrawCraft.game() == null || !DrawCraft.game().isPlacementLocked(player.getUUID(), name)) return InteractionResult.PASS;
            if (player instanceof ServerPlayer p) {
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("You have to draw that block before you can place it!"));
                p.containerMenu.sendAllDataToRemote();
            }
            return InteractionResult.FAIL;
        });
    }

    private static String vanillaName(Block block) {
        Identifier id = BuiltInRegistries.BLOCK.getKey(block);
        return id.getNamespace().equals("minecraft") ? id.getPath() : null;
    }
}
