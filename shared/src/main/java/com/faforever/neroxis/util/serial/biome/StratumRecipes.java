package com.faforever.neroxis.util.serial.biome;

import java.util.List;

/**
 * What the strata of a biome are made of when they are built from the textures of the game
 *
 * @param terrainTypes one for each stratum and one for the abyss
 */
public record StratumRecipes(List<StratumRecipe> strata, List<Integer> terrainTypes) {

    public StratumRecipes {
        strata = List.copyOf(strata);
        terrainTypes = List.copyOf(terrainTypes);
    }

    /**
     * @param texture      path below env without the ending, for both the color and the normal map
     * @param color        average color
     * @param tilt         how steep the relief is on average, in degrees
     * @param tileSize     how many units of the map the texture of the game covers
     * @param previewColor color on the preview and in the light that the ground reflects. It is part of the map file,
     *                     so it must not depend on the files of the game
     */
    public record StratumRecipe(String texture, String color, float tilt, float roughness, float tileSize,
                                String previewColor) {}
}
