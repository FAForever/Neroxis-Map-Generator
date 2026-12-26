package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.exporter.SCMapExporter;
import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.util.ImageUtil;
import com.faforever.neroxis.util.serial.biome.StratumRecipes;
import com.faforever.neroxis.util.serial.biome.StratumRecipes.StratumRecipe;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials;
import com.faforever.neroxis.util.serial.biome.TerrainMaterials.TextureScale;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * Builds the textures of the strata from those of the game. The Terrain402 shader blends strata by a height that it
 * expects in the alpha channel, which the originals do not have, and uses the same scale for color and normals.
 * <p>
 * What covers wide areas gets a calm color and its detail from the relief. Against visible repetition every texture is
 * laid out anew from patches of the original. They are only moved, so relief that runs one way keeps its direction.
 */
public final class StratumTextures {
    private static final String LAYERS = SCMap.MAP_ENV_PREFIX + "layers/";
    private static final int ROUGHNESS_SIZE = 256;
    private static final float LOWER_ROUGHNESS = 0.85f;
    private static final int RED = 0;
    private static final int GREEN = 1;
    private static final int BLUE = 2;
    private static final int NORMAL_X = 3;
    private static final int NORMAL_Y = 4;
    private static final int HEIGHT = 5;
    private static final int PLANES = 6;

    /**
     * The strata in the order of the shader
     */
    private enum Stratum {
        GROUND(2048, 4, 0.11f, 0.25f, 0.70f),
        ACCENT(2048, 4, 0.13f, 0.25f, 0.75f),
        CLIFF(2048, 3, 0.26f, 0.35f, 1),
        SLOPE(1024, 2, 0.20f, 0.25f, 0.90f),
        RUBBLE(1024, 4, 0.28f, 0.20f, 1),
        BEACH(1024, 3, 0.10f, 0.30f, 0.60f),
        SEABED(1024, 3, 0.10f, 0.30f, 0.60f);

        private final int size;
        /**
         * How many times the original fits into the texture in each direction
         */
        private final int repeats;
        private final float contrast;
        private final float lowest;
        private final float highest;

        Stratum(int size, int repeats, float contrast, float lowest, float highest) {
            this.size = size;
            this.repeats = repeats;
            this.contrast = contrast;
            this.lowest = lowest;
            this.highest = highest;
        }

        private String fileName(String kind) {
            return "%s_%s.dds".formatted(name().toLowerCase(Locale.ROOT), kind);
        }
    }

    private StratumTextures() {
    }

    /**
     * Only depends on the recipes, so the map is the same whatever textures a player has
     */
    public static TerrainMaterials createMaterials(StratumRecipes recipes, TerrainMaterials original) {
        List<TextureScale> textures = new ArrayList<>();
        List<TextureScale> normals = new ArrayList<>();
        List<String> previewColors = new ArrayList<>();
        textures.add(new TextureScale(LAYERS + SCMapExporter.MAP_TINT_DDS, -1));
        for (Stratum stratum : Stratum.values()) {
            StratumRecipe recipe = recipes.strata().get(stratum.ordinal());
            float scale = recipe.tileSize() * stratum.repeats;
            textures.add(new TextureScale(LAYERS + stratum.fileName("albedo"), scale));
            normals.add(new TextureScale(LAYERS + stratum.fileName("normal"), scale));
            previewColors.add(recipe.previewColor());
        }
        textures.add(new TextureScale(LAYERS + SCMapExporter.MAP_INFO_DDS, -2));
        textures.add(new TextureScale(LAYERS + SCMapExporter.PBR_DDS, -2));
        // The lower stratum has no weight and only needs something that exists
        normals.addFirst(normals.getFirst());
        normals.add(new TextureScale(LAYERS + SCMapExporter.MAP_NORMAL_DDS, -2));
        previewColors.addFirst(previewColors.getFirst());
        previewColors.add("");
        return new TerrainMaterials(original.cubeMaps(), textures, normals, previewColors, recipes.terrainTypes());
    }

    /**
     * @return the files by name
     */
    public static Map<String, byte[]> create(StratumRecipes recipes, GameTextures gameTextures) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        List<float[]> roughness = new ArrayList<>();
        float[] lower = new float[ROUGHNESS_SIZE * ROUGHNESS_SIZE];
        Arrays.fill(lower, LOWER_ROUGHNESS);
        roughness.add(lower);
        // One after the other, each of them needs a lot of memory and uses all cores
        for (Stratum stratum : Stratum.values()) {
            StratumRecipe recipe = recipes.strata().get(stratum.ordinal());
            float[][] planes = layOut(prepare(stratum, recipe, gameTextures), stratum);
            finishHeight(planes[HEIGHT], stratum);
            finishColor(planes, stratum, recipe);
            finishNormal(planes, recipe);
            files.put(stratum.fileName("albedo"),
                      ImageUtil.createMipMappedDXT5(stratum.size, planes[RED], planes[GREEN], planes[BLUE],
                                                    planes[HEIGHT]));
            files.put(stratum.fileName("normal"),
                      ImageUtil.createMipMappedDXT5(stratum.size, planes[NORMAL_X], planes[NORMAL_Y], normalZ(planes),
                                                    planes[HEIGHT]));
            roughness.add(createRoughness(planes[HEIGHT], stratum, recipe));
        }
        files.put(SCMapExporter.PBR_DDS, createRoughnessAtlas(roughness));
        return files;
    }

    /**
     * Color and relief as deviations around 0 and the height from 0 to 1, at the size they have in the texture
     */
    private static float[][] prepare(Stratum stratum, StratumRecipe recipe,
                                     GameTextures gameTextures) throws IOException {
        int size = stratum.size / stratum.repeats;
        GameTextures.Picture color = gameTextures.read(recipe.texture(), "_albedo.dds");
        GameTextures.Picture normal = gameTextures.read(recipe.texture(), "_normal.dds", "_normals.dds");
        float[][] planes = new float[PLANES][];
        for (int channel = RED; channel <= BLUE; channel++) {
            float[] plane = TileMath.resize(channel(color, channel), color.size(), size);
            float mean = Math.max(4, (float) TileMath.mean(plane));
            for (int i = 0; i < plane.length; i++) {
                plane[i] /= mean;
            }
            // Spots as large as the texture itself are what makes the repetition visible
            float[] spots = TileMath.blur(plane, size, size / 14.0);
            for (int i = 0; i < plane.length; i++) {
                plane[i] = plane[i] / Math.max(spots[i], 0.2f) * (1 + 0.35f * (spots[i] - 1));
            }
            planes[channel] = plane;
        }
        float[] light = luminance(planes);
        planes[NORMAL_X] = centered(TileMath.resize(channel(normal, RED), normal.size(), size));
        planes[NORMAL_Y] = centered(TileMath.resize(channel(normal, GREEN), normal.size(), size));
        addReliefOfColor(planes, light, size);

        float[] fine = TileMath.blur(light, size, 1);
        float[] coarse = TileMath.blur(light, size, size / 16.0);
        for (int i = 0; i < fine.length; i++) {
            fine[i] -= 0.7f * coarse[i];
        }
        planes[HEIGHT] = TileMath.rank(fine);
        for (int channel = RED; channel <= BLUE; channel++) {
            for (int i = 0; i < planes[channel].length; i++) {
                planes[channel][i] -= 1;
            }
        }
        return planes;
    }

    private static float[] channel(GameTextures.Picture picture, int channel) {
        int shift = 16 - 8 * channel;
        float[] plane = new float[picture.argb().length];
        for (int i = 0; i < plane.length; i++) {
            plane[i] = picture.argb()[i] >> shift & 0xff;
        }
        return plane;
    }

    private static float[] centered(float[] plane) {
        float mean = (float) TileMath.mean(plane);
        for (int i = 0; i < plane.length; i++) {
            plane[i] = (plane[i] - mean) / 127.5f;
        }
        return plane;
    }

    private static float[] luminance(float[][] planes) {
        float[] result = new float[planes[RED].length];
        for (int i = 0; i < result.length; i++) {
            result[i] = 0.299f * planes[RED][i] + 0.587f * planes[GREEN][i] + 0.114f * planes[BLUE][i];
        }
        return result;
    }

    /**
     * What is bright stands out, and it does so in the light too
     */
    private static void addReliefOfColor(float[][] planes, float[] light, int size) {
        float[] smooth = TileMath.blur(light, size, 1.2);
        float[] slopeX = new float[smooth.length];
        float[] slopeY = new float[smooth.length];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                slopeX[y * size + x] = smooth[y * size + (x + size - 1) % size] - smooth[y * size + (x + 1) % size];
                slopeY[y * size + x] = smooth[(y + size - 1) % size * size + x] - smooth[(y + 1) % size * size + x];
            }
        }
        float share = (float) (0.35 * TileMath.deviation(planes[NORMAL_X], planes[NORMAL_Y]) /
                               Math.max(TileMath.deviation(slopeX, slopeY), 1e-6));
        for (int i = 0; i < slopeX.length; i++) {
            planes[NORMAL_X][i] += slopeX[i] * share;
            planes[NORMAL_Y][i] += slopeY[i] * share;
        }
    }

    /**
     * Covers the texture with ragged patches of the original, each from another random spot. Where patches meet the
     * higher one wins, so stones stay whole. Blending flattens both, which the gain makes up for.
     */
    private static float[][] layOut(float[][] source, Stratum stratum) {
        int size = stratum.size;
        int sourceSize = size / stratum.repeats;
        int cells = Math.max(3, stratum.repeats * 3 / 2);
        float cell = (float) size / cells;
        int radius = (int) (cell * 1.45f);
        SplittableRandom random = new SplittableRandom(100 + stratum.ordinal());
        Patch[] patches = new Patch[cells * cells];
        for (int i = 0; i < patches.length; i++) {
            patches[i] = new Patch((i % cells + 0.2f + 0.6f * (float) random.nextDouble()) * cell,
                                   (i / cells + 0.2f + 0.6f * (float) random.nextDouble()) * cell,
                                   random.nextInt(sourceSize), random.nextInt(sourceSize));
        }
        RepeatingNoise raggedX = new RepeatingNoise(size, cells * 3, random);
        RepeatingNoise raggedXFine = new RepeatingNoise(size, cells * 9, random);
        RepeatingNoise raggedY = new RepeatingNoise(size, cells * 3, random);
        RepeatingNoise raggedYFine = new RepeatingNoise(size, cells * 9, random);

        float[][] result = new float[PLANES][size * size];
        IntStream.range(0, size).parallel().forEach(y -> {
            float[] total = new float[size];
            float[] squares = new float[size];
            for (Patch patch : patches) {
                int top = (int) patch.y() - radius;
                int row = Math.floorMod(y - top, size);
                if (row >= 2 * radius) {
                    continue;
                }
                int left = (int) patch.x() - radius;
                float distanceY = (top + row - patch.y()) / cell;
                int sourceRow = Math.floorMod(top + row + patch.shiftY(), sourceSize) * sourceSize;
                for (int column = 0; column < 2 * radius; column++) {
                    int x = Math.floorMod(left + column, size);
                    float dx = (left + column - patch.x()) / cell + 0.2f * raggedX.at(x, y) + 0.1f * raggedXFine.at(x, y);
                    float dy = distanceY + 0.2f * raggedY.at(x, y) + 0.1f * raggedYFine.at(x, y);
                    float distance = dx * dx + dy * dy;
                    if (distance > 3) {
                        continue;
                    }
                    int from = sourceRow + Math.floorMod(left + column + patch.shiftX(), sourceSize);
                    float weight = TileMath.exp(3 * source[HEIGHT][from] - 14 * distance);
                    total[x] += weight;
                    squares[x] += weight * weight;
                    for (int plane = 0; plane < PLANES; plane++) {
                        result[plane][y * size + x] += source[plane][from] * weight;
                    }
                }
            }
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                float gain = 1 / (float) StrictMath.sqrt(squares[x]);
                for (int plane = 0; plane < HEIGHT; plane++) {
                    result[plane][i] *= gain;
                }
                result[HEIGHT][i] /= total[x];
            }
        });
        return result;
    }

    private static void finishHeight(float[] heights, Stratum stratum) {
        for (int i = 0; i < heights.length; i++) {
            heights[i] = (stratum.lowest + (stratum.highest - stratum.lowest) * Math.clamp(heights[i], 0f, 1f)) * 255;
        }
    }

    private static void finishColor(float[][] planes, Stratum stratum, StratumRecipe recipe) {
        float contrast = (float) Math.min(1.6, stratum.contrast /
                                               Math.max(TileMath.deviation(luminance(planes)), 0.01));
        int color = Integer.parseInt(recipe.color(), 16);
        for (int channel = RED; channel <= BLUE; channel++) {
            float[] plane = planes[channel];
            float mean = (float) TileMath.mean(plane);
            int target = color >> 16 - 8 * channel & 0xff;
            IntStream.range(0, plane.length).parallel()
                     .forEach(i -> plane[i] = Math.min(255, target * TileMath.exp((plane[i] - mean) * contrast)));
        }
    }

    /**
     * Makes the relief stronger or weaker until its average slope fits
     */
    private static void finishNormal(float[][] planes, StratumRecipe recipe) {
        float[] slopeX = planes[NORMAL_X];
        float[] slopeY = planes[NORMAL_Y];
        IntStream.range(0, slopeX.length).parallel().forEach(i -> {
            float x = Math.clamp(slopeX[i], -0.95f, 0.95f);
            float y = Math.clamp(slopeY[i], -0.95f, 0.95f);
            float z = (float) StrictMath.sqrt(Math.max(0.01f, 1 - x * x - y * y));
            slopeX[i] = x / z;
            slopeY[i] = y / z;
        });
        float meanX = (float) TileMath.mean(slopeX);
        float meanY = (float) TileMath.mean(slopeY);
        double squares = 0;
        for (int i = 0; i < slopeX.length; i++) {
            slopeX[i] -= meanX;
            slopeY[i] -= meanY;
            squares += (double) slopeX[i] * slopeX[i] + (double) slopeY[i] * slopeY[i];
        }
        double slope = Math.max(StrictMath.sqrt(squares / slopeX.length), 0.01);
        float gain = (float) Math.clamp(StrictMath.tan(StrictMath.toRadians(recipe.tilt())) / slope, 0.5, 2.5);
        IntStream.range(0, slopeX.length).parallel().forEach(i -> {
            float x = slopeX[i] * gain;
            float y = slopeY[i] * gain;
            float length = (float) StrictMath.sqrt(x * x + y * y + 1);
            slopeX[i] = (x / length + 1) * 127.5f;
            slopeY[i] = (y / length + 1) * 127.5f;
        });
    }

    private static float[] normalZ(float[][] planes) {
        float[] result = new float[planes[NORMAL_X].length];
        IntStream.range(0, result.length).parallel().forEach(i -> {
            float x = planes[NORMAL_X][i] / 127.5f - 1;
            float y = planes[NORMAL_Y][i] / 127.5f - 1;
            result[i] = ((float) StrictMath.sqrt(Math.max(0, 1 - x * x - y * y)) + 1) * 127.5f;
        });
        return result;
    }

    /**
     * What stands out is worn smooth
     */
    private static float[] createRoughness(float[] heights, Stratum stratum, StratumRecipe recipe) {
        float[] roughness = TileMath.shrink(heights, stratum.size, ROUGHNESS_SIZE);
        float middle = (stratum.lowest + stratum.highest) / 2;
        for (int i = 0; i < roughness.length; i++) {
            roughness[i] = Math.clamp(recipe.roughness() + 0.2f * (middle - roughness[i] / 255), 0.2f, 1f);
        }
        return roughness;
    }

    /**
     * Four quarters with two textures each, in red and blue. Every texture is repeated once in both directions so
     * filtering does not reach into the neighbor. The heights in green and alpha are not used by Terrain402.
     */
    private static byte[] createRoughnessAtlas(List<float[]> roughness) {
        int half = 2 * ROUGHNESS_SIZE;
        int[] pixels = new int[4 * half * half];
        for (int index = 0; index < roughness.size(); index++) {
            float[] plane = roughness.get(index);
            int left = index % 2 == 1 ? half : 0;
            int top = index % 4 >= 2 ? half : 0;
            int shift = index < 4 ? 16 : 0;
            for (int y = 0; y < half; y++) {
                int row = (y + ROUGHNESS_SIZE / 2) % ROUGHNESS_SIZE * ROUGHNESS_SIZE;
                for (int x = 0; x < half; x++) {
                    int value = StrictMath.round(plane[row + (x + ROUGHNESS_SIZE / 2) % ROUGHNESS_SIZE] * 255);
                    pixels[(top + y) * 2 * half + left + x] |= value << shift;
                }
            }
        }
        return ImageUtil.createRawDDS(2 * half, pixels);
    }

    /**
     * @param x      center in the texture
     * @param shiftX where in the original it comes from
     */
    private record Patch(float x, float y, int shiftX, int shiftY) {}

    /**
     * Smooth noise from -1 to 1 that repeats at the border of the texture
     */
    private static final class RepeatingNoise {
        private final int cells;
        private final float[] values;
        private final int[] cell;
        private final float[] fraction;

        private RepeatingNoise(int size, int cells, SplittableRandom random) {
            this.cells = cells;
            values = new float[cells * cells];
            for (int i = 0; i < values.length; i++) {
                values[i] = (float) (2 * random.nextDouble() - 1);
            }
            cell = new int[size];
            fraction = new float[size];
            for (int i = 0; i < size; i++) {
                float position = (float) i * cells / size;
                cell[i] = (int) position;
                float f = position - cell[i];
                fraction[i] = f * f * (3 - 2 * f);
            }
        }

        private float at(int x, int y) {
            int top = cell[y] * cells;
            int bottom = (cell[y] + 1) % cells * cells;
            int left = cell[x];
            int right = (left + 1) % cells;
            float upper = values[top + left] + (values[top + right] - values[top + left]) * fraction[x];
            float lower = values[bottom + left] + (values[bottom + right] - values[bottom + left]) * fraction[x];
            return upper + (lower - upper) * fraction[y];
        }
    }
}
