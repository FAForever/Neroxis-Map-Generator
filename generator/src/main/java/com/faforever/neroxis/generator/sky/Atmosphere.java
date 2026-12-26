package com.faforever.neroxis.generator.sky;

import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.map.SkyBox;
import com.faforever.neroxis.util.serial.biome.LightingSettings;
import com.faforever.neroxis.util.serial.biome.SkyStyles.SkyStyle;
import com.faforever.neroxis.util.serial.biome.WaterSettings;
import com.faforever.neroxis.util.vector.Vector3;

/**
 * Fits the light and the water of a biome to the sky above it
 */
public final class Atmosphere {
    private static final int REFLECTION_SIZE = 256;
    /**
     * Share of the light on level ground that comes from the sky, below a clear and an overcast one. Only the sun shows
     * the relief of the terrain and its textures, hand made maps for these shaders have about the same shares
     */
    private static final float CLEAR_SKYLIGHT = 0.36f;
    private static final float OVERCAST_SKYLIGHT = 0.46f;

    private Atmosphere() {
    }

    /**
     * Splits the light between sun and sky, clouds leave less to the sun, and both take on some color. Level ground
     * stays exactly as bright as the biome wants it.
     */
    public static LightingSettings adapt(LightingSettings light, SkyStyle style) {
        float overcast = Math.max(0, Math.min(1, (style.clouds() - 1.6f) / 3));
        float facing = Math.max(0.05f, light.sunDirection().y() / light.sunDirection().getMagnitude());
        float before = brightness(light.sunColor()) * facing + brightness(light.sunAmbience());

        float skylight = CLEAR_SKYLIGHT + (OVERCAST_SKYLIGHT - CLEAR_SKYLIGHT) * overcast;
        float sunBrightness = Math.max(0.01f, brightness(light.sunColor()) * facing);
        float skyBrightness = Math.max(0.01f, brightness(light.sunAmbience()));
        // Some biomes have a blue sun and yellow shadows. Together they are neutral, but a strong sun turns rock blue
        Vector3 level = light.sunColor().multiply(facing).add(light.sunAmbience());
        float blueSun = light.sunColor().z() / Math.max(0.01f, brightness(light.sunColor()))
                        - light.sunAmbience().z() / skyBrightness;
        float neutral = Math.max(0, Math.min(0.85f, 1.5f * blueSun));
        Vector3 sunColor = moveHue(light.sunColor(), level, neutral);
        Vector3 skyColor = moveHue(light.sunAmbience(), level, neutral);
        Vector3 sun = tint(sunColor.multiply((1 - skylight) * before / sunBrightness), style.horizon(), 0.06f);
        Vector3 ambience = tint(skyColor.multiply(skylight * before / skyBrightness), style.zenith(), 0.04f);
        float exposure = before / Math.max(0.01f, brightness(sun) * facing + brightness(ambience));
        Vector3 fog = light.fogColor().multiply(0.4f).add(style.horizon().multiply(0.6f));
        return new LightingSettings(light.lightingMultiplier(), light.sunDirection(), ambience.multiply(exposure),
                                    sun.multiply(exposure), light.shadowFillColor(), light.specularColor(),
                                    light.bloom(), fog, light.fogStart(), light.fogEnd());
    }

    /**
     * The water reflects the sky of the map and the sun where it really stands
     */
    public static WaterSettings adapt(WaterSettings water, LightingSettings light, SkyStyle style) {
        Vector3 deep = style.zenith().multiply(0.8f).add(style.horizon().multiply(0.2f));
        Vector3 surface = water.surfaceColor().multiply(0.45f).add(deep.multiply(0.55f));
        return new WaterSettings(water.waterPresent(), water.elevation(), water.elevationDeep(),
                                 water.elevationAbyss(), surface, water.colorLerp(), water.refractionScale(),
                                 water.fresnelBias(), water.fresnelPower(), water.unitReflection(), 1,
                                 100, water.sunStrength(), light.sunDirection(),
                                 light.sunColor().multiply(light.lightingMultiplier()), water.sunReflection(),
                                 water.sunGlow(), SCMap.MAP_ENV_PREFIX + "layers/" + SCMap.SKY_CUBE_DDS,
                                 water.texPathWaterRamp(), water.waveTextures());
    }

    /**
     * Pictures of the sky for the six sides of a cube, mirrored at the horizon like those of the game
     */
    public static int[][] createReflection(SkyBox sky, LightingSettings light, long seed) {
        int[][] faces = new int[6][REFLECTION_SIZE * REFLECTION_SIZE];
        double radius = sky.getScale() / StrictMath.cos(sky.getSubHeight());
        double center = sky.getHorizonHeight() - radius * StrictMath.sin(sky.getSubHeight());
        Vector3 sun = light.sunDirection().multiply(1 / light.sunDirection().getMagnitude());
        float glow = Math.max(0, 0.8f - sun.y());
        int cloudSeed = (int) (seed ^ (seed >>> 32));
        for (int face = 0; face < 6; face++) {
            for (int row = 0; row < REFLECTION_SIZE; row++) {
                for (int column = 0; column < REFLECTION_SIZE; column++) {
                    float u = 2 * (column + 0.5f) / REFLECTION_SIZE - 1;
                    float v = 2 * (row + 0.5f) / REFLECTION_SIZE - 1;
                    Vector3 direction = switch (face) {
                        case 0 -> new Vector3(1, -v, -u);
                        case 1 -> new Vector3(-1, -v, u);
                        case 2 -> new Vector3(u, 1, v);
                        case 3 -> new Vector3(u, -1, -v);
                        case 4 -> new Vector3(u, -v, 1);
                        default -> new Vector3(-u, -v, -1);
                    };
                    direction = direction.multiply(1 / direction.getMagnitude());
                    float up = Math.abs(direction.y());
                    // Where a view from the ground in the middle of the map meets the dome
                    double b = -up * center;
                    double distance = -b + StrictMath.sqrt(Math.max(0, b * b - center * center + radius * radius));
                    double height = (up * distance - sky.getHorizonHeight()) / sky.getZenithHeight();
                    float toZenith = (float) Math.max(0, Math.min(1, height));
                    toZenith = 1 - (1 - toZenith) * (1 - toZenith);
                    Vector3 color = sky.getHorizonColor().multiply(1 - toZenith)
                                       .add(sky.getZenithColor().multiply(toZenith));

                    float towardsSun = Math.max(0, direction.x() * sun.x() + up * sun.y() + direction.z() * sun.z());
                    float halo = glow * (float) StrictMath.pow(towardsSun, 12);
                    color = color.add(light.sunColor().multiply(0.35f * halo));

                    float cloudX = direction.x() / (up + 0.25f) * 2.2f;
                    float cloudY = direction.z() / (up + 0.25f) * 2.2f;
                    float cover = (cloud(cloudX, cloudY, cloudSeed) - 0.62f + 0.05f * sky.getCirrusMultiplier()) * 2.2f;
                    cover = Math.max(0, Math.min(0.8f, cover));
                    color = color.multiply(1 - cover).add(sky.getCirrusColor().multiply(cover));
                    faces[face][row * REFLECTION_SIZE + column] = 0xff000000 | toByte(color.x()) << 16
                                                                  | toByte(color.y()) << 8 | toByte(color.z());
                }
            }
        }
        return faces;
    }

    private static float cloud(float x, float y, int seed) {
        float sum = 0;
        float amplitude = 0.5f;
        for (int octave = 0; octave < 5; octave++) {
            sum += amplitude * noise(x, y, seed + octave);
            amplitude *= 0.5f;
            float turned = 1.6f * x - 1.2f * y;
            y = 1.2f * x + 1.6f * y;
            x = turned;
        }
        return sum / 0.96875f;
    }

    private static float noise(float x, float y, int seed) {
        int x0 = (int) StrictMath.floor(x);
        int y0 = (int) StrictMath.floor(y);
        float fx = x - x0;
        float fy = y - y0;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        return (value(x0, y0, seed) * (1 - fx) + value(x0 + 1, y0, seed) * fx) * (1 - fy)
               + (value(x0, y0 + 1, seed) * (1 - fx) + value(x0 + 1, y0 + 1, seed) * fx) * fy;
    }

    private static float value(int x, int y, int seed) {
        int hash = seed ^ (x * 0x27d4eb2d) ^ (y * 0x165667b1);
        hash = (hash ^ (hash >>> 15)) * 0x85ebca6b;
        hash = (hash ^ (hash >>> 13)) * 0xc2b2ae35;
        return ((hash ^ (hash >>> 16)) >>> 8) / (float) (1 << 24);
    }

    /**
     * Moves the hue towards another color without changing the brightness
     */
    private static Vector3 tint(Vector3 color, Vector3 towards, float amount) {
        Vector3 hue = towards.multiply(1 / Math.max(0.01f, brightness(towards)));
        Vector3 tinted = color.multiply(hue.multiply(amount).add(1 - amount));
        return tinted.multiply(brightness(color) / Math.max(0.001f, brightness(tinted)));
    }

    /**
     * Mixes the hue with that of another color, the brightness stays
     */
    private static Vector3 moveHue(Vector3 color, Vector3 towards, float amount) {
        if (amount <= 0) {
            return color;
        }
        return color.multiply(1 - amount)
                    .add(towards.multiply(amount * brightness(color) / Math.max(0.01f, brightness(towards))));
    }

    private static int toByte(float value) {
        return Math.round(Math.max(0, Math.min(1, value)) * 255);
    }

    private static float brightness(Vector3 color) {
        return 0.3f * color.x() + 0.59f * color.y() + 0.11f * color.z();
    }
}
