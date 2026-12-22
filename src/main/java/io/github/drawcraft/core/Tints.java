package io.github.drawcraft.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vanilla stores some block textures in grey and colours them while drawing the world. Players draw what
 * they see, so the server colours the original the same way (using the default, plains-like colours) and
 * the client stops tinting a block once its texture is hand drawn.
 */
public final class Tints {
    public static final int GRASS = 0xFF91BD59, FOLIAGE = 0xFF77AB2F;

    public record Tint(int colour, List<String> blocks) {}

    private static final Map<String, Tint> BY_TEXTURE = new HashMap<>();

    private static void put(int colour, String texture, String... blocks) {
        BY_TEXTURE.put("block/" + texture, new Tint(colour, List.of(blocks)));
    }

    static {
        put(GRASS, "grass_block_top", "grass_block");
        put(GRASS, "short_grass", "short_grass");
        put(GRASS, "fern", "fern", "potted_fern");
        put(GRASS, "tall_grass_top", "tall_grass");
        put(GRASS, "tall_grass_bottom", "tall_grass");
        put(GRASS, "large_fern_top", "large_fern");
        put(GRASS, "large_fern_bottom", "large_fern");
        put(GRASS, "sugar_cane", "sugar_cane");
        put(GRASS, "bush", "bush");
        put(GRASS, "pink_petals_stem", "pink_petals");
        put(GRASS, "wildflowers_stem", "wildflowers");
        for (String wood : new String[] {"oak", "jungle", "acacia", "dark_oak", "mangrove"}) {
            put(FOLIAGE, wood + "_leaves", wood + "_leaves");
        }
        put(FOLIAGE, "vine", "vine");
        put(0xFF619961, "spruce_leaves", "spruce_leaves");
        put(0xFF80A755, "birch_leaves", "birch_leaves");
        put(0xFF208030, "lily_pad", "lily_pad");
        put(0xFF5C3C32, "leaf_litter", "leaf_litter");
        for (String plant : new String[] {"melon", "pumpkin"}) {
            put(0xFFE0C71C, plant + "_stem", plant + "_stem");
            put(0xFFE0C71C, "attached_" + plant + "_stem", "attached_" + plant + "_stem");
        }
    }

    private Tints() {}

    /** The tint for a texture id such as "block/oak_leaves", or null if the game does not colour it. */
    public static Tint of(String textureId) {
        return BY_TEXTURE.get(textureId);
    }

    public static Map<String, Tint> all() {
        return BY_TEXTURE;
    }

    /** Multiplies colour channels like the game does; alpha is unchanged. */
    public static Tex apply(Tex t, int colour) {
        int[] out = new int[t.argb().length];
        for (int i = 0; i < out.length; i++) {
            int p = t.argb()[i];
            int r = (p >> 16 & 255) * (colour >> 16 & 255) / 255;
            int g = (p >> 8 & 255) * (colour >> 8 & 255) / 255;
            int b = (p & 255) * (colour & 255) / 255;
            out[i] = p & 0xFF000000 | r << 16 | g << 8 | b;
        }
        return new Tex(t.width(), t.height(), out);
    }

    /** Paints the opaque pixels of a top layer over a base of the same size. */
    public static Tex over(Tex base, Tex top) {
        if (base.width() != top.width() || base.height() != top.height()) return base;
        int[] out = base.copyPixels();
        for (int i = 0; i < out.length; i++) {
            if ((top.argb()[i] >>> 24) >= 128) out[i] = top.argb()[i];
        }
        return new Tex(base.width(), base.height(), out);
    }
}
