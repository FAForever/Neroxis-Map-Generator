package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.map.Symmetry;
import com.faforever.neroxis.map.SymmetrySettings;
import com.faforever.neroxis.mask.FloatMask;
import com.faforever.neroxis.util.SymmetryUtil;
import com.faforever.neroxis.util.vector.Vector2;

import java.util.ArrayList;
import java.util.List;

import static com.faforever.neroxis.generator.texture.TerrainAnalysis.forEachRow;

/**
 * The places of a map that correspond to each other. Textures that tell players something about the terrain, like where
 * a cliff, a ramp or a shore is, have to look the same for all of them. Level ground is free to vary.
 */
final class MapSymmetry {
    private static final int CHECKED_POINTS = 64;
    private static final float TOLERANCE = 0.02f;

    /**
     * x and y of a copy are ax * x + bx * y + cx and ay * x + by * y + cy
     */
    record Copy(float ax, float bx, float cx, float ay, float by, float cy) {
        float x(float x, float y) {
            return ax * x + bx * y + cx;
        }

        float y(float x, float y) {
            return ay * x + by * y + cy;
        }
    }

    interface Field {
        float at(float x, float y);
    }

    /**
     * Always starts with the place itself
     */
    final List<Copy> copies;
    private final float spread;

    private MapSymmetry(List<Copy> copies) {
        this.copies = copies;
        this.spread = (float) StrictMath.sqrt(copies.size());
    }

    /**
     * The terrain can have more symmetry than the spawns or, when it is turned by odd angles, less. What counts is the
     * finished heightmap
     */
    static MapSymmetry of(FloatMask heights, SymmetrySettings settings) {
        MapSymmetry terrain = new MapSymmetry(findCopies(heights.getSize(), settings.terrainSymmetry(), settings.teamSymmetry()));
        MapSymmetry spawn = new MapSymmetry(findCopies(heights.getSize(), settings.spawnSymmetry(), settings.teamSymmetry()));
        if (settings.terrainSymmetry() == settings.spawnSymmetry()) {
            return spawn;
        }
        MapSymmetry more = terrain.copies.size() >= spawn.copies.size() ? terrain : spawn;
        MapSymmetry less = more == terrain ? spawn : terrain;
        return more.mismatch(heights) <= less.mismatch(heights) + TOLERANCE ? more : less;
    }

    private static List<Copy> findCopies(int size, Symmetry symmetry, Symmetry teamSymmetry) {
        int last = size - 1;
        List<Vector2> origin = SymmetryUtil.getSymmetryPoints(0, 0, size, symmetry, teamSymmetry);
        List<Vector2> right = SymmetryUtil.getSymmetryPoints(last, 0, size, symmetry, teamSymmetry);
        List<Vector2> down = SymmetryUtil.getSymmetryPoints(0, last, size, symmetry, teamSymmetry);
        List<Copy> result = new ArrayList<>();
        result.add(new Copy(1, 0, 0, 0, 1, 0));
        for (int i = 0; i < origin.size(); i++) {
            Vector2 o = origin.get(i);
            result.add(new Copy((right.get(i).x() - o.x()) / last, (down.get(i).x() - o.x()) / last, o.x(),
                                (right.get(i).y() - o.y()) / last, (down.get(i).y() - o.y()) / last, o.y()));
        }
        return List.copyOf(result);
    }

    /**
     * Mean difference in height between places that should be the same
     */
    private float mismatch(FloatMask heights) {
        int size = heights.getSize();
        double sum = 0;
        int count = 0;
        for (int row = 0; row < CHECKED_POINTS; row++) {
            for (int column = 0; column < CHECKED_POINTS; column++) {
                int x = (int) ((column + 0.5f) * size / CHECKED_POINTS);
                int y = (int) ((row + 0.5f) * size / CHECKED_POINTS);
                for (Copy copy : copies) {
                    int cx = Math.round(copy.x(x, y));
                    int cy = Math.round(copy.y(x, y));
                    if (cx >= 0 && cy >= 0 && cx < size && cy < size) {
                        sum += Math.abs(heights.getPrimitive(cx, cy) - heights.getPrimitive(x, y));
                        count++;
                    }
                }
            }
        }
        return (float) (sum / count);
    }

    /**
     * Noise around 0.5 that is the same at all copies of a place and varies as much as the given one
     */
    float noise(float x, float y, Field noise) {
        float sum = 0;
        for (Copy copy : copies) {
            sum += noise.at(copy.x(x, y), copy.y(x, y)) - 0.5f;
        }
        return 0.5f + sum / spread;
    }

    /**
     * Gives every vertex the mean of its copies
     */
    void even(TerrainAnalysis terrain, float[] values) {
        if (copies.size() == 1) {
            return;
        }
        float[] before = values.clone();
        int size = terrain.vertices;
        forEachRow(size, y -> {
            for (int x = 0; x < size; x++) {
                float sum = 0;
                int count = 0;
                for (Copy copy : copies) {
                    float cx = copy.x(x, y);
                    float cy = copy.y(x, y);
                    if (cx >= -0.01f && cy >= -0.01f && cx <= size - 0.99f && cy <= size - 0.99f) {
                        sum += terrain.sample(before, cx, cy);
                        count++;
                    }
                }
                values[y * size + x] = sum / count;
            }
        });
    }
}
