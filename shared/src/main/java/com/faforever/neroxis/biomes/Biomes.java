package com.faforever.neroxis.biomes;

import com.faforever.neroxis.util.FileUtil;
import com.faforever.neroxis.util.serial.biome.DecalMaterials;
import com.faforever.neroxis.util.serial.biome.LightingSettings;
import com.faforever.neroxis.util.serial.biome.PropMaterials;
import com.faforever.neroxis.util.serial.biome.SkyStyles;
import com.faforever.neroxis.util.serial.biome.StratumRecipes;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials;
import com.faforever.neroxis.util.serial.biome.WaterSettings;

import java.io.IOException;
import java.util.List;

public class Biomes {
    private static final String CUSTOM_BIOMES_DIR = "/custom_biome/";

    public static Biome loadBiome(BiomeName biomeName) {
        String folderPath = CUSTOM_BIOMES_DIR + biomeName.getFolderName() + "/";

        TerrainMaterials terrainMaterials;
        try {
            terrainMaterials = FileUtil.deserialize(folderPath + "materials.json", TerrainMaterials.class);
        } catch (IOException e) {
            throw new RuntimeException(String.format("An error occurred while loading %smaterials.json\n", folderPath),
                                       e);
        }

        PropMaterials propMaterials;
        try {
            propMaterials = FileUtil.deserialize(folderPath + "props.json", PropMaterials.class);
        } catch (IOException e) {
            throw new RuntimeException(String.format("An error occurred while loading %sprops.json\n", folderPath), e);
        }

        DecalMaterials decalMaterials;
        try {
            decalMaterials = FileUtil.deserialize(folderPath + "decals.json", DecalMaterials.class);
        } catch (IOException e) {
            throw new RuntimeException(String.format("An error occurred while loading %sdecals.json\n", folderPath), e);
        }

        WaterSettings waterSettings;
        try {
            waterSettings = FileUtil.deserialize(folderPath + "WaterSettings.scmwtr", WaterSettings.class);
        } catch (IOException e) {
            throw new RuntimeException(String.format("An error occurred while loading %s WaterSettings\n", folderPath),
                                       e);
        }

        LightingSettings lightingSettings;
        try {
            lightingSettings = FileUtil.deserialize(folderPath + "Light.scmlighting", LightingSettings.class);
        } catch (IOException e) {
            throw new RuntimeException(
                    String.format("An error occurred while loading %s LightingSettings\n", folderPath), e);
        }

        return new Biome(biomeName, terrainMaterials, propMaterials, decalMaterials, waterSettings,
                         lightingSettings);
    }

    public static StratumRecipes loadStratumRecipes(BiomeName biomeName) {
        String path = CUSTOM_BIOMES_DIR + biomeName.getFolderName() + "/strata.json";
        try {
            return FileUtil.deserialize(path, StratumRecipes.class);
        } catch (IOException e) {
            throw new RuntimeException("An error occurred while loading %s".formatted(path), e);
        }
    }

    public static List<SkyStyles.SkyStyle> loadSkies(BiomeName biomeName) {
        String path = CUSTOM_BIOMES_DIR + biomeName.getFolderName() + "/skies.json";
        try {
            return FileUtil.deserialize(path, SkyStyles.class).skies();
        } catch (IOException e) {
            throw new RuntimeException("An error occurred while loading %s".formatted(path), e);
        }
    }
}
