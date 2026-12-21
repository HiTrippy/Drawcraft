package io.github.drawcraft.assets;

import io.github.drawcraft.core.Tex;

import java.util.List;

/** Where the server gets original textures. Texture ids look like "block/stone" or "entity/pig/pig_temperate". */
public interface Assets {
    List<String> blockTextures(String blockName);

    List<String> mobTextures(String mobName);

    /** The original texture, or null if it cannot be challenged. */
    Tex texture(String textureId);
}
