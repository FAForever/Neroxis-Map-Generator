package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.util.vector.Vector3;

import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Derives from the finished heightmap what a mapper would otherwise export from a terrain tool: where water runs, where
 * rubble comes to rest, which edges are worn, how much sky a spot sees and a finely eroded surface for the map wide
 * normals. Nothing here changes the heightmap that units walk on.
 * <p>
 * Grids are stored row by row. Vertex grids have {@code size + 1} values per side, texture grids sample pixel centers.
 */
final class TerrainAnalysis {
    private static final int[] NEIGHBOR_X = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] NEIGHBOR_Y = {0, 1, 1, 1, 0, -1, -1, -1};
    private static final float DIAGONAL = 1.4142135f;
    /**
     * Height difference between neighboring vertices that no land unit can cross
     */
    static final float IMPASSABLE_STEP = 0.75f;

    /**
     * Vertices of the largest level spot in a mountain that still looks like a part of it
     */
    private static final int MAX_POCKET = 200;

    final int mapSize;
    final int vertices;
    final float[] heights;
    /**
     * Gradient length in height units per map unit
     */
    final float[] slope;
    /**
     * 1 where the ground is too steep for land units, falling to 0 within one or two units. Players read from the rock where
     * they can go, so ramps have none
     */
    final float[] cliff;
    /**
     * Water that passes a vertex, 0 on ridges to 1 in the main channels
     */
    final float[] flow;
    /**
     * Rock that broke off cliffs and came to rest here, 0 to 1
     */
    final float[] rubble;
    /**
     * Positive in hollows, negative on ridges, roughly -1 to 1
     */
    final float[] cavity;
    /**
     * Share of the sky a vertex sees
     */
    final float[] skyVisibility;

    TerrainAnalysis(float[] heights, int mapSize, long seed, MapSymmetry symmetry) {
        this.mapSize = mapSize;
        this.vertices = mapSize + 1;
        this.heights = heights;
        slope = calculateSlope();
        cliff = calculateCliff();
        flow = new float[vertices * vertices];
        rubble = new float[vertices * vertices];
        runWater(new ValueNoise(seed * 7 + 5), symmetry);
        symmetry.even(this, flow);
        symmetry.even(this, rubble);
        cavity = calculateCavity();
        skyVisibility = calculateSkyVisibility();
    }

    static void forEachRow(int rows, IntConsumer action) {
        IntStream.range(0, rows).parallel().forEach(action);
    }

    static float clamp(float value) {
        return value < 0 ? 0 : value > 1 ? 1 : value;
    }

    static float smoothStep(float low, float high, float value) {
        float t = clamp((value - low) / (high - low));
        return t * t * (3 - 2 * t);
    }

    private float[] calculateSlope() {
        float[] result = new float[vertices * vertices];
        forEachRow(vertices, y -> {
            int up = Math.max(0, y - 1);
            int down = Math.min(vertices - 1, y + 1);
            for (int x = 0; x < vertices; x++) {
                int left = Math.max(0, x - 1);
                int right = Math.min(vertices - 1, x + 1);
                float dx = (heights[y * vertices + right] - heights[y * vertices + left]) / (right - left);
                float dy = (heights[down * vertices + x] - heights[up * vertices + x]) / (down - up);
                result[y * vertices + x] = (float) StrictMath.sqrt(dx * dx + dy * dy);
            }
        });
        return result;
    }

    private float[] calculateCliff() {
        float[] result = new float[vertices * vertices];
        forEachRow(vertices, y -> {
            for (int x = 0; x < vertices; x++) {
                int i = y * vertices + x;
                float step = 0;
                step = Math.max(step, x > 0 ? Math.abs(heights[i] - heights[i - 1]) : 0);
                step = Math.max(step, x < mapSize ? Math.abs(heights[i] - heights[i + 1]) : 0);
                step = Math.max(step, y > 0 ? Math.abs(heights[i] - heights[i - vertices]) : 0);
                step = Math.max(step, y < mapSize ? Math.abs(heights[i] - heights[i + vertices]) : 0);
                result[i] = step >= IMPASSABLE_STEP ? 1 : 0;
            }
        });
        addPockets(result);
        float[] blocked = result.clone();
        blurInPlace(result, 1);
        for (int i = 0; i < result.length; i++) {
            // Narrow cliffs would vanish in the blur
            result[i] = Math.max(0.75f * blocked[i], smoothStep(0.3f, 0.6f, result[i]));
        }
        return result;
    }

    /**
     * Ridges and ledges that are surrounded by rock are part of it, no unit gets there
     */
    private void addPockets(float[] blocked) {
        boolean[] visited = new boolean[blocked.length];
        int[] members = new int[blocked.length];
        for (int start = 0; start < blocked.length; start++) {
            if (visited[start] || blocked[start] > 0) {
                continue;
            }
            int count = 1;
            members[0] = start;
            visited[start] = true;
            for (int next = 0; next < count; next++) {
                int x = members[next] % vertices;
                int y = members[next] / vertices;
                for (int n = 0; n < 8; n++) {
                    int nx = x + NEIGHBOR_X[n];
                    int ny = y + NEIGHBOR_Y[n];
                    int neighbor = ny * vertices + nx;
                    if (nx >= 0 && ny >= 0 && nx < vertices && ny < vertices && !visited[neighbor]
                        && blocked[neighbor] == 0) {
                        visited[neighbor] = true;
                        members[count++] = neighbor;
                    }
                }
            }
            if (count <= MAX_POCKET) {
                for (int i = 0; i < count; i++) {
                    blocked[members[i]] = 1;
                }
            }
        }
    }

    /**
     * Sends one unit of rain from every vertex downhill, split over all lower neighbors, and lets it carry rock from
     * the cliffs that settles where the ground flattens out.
     */
    private void runWater(ValueNoise noise, MapSymmetry symmetry) {
        int count = vertices * vertices;
        // Generated plains are perfectly level or planar, water would run along the grid there. Slight bumps make it
        // meander instead
        float[] ground = new float[count];
        forEachRow(vertices, y -> {
            for (int x = 0; x < vertices; x++) {
                ground[y * vertices + x] = heights[y * vertices + x]
                                           + 1.2f * symmetry.noise(x, y, (px, py) -> noise.fractal(px / 19, py / 19, 4));
            }
        });
        long[] order = new long[count];
        for (int i = 0; i < count; i++) {
            order[i] = ((long) ((1 << 30) - (int) (ground[i] * 4096)) << 32) | i;
        }
        Arrays.parallelSort(order);

        float[] water = new float[count];
        float[] rock = new float[count];
        Arrays.fill(water, 1f);
        float[] share = new float[8];
        for (long entry : order) {
            int index = (int) entry;
            int x = index % vertices;
            int y = index / vertices;

            float carried = Math.max(rock[index], cliff[index]);
            // Loose rock stops within a few units on level ground and keeps rolling on steep slopes
            float settled = 1 - smoothStep(0.1f, 0.6f, slope[index]);
            rubble[index] = carried * (1 - cliff[index]);
            float passedOn = carried * (0.96f - 0.1f * settled);

            float total = 0;
            for (int n = 0; n < 8; n++) {
                share[n] = 0;
                int nx = x + NEIGHBOR_X[n];
                int ny = y + NEIGHBOR_Y[n];
                if (nx < 0 || ny < 0 || nx >= vertices || ny >= vertices) {
                    continue;
                }
                float drop = ground[index] - ground[ny * vertices + nx];
                if (drop > 0) {
                    float fall = (n & 1) == 0 ? drop : drop / DIAGONAL;
                    share[n] = fall * fall;
                    total += share[n];
                }
            }
            if (total <= 0) {
                continue;
            }
            for (int n = 0; n < 8; n++) {
                if (share[n] > 0) {
                    int neighbor = index + NEIGHBOR_Y[n] * vertices + NEIGHBOR_X[n];
                    float part = share[n] / total;
                    water[neighbor] += water[index] * part;
                    rock[neighbor] = Math.max(rock[neighbor], passedOn * Math.min(1f, 0.55f + part));
                }
            }
        }

        // The amount of water grows with the area above, so its logarithm separates rills from rivers
        float scale = 1f / (float) StrictMath.log(mapSize * 4f);
        forEachRow(vertices, y -> {
            for (int x = 0; x < vertices; x++) {
                int i = y * vertices + x;
                // A run needs some fall to carve anything
                float carving = 0.25f + 0.75f * smoothStep(0.03f, 0.2f, slope[i]);
                flow[i] = clamp((float) StrictMath.log(water[i]) * scale) * carving;
            }
        });
        blurInPlace(flow, 1);
        blurInPlace(rubble, 1);

        // Level ground has no way down, so the foot of a cliff gets its rubble by distance
        float[] apron = new float[count];
        for (int i = 0; i < count; i++) {
            apron[i] = cliff[i];
        }
        blurInPlace(apron, 2);
        float[] surroundings = heights.clone();
        blurInPlace(surroundings, 4);
        for (int i = 0; i < count; i++) {
            float below = smoothStep(-0.1f, 0.5f, surroundings[i] - heights[i]);
            rubble[i] = clamp(Math.max(rubble[i], 1.7f * apron[i] * below));
        }
    }

    /**
     * @return distance of every vertex to the water in map units, 0 in water
     */
    float[] calculateWaterDistance(float waterElevation) {
        float[] result = new float[heights.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = heights[i] < waterElevation ? 0 : 1e6f;
        }
        for (int y = 0; y < vertices; y++) {
            for (int x = 0; x < vertices; x++) {
                shorten(result, x, y, -1);
            }
        }
        for (int y = vertices - 1; y >= 0; y--) {
            for (int x = vertices - 1; x >= 0; x--) {
                shorten(result, x, y, 1);
            }
        }
        return result;
    }

    private void shorten(float[] distance, int x, int y, int side) {
        int i = y * vertices + x;
        boolean hasRow = y + side >= 0 && y + side < vertices;
        if (x + side >= 0 && x + side < vertices) {
            distance[i] = Math.min(distance[i], distance[i + side] + 1);
        }
        for (int dx = -1; hasRow && dx <= 1; dx++) {
            if (x + dx >= 0 && x + dx < vertices) {
                distance[i] = Math.min(distance[i], distance[i + side * vertices + dx] + (dx == 0 ? 1 : DIAGONAL));
            }
        }
    }

    private float[] calculateCavity() {
        float[] fine = heights.clone();
        blurInPlace(fine, 2);
        float[] broad = heights.clone();
        blurInPlace(broad, 7);
        float[] result = new float[heights.length];
        forEachRow(vertices, y -> {
            for (int x = 0; x < vertices; x++) {
                int i = y * vertices + x;
                float value = (fine[i] - heights[i]) * 1.4f + (broad[i] - heights[i]) * 0.35f;
                result[i] = value / (1 + Math.abs(value));
            }
        });
        return result;
    }

    private float[] calculateSkyVisibility() {
        float[] distances = {1, 2, 3, 5, 8, 12, 18, 27};
        float[] result = new float[heights.length];
        forEachRow(vertices, y -> {
            for (int x = 0; x < vertices; x++) {
                float height = heights[y * vertices + x];
                float blocked = 0;
                for (int n = 0; n < 8; n++) {
                    float length = (n & 1) == 0 ? 1 : DIAGONAL;
                    float steepest = 0;
                    for (float distance : distances) {
                        int steps = Math.max(1, Math.round(distance / length));
                        int nx = x + NEIGHBOR_X[n] * steps;
                        int ny = y + NEIGHBOR_Y[n] * steps;
                        if (nx < 0 || ny < 0 || nx >= vertices || ny >= vertices) {
                            break;
                        }
                        steepest = Math.max(steepest, (heights[ny * vertices + nx] - height) / (steps * length));
                    }
                    // Sine of the horizon angle
                    blocked += steepest / (float) StrictMath.sqrt(1 + steepest * steepest);
                }
                result[y * vertices + x] = 1 - blocked / 8;
            }
        });
        blurInPlace(result, 1);
        return result;
    }

    /**
     * Three passes of a box blur in each direction, close to a gaussian
     */
    void blurInPlace(float[] grid, int radius) {
        float[] buffer = new float[grid.length];
        for (int pass = 0; pass < 3; pass++) {
            blurRows(grid, buffer, radius);
            blurRows(buffer, grid, radius);
        }
    }

    /**
     * Blurs the rows of the source into the columns of the target, so running it twice blurs both directions
     */
    private void blurRows(float[] source, float[] target, int radius) {
        float weight = 1f / (2 * radius + 1);
        forEachRow(vertices, y -> {
            double sum = 0;
            for (int k = -radius; k <= radius; k++) {
                sum += source[y * vertices + Math.min(vertices - 1, Math.max(0, k))];
            }
            for (int x = 0; x < vertices; x++) {
                target[x * vertices + y] = (float) sum * weight;
                sum += source[y * vertices + Math.min(vertices - 1, x + radius + 1)];
                sum -= source[y * vertices + Math.max(0, x - radius)];
            }
        });
    }

    /**
     * Bilinear sample of a vertex grid at a position in map units
     */
    float sample(float[] grid, float x, float y) {
        x = Math.min(mapSize, Math.max(0, x));
        y = Math.min(mapSize, Math.max(0, y));
        int x0 = Math.min(mapSize - 1, (int) x);
        int y0 = Math.min(mapSize - 1, (int) y);
        float fx = x - x0;
        float fy = y - y0;
        int i = y0 * vertices + x0;
        return (grid[i] * (1 - fx) + grid[i + 1] * fx) * (1 - fy)
               + (grid[i + vertices] * (1 - fx) + grid[i + vertices + 1] * fx) * fy;
    }

    /**
     * How much of the sun reaches each pixel. The edge of a shadow gets softer the farther it is from what casts it.
     *
     * @param floor     height below which the ground is raised to this level, to get the shadows on a water surface
     * @param direction towards the sun
     */
    float[] calculateSunlight(int textureSize, Vector3 direction, float floor) {
        float[] ground = heights;
        if (floor > 0) {
            ground = heights.clone();
            for (int i = 0; i < ground.length; i++) {
                ground[i] = Math.max(ground[i], floor);
            }
        }
        float[] terrain = ground;
        float highest = 0;
        for (float height : terrain) {
            highest = Math.max(highest, height);
        }
        float highestPoint = highest;

        float horizontal = (float) StrictMath.sqrt(direction.x() * direction.x() + direction.z() * direction.z());
        float[] result = new float[textureSize * textureSize];
        if (horizontal < 1e-3f || direction.y() <= 0) {
            Arrays.fill(result, 1f);
            return result;
        }
        float stepX = direction.x() / horizontal;
        float stepY = direction.z() / horizontal;
        float rise = direction.y() / horizontal;
        float toUnits = (float) mapSize / textureSize;
        forEachRow(textureSize, row -> {
            for (int column = 0; column < textureSize; column++) {
                float x = (column + 0.5f) * toUnits;
                float y = (row + 0.5f) * toUnits;
                float start = sample(terrain, x, y) + 0.05f;
                float light = 1;
                float distance = 0.75f;
                while (light > 0) {
                    float rayHeight = start + distance * rise;
                    float px = x + stepX * distance;
                    float py = y + stepY * distance;
                    if (rayHeight > highestPoint || px < 0 || py < 0 || px > mapSize || py > mapSize) {
                        break;
                    }
                    float clearance = rayHeight - sample(terrain, px, py);
                    light = Math.min(light, clamp(clearance / (0.2f + 0.1f * distance) + 0.5f));
                    distance += 0.5f + distance * 0.02f;
                }
                result[row * textureSize + column] = light * light * (3 - 2 * light);
            }
        });
        return result;
    }

    /**
     * The terrain at a higher resolution with gullies washed into the slopes, layers in the rock and slight bumps on
     * level ground. Only meant for normals: up close it looks eroded, the ground that units stand on stays the same.
     */
    float[] calculateDetailedHeights(int textureSize, long seed, float waterElevation, float levelRelief) {
        float toUnits = (float) mapSize / textureSize;
        ValueNoise bumps = new ValueNoise(seed);
        ValueNoise warp = new ValueNoise(seed * 31 + 7);
        ValueNoise layers = new ValueNoise(seed * 131 + 77);
        int gullySeed = (int) (seed ^ (seed >>> 32)) * 73 + 11;
        // Two pixels per wave would only add noise, so coarse textures skip the finest gullies
        int octaves = toUnits <= 0.25f ? 4 : toUnits <= 0.5f ? 3 : 2;
        float[] result = new float[textureSize * textureSize];
        forEachRow(textureSize, row -> {
            float[] surface = new float[3];
            float[] gully = new float[3];
            for (int column = 0; column < textureSize; column++) {
                float x = (column + 0.5f) * toUnits;
                float y = (row + 0.5f) * toUnits;
                sampleSmooth(x, y, surface);
                float height = surface[0];
                float slopeX = surface[1];
                float slopeY = surface[2];
                float steepness = (float) StrictMath.sqrt(slopeX * slopeX + slopeY * slopeY);
                float submerged = smoothStep(0, 6, waterElevation - height);
                // Furrows look like small cliffs, so ground that units can cross gets only a hint of them
                float solid = sample(cliff, x, y);
                float eroded = smoothStep(0.12f, 0.7f, steepness) * (1 - 0.7f * submerged) * (0.15f + 0.85f * solid);

                // Level ground rolls gently. This is as large as the map, so it hides the tiling of the textures
                float detail = 1.3f * levelRelief * (bumps.smooth(x * 0.07f + 31, y * 0.07f, 3) - 0.5f) * (1 - submerged)
                               + (bumps.fractal(x * 0.45f, y * 0.45f, 3) - 0.5f) * (0.12f * levelRelief + 0.5f * eroded);
                if (eroded > 0.01f) {
                    float frequency = 1 / 11f;
                    float amplitude = 0.75f * eroded;
                    // Bends the gullies a little, straight ones look combed
                    float bend = (warp.fractal(x * 0.08f, y * 0.08f, 2) - 0.5f) * 1.6f;
                    float directionX = slopeX - bend * slopeY;
                    float directionY = slopeY + bend * slopeX;
                    for (int octave = 0; octave < octaves; octave++) {
                        gullies(x * frequency, y * frequency, directionX, directionY, gullySeed + octave, gully);
                        detail += gully[0] * amplitude;
                        // The next smaller gullies drain into this one
                        directionX += gully[1] * amplitude * frequency * 0.6f;
                        directionY += gully[2] * amplitude * frequency * 0.6f;
                        frequency *= 2;
                        amplitude *= 0.48f;
                    }
                    float rock = smoothStep(0.6f, 1.1f, steepness) * solid;
                    if (rock > 0) {
                        float layer = height * 0.9f + 1.5f * warp.fractal(x * 0.03f, y * 0.03f, 2);
                        detail += (layers.at(layer, 0.5f) - 0.5f) * 0.7f * rock;
                    }
                }
                result[row * textureSize + column] = height + detail;
            }
        });
        return result;
    }

    /**
     * Ridges and furrows that run along the given slope: every cell around the position contributes a wave across the
     * slope, and blending the cells makes the furrows start, merge and end.
     *
     * @param result height between -1 and 1 and its derivative in both directions
     */
    private static void gullies(float x, float y, float slopeX, float slopeY, int seed, float[] result) {
        float length = (float) StrictMath.sqrt(slopeX * slopeX + slopeY * slopeY) + 1e-6f;
        float acrossX = -slopeY / length;
        float acrossY = slopeX / length;
        int cellX = ValueNoise.floor(x);
        int cellY = ValueNoise.floor(y);
        float height = 0;
        float derivative = 0;
        float total = 0;
        for (int oy = -1; oy <= 2; oy++) {
            for (int ox = -1; ox <= 2; ox++) {
                int hash = ValueNoise.hash(cellX + ox, cellY + oy, seed);
                float dx = x - (cellX + ox + ((hash & 0xffff) / 65536f - 0.5f) * 0.8f);
                float dy = y - (cellY + oy + ((hash >>> 16) / 65536f - 0.5f) * 0.8f);
                float falloff = 1 - (dx * dx + dy * dy) * 0.4f;
                if (falloff <= 0) {
                    continue;
                }
                float weight = falloff * falloff * falloff;
                float phase = dx * acrossX + dy * acrossY;
                height += cosine(phase) * weight;
                derivative -= cosine(phase - 0.25f) * weight;
                total += weight;
            }
        }
        if (total > 0) {
            height /= total;
            derivative *= 6.2831855f / total;
        }
        result[0] = height;
        result[1] = derivative * acrossX;
        result[2] = derivative * acrossY;
    }

    /**
     * Cosine of full turns, by polynomial so it does not depend on the platform and stays cheap
     */
    private static float cosine(float turns) {
        float t = turns - ValueNoise.floor(turns + 0.5f);
        float a = t < 0 ? -t : t;
        float q = 0.25f - a;
        // sin(2 pi q) for q in [-0.25, 0.25]
        float s = q * 6.2831855f;
        float s2 = s * s;
        return s * (1 - s2 * (0.16666667f - s2 * (0.008333333f - s2 * 0.0001984127f)));
    }

    /**
     * Cubic B-spline of the heightmap, which also rounds off the steps between vertices
     *
     * @param result height and slope in both directions
     */
    private void sampleSmooth(float x, float y, float[] result) {
        int x0 = Math.min(mapSize - 1, (int) x);
        int y0 = Math.min(mapSize - 1, (int) y);
        float fx = x - x0;
        float fy = y - y0;
        float height = 0;
        float dx = 0;
        float dy = 0;
        for (int j = -1; j <= 2; j++) {
            float wy = spline(fy, j);
            float gy = splineSlope(fy, j);
            int row = Math.min(mapSize, Math.max(0, y0 + j)) * vertices;
            float rowHeight = 0;
            float rowSlope = 0;
            for (int i = -1; i <= 2; i++) {
                float value = heights[row + Math.min(mapSize, Math.max(0, x0 + i))];
                rowHeight += value * spline(fx, i);
                rowSlope += value * splineSlope(fx, i);
            }
            height += rowHeight * wy;
            dx += rowSlope * wy;
            dy += rowHeight * gy;
        }
        result[0] = height;
        result[1] = dx;
        result[2] = dy;
    }

    private static float spline(float t, int index) {
        float u = 1 - t;
        return switch (index) {
            case -1 -> u * u * u / 6;
            case 0 -> (3 * t * t * t - 6 * t * t + 4) / 6;
            case 1 -> (3 * u * u * u - 6 * u * u + 4) / 6;
            default -> t * t * t / 6;
        };
    }

    private static float splineSlope(float t, int index) {
        float u = 1 - t;
        return switch (index) {
            case -1 -> -u * u / 2;
            case 0 -> (3 * t * t - 4 * t) / 2;
            case 1 -> -(3 * u * u - 4 * u) / 2;
            default -> t * t / 2;
        };
    }
}
