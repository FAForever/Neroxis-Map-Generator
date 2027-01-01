package com.faforever.neroxis.generator.util.serial;

import com.faforever.neroxis.generator.SizeSpawnParameters;
import com.faforever.neroxis.map.Symmetry;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.SplittableRandom;

public sealed interface MapNameParameters extends SizeSpawnParameters {

    long seed();

    Mode mode();

    default boolean allowDebug() {
        return mode() instanceof Casual;
    }

    default SplittableRandom createRandom() {
        if (mode() instanceof Competitive(long generationTime, _)) {
            return new SplittableRandom(
                    new SplittableRandom(seed()).nextLong() ^ new SplittableRandom(generationTime).nextLong());
        } else {
            return new SplittableRandom(seed());
        }
    }

    sealed interface Mode {}

    record FromOptions(
            long seed,
            int spawnCount,
            int mapSize,
            int numTeams,
            Mode mode
    ) implements MapNameParameters {

        public FromOptions {
            if (mapSize % 64 != 0) {
                throw new IllegalArgumentException("mapSize must be a multiple of 64");
            }

            if (numTeams != 0 && spawnCount % numTeams != 0) {
                throw new IllegalArgumentException(
                        "Spawn Count `%d` not a multiple of Num Teams `%d`".formatted(spawnCount, numTeams));
            }

            if (numTeams != 0 &&
                mode instanceof MapNameParameters.Casual casual &&
                casual.terrainSymmetry() != null &&
                casual.terrainSymmetry().getNumSymPoints() % numTeams != 0) {
                throw new IllegalArgumentException(
                        "Terrain symmetry `%s` not compatible with Num Teams `%d`".formatted(casual.terrainSymmetry(),
                                                                                             numTeams));
            }
        }

        @Override
        public String toString() {
            return """
                   Seed: %d
                   Spawns: %d
                   Map Size: %d
                   Num Teams: %d
                   %s""".formatted(seed, spawnCount, mapSize, numTeams, mode);
        }
    }

    record FromName(
            FromOptions parameters,
            String originalMapName
    ) implements MapNameParameters {
        @Override
        public long seed() {
            return parameters().seed();
        }

        @Override
        public Mode mode() {
            return parameters().mode();
        }

        @Override
        public int spawnCount() {
            return parameters().spawnCount();
        }

        @Override
        public int numTeams() {
            return parameters().numTeams();
        }

        @Override
        public int mapSize() {
            return parameters().mapSize();
        }

        @Override
        public String toString() {
            return parameters().toString();
        }
    }

    record Competitive(
            long generationTime,
            Visibility visibility
    ) implements Mode {
        public Competitive {
            if (generationTime == 0) {
                throw new IllegalArgumentException("Generation Time must exist for competitive mode");
            }
        }

        @Override
        public String toString() {
            return """
                   Generation Time: %s
                   Visibility: %s""".formatted(generationTime == 0 ? null : Instant.ofEpochSecond(generationTime),
                                               visibility);
        }
    }

    record Casual(
            @Nullable
            Symmetry terrainSymmetry,
            @Nullable
            MapStyle mapStyle
    ) implements Mode {
        @Override
        public String toString() {
            return """
                   Terrain Symmetry: %s
                   Style: %s""".formatted(terrainSymmetry, mapStyle);
        }
    }
}
