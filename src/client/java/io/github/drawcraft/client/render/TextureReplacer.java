package io.github.drawcraft.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import io.github.drawcraft.client.ClientState;
import io.github.drawcraft.core.Tex;
import io.github.drawcraft.core.Tints;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The only class that touches the GPU. Block textures are patched in place inside the block atlas;
 * mob textures get a replacement texture provider. No mixins and no files written to resource packs.
 */
public final class TextureReplacer {
    private static final Logger LOG = LoggerFactory.getLogger("drawcraft");
    private static final Set<String> replaced = new HashSet<>();
    /** Changes identity when resources are reloaded, which wipes our edits. */
    private static TextureAtlasSprite probe;
    /** Blocks whose tint we removed, with the tint to put back. */
    private static final Map<String, List<BlockTintSource>> untinted = new HashMap<>();

    private record Image(int width, int height, int[] argb) {}

    private TextureReplacer() {}

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null && ClientState.dirty.isEmpty()) return;
        TextureAtlas atlas = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        TextureAtlasSprite now = atlas.getSprite(Identifier.withDefaultNamespace("block/stone"));
        if (now != probe) {
            probe = now;
            ClientState.dirty.addAll(replaced);
        }
        if (ClientState.dirty.isEmpty()) return;
        updateTints(mc);
        for (String texture : Set.copyOf(ClientState.dirty)) {
            ClientState.dirty.remove(texture);
            try {
                apply(mc, atlas, texture);
            } catch (Exception e) {
                LOG.error("Could not replace texture {}", texture, e);
            }
        }
    }

    private static void apply(Minecraft mc, TextureAtlas atlas, String texture) throws Exception {
        Identifier png = Identifier.withDefaultNamespace("textures/" + texture + ".png");
        var resource = mc.getResourceManager().getResource(png);
        if (resource.isEmpty()) return;
        Image original;
        try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
            int[] px = new int[image.getWidth() * image.getHeight()];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) px[y * image.getWidth() + x] = image.getPixel(x, y);
            }
            original = new Image(image.getWidth(), image.getHeight(), px);
        }
        Tex art = ClientState.art.get(texture);
        Image wanted = ClientState.locked.contains(texture) ? placeholder(original)
                : art != null ? new Image(art.width(), art.height(), art.argb()) : original;
        if (wanted == original) replaced.remove(texture);
        else replaced.add(texture);

        if (texture.startsWith("block/")) {
            uploadSprite(atlas, Identifier.withDefaultNamespace(texture), wanted);
            if (texture.equals("block/grass_block_side") || texture.equals("block/grass_block_top")) {
                updateGrassFringe(mc, atlas);
            }
        } else {
            registerEntity(mc, png, original, wanted);
        }
    }

    private static boolean isOurs(String texture) {
        return ClientState.locked.contains(texture) || ClientState.art.containsKey(texture);
    }

    /**
     * The grass side has a second, tinted layer on top. Once the side is locked or drawn it is hidden. If
     * only the top is, the whole block stops being tinted, so the layer has to be coloured here instead.
     */
    private static void updateGrassFringe(Minecraft mc, TextureAtlas atlas) throws Exception {
        String overlay = "block/grass_block_side_overlay";
        var resource = mc.getResourceManager().getResource(Identifier.withDefaultNamespace("textures/" + overlay + ".png"));
        if (resource.isEmpty()) return;
        try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
            int w = image.getWidth(), h = image.getHeight();
            int[] px = new int[w * h];
            if (!isOurs("block/grass_block_side")) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) px[y * w + x] = image.getPixel(x, y);
                }
                if (isOurs("block/grass_block_top")) px = Tints.apply(new Tex(w, h, px), Tints.GRASS).argb();
            }
            uploadSprite(atlas, Identifier.withDefaultNamespace(overlay), new Image(w, h, px));
        }
    }

    /** Stops the game colouring blocks whose grey texture has been replaced by a coloured drawing. */
    private static void updateTints(Minecraft mc) {
        Set<String> wanted = new HashSet<>();
        Tints.all().forEach((texture, tint) -> {
            if (isOurs(texture)) wanted.addAll(tint.blocks());
        });
        if (wanted.equals(untinted.keySet())) return;
        BlockColors colours = mc.getBlockColors();
        for (String name : Set.copyOf(untinted.keySet())) {
            if (!wanted.contains(name)) colours.register(untinted.remove(name), block(name));
        }
        for (String name : wanted) {
            if (untinted.containsKey(name)) continue;
            Block block = block(name);
            List<BlockTintSource> original = List.copyOf(colours.getTintSources(block.defaultBlockState()));
            untinted.put(name, original);
            BlockTintSource white = state -> -1;
            colours.register(Collections.nCopies(original.size(), white), block);
        }
        // Tints are baked into the world's geometry, so it has to be rebuilt.
        if (mc.level != null) mc.levelExtractor.allChanged();
    }

    private static Block block(String name) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name));
    }

    /** A blank "undrawn" look that keeps the original's outline so models keep their shape. */
    private static Image placeholder(Image original) {
        int w = original.width(), h = original.height();
        int cell = Math.max(1, w / 8);
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if ((original.argb()[i] >>> 24) == 0) continue;
                px[i] = ((x / cell + y / cell) & 1) == 0 ? 0xFFF2F2F2 : 0xFFC9C9D4;
            }
        }
        return new Image(w, h, px);
    }

    private static void uploadSprite(TextureAtlas atlas, Identifier id, Image image) {
        TextureAtlasSprite sprite = atlas.getSprite(id);
        if (!sprite.contents().name().equals(id)) return;
        var texture = atlas.getTexture().textureView().texture();
        int width = sprite.contents().width(), height = sprite.contents().height();
        int padding = Math.max(0, Math.round(sprite.getU0() * texture.getWidth(0)) - sprite.getX());
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        for (int level = 0; level < texture.getMipLevels(); level++) {
            int w = (width + 2 * padding) >> level, h = (height + 2 * padding) >> level;
            if (w == 0 || h == 0) break;
            ByteBuffer buffer = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    // Position in full-size sprite coordinates; the padding repeats the edge pixels.
                    int sx = Math.clamp((x << level) + (1 << level) / 2 - padding, 0, width - 1);
                    int sy = Math.clamp((y << level) + (1 << level) / 2 - padding, 0, height - 1);
                    int argb = image.argb()[sy * image.height() / height * image.width() + sx * image.width() / width];
                    buffer.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
                }
            }
            buffer.flip();
            encoder.writeToTexture(texture, buffer, level, 0, sprite.getX() >> level, sprite.getY() >> level, w, h);
        }
    }

    private static void registerEntity(Minecraft mc, Identifier id, Image original, Image wanted) {
        int w = original.width(), h = original.height();
        try (NativeImage image = new NativeImage(w, h, false)) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    image.setPixel(x, y, wanted.argb()[y * wanted.height() / h * wanted.width() + x * wanted.width() / w]);
                }
            }
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            var resources = TextureResources.from2dImage(id::toString, image, sampler);
            mc.getTextureManager().registerProvider(id, new ExternalTextureProvider(resources));
        }
    }
}
