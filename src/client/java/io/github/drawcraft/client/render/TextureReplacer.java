package io.github.drawcraft.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import io.github.drawcraft.client.ClientState;
import io.github.drawcraft.core.Tex;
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
import java.util.HashSet;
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
            hideOverlay(mc, atlas, texture, wanted == original);
        } else {
            registerEntity(mc, png, original, wanted);
        }
    }

    /**
     * Some faces have a second layer on top (the grass fringe). While the face is locked or hand drawn,
     * make that layer see-through so only the face itself shows.
     */
    private static void hideOverlay(Minecraft mc, TextureAtlas atlas, String texture, boolean restore) throws Exception {
        Identifier png = Identifier.withDefaultNamespace("textures/" + texture + "_overlay.png");
        var resource = mc.getResourceManager().getResource(png);
        if (resource.isEmpty()) return;
        try (InputStream in = resource.get().open(); NativeImage image = NativeImage.read(in)) {
            int w = image.getWidth(), h = image.getHeight();
            int[] px = new int[w * h];
            if (restore) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) px[y * w + x] = image.getPixel(x, y);
                }
            }
            uploadSprite(atlas, Identifier.withDefaultNamespace(texture + "_overlay"), new Image(w, h, px));
        }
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
