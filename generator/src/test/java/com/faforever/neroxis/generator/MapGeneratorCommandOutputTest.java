package com.faforever.neroxis.generator;

import com.faforever.neroxis.generator.util.serial.GeneratedMapNameEncoder;
import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The first line the generator prints to stdout must be exactly the name of the generated map. Callers such as the
 * client read that line to find the map, so this is part of the generator's contract.
 * <p>
 * Isolated because the generator writes to {@link System#out} directly, so stdout is swapped out for the test and no
 * other test may print at the same time.
 */
@NullMarked
@Isolated
public class MapGeneratorCommandOutputTest {

    private static RunResult run(String... args) {
        PrintStream originalOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try (PrintStream capturingOut = new PrintStream(captured, true, StandardCharsets.UTF_8)) {
            System.setOut(capturingOut);
            int exitCode = MapGeneratorCommand.execute(args);
            capturingOut.flush();
            return new RunResult(exitCode, captured.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(originalOut);
        }
    }

    private static void assertFirstLineIsGeneratedMapName(RunResult result, Path outputFolder) {
        assertEquals(0, result.exitCode(), () -> "Generator failed, output:\n" + result.stdout());

        String firstLine = result.firstLine();
        assertTrue(firstLine.matches("neroxis_map_generator_[A-Za-z0-9_]+"),
                   () -> "First line of stdout is not just a map name: `%s`".formatted(firstLine));
        assertDoesNotThrow(() -> GeneratedMapNameEncoder.decode(firstLine),
                           () -> "First line of stdout is not a decodable map name: `%s`".formatted(firstLine));
        assertTrue(Files.isDirectory(outputFolder.resolve(firstLine)),
                   () -> "No map folder named after the first line `%s` in %s".formatted(firstLine, outputFolder));
    }

    @ParameterizedTest
    @FieldSource("com.faforever.neroxis.generator.GeneratedMapNameEncoderTest#NON_CANONICAL_MAP_NAMES")
    public void testFirstLineIsSpecifiedMapName(String mapName, @TempDir Path outputFolder) {
        RunResult result = run("--map-name", mapName, "--out-path", outputFolder.toString());

        assertFirstLineIsGeneratedMapName(result, outputFolder);
        assertEquals(mapName, result.firstLine());
    }

    @Test
    public void testFirstLineIsMapNameWhenGeneratedFromOptions(@TempDir Path outputFolder) {
        RunResult result = run("--seed", "1234", "--spawn-count", "2", "--num-teams", "2", "--map-size", "256",
                               "--out-path", outputFolder.toString());

        assertFirstLineIsGeneratedMapName(result, outputFolder);
    }

    @Test
    public void testFirstLineIsMapNameWhenGeneratedWithStyle(@TempDir Path outputFolder) {
        RunResult result = run("--style", "BASIC", "--spawn-count", "2", "--map-size", "256", "--out-path",
                               outputFolder.toString());

        assertFirstLineIsGeneratedMapName(result, outputFolder);
    }

    @Test
    public void testFirstLineIsMapNameWhenGeneratedCompetitive(@TempDir Path outputFolder) {
        RunResult result = run("--tournament-style", "--spawn-count", "2", "--map-size", "256", "--out-path",
                               outputFolder.toString());

        assertFirstLineIsGeneratedMapName(result, outputFolder);
    }

    @Test
    public void testFirstLineIsMapNameWhenRegeneratedFromPrintedName(@TempDir Path outputFolder) {
        RunResult first = run("--spawn-count", "2", "--map-size", "256", "--out-path", outputFolder.toString());
        assertFirstLineIsGeneratedMapName(first, outputFolder);

        Path secondOutputFolder = outputFolder.resolve("regenerated");
        RunResult second = run("--map-name", first.firstLine(), "--out-path", secondOutputFolder.toString());

        assertFirstLineIsGeneratedMapName(second, secondOutputFolder);
        assertEquals(first.firstLine(), second.firstLine());
    }

    @Test
    public void testFirstLineIsMapNameForEachMapWhenGeneratingMultiple(@TempDir Path outputFolder) {
        RunResult result = run("--num-to-generate", "2", "--spawn-count", "2", "--map-size", "256", "--out-path",
                               outputFolder.toString());

        assertFirstLineIsGeneratedMapName(result, outputFolder);
        long generatedMapNames = Stream.of(result.stdout().split("\\R"))
                                       .filter(line -> line.startsWith("neroxis_map_generator_"))
                                       .filter(line -> Files.isDirectory(outputFolder.resolve(line)))
                                       .count();
        assertEquals(2, generatedMapNames, () -> "Expected two map names in output:\n" + result.stdout());
    }

    private record RunResult(
            int exitCode,
            String stdout
    ) {
        String firstLine() {
            return stdout.lines().findFirst().orElse("");
        }
    }
}
