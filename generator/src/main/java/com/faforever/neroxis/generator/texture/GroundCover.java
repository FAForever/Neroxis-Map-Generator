package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.map.Marker;
import com.faforever.neroxis.map.Prop;
import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.util.vector.Vector3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

import static com.faforever.neroxis.generator.texture.TerrainAnalysis.clamp;
import static com.faforever.neroxis.generator.texture.TerrainAnalysis.forEachRow;
import static com.faforever.neroxis.generator.texture.TerrainAnalysis.smoothStep;

/**
 * What happened to the ground: where it is dry, where trees drop their leaves and where armies have worn it down on
 * their way between bases and mass deposits.
 */
final class GroundCover {
    private static final int CELL = 2;
    private static final float PATH_REACH = 9;
    private static final float MAX_PASSABLE_SLOPE = 0.7f;
    private static final int[] NEIGHBOR_X = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] NEIGHBOR_Y = {0, 1, 1, 1, 0, -1, -1, -1};

    /**
     * 0 for lush to 1 for dry ground, 0.5 on average
     */
    final float[] dryness;
    /**
     * 0 for untouched to 1 for trampled ground
     */
    final float[] wear;
    /**
     * 0 for open ground to 1 below dense trees
     */
    final float[] litter;
    /**
     * 1 on the center line of a way to 0 at {@link #PATH_REACH}
     */
    private final float[] pathCloseness;
    /**
     * How much the nearest way is used
     */
    private final float[] pathUse;
    private final ValueNoise pathNoise;

    private final TerrainAnalysis terrain;
    private final int cells;
    private final float[] cost;

    GroundCover(TerrainAnalysis terrain, SCMap map, float waterElevation, long seed) {
        this.terrain = terrain;
        dryness = calculateDryness(waterElevation, new ValueNoise(seed * 41 + 5));
        litter = new float[terrain.heights.length];
        for (Prop prop : map.getProps()) {
            if (map.getBiome().propMaterials().treeGroups().contains(prop.getPath())) {
                stamp(litter, prop.getPosition().x(), prop.getPosition().z(), 6.5f, 0.45f, true);
            }
        }
        wear = new float[terrain.heights.length];
        pathCloseness = new float[terrain.heights.length];
        pathUse = new float[terrain.heights.length];
        pathNoise = new ValueNoise(seed * 47 + 21);
        cells = terrain.mapSize / CELL;
        cost = calculateCost(waterElevation, new ValueNoise(seed * 43 + 9));
        List<Vector3> bases = map.getSpawns().stream().map(spawn -> spawn.getPosition()).toList();
        List<Vector3> deposits = new ArrayList<>();
        map.getMexes().stream().map(Marker::getPosition).forEach(deposits::add);
        map.getHydros().stream().map(Marker::getPosition).forEach(deposits::add);
        findPaths(bases, deposits);
        // Armies never take exactly the same way, so they wear down a wide strip and leave no line
        for (int i = 0; i < wear.length; i++) {
            wear[i] = smoothStep(0.1f, 0.6f, pathCloseness[i]) * smoothStep(0.1f, 0.8f, pathUse[i]);
        }
        terrain.blurInPlace(wear, 9);
        for (int y = 0; y < terrain.vertices; y++) {
            for (int x = 0; x < terrain.vertices; x++) {
                // Overgrown in places
                wear[y * terrain.vertices + x] *= smoothStep(0.3f, 0.6f, pathNoise.fractal(x / 26f + 120, y / 26f, 2));
            }
        }
        bases.forEach(base -> stamp(wear, base.x(), base.z(), 15, 0.6f, false));
        deposits.forEach(deposit -> stamp(wear, deposit.x(), deposit.z(), 5, 0.35f, false));
    }

    private float[] calculateDryness(float waterElevation, ValueNoise noise) {
        int size = terrain.vertices;
        float[] water = new float[size * size];
        for (int i = 0; i < water.length; i++) {
            water[i] = terrain.heights[i] < waterElevation ? 1 : 0;
        }
        terrain.blurInPlace(water, 9);
        float[] surroundings = terrain.heights.clone();
        terrain.blurInPlace(surroundings, 28);
        float[] result = new float[size * size];
        forEachRow(size, y -> {
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                float raised = (terrain.heights[i] - surroundings[i]) / 10;
                float zones = noise.fractal(x / 90f, y / 90f, 4) - 0.5f;
                result[i] = clamp(0.5f + 1.7f * zones + 0.3f * Math.max(-1, Math.min(1, raised)) - 0.5f * water[i]);
            }
        });
        return result;
    }

    private void stamp(float[] grid, float centerX, float centerY, float radius, float strength, boolean add) {
        int size = terrain.vertices;
        int left = Math.max(0, (int) (centerX - radius));
        int right = Math.min(size - 1, (int) (centerX + radius) + 1);
        int bottom = Math.min(size - 1, (int) (centerY + radius) + 1);
        for (int y = Math.max(0, (int) (centerY - radius)); y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                float distance = (float) StrictMath.sqrt(
                        (x - centerX) * (x - centerX) + (y - centerY) * (y - centerY));
                float value = strength * (1 - smoothStep(0.2f, 1, distance / radius));
                int i = y * size + x;
                grid[i] = add ? Math.min(1, grid[i] + value) : Math.max(grid[i], value);
            }
        }
    }

    /**
     * Effort to cross each cell, infinite where no land unit can go
     */
    private float[] calculateCost(float waterElevation, ValueNoise noise) {
        float[] result = new float[cells * cells];
        float[] closeness = new float[terrain.heights.length];
        for (int i = 0; i < closeness.length; i++) {
            closeness[i] = terrain.slope[i] > MAX_PASSABLE_SLOPE ? 1 : 0;
        }
        terrain.blurInPlace(closeness, 2);
        forEachRow(cells, y -> {
            for (int x = 0; x < cells; x++) {
                int i = y * CELL * terrain.vertices + x * CELL;
                float slope = terrain.slope[i];
                boolean blocked = slope > MAX_PASSABLE_SLOPE || terrain.heights[i] < waterElevation - 0.2f;
                result[y * cells + x] = blocked ? Float.POSITIVE_INFINITY :
                        1 + 8 * slope * slope + 3 * closeness[i] + 3.5f * noise.fractal(x / 11f, y / 11f, 3);
            }
        });
        return result;
    }

    /**
     * Every deposit gets a way to the nearest base, and neighboring bases are connected where their areas meet
     */
    private void findPaths(List<Vector3> bases, List<Vector3> deposits) {
        int count = cells * cells;
        float[] distance = new float[count];
        int[] previous = new int[count];
        int[] owner = new int[count];
        Arrays.fill(distance, Float.POSITIVE_INFINITY);
        Arrays.fill(previous, -1);
        Arrays.fill(owner, -1);
        PriorityQueue<Step> queue = new PriorityQueue<>();
        for (int base = 0; base < bases.size(); base++) {
            int cell = cellAt(bases.get(base));
            distance[cell] = 0;
            owner[cell] = base;
            queue.add(new Step(0, cell));
        }
        while (!queue.isEmpty()) {
            Step step = queue.poll();
            int cell = step.cell();
            if (step.distance() > distance[cell]) {
                continue;
            }
            for (int n = 0; n < 8; n++) {
                int neighbor = neighbor(cell, n);
                if (neighbor < 0 || cost[neighbor] == Float.POSITIVE_INFINITY) {
                    continue;
                }
                float next = step.distance() + cost[neighbor] * ((n & 1) == 0 ? 1 : 1.4142135f);
                if (next < distance[neighbor]) {
                    distance[neighbor] = next;
                    previous[neighbor] = cell;
                    owner[neighbor] = owner[cell];
                    queue.add(new Step(next, neighbor));
                }
            }
        }

        // The cheapest pass between each pair of areas
        int bestCount = bases.size() * bases.size();
        float[] best = new float[bestCount];
        int[] from = new int[bestCount];
        int[] to = new int[bestCount];
        Arrays.fill(best, Float.POSITIVE_INFINITY);
        for (int cell = 0; cell < count; cell++) {
            for (int n = 0; n < 4 && owner[cell] >= 0; n++) {
                int neighbor = neighbor(cell, n);
                if (neighbor < 0 || owner[neighbor] < 0 || owner[neighbor] == owner[cell]) {
                    continue;
                }
                int pair = Math.min(owner[cell], owner[neighbor]) * bases.size()
                           + Math.max(owner[cell], owner[neighbor]);
                float total = distance[cell] + distance[neighbor];
                if (total < best[pair]) {
                    best[pair] = total;
                    from[pair] = cell;
                    to[pair] = neighbor;
                }
            }
        }

        int[] traffic = new int[count];
        List<int[]> routes = new ArrayList<>();
        int connections = 0;
        for (int pair = 0; pair < bestCount; pair++) {
            if (best[pair] < Float.POSITIVE_INFINITY) {
                int[] first = trace(from[pair], previous);
                int[] second = trace(to[pair], previous);
                int[] route = new int[first.length + second.length];
                for (int i = 0; i < first.length; i++) {
                    route[i] = first[first.length - 1 - i];
                }
                System.arraycopy(second, 0, route, first.length, second.length);
                routes.add(route);
                connections++;
            }
        }
        for (Vector3 deposit : deposits) {
            int cell = cellAt(deposit);
            if (owner[cell] >= 0) {
                routes.add(trace(cell, previous));
            }
        }
        int connectionsLeft = connections;
        for (int[] route : routes) {
            boolean connectsBases = connectionsLeft-- > 0;
            for (int cell : route) {
                traffic[cell] += connectsBases ? 4 : 1;
            }
        }
        for (int i = 0; i < routes.size(); i++) {
            draw(routes.get(i), traffic, i >= connections);
        }
    }

    private void draw(int[] route, int[] traffic, boolean startsAtDeposit) {
        if (route.length < 6) {
            return;
        }
        float[] x = new float[route.length];
        float[] y = new float[route.length];
        float[] use = new float[route.length];
        for (int i = 0; i < route.length; i++) {
            x[i] = (route[i] % cells + 0.5f) * CELL;
            y[i] = (route[i] / cells + 0.5f) * CELL;
            use[i] = Math.min(1, (traffic[route[i]] - 1) / 4f);
        }
        // Nobody walks along a grid, but the shortcuts must not lead over cliffs
        for (int pass = 0; pass < 40; pass++) {
            float[] beforeX = x.clone();
            float[] beforeY = y.clone();
            smooth(x);
            smooth(y);
            smooth(use);
            for (int i = 0; i < x.length; i++) {
                if (isBlocked(x[i], y[i])) {
                    x[i] = beforeX[i];
                    y[i] = beforeY[i];
                }
            }
        }
        // The same bends for all ways that share this ground
        for (int i = 0; i < x.length; i++) {
            float bentX = x[i] + 9 * (pathNoise.fractal(x[i] / 28, y[i] / 28, 2) - 0.5f);
            float bentY = y[i] + 9 * (pathNoise.fractal(x[i] / 28 + 300, y[i] / 28, 2) - 0.5f);
            if (!isBlocked(bentX, bentY)) {
                x[i] = bentX;
                y[i] = bentY;
            }
        }
        for (int pass = 0; pass < 4; pass++) {
            smooth(x);
            smooth(y);
        }
        for (int i = 0; i < route.length; i++) {
            // Ways to a single deposit fade out before they reach it
            float fade = startsAtDeposit ? smoothStep(2, 12, i) : 1;
            stampPath(x[i], y[i], use[i], fade);
            if (i > 0) {
                stampPath((x[i] + x[i - 1]) / 2, (y[i] + y[i - 1]) / 2, use[i], fade);
            }
        }
    }

    private boolean isBlocked(float x, float y) {
        int cellX = (int) (x / CELL);
        int cellY = (int) (y / CELL);
        return x < 0 || y < 0 || cellX >= cells || cellY >= cells
               || cost[cellY * cells + cellX] == Float.POSITIVE_INFINITY;
    }

    private void stampPath(float centerX, float centerY, float use, float fade) {
        int size = terrain.vertices;
        int right = Math.min(size - 1, (int) (centerX + PATH_REACH) + 1);
        int bottom = Math.min(size - 1, (int) (centerY + PATH_REACH) + 1);
        for (int y = Math.max(0, (int) (centerY - PATH_REACH)); y <= bottom; y++) {
            for (int x = Math.max(0, (int) (centerX - PATH_REACH)); x <= right; x++) {
                float distance = (float) StrictMath.sqrt(
                        (x - centerX) * (x - centerX) + (y - centerY) * (y - centerY));
                float closeness = fade * (1 - distance / PATH_REACH);
                int i = y * size + x;
                if (closeness > 0) {
                    pathCloseness[i] = Math.max(pathCloseness[i], closeness);
                    pathUse[i] = Math.max(pathUse[i], use * smoothStep(0, 0.5f, closeness));
                }
            }
        }
    }

    private static void smooth(float[] values) {
        float before = values[0];
        for (int i = 1; i < values.length - 1; i++) {
            float current = values[i];
            values[i] = 0.25f * before + 0.5f * current + 0.25f * values[i + 1];
            before = current;
        }
    }

    private static int[] trace(int cell, int[] previous) {
        int length = 0;
        for (int current = cell; current >= 0; current = previous[current]) {
            length++;
        }
        int[] result = new int[length];
        for (int i = 0, current = cell; i < length; i++, current = previous[current]) {
            result[i] = current;
        }
        return result;
    }

    private int cellAt(Vector3 position) {
        int x = Math.max(0, Math.min(cells - 1, (int) (position.x() / CELL)));
        int y = Math.max(0, Math.min(cells - 1, (int) (position.z() / CELL)));
        return y * cells + x;
    }

    private int neighbor(int cell, int direction) {
        int x = cell % cells + NEIGHBOR_X[direction];
        int y = cell / cells + NEIGHBOR_Y[direction];
        return x < 0 || y < 0 || x >= cells || y >= cells ? -1 : y * cells + x;
    }

    private record Step(float distance, int cell) implements Comparable<Step> {
        @Override
        public int compareTo(Step other) {
            int order = Float.compare(distance, other.distance);
            return order != 0 ? order : Integer.compare(cell, other.cell);
        }
    }
}
