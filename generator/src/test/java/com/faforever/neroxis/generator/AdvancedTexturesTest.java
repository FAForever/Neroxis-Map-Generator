package com.faforever.neroxis.generator;

import com.faforever.neroxis.biomes.BiomeName;
import com.faforever.neroxis.exporter.MapExporter;
import com.faforever.neroxis.generator.util.serial.MapNameParameters;
import com.faforever.neroxis.map.SCMap;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import picocli.CommandLine;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
public class AdvancedTexturesTest {
    private Path folder;
    private Path texturePack;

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

    private static void assertSameImage(@Nullable BufferedImage expected, @Nullable BufferedImage actual) {
        DataBuffer first = Objects.requireNonNull(expected).getRaster().getDataBuffer();
        DataBuffer second = Objects.requireNonNull(actual).getRaster().getDataBuffer();
        assertArrayEquals(IntStream.range(0, first.getSize()).map(first::getElem).toArray(),
                          IntStream.range(0, second.getSize()).map(second::getElem).toArray());
    }
}
