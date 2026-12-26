package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.biomes.Biome;
import com.faforever.neroxis.exporter.PreviewGenerator;
import com.faforever.neroxis.generator.GeneratorParameters;
import com.faforever.neroxis.generator.sky.Atmosphere;
import com.faforever.neroxis.generator.sky.SkyGenerator;
import com.faforever.neroxis.generator.terrain.TerrainGenerator;
import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.map.SkyBox;
import com.faforever.neroxis.map.Symmetry;
import com.faforever.neroxis.map.SymmetrySettings;
import com.faforever.neroxis.mask.FloatMask;
import com.faforever.neroxis.mask.Vector4Mask;
import com.faforever.neroxis.util.DebugUtil;
import com.faforever.neroxis.util.serial.biome.LightingSettings;
import com.faforever.neroxis.util.serial.biome.SkyStyles.SkyStyle;
import com.faforever.neroxis.util.serial.biome.StratumRecipes;
import com.faforever.neroxis.util.serial.biome.WaterSettings;
import com.faforever.neroxis.util.vector.Vector3;
import com.faforever.neroxis.util.vector.Vector4;
import org.jspecify.annotations.Nullable;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

import static com.faforever.neroxis.generator.texture.TerrainAnalysis.clamp;
import static com.faforever.neroxis.generator.texture.TerrainAnalysis.forEachRow;
import static com.faforever.neroxis.generator.texture.TerrainAnalysis.smoothStep;

/**
 * Textures a map for the Terrain402 shader, the way hand made maps do it: which material lies where follows from the
 * terrain itself, and the map gets its own normals, colors, ambient occlusion and soft shadows.
 * <p>
 * The strata have the same meaning in every biome, see {@link Layer}. The shader blends all of them at once by their
 * height, so {@link #calculateCoverage} decides what is to be seen and {@link HeightBlend} finds the masks for it.
 * Everything steep is in strata 2 and 3, the two that the
 * triplanar variants of the shader map from the side, so switching to one of those only takes the other shader name.
 */
public class AdvancedTextureGenerator extends TextureGenerator {
    /**
     * How far apart two materials may be in height to still blend, in the channel the shader reads it from
     */
    private static final float HEIGHT_TRANSITION = 0.5f;
    /**
     * Materials that cover less than this are left out
     */
    private static final float MIN_SHARE = 0.1f;
    private static final int MAX_TEXTURE_SIZE = 2048;
    /**
     * Slopes look steeper in the light than they are, which makes the shape of the terrain readable from far away
     */
    private static final float RELIEF = 1.25f;
    /**
     * Rise of the sun up to which level ground gets weaker bumps, about 34 degrees
     */
    private static final float LOW_SUN = 0.67f;

    enum Layer {
        GROUND, GROUND_ACCENT, CLIFF, SLOPE, RUBBLE, BEACH, SEABED;

        static final int COUNT = values().length;
    }

    /**
     * Light that is left in the shadow of the terrain and in the deepest corners
     */
    private static final float MIN_SUNLIGHT = 0.25f;
    private static final float MIN_SKYLIGHT = 0.45f;
    private final List<SkyStyle> skies;
    private Biome advancedBiome;
    private long seed;
    private @Nullable TerrainAnalysis analysis;
    private @Nullable GroundCover cover;
    private @Nullable MapSymmetry symmetry;
    private SymmetrySettings terrainSymmetry;
    private float @Nullable [][] coverage;

    public AdvancedTextureGenerator(Biome original, StratumRecipes recipes, List<SkyStyle> skies) {
        this.skies = skies;
        LightingSettings light = original.lightingSettings();
        // Terrain4xx has no use for a specular color and reads the height transition from it instead
        LightingSettings advancedLight = new LightingSettings(light.lightingMultiplier(), light.sunDirection(),
                                                              light.sunAmbience(), light.sunColor(),
                                                              light.shadowFillColor(),
                                                              new Vector4(HEIGHT_TRANSITION, 0, 0, 0), light.bloom(),
                                                              light.fogColor(), light.fogStart(), light.fogEnd());
        advancedBiome = new Biome(original.name(),
                                  StratumTextures.createMaterials(recipes, original.terrainMaterials()),
                                  original.propMaterials(), original.decalMaterials(),
                                  original.waterSettings(), advancedLight);
    }

    @Override
    public Biome loadBiome() {
        return advancedBiome;
    }

    @Override
    public void initialize(SCMap map, RandomGenerator.SplittableGenerator random,
                           GeneratorParameters generatorParameters, SymmetrySettings symmetrySettings,
                           TerrainGenerator terrainGenerator) {
        super.initialize(map, random, generatorParameters, symmetrySettings, terrainGenerator);
        // Textures are generated without symmetry, the terrain below them has one
        terrainSymmetry = terrainGenerator.getHeightmap().getSymmetrySettings();
        seed = this.random.nextLong();
        SkyStyle style = SkyGenerator.selectStyle(skies, skySeed());
        LightingSettings light = Atmosphere.adapt(advancedBiome.lightingSettings(), style);
        advancedBiome = new Biome(advancedBiome.name(), advancedBiome.terrainMaterials(),
                                  advancedBiome.propMaterials(), advancedBiome.decalMaterials(),
                                  Atmosphere.adapt(advancedBiome.waterSettings(), light, style), light);
        biome = advancedBiome;
        map.setBiome(advancedBiome);
        map.setTerrainShaderPath(SCMap.ADVANCED_SHADER_NAME);
    }

    private long skySeed() {
        return seed * 97 + 13;
    }

    @Override
    protected void setupTexturePipeline() {
        // Everything is derived from the final heightmap once the pipeline is done
    }

    private synchronized TerrainAnalysis analysis() {
        if (analysis == null) {
            FloatMask mask = heightmap.getFinalMask();
            int size = mask.getSize();
            float[] heights = new float[size * size];
            forEachRow(size, y -> {
                for (int x = 0; x < size; x++) {
                    heights[y * size + x] = mask.getPrimitive(x, y);
                }
            });
            symmetry = MapSymmetry.of(mask, terrainSymmetry);
            analysis = new TerrainAnalysis(heights, size - 1, seed, symmetry);
        }
        return analysis;
    }

    private synchronized MapSymmetry symmetry() {
        analysis();
        return symmetry;
    }

    private synchronized GroundCover cover() {
        if (cover == null) {
            cover = new GroundCover(analysis(), map, waterElevation(), seed);
        }
        return cover;
    }

    private synchronized float[][] coverage() {
        if (coverage == null) {
            coverage = calculateCoverage(analysis(), cover());
        }
        return coverage;
    }

    /**
     * Decides what is seen where. Every border between two materials follows one field that changes over many units, so
     * a place shows one material or fades between two, and the texture of the shader frays the border. Many layers at
     * once would only turn into mud.
     * <p>
     * Slopes, rubble, rock and shores tell players about the terrain, so they are the same on all sides of the map. The
     * two soils below them mean nothing and lie where they want.
     */
    private float[][] calculateCoverage(TerrainAnalysis terrain, GroundCover cover) {
        int size = terrain.vertices;
        float[][] result = new float[Layer.COUNT][size * size];
        ValueNoise noise = new ValueNoise(seed);
        MapSymmetry symmetry = symmetry();
        float waterLine = waterElevation();
        float[] shoreDistance = terrain.calculateWaterDistance(waterLine);
        // Slopes and hollows as a whole, not every bump
        float[] slope = terrain.slope.clone();
        terrain.blurInPlace(slope, 2);
        float[] rockNearby = terrain.cliff.clone();
        terrain.blurInPlace(rockNearby, 3);
        float[] cavity = terrain.cavity.clone();
        terrain.blurInPlace(cavity, 3);
        float[] litter = cover.litter.clone();
        terrain.blurInPlace(litter, 2);
        forEachRow(size, y -> {
            float[] share = new float[Layer.COUNT];
            for (int x = 0; x < size; x++) {
                int i = y * size + x;
                // Bends all borders the same way, which gives them bays and tongues
                float px = x + 26 * (noise.smooth(x / 38f + 11, y / 38f, 3) - 0.5f)
                           + 7 * (noise.fractal(x / 9f, y / 9f + 23, 2) - 0.5f);
                float py = y + 26 * (noise.smooth(x / 38f + 211, y / 38f, 3) - 0.5f)
                           + 7 * (noise.fractal(x / 9f + 90, y / 9f + 23, 2) - 0.5f);
                float broad = noise.smooth(px / 74 + 5, py / 74, 3) - 0.5f;
                float patches = noise.smooth(px / 21 + 50, py / 21, 3) - 0.5f;
                float medium = symmetry.noise(x, y, (sx, sy) -> bays(noise, sx, sy)) - 0.5f;
                float cliff = terrain.cliff[i];
                float passable = 1 - cliff;

                Arrays.fill(share, 0);
                share[Layer.GROUND.ordinal()] = 1;

                // Two soils: the second one lies in hollows, under trees and where armies and builders have been
                float soil = 1.5f * broad + 0.2f * patches + 0.25f * cavity[i] + 0.5f * (terrain.flow[i] - 0.12f)
                             + 0.45f * litter[i] + 0.22f * cover.wear[i] - 0.04f;
                lay(share, Layer.GROUND_ACCENT, smoothStep(-0.4f, 0.55f, soil));

                // Bare ground on slopes and around rock. Units can cross it, so it never gets as bare as rock
                float bare = Math.max(smoothStep(0.16f, 0.6f, slope[i] + 0.1f * medium),
                                      smoothStep(0.06f, 0.42f, rockNearby[i] + 0.12f * medium));
                lay(share, Layer.SLOPE, bare * (0.55f + 0.45f * cliff));

                // Rubble rests at the foot of rock, in fans and not as a ring
                float rubble = smoothStep(0.3f, 0.75f, terrain.rubble[i] + 0.5f * medium);
                rubble *= 1 - 0.85f * smoothStep(0.08f, 0.22f, terrain.slope[i]) * passable;
                // The same lively texture marks water runs and a few spots in the open, on wide areas it would be too much
                float run = smoothStep(0.3f, 0.5f, terrain.flow[i] + 0.2f * medium)
                            * smoothStep(0.04f, 0.15f, terrain.slope[i]);
                float spot = smoothStep(0.72f, 0.95f, symmetry.noise(
                        x, y, (sx, sy) -> noise.smooth(sx / 17 + 140, sy / 17 + 61, 3)));
                lay(share, Layer.RUBBLE, Math.max(0.9f * rubble, Math.max(0.7f * run, 0.55f * spot) * passable));

                // Rock wherever units cannot go. Between the steep walls of a mountain lies what fell off them
                float wall = smoothStep(0.6f, 1.15f, terrain.slope[i] + 0.3f * medium);
                lay(share, Layer.CLIFF, cliff * (0.7f + 0.3f * wall));
                lay(share, Layer.RUBBLE, 0.65f * cliff * smoothStep(0.2f, 0.38f, terrain.flow[i] + 0.12f * medium));
                lay(share, Layer.SLOPE, 0.5f * cliff * smoothStep(0.05f, 0.5f, -cavity[i] + 0.5f * medium));

                if (waterLine > 0) {
                    float above = terrain.heights[i] - waterLine;
                    // An even strip of sand that fades into the land
                    float width = 11 + 7 * smoothStep(0.3f, 0.7f, symmetry.noise(
                            x, y, (sx, sy) -> noise.smooth(sx / 48 + 9, sy / 48 + 77, 2)));
                    float beach = above < 0 ? 1 :
                            (1 - smoothStep(0.2f * width, 1.5f * width, shoreDistance[i] + 2 * medium))
                            * (1 - smoothStep(2, 4.5f, above + medium));
                    lay(share, Layer.BEACH, beach * (1 - cliff) * (1 - smoothStep(0.35f, 0.65f, slope[i])));
                    lay(share, Layer.SEABED, smoothStep(1.2f, 5.5f, 1.5f * medium - above));
                }

                // What is hardly there would only blur the rest. The soils count as one, otherwise their mix would change how much of the others is left
                float ground = share[Layer.GROUND.ordinal()] + share[Layer.GROUND_ACCENT.ordinal()];
                float total = 0;
                for (int layer = 0; layer < Layer.COUNT; layer++) {
                    share[layer] = Math.max(0, share[layer] - MIN_SHARE);
                    total += share[layer];
                }
                float soils = share[Layer.GROUND.ordinal()] + share[Layer.GROUND_ACCENT.ordinal()];
                float kept = Math.max(0, ground - MIN_SHARE);
                total += kept - soils;
                if (soils > 0) {
                    share[Layer.GROUND.ordinal()] *= kept / soils;
                    share[Layer.GROUND_ACCENT.ordinal()] *= kept / soils;
                } else {
                    share[Layer.GROUND.ordinal()] = kept;
                }
                for (int layer = 0; layer < Layer.COUNT; layer++) {
                    result[layer][i] = share[layer] / total;
                }
            }
        });
        return result;
    }

    /**
     * Noise whose shapes have bays and tongues instead of round borders
     */
    private static float bays(ValueNoise noise, float x, float y) {
        float px = x + 26 * (noise.smooth(x / 38 + 11, y / 38, 3) - 0.5f) + 7 * (noise.fractal(x / 9, y / 9 + 23, 2) - 0.5f);
        float py = y + 26 * (noise.smooth(x / 38 + 211, y / 38, 3) - 0.5f)
                   + 7 * (noise.fractal(x / 9 + 90, y / 9 + 23, 2) - 0.5f);
        return noise.smooth(px / 21 + 50, py / 21, 3);
    }

    private static void lay(float[] weight, Layer layer, float opacity) {
        for (int i = 0; i < weight.length; i++) {
            weight[i] *= 1 - opacity;
        }
        weight[layer.ordinal()] += opacity;
    }

    @Override
    public void setTextures() {
        DebugUtil.timedRun("com.faforever.neroxis.map.generator", "generateTextures", () -> {
            TerrainAnalysis terrain = analysis();
            float[][] layers = coverage();
            GroundCover ground = cover();
            setMasks(terrain, layers, HeightBlend.solve(layers, terrain.vertices, HEIGHT_TRANSITION));
            setTerrainTypes(terrain, layers);

            int mapSize = terrain.mapSize;
            int normalSize = mapSize * Math.max(1, Math.min(4, MAX_TEXTURE_SIZE / mapSize));
            float[] detailed = terrain.calculateDetailedHeights(normalSize, seed, waterElevation(), levelRelief());
            map.setMapNormalTexture(createNormalTexture(detailed, normalSize, mapSize));

            int textureSize = mapSize * Math.max(1, Math.min(2, MAX_TEXTURE_SIZE / mapSize));
            map.setMapInfoTexture(createInfoTexture(terrain, textureSize));
            map.setMapTintTexture(createTintTexture(terrain, ground, layers, detailed, normalSize, textureSize));
            setWaterShadows(terrain);
            setSky(terrain, layers);
        });
    }

    private void setSky(TerrainAnalysis terrain, float[][] layers) {
        List<String> colors = biome.terrainMaterials().previewColors();
        double[] shares = new double[Layer.COUNT];
        double land = 0;
        for (int i = 0; i < terrain.heights.length; i++) {
            if (terrain.heights[i] < waterElevation()) {
                continue;
            }
            land++;
            for (int layer = 0; layer < Layer.COUNT; layer++) {
                shares[layer] += layers[layer][i];
            }
        }
        Vector3 ground = new Vector3();
        for (int layer = 0; layer < Layer.COUNT; layer++) {
            int color = Integer.parseInt(colors.get(layer + 1), 16);
            ground = ground.add(new Vector3((color >> 16 & 0xff) / 255f, (color >> 8 & 0xff) / 255f,
                                            (color & 0xff) / 255f).multiply(
                    (float) (shares[layer] / Math.max(1, land))));
        }
        float waterShare = (float) (1 - land / terrain.heights.length);
        // The game only takes maps with a power of two as size, others get a border in the end
        int finalSize = Integer.highestOneBit(terrain.mapSize * 2 - 1);
        SkyBox sky = new SkyGenerator(finalSize, biome.lightingSettings(), skySeed()).generate(skies, ground,
                                                                                               waterShare);
        map.setSkyBox(sky);
        map.setSkyCube(Atmosphere.createReflection(sky, biome.lightingSettings(), skySeed()));
        map.setMinorVersion(SCMap.SKYBOX_MINOR_VERSION);
    }

    private float waterElevation() {
        return biome.waterSettings().waterPresent() ? biome.waterSettings().elevation() : -100;
    }

    private void setMasks(TerrainAnalysis terrain, float[][] coverage, float[][] weights) {
        int[] low = pixels(map.getTextureMasksLow());
        int[] high = pixels(map.getTextureMasksHigh());
        for (int i = 0; i < low.length; i++) {
            low[i] = pack(weights[0][i], weights[1][i], weights[2][i], weights[3][i]);
            // The last channel varies the roughness around 0.5. Wet ground is smoother
            float wet = Math.max(coverage[Layer.BEACH.ordinal()][i], terrain.flow[i] - 0.3f);
            high[i] = pack(weights[4][i], weights[5][i], weights[6][i], 0.52f - 0.12f * clamp(wet));
        }
    }

    private void setTerrainTypes(TerrainAnalysis terrain, float[][] layers) {
        List<Integer> types = biome.terrainMaterials().terrainTypes();
        BufferedImage image = map.getTerrainType();
        WaterSettings water = biome.waterSettings();
        float depth = water.elevation() - water.elevationAbyss();
        for (int y = 0; y < terrain.mapSize; y++) {
            for (int x = 0; x < terrain.mapSize; x++) {
                int i = y * terrain.vertices + x;
                int strongest = 0;
                for (int layer = 1; layer < Layer.COUNT; layer++) {
                    if (layers[layer][i] > layers[strongest][i]) {
                        strongest = layer;
                    }
                }
                float below = waterElevation() - terrain.heights[i];
                if (below > 0) {
                    strongest = below > depth / 3 ? Layer.COUNT : Layer.SEABED.ordinal();
                } else if (strongest == Layer.SEABED.ordinal()) {
                    strongest = Layer.BEACH.ordinal();
                }
                image.getRaster().setSample(x, y, 0, types.get(strongest));
            }
        }
    }

    private BufferedImage createNormalTexture(float[] heights, int size, int mapSize) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = pixels(image);
        float perUnit = (float) size / mapSize;
        forEachRow(size, y -> {
            int up = Math.max(0, y - 1);
            int down = Math.min(size - 1, y + 1);
            for (int x = 0; x < size; x++) {
                int left = Math.max(0, x - 1);
                int right = Math.min(size - 1, x + 1);
                float dx = (heights[y * size + right] - heights[y * size + left]) * perUnit / (right - left) * RELIEF;
                float dy = (heights[down * size + x] - heights[up * size + x]) * perUnit / (down - up) * RELIEF;
                float length = (float) StrictMath.sqrt(dx * dx + dy * dy + 1);
                float normalX = -dx / length * 0.5f + 0.5f;
                float normalY = -dy / length * 0.5f + 0.5f;
                pixels[y * size + x] = pack(normalY, normalY, normalY, normalX);
            }
        });
        return image;
    }

    /**
     * Water depth, ambient occlusion and the shadows that the terrain casts on itself. The game itself only draws
     * shadows of units and props.
     */
    private BufferedImage createInfoTexture(TerrainAnalysis terrain, int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = pixels(image);
        WaterSettings water = biome.waterSettings();
        float waterLine = waterElevation();
        float depthRange = water.elevation() - water.elevationAbyss();
        float[] sunlight = terrain.calculateSunlight(size, biome.lightingSettings().sunDirection(), 0);
        float toUnits = (float) terrain.mapSize / size;
        forEachRow(size, y -> {
            for (int x = 0; x < size; x++) {
                float mapX = (x + 0.5f) * toUnits;
                float mapY = (y + 0.5f) * toUnits;
                float below = waterLine - terrain.sample(terrain.heights, mapX, mapY);
                float sky = terrain.sample(terrain.skyVisibility, mapX, mapY);
                // Under water the shadow on the surface takes over
                float sun = sunlight[y * size + x];
                sun += (1 - sun) * smoothStep(0, 2.5f, below);
                // Dark places have to stay readable, units fight there
                sun = MIN_SUNLIGHT + (1 - MIN_SUNLIGHT) * sun;
                float occlusion = MIN_SKYLIGHT + (1 - MIN_SKYLIGHT) * clamp(sky * sky * 1.02f);
                pixels[y * size + x] = pack(clamp(below / depthRange), occlusion, occlusion, sun);
            }
        });
        return image;
    }

    /**
     * Colors the strata per place, 0.5 leaves them as they are. Breaks up the tiling and makes the shape of the terrain
     * readable from far away: worn edges are brighter, hollows and water runs darker, rock shows its layers.
     */
    private BufferedImage createTintTexture(TerrainAnalysis terrain, GroundCover ground, float[][] layers, float[] detailed,
                                            int detailedSize, int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = pixels(image);
        ValueNoise noise = new ValueNoise(seed * 17 + 3);
        MapSymmetry symmetry = symmetry();
        float toUnits = (float) terrain.mapSize / size;
        // Not a whole number for every map size, 640 units have 1920 and 1280 pixels
        float toDetailed = (float) detailedSize / size;
        forEachRow(size, y -> {
            for (int x = 0; x < size; x++) {
                float mapX = (x + 0.5f) * toUnits;
                float mapY = (y + 0.5f) * toUnits;
                float broad = noise.smooth(mapX / 85, mapY / 85, 3) - 0.5f;
                float patches = noise.smooth(mapX / 24 + 31, mapY / 24, 3) - 0.5f;
                float hue = noise.smooth(mapX / 60 + 91, mapY / 60 + 17, 2) - 0.5f;
                // Only level ground varies freely
                float shaped = clamp(1 - terrain.sample(layers[Layer.GROUND.ordinal()], mapX, mapY)
                                     - terrain.sample(layers[Layer.GROUND_ACCENT.ordinal()], mapX, mapY));
                if (shaped > 0) {
                    broad += shaped * (symmetry.noise(mapX, mapY, (sx, sy) -> noise.smooth(sx / 85, sy / 85, 3))
                                       - 0.5f - broad);
                    patches += shaped * (symmetry.noise(mapX, mapY, (sx, sy) -> noise.smooth(sx / 24 + 31, sy / 24, 3))
                                         - 0.5f - patches);
                    hue += shaped * (symmetry.noise(mapX, mapY,
                                                    (sx, sy) -> noise.smooth(sx / 60 + 91, sy / 60 + 17, 2))
                                     - 0.5f - hue);
                }

                float height = terrain.sample(terrain.heights, mapX, mapY);
                float cavity = terrain.sample(terrain.cavity, mapX, mapY);
                float flow = terrain.sample(terrain.flow, mapX, mapY);
                float slope = terrain.sample(terrain.slope, mapX, mapY);
                float cliff = terrain.sample(layers[Layer.CLIFF.ordinal()], mapX, mapY);
                float beach = terrain.sample(layers[Layer.BEACH.ordinal()], mapX, mapY);
                // What the eroded surface adds to the heightmap: furrows collect dirt, ribs are worn bare
                int center = Math.min(detailedSize - 1, (int) ((y + 0.5f) * toDetailed)) * detailedSize
                             + Math.min(detailedSize - 1, (int) ((x + 0.5f) * toDetailed));
                float furrow = Math.min(1, Math.max(-1, detailed[center] - height));

                float brightness = 1.02f + 0.2f * broad + 0.1f * patches;
                brightness *= 1 - 0.22f * cavity;
                brightness *= 1 - 0.16f * smoothStep(0.2f, 0.5f, flow) * (1 - beach);
                brightness *= 1 + 0.2f * furrow * smoothStep(0.15f, 0.6f, slope);
                float band = noise.at(height * 0.75f + 2.5f * broad, 3.5f) - 0.5f;
                brightness *= 1 + 0.2f * band * cliff;
                // Edges of rock catch the light
                brightness *= 1 + 0.2f * Math.max(0, -cavity) * cliff;
                float dry = terrain.sample(ground.dryness, mapX, mapY) - 0.5f;
                float open = 1 - Math.max(cliff, beach);
                // Compacted ground is dusty and bright
                float trodden = smoothStep(0.15f, 0.7f, terrain.sample(ground.wear, mapX, mapY) + 0.4f * patches) * open;
                brightness *= 1 + 0.08f * trodden;
                brightness *= 1 + 0.08f * Math.max(0, dry) * open;
                brightness *= 1 - 0.08f * terrain.sample(ground.litter, mapX, mapY) * open;
                // The wet line along the shore
                brightness *= 1 - 0.12f * beach * (1 - smoothStep(0, 0.5f, Math.abs(height - waterElevation())));

                float warmth = 0.12f * hue + 0.08f * dry * open + 0.05f * band * cliff;
                pixels[y * size + x] = pack(0.5f * brightness * (1 + warmth),
                                            0.5f * brightness * (1 + 0.2f * warmth),
                                            0.5f * brightness * (1 - warmth), 1);
            }
        });
        return image;
    }

    private void setWaterShadows(TerrainAnalysis terrain) {
        if (!biome.waterSettings().waterPresent()) {
            return;
        }
        int size = terrain.mapSize / 2;
        float[] sunlight = terrain.calculateSunlight(size, biome.lightingSettings().sunDirection(), waterElevation());
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                map.getWaterShadowMap().getRaster().setSample(x, y, 0, Math.round(sunlight[y * size + x] * 255));
            }
        }
    }

    @Override
    public void placeDecals() {
        DebugUtil.timedRun("com.faforever.neroxis.map.generator", "placeDecals", () -> {
            // Relief and colors are part of the map wide textures, only the shore needs something on top
            if (biome.waterSettings().waterPresent()) {
                new WavePlacer(map, analysis(), waterElevation(), seed * 59 + 3).place();
            }
        });
    }

    @Override
    public void setCompressedDecals() {
        // Normals and shadows are part of the map wide textures
    }

    @Override
    public void generatePreview() {
        DebugUtil.timedRun("com.faforever.neroxis.map.generator", "generatePreview", () -> {
            TerrainAnalysis terrain = analysis();
            float[][] layers = coverage();
            SymmetrySettings none = new SymmetrySettings(Symmetry.NONE);
            int size = PreviewGenerator.PREVIEW_SIZE;
            float toUnits = (float) terrain.mapSize / size;
            FloatMask[] opacities = new FloatMask[8];
            for (int layer = 0; layer < opacities.length; layer++) {
                int current = layer;
                // The preview paints one layer over the other, so weights have to become opacities
                opacities[layer] = new FloatMask(size, null, none).set((x, y) -> {
                    if (current >= Layer.COUNT) {
                        return 0f;
                    }
                    float below = 0;
                    float own = 0;
                    for (int i = 0; i <= current; i++) {
                        own = terrain.sample(layers[i], (x + 0.5f) * toUnits, (y + 0.5f) * toUnits);
                        below += own;
                    }
                    return below > 0 ? own / below : 0f;
                });
            }
            Vector4Mask low = new Vector4Mask(size, null, none).setComponents(opacities[0], opacities[1],
                                                                              opacities[2], opacities[3]);
            Vector4Mask high = new Vector4Mask(size, null, none).setComponents(opacities[4], opacities[5],
                                                                               opacities[6], opacities[7]);
            FloatMask heights = heightmap.getFinalMask().copy().resample(size);
            FloatMask light = heightmap.getFinalMask()
                                       .copy()
                                       .copyAsNormalMask(8f)
                                       .resample(size)
                                       .copyAsDotProduct(biome.lightingSettings().sunDirection())
                                       .clampMin(0f);
            try {
                PreviewGenerator.generatePreview(heights, light, map, low, high);
            } catch (IOException e) {
                e.printStackTrace();
            }
        });
    }

    private static int[] pixels(BufferedImage image) {
        return ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
    }

    private static int pack(float red, float green, float blue, float alpha) {
        return toByte(alpha) << 24 | toByte(red) << 16 | toByte(green) << 8 | toByte(blue);
    }

    private static int toByte(float value) {
        return (int) (clamp(value) * 255 + 0.5f);
    }

    /**
     * Every bump casts a long gradient when the sun is low, the same ground would look restless
     */
    private float levelRelief() {
        Vector3 sun = biome.lightingSettings().sunDirection();
        float rise = sun.y() / Math.max(0.01f, (float) StrictMath.sqrt(sun.x() * sun.x() + sun.z() * sun.z()));
        return Math.clamp(rise / LOW_SUN, 0.3f, 1f);
    }
}
