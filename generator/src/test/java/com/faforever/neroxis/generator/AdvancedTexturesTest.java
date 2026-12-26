package com.faforever.neroxis.generator;

import com.faforever.neroxis.biomes.BiomeName;
import com.faforever.neroxis.exporter.MapExporter;
import com.faforever.neroxis.generator.util.serial.MapNameParameters;
import com.faforever.neroxis.importer.SCMapImporter;
import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials.TextureScale;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import picocli.CommandLine;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
public class AdvancedTexturesTest {
    private Path folder;
    private Path texturePack;

    /**
     * The command does the same, the exported scripts need numbers with a point
     */
    @BeforeAll
    static void setLocale() {
        Locale.setDefault(Locale.ROOT);
    }

    @BeforeEach
    void createTexturePack(@TempDir Path folder) throws IOException {
        this.folder = folder;
        texturePack = folder.resolve("pack");
        for (BiomeName biome : BiomeName.values()) {
            Path biomePack = texturePack.resolve(biome.getFolderName());
            Files.createDirectories(biomePack.resolve("layers"));
            Files.writeString(biomePack.resolve("layers").resolve("ground_albedo.dds"), "texture");
            String materials = "/custom_biome/" + biome.getFolderName() + "/materials.json";
            try (InputStream in = Objects.requireNonNull(BiomeName.class.getResourceAsStream(materials))) {
                Files.copy(in, biomePack.resolve("materials.json"));
            }
        }
    }

    /**
     * Styles that are not given are picked at random, so maps to compare have to share one result of this
     */
    private static MapNameParameters parameters(BiomeName biome) {
        MapGeneratorCommand command = new MapGeneratorCommand();
        new CommandLine(command).parseArgs("--seed", "1234", "--map-size", "256", "--spawn-count", "2", "--biome",
                                           biome.name());
        return command.createMapNameParameters();
    }

    private static SCMap generate(MapNameParameters parameters, @Nullable Path texturePack) {
        return MapGeneratorCommand.generate(parameters, false, false, texturePack).map();
    }

    @ParameterizedTest
    @EnumSource(BiomeName.class)
    void texturePackOnlyChangesTheLook(BiomeName biome) {
        MapNameParameters parameters = parameters(biome);
        SCMap plain = generate(parameters, null);
        SCMap advanced = generate(parameters, texturePack);

        assertEquals(SCMap.ADVANCED_SHADER_NAME, advanced.getTerrainShaderPath());
        assertSameImage(plain.getHeightmap(), advanced.getHeightmap());
        assertEquals(plain.getBiome().waterSettings().waterPresent(), advanced.getBiome().waterSettings().waterPresent());
        assertEquals(plain.getBiome().waterSettings().elevation(), advanced.getBiome().waterSettings().elevation());
        assertEquals(plain.getSpawns(), advanced.getSpawns());
        assertEquals(plain.getMexes(), advanced.getMexes());
        assertEquals(plain.getHydros(), advanced.getHydros());
        assertEquals(plain.getProps(), advanced.getProps());
        assertEquals(plain.getArmies(), advanced.getArmies());
    }

    @Test
    void sameParametersGiveTheSameTextures() {
        MapNameParameters parameters = parameters(BiomeName.EARLYAUTUMN);
        SCMap first = generate(parameters, texturePack);
        SCMap second = generate(parameters, texturePack);

        assertSameImage(first.getTextureMasksLow(), second.getTextureMasksLow());
        assertSameImage(first.getTextureMasksHigh(), second.getTextureMasksHigh());
        assertSameImage(first.getMapNormalTexture(), second.getMapNormalTexture());
        assertSameImage(first.getMapInfoTexture(), second.getMapInfoTexture());
        assertSameImage(first.getMapTintTexture(), second.getMapTintTexture());
        assertEquals(first.getWaveGenerators(), second.getWaveGenerators());
    }

    @Test
    void exportContainsEverythingTheShaderReads() throws IOException {
        SCMap map = generate(parameters(BiomeName.DESERT), texturePack);
        MapExporter.exportMap(folder, map, false);

        Path layers = folder.resolve(map.getFolderName()).resolve("env").resolve("layers");
        for (String name : new String[]{"mapInfo.dds", "mapNormal.dds", "mapTint.dds", "skyCube.dds", "ground_albedo.dds"}) {
            assertTrue(Files.exists(layers.resolve(name)), name);
        }
        BufferedImage normal = Objects.requireNonNull(map.getMapNormalTexture());
        int pixels = IntStream.iterate(normal.getWidth(), size -> size > 0, size -> size / 2)
                              .map(size -> size * size)
                              .sum();
        assertEquals(128 + 4L * pixels, Files.size(layers.resolve("mapNormal.dds")));
    }

    @Test
    void exportPointsToTheTexturesOfTheMap() throws IOException {
        Path materials = texturePack.resolve(BiomeName.DESERT.getFolderName()).resolve("materials.json");
        ObjectMapper mapper = new ObjectMapper();
        JsonNode json = mapper.readTree(Files.readString(materials));
        setTexture(json.get("textures").get(0), "@map/layers/mapTint.dds", -1);
        setTexture(json.get("textures").get(1), "@map/layers/ground_albedo.dds", 64);
        setTexture(json.get("textures").get(8), "@map/layers/mapInfo.dds", -2);
        setTexture(json.get("normals").get(8), "@map/layers/mapNormal.dds", -2);
        Files.writeString(materials, mapper.writeValueAsString(json));

        SCMap map = generate(parameters(BiomeName.DESERT), texturePack);
        MapExporter.exportMap(folder, map, false);
        SCMap imported = SCMapImporter.importSCMAP(folder.resolve(map.getFolderName()));

        TerrainMaterials result = imported.getBiome().terrainMaterials();
        String layers = "/maps/" + map.getFolderName() + "/env/layers/";
        assertEquals(new TextureScale(layers + "mapTint.dds", map.getSize()), result.textures().get(0));
        assertEquals(new TextureScale(layers + "ground_albedo.dds", 64), result.textures().get(1));
        assertEquals(new TextureScale(layers + "mapInfo.dds", map.getSize() + 1), result.textures().get(8));
        assertEquals(new TextureScale(layers + "mapNormal.dds", map.getSize() + 1), result.normals().get(8));
    }

    @Test
    void importedMapCanBeExportedAgain() throws IOException {
        SCMap map = generate(parameters(BiomeName.DESERT), texturePack);
        MapExporter.exportMap(folder, map, false);
        SCMap imported = SCMapImporter.importSCMAP(folder.resolve(map.getFolderName()));
        imported.setFolderName(map.getFolderName());
        Path copy = folder.resolve("copy");

        MapExporter.exportMap(copy, imported, false);

        assertTrue(Files.exists(copy.resolve(map.getFolderName()).resolve(map.getFilePrefix() + ".scmap")));
    }

    @Test
    void texturePackCannotReplaceTexturesMadeForTheMap() throws IOException {
        Path packLayers = texturePack.resolve(BiomeName.DESERT.getFolderName()).resolve("layers");
        Files.writeString(packLayers.resolve("mapNormal.dds"), "texture");

        SCMap map = generate(parameters(BiomeName.DESERT), texturePack);
        MapExporter.exportMap(folder, map, false);

        Path normal = folder.resolve(map.getFolderName()).resolve("env").resolve("layers").resolve("mapNormal.dds");
        assertTrue(Files.size(normal) > 128);
    }

    private static void setTexture(JsonNode texture, String path, float scale) {
        ((ObjectNode) texture).put("path", path).put("scale", scale);
    }

    private static void assertSameImage(@Nullable BufferedImage expected, @Nullable BufferedImage actual) {
        DataBuffer first = Objects.requireNonNull(expected).getRaster().getDataBuffer();
        DataBuffer second = Objects.requireNonNull(actual).getRaster().getDataBuffer();
        assertArrayEquals(IntStream.range(0, first.getSize()).map(first::getElem).toArray(),
                          IntStream.range(0, second.getSize()).map(second::getElem).toArray());
    }
}
