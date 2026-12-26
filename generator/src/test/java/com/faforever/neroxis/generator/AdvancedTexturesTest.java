package com.faforever.neroxis.generator;

import com.faforever.neroxis.biomes.BiomeName;
import com.faforever.neroxis.biomes.Biomes;
import com.faforever.neroxis.exporter.MapExporter;
import com.faforever.neroxis.generator.texture.GameTextures;
import com.faforever.neroxis.generator.texture.StratumTextures;
import com.faforever.neroxis.generator.util.serial.GeneratedMapNameEncoder;
import com.faforever.neroxis.generator.util.serial.MapNameParameters;
import com.faforever.neroxis.importer.SCMapImporter;
import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.util.ImageUtil;
import com.faforever.neroxis.util.dds.DDSReader;
import com.faforever.neroxis.util.serial.biome.StratumRecipes;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials.TextureScale;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import picocli.CommandLine;

import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@NullMarked
public class AdvancedTexturesTest {
    /**
     * The command does the same, the exported scripts need numbers with a point
     */
    @BeforeAll
    static void setLocale() {
        Locale.setDefault(Locale.ROOT);
    }

    @TempDir
    private Path folder;

    /**
     * Styles that are not given are picked at random, so maps to compare have to share one result of this
     */
    private static MapNameParameters parameters(BiomeName biome) {
        MapGeneratorCommand command = new MapGeneratorCommand();
        new CommandLine(command).parseArgs("--seed", "1234", "--map-size", "256", "--spawn-count", "2", "--biome",
                                           biome.name(), "--advanced-textures");
        return command.createMapNameParameters();
    }

    private static SCMap generate(MapNameParameters parameters) {
        return MapGeneratorCommand.generate(parameters, false, false).map();
    }

    @ParameterizedTest
    @EnumSource(BiomeName.class)
    void advancedTexturesOnlyChangeTheLook(BiomeName biome) {
        MapNameParameters parameters = parameters(biome);
        SCMap plain = generate(new MapNameParameters(parameters.seed(), parameters.spawnCount(), parameters.mapSize(),
                                                     parameters.numTeams(), parameters.mode()));
        SCMap advanced = generate(parameters);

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
    void sameNameGivesTheSameMap() throws IOException {
        MapNameParameters parameters = parameters(BiomeName.EARLYAUTUMN);
        SCMap first = generate(parameters);
        SCMap second = generate(GeneratedMapNameEncoder.decode(GeneratedMapNameEncoder.encode(parameters)));
        MapExporter.exportMap(folder.resolve("first"), first, false);
        MapExporter.exportMap(folder.resolve("second"), second, false);

        String file = first.getFilePrefix() + ".scmap";
        assertEquals(-1, Files.mismatch(folder.resolve("first").resolve(first.getFolderName()).resolve(file),
                                        folder.resolve("second").resolve(second.getFolderName()).resolve(file)));

        assertSameImage(first.getTextureMasksLow(), second.getTextureMasksLow());
        assertSameImage(first.getTextureMasksHigh(), second.getTextureMasksHigh());
        assertSameImage(first.getMapNormalTexture(), second.getMapNormalTexture());
        assertSameImage(first.getMapInfoTexture(), second.getMapInfoTexture());
        assertSameImage(first.getMapTintTexture(), second.getMapTintTexture());
        assertEquals(first.getWaveGenerators(), second.getWaveGenerators());
    }

    @Test
    void everyTextureTheMapNamesIsExported() throws IOException {
        SCMap map = generate(parameters(BiomeName.DESERT));
        try (GameTextures gameTextures = new GameTextures(List.of(createGame(BiomeName.DESERT)))) {
            map.setStratumTextures(StratumTextures.create(Biomes.loadStratumRecipes(BiomeName.DESERT), gameTextures));
        }
        MapExporter.exportMap(folder, map, false);
        SCMap imported = SCMapImporter.importSCMAP(folder.resolve(map.getFolderName()));

        TerrainMaterials materials = imported.getBiome().terrainMaterials();
        String prefix = "/maps/" + map.getFolderName() + "/";
        for (TextureScale texture : Stream.concat(materials.textures().stream(), materials.normals().stream()).toList()) {
            assertTrue(texture.path().startsWith(prefix), texture.path());
            Path file = folder.resolve(map.getFolderName()).resolve(texture.path().substring(prefix.length()));
            assertTrue(Files.exists(file), texture.path());
        }
        assertEquals(map.getSize(), materials.textures().getFirst().scale());
        assertEquals(64, materials.textures().get(1).scale());
        assertEquals(map.getSize() + 1, materials.textures().get(8).scale());
        assertEquals(map.getSize() + 1, materials.normals().get(8).scale());

        Path layers = folder.resolve(map.getFolderName()).resolve("env").resolve("layers");
        assertTrue(Files.exists(layers.resolve("skyCube.dds")));
        BufferedImage normal = Objects.requireNonNull(map.getMapNormalTexture());
        int pixels = IntStream.iterate(normal.getWidth(), size -> size > 0, size -> size / 2)
                              .map(size -> size * size)
                              .sum();
        assertEquals(128 + 4L * pixels, Files.size(layers.resolve("mapNormal.dds")));
        // Eight bits for each pixel, down to a single block
        assertEquals(128 + IntStream.iterate(2048, size -> size >= 4, size -> size / 2).map(size -> size * size).sum(),
                     Files.size(layers.resolve("ground_albedo.dds")));
    }

    @Test
    void stratumTexturesAreTheSameEveryTime() throws IOException {
        StratumRecipes recipes = Biomes.loadStratumRecipes(BiomeName.PRAYER);
        Path game = createGame(BiomeName.PRAYER);
        Map<String, byte[]> first;
        Map<String, byte[]> second;
        try (GameTextures gameTextures = new GameTextures(List.of(game, folder))) {
            first = StratumTextures.create(recipes, gameTextures);
        }
        try (GameTextures gameTextures = new GameTextures(List.of(folder, game.resolve("gamedata")))) {
            second = StratumTextures.create(recipes, gameTextures);
        }

        assertEquals(first.keySet(), second.keySet());
        first.forEach((name, bytes) -> assertArrayEquals(bytes, second.get(name), name));
    }

    @Test
    void stratumTexturesHaveTheColorOfTheRecipe() throws IOException {
        StratumRecipes recipes = Biomes.loadStratumRecipes(BiomeName.PRAYER);
        try (GameTextures gameTextures = new GameTextures(List.of(createGame(BiomeName.PRAYER)))) {
            Map<String, byte[]> textures = StratumTextures.create(recipes, gameTextures);
            int[] pixels = Objects.requireNonNull(DDSReader.read(textures.get("ground_albedo.dds"), DDSReader.ARGB, 0));
            int color = Integer.parseInt(recipes.strata().getFirst().color(), 16);
            for (int shift = 0; shift < 24; shift += 8) {
                int channel = shift;
                assertEquals(color >> channel & 0xff,
                             Arrays.stream(pixels).map(pixel -> pixel >> channel & 0xff).average().orElseThrow(), 5);
            }
        }
    }

    @Test
    void commandNeedsTheGameForAdvancedTextures() throws IOException {
        String name = GeneratedMapNameEncoder.encode(parameters(BiomeName.DESERT));
        Path output = folder.resolve("output");

        assertEquals(2, MapGeneratorCommand.execute(
                new String[]{"--map-name", name, "--out-path", output.toString()}));
        assertEquals(1, MapGeneratorCommand.execute(
                new String[]{"--map-name", name, "--out-path", output.toString(), "--game-path", folder.toString()}));
        assertFalse(Files.exists(output.resolve(name)));

        assertEquals(0, MapGeneratorCommand.execute(
                new String[]{"--map-name", name, "--out-path", output.toString(), "--game-path",
                             createGame(BiomeName.DESERT).toString()}));
        assertTrue(Files.exists(output.resolve(name).resolve(name + ".scmap")));
    }

    @Test
    void importedMapCanBeExportedAgain() throws IOException {
        SCMap map = generate(parameters(BiomeName.DESERT));
        MapExporter.exportMap(folder, map, false);
        SCMap imported = SCMapImporter.importSCMAP(folder.resolve(map.getFolderName()));
        imported.setFolderName(map.getFolderName());
        Path copy = folder.resolve("copy");

        MapExporter.exportMap(copy, imported, false);

        assertTrue(Files.exists(copy.resolve(map.getFolderName()).resolve(map.getFilePrefix() + ".scmap")));
    }

    /**
     * @return a folder like that of the game, with noise for the textures the biome is made of
     */
    private Path createGame(BiomeName biome) throws IOException {
        Path game = folder.resolve("game");
        Files.createDirectories(game.resolve("gamedata"));
        SplittableRandom random = new SplittableRandom(1);
        try (ZipOutputStream archive = new ZipOutputStream(
                Files.newOutputStream(game.resolve("gamedata").resolve("env.scd")))) {
            for (String texture : Biomes.loadStratumRecipes(biome).strata().stream()
                                        .map(StratumRecipes.StratumRecipe::texture).distinct().toList()) {
                for (String ending : new String[]{"_albedo.dds", "_normals.dds"}) {
                    archive.putNextEntry(new ZipEntry("env/" + texture + ending));
                    archive.write(ImageUtil.createRawDDS(64, random.ints(64 * 64, 0x404040, 0xc0c0c0).toArray()));
                    archive.closeEntry();
                }
            }
        }
        return game;
    }

    private static void assertSameImage(@Nullable BufferedImage expected, @Nullable BufferedImage actual) {
        DataBuffer first = Objects.requireNonNull(expected).getRaster().getDataBuffer();
        DataBuffer second = Objects.requireNonNull(actual).getRaster().getDataBuffer();
        assertArrayEquals(IntStream.range(0, first.getSize()).map(first::getElem).toArray(),
                          IntStream.range(0, second.getSize()).map(second::getElem).toArray());
    }
}
