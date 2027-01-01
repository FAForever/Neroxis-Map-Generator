package com.faforever.neroxis.generator;

import com.faforever.neroxis.biomes.BiomeName;
import com.faforever.neroxis.generator.util.serial.GeneratedMapNameEncoder;
import com.faforever.neroxis.generator.util.serial.MapNameParameters;
import com.faforever.neroxis.generator.util.serial.MapStyle;
import com.faforever.neroxis.generator.util.serial.PropStyle;
import com.faforever.neroxis.generator.util.serial.ResourceStyle;
import com.faforever.neroxis.generator.util.serial.TerrainStyle;
import com.faforever.neroxis.generator.util.serial.Visibility;
import com.faforever.neroxis.map.Symmetry;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.random.RandomGenerator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@NullMarked
@Execution(ExecutionMode.CONCURRENT)
public class GeneratedMapNameEncoderTest {

    /**
     * Map names which decode successfully but are not what the encoder would produce for the decoded
     * parameters, such as the names the lobby server builds to control generation.
     */
    // Seed `aaaach3r7mcmw` is 1234567890123, time `aaaaaadfkpyqa` is 1700000000.
    // Options start with spawn count 2, map size 256 and num teams 2 (`aica` / `aicae`).
    public static final List<String> NON_CANONICAL_MAP_NAMES = List.of(
            // no option segment: default options
            "neroxis_map_generator_snapshot_aaaach3r7mcmw",
            "neroxis_map_generator_snapshot_AAAACH3R7MCMW",
            // 1 option byte: spawn count only
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_ai",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AI",
            // 2 option bytes: spawn count and map size
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aica",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AiCa",
            // 3 option bytes: spawn count, map size and num teams
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAE",
            "neroxis_map_generator_snapshot_AAAACH3R7MCMW_aicae",
            "neroxis_map_generator_snapshot_aAaAcH3r7McMw_AiCaE",
            // 3 option bytes with an ignored trailing segment
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicae_aaaaaadfkpyqa",
            // 4 option bytes without a time segment: casual with terrain symmetry XZ
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAEAA",
            // 4 option bytes without a time segment: casual with no terrain symmetry
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaf7y",
            // 4 option bytes with a time segment: competitive
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAEAA_AAAAAADFKPYQA",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaeaa_AAAAAADFKPYQA",
            "neroxis_map_generator_snapshot_AAAACH3R7MCMW_aicaeaa_aaaaaadfkpyqa",
            // competitive with an ignored trailing segment
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaeaa_aaaaaadfkpyqa_aaaaaaaaaaaaa",
            // 5 option bytes: predefined style, with and without terrain symmetry
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAEAAA",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAF7YA",
            // 10 option bytes: custom style, with and without terrain symmetry
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_AICAEAAAAAAAAPZ7",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaf7yaAAAAAPZ7",
            // unrecognised option lengths: casual with terrain symmetry only
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaeaabai",
            "neroxis_map_generator_snapshot_aaaach3r7mcmw_aicaeaaaaaaaapz7ae"
    );

    private static void assertMapNameParametersEncodable(MapNameParameters mapNameParameters) {
        String mapName = GeneratedMapNameEncoder.encode(mapNameParameters);
        MapNameParameters.FromName decoded = GeneratedMapNameEncoder.decode(mapName);
        assertEquals(mapName, decoded.originalMapName());
        assertEquals(mapNameParameters, decoded.parameters());
        assertEquals(mapName, GeneratedMapNameEncoder.encode(decoded));
    }

    private static String uppercaseEncodedSegments(String mapName) {
        String[] nameArgs = mapName.split("_");
        for (int i = 4; i < nameArgs.length; i++) {
            nameArgs[i] = nameArgs[i].toUpperCase(Locale.ROOT);
        }
        return String.join("_", nameArgs);
    }

    @ParameterizedTest
    @FieldSource("NON_CANONICAL_MAP_NAMES")
    public void testNonCanonicalMapNamePreserved(String mapName) {
        MapNameParameters.FromName decoded = GeneratedMapNameEncoder.decode(mapName);
        assertNotEquals(mapName, GeneratedMapNameEncoder.encode(decoded.parameters()),
                        "Test map name should differ from the canonical encoding");
        assertEquals(mapName, decoded.originalMapName());
        assertEquals(mapName, GeneratedMapNameEncoder.encode(decoded));
    }

    @Test
    public void testNonCanonicalMapNameDecodesToSameParametersAsCanonical() {
        String canonical = GeneratedMapNameEncoder.encode(
                new MapNameParameters.FromOptions(42L, 8, 1024, 2, new MapNameParameters.Casual(null, null)));
        String nonCanonical = uppercaseEncodedSegments(canonical);

        MapNameParameters.FromName canonicalDecoded = GeneratedMapNameEncoder.decode(canonical);
        MapNameParameters.FromName nonCanonicalDecoded = GeneratedMapNameEncoder.decode(nonCanonical);

        assertEquals(canonicalDecoded.parameters(), nonCanonicalDecoded.parameters());
        assertEquals(canonical, GeneratedMapNameEncoder.encode(canonicalDecoded));
        assertEquals(nonCanonical, GeneratedMapNameEncoder.encode(nonCanonicalDecoded));
    }

    private static Stream<MapStyle> styles() {
        RandomGenerator randomGenerator = new SplittableRandom();
        Stream.Builder<MapStyle.Custom> customStreamBuilder = Stream.builder();
        for (TerrainStyle terrainStyle : TerrainStyle.values()) {
            customStreamBuilder.add(
                    new MapStyle.Custom(terrainStyle, BiomeName.BRIMSTONE, PropStyle.BASIC, ResourceStyle.BASIC,
                                        randomGenerator.nextFloat(), randomGenerator.nextFloat()));
        }
        for (BiomeName biomeName : BiomeName.values()) {
            customStreamBuilder.add(
                    new MapStyle.Custom(TerrainStyle.BASIC, biomeName, PropStyle.BASIC, ResourceStyle.BASIC,
                                        randomGenerator.nextFloat(), randomGenerator.nextFloat()));
        }
        for (PropStyle propStyle : PropStyle.values()) {
            customStreamBuilder.add(
                    new MapStyle.Custom(TerrainStyle.BASIC, BiomeName.BRIMSTONE, propStyle, ResourceStyle.BASIC,
                                        randomGenerator.nextFloat(), randomGenerator.nextFloat()));
        }
        for (ResourceStyle resourceStyle : ResourceStyle.values()) {
            customStreamBuilder.add(
                    new MapStyle.Custom(TerrainStyle.BASIC, BiomeName.BRIMSTONE, PropStyle.BASIC, resourceStyle,
                                        randomGenerator.nextFloat(), randomGenerator.nextFloat()));
        }

        return Stream.concat(Arrays.stream(MapStyle.Predefined.values()), customStreamBuilder.build());
    }

    private static Stream<Arguments> symmetryStyles() {
        return Arrays.stream(Symmetry.values())
                     .flatMap(symmetry -> styles().map(mapStyle -> Arguments.of(symmetry, mapStyle)));
    }

    private static IntStream mapSizes() {
        return IntStream.iterate(0, i -> i < 4096, i -> i + 64);
    }

    private static IntStream spawnCounts() {
        return IntStream.range(0, 17);
    }

    @ParameterizedTest
    @MethodSource("mapSizes")
    public void testMapSizes(int mapSize) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, 6, mapSize, 2,
                                                                                new MapNameParameters.Casual(null,
                                                                                                             null));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @ParameterizedTest
    @MethodSource("spawnCounts")
    public void testSpawnTeam(int spawnCount) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, spawnCount, 512, spawnCount,
                                                                                new MapNameParameters.Casual(null,
                                                                                                             null));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @RepeatedTest(10)
    public void testSeeds() {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(new SplittableRandom().nextLong(), 6,
                                                                                512, 2,
                                                                                new MapNameParameters.Casual(null,
                                                                                                             null));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @ParameterizedTest
    @EnumSource
    public void testTerrainSymmetryOnly(Symmetry terrainSymmetry) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, terrainSymmetry.getNumSymPoints(),
                                                                                512,
                                                                                terrainSymmetry.getNumSymPoints(),
                                                                                new MapNameParameters.Casual(
                                                                                        terrainSymmetry,
                                                                                        null));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @ParameterizedTest
    @MethodSource("styles")
    public void testStyleOnly(MapStyle style) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, 6, 512, 2,
                                                                                new MapNameParameters.Casual(null,
                                                                                                             style));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @ParameterizedTest
    @MethodSource("symmetryStyles")
    public void testStyleWithTerrainSymmetry(Symmetry symmetry, MapStyle style) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, symmetry.getNumSymPoints(), 512,
                                                                                symmetry.getNumSymPoints(),
                                                                                new MapNameParameters.Casual(symmetry,
                                                                                                             style));
        assertMapNameParametersEncodable(mapNameParameters);
    }

    @ParameterizedTest
    @EnumSource
    public void testCompetitive(Visibility visibility) {
        MapNameParameters mapNameParameters = new MapNameParameters.FromOptions(0L, 6, 512, 2,
                                                                                new MapNameParameters.Competitive(1L,
                                                                                                                  visibility));
        assertMapNameParametersEncodable(mapNameParameters);
    }
}
