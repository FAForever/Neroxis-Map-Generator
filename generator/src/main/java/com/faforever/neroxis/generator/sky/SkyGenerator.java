package com.faforever.neroxis.generator.sky;

import com.faforever.neroxis.map.SkyBox;
import com.faforever.neroxis.util.serial.biome.LightingSettings;
import com.faforever.neroxis.util.serial.biome.SkyStyles.Body;
import com.faforever.neroxis.util.serial.biome.SkyStyles.BodyKind;
import com.faforever.neroxis.util.serial.biome.SkyStyles.SkyStyle;
import com.faforever.neroxis.util.vector.Vector2;
import com.faforever.neroxis.util.vector.Vector3;
import com.faforever.neroxis.util.vector.Vector4;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Builds a sky that belongs to the map below it. The biome offers a few skies, the seed picks and varies one, and the
 * terrain finishes it: the air near the horizon takes on the color of the lit ground, open water brings clouds and
 * clears the dust, and moons and planets turn their bright side to the sun that lights the map.
 */
public final class SkyGenerator {
    private static final String TEXTURES = "/textures/environment/";
    /**
     * Angle at which the dome starts. Lower than the default of the game, so the dome gets higher and the camera does
     * not leave it as early
     */
    private static final float DOME_START = 1.1f;
    /**
     * The game does not draw anything farther away than 15000
     */
    private static final float DISTANCE = 11000;
    private static final float DEGREE = (float) (StrictMath.PI / 180);

    private final int mapSize;
    private final LightingSettings light;
    private final Random random;

    /**
     * @param mapSize size of the finished map including padding, the sky is centered on it
     */
    public SkyGenerator(int mapSize, LightingSettings light, long seed) {
        this.mapSize = mapSize;
        this.light = light;
        this.random = new Random(seed);
    }

    /**
     * The sky that {@link #generate} builds for the same seed
     */
    public static SkyStyle selectStyle(List<SkyStyle> styles, long seed) {
        return styles.get(new Random(seed).nextInt(styles.size()));
    }

    /**
     * @param groundColor average color of the land without light
     * @param waterShare  part of the map that is under water
     */
    public SkyBox generate(List<SkyStyle> styles, Vector3 groundColor, float waterShare) {
        SkyStyle style = styles.get(random.nextInt(styles.size()));
        SkyBox sky = new SkyBox();
        setDome(sky, style, waterShare);
        setColors(sky, style, groundColor, waterShare);
        setClouds(sky, style, waterShare);
        setBodies(sky, style);
        return sky;
    }

    private void setDome(SkyBox sky, SkyStyle style, float waterShare) {
        float radius = mapSize * 2.288f;
        float domeHeight = radius / (float) StrictMath.cos(DOME_START) * (1 - (float) StrictMath.sin(DOME_START));
        sky.setPosition(new Vector3(mapSize / 2f, 0, mapSize / 2f));
        sky.setScale(radius);
        sky.setSubHeight(DOME_START);
        sky.setSubDivAx(48);
        sky.setSubDivHeight(24);
        sky.setHorizonHeight(-0.16f * mapSize);
        sky.setZenithHeight(domeHeight * 0.95f * style.haze() * vary(0.1f) * (1 + 0.15f * waterShare));
    }

    private void setColors(SkyBox sky, SkyStyle style, Vector3 groundColor, float waterShare) {
        // What the ground looks like in the light of this map, at the brightness of the horizon
        Vector3 lit = groundColor.multiply(light.sunColor().multiply(0.7f).add(light.sunAmbience()));
        Vector3 dust = lit.multiply(brightness(style.horizon()) / Math.max(0.01f, brightness(lit)));
        float amount = style.dust() * (1 - 0.6f * waterShare);
        float warmth = random.nextFloat() * 0.1f - 0.05f;
        float exposure = vary(0.06f);
        Vector3 tint = new Vector3(1 + warmth, 1, 1 - warmth).multiply(exposure);
        sky.setHorizonColor(limit(mix(style.horizon(), dust, amount).multiply(tint)));
        sky.setZenithColor(limit(mix(style.zenith(), dust.multiply(brightness(style.zenith())
                                                                   / Math.max(0.01f, brightness(dust))),
                                     amount * 0.3f).multiply(tint)));
    }

    /**
     * The game multiplies four samples of one texture. They drift with one wind, but at different speeds and slightly
     * different directions, so the clouds change shape while they move.
     */
    private void setClouds(SkyBox sky, SkyStyle style, float waterShare) {
        float wind = random.nextFloat() * 360 * DEGREE;
        float scale = 512f / mapSize * vary(0.15f);
        float speed = vary(0.3f);
        sky.setCirrusTexture(TEXTURES + "cirrus000.dds");
        sky.setCirrusMultiplier(style.clouds() * vary(0.15f) * (0.85f + 0.5f * waterShare));
        sky.setCirrusColor(style.cloudColor());
        sky.setCirrusLayers(new SkyBox.Cirrus[]{
                cirrus(0.0002f, 0.0002f, 3.5f, wind, scale, speed),
                cirrus(0.0009f, 0.0026f, 1.4f, wind + 25 * DEGREE, scale, speed),
                cirrus(0.0007f, 0.0011f, 0.5f, wind - 20 * DEGREE, scale, speed),
                cirrus(0.0030f, 0.0052f, 0.6f, wind + 8 * DEGREE, scale, speed)});
    }

    private static SkyBox.Cirrus cirrus(float frequencyX, float frequencyY, float speed, float direction, float scale,
                                        float speedScale) {
        SkyBox.Cirrus cirrus = new SkyBox.Cirrus();
        cirrus.setFrequency(new Vector2(frequencyX * scale, frequencyY * scale));
        cirrus.setSpeed(speed * speedScale);
        cirrus.setDirection(new Vector2((float) StrictMath.cos(direction), (float) StrictMath.sin(direction)));
        return cirrus;
    }

    private void setBodies(SkyBox sky, SkyStyle style) {
        boolean warmStars = style.bodies().stream().anyMatch(body -> body.kind() == BodyKind.SUN);
        boolean moon = style.bodies().stream().anyMatch(body -> isMoon(body.kind()));
        String texture = moon ? "001" : warmStars ? "004" : "003";
        sky.setAlbedo(TEXTURES + "Decal_test_Albedo" + texture + ".dds");
        sky.setGlow(TEXTURES + "Decal_test_Glow" + texture + ".dds");
        sky.setDecalGlowMultiplier(moon ? 0 : 0.1f);

        Vector3 sun = light.sunDirection();
        float sunAzimuth = (float) StrictMath.atan2(sun.z(), sun.x());
        float sunElevation = (float) StrictMath.asin(Math.min(1, sun.y() / sun.getMagnitude()));
        List<SkyBox.Planet> planets = new ArrayList<>();
        if (!moon) {
            addStars(planets, style.stars());
        }
        for (Body body : style.bodies()) {
            if (body.kind() == BodyKind.SUN) {
                planets.add(planet(body, sunAzimuth, sunElevation, 0));
                continue;
            }
            // Away from the sun, where a body shows more of its lit side
            float azimuth = sunAzimuth + (random.nextBoolean() ? 1 : -1) * (75 + 60 * random.nextFloat()) * DEGREE;
            float elevation = body.elevation() * vary(0.2f) * DEGREE;
            planets.add(planet(body, azimuth, elevation,
                               angleTowards(sun, azimuth, elevation) - litAngle(body.kind())));
        }
        sky.setPlanets(planets.toArray(SkyBox.Planet[]::new));
    }

    private void addStars(List<SkyBox.Planet> planets, int count) {
        for (int i = 0; i < count; i++) {
            // Most of the time the camera only sees the lower part of the sky
            float height = random.nextFloat();
            float elevation = (3 + 62 * height * height) * DEGREE;
            float azimuth = random.nextFloat() * 360 * DEGREE;
            float size = random.nextFloat();
            boolean cluster = i % 6 == 0;
            float degrees = cluster ? 4 + 5 * size : 0.12f + 0.3f * size * size * size;
            planets.add(planet(cluster ? uv(0, 0) : uv(1, 0), degrees, azimuth, elevation,
                               random.nextFloat() * 360 * DEGREE));
        }
    }

    private SkyBox.Planet planet(Body body, float azimuth, float elevation, float rotation) {
        Vector4 uv = switch (body.kind()) {
            case GREY_MOON -> new Vector4(0.75f, 0, 0.25f, 0.25f);
            case PALE_MOON -> new Vector4(0.25f, 0.5f, 0.25f, 0.25f);
            case BLUE_PLANET -> uv(0, 1);
            case ORANGE_PLANET -> uv(1, 1);
            case SUN -> uv(1, 0);
        };
        return planet(uv, body.degrees() * vary(0.15f), azimuth, elevation, rotation);
    }

    private SkyBox.Planet planet(Vector4 uv, float degrees, float azimuth, float elevation, float rotation) {
        SkyBox.Planet planet = new SkyBox.Planet();
        planet.setPosition(direction(azimuth, elevation).multiply(DISTANCE)
                                                        .add(new Vector3(mapSize / 2f, 0, mapSize / 2f)));
        // The scale is measured from the center to the edge
        float scale = DISTANCE * (float) StrictMath.tan(degrees * DEGREE / 2);
        planet.setScale(new Vector2(scale, scale));
        planet.setRotation(rotation);
        planet.setUv(uv);
        return planet;
    }

    /**
     * Quarter of a texture, counted from the bottom left
     */
    private static Vector4 uv(int column, int row) {
        return new Vector4(column * 0.5f, row * 0.5f, 0.5f, 0.5f);
    }

    private static boolean isMoon(BodyKind kind) {
        return kind == BodyKind.PALE_MOON || kind == BodyKind.GREY_MOON;
    }

    /**
     * Where the light comes from in the picture of a body, counterclockwise from the right
     */
    private static float litAngle(BodyKind kind) {
        return (isMoon(kind) ? 60 : 145) * DEGREE;
    }

    private static Vector3 direction(float azimuth, float elevation) {
        float flat = (float) StrictMath.cos(elevation);
        return new Vector3(flat * (float) StrictMath.cos(azimuth), (float) StrictMath.sin(elevation),
                           flat * (float) StrictMath.sin(azimuth));
    }

    /**
     * Direction of the sun as it appears when looking at a point in the sky, counterclockwise from the right
     */
    private static float angleTowards(Vector3 sun, float azimuth, float elevation) {
        float rightX = -(float) StrictMath.sin(azimuth);
        float rightZ = (float) StrictMath.cos(azimuth);
        float sine = (float) StrictMath.sin(elevation);
        float right = sun.x() * rightX + sun.z() * rightZ;
        float up = sun.y() * (float) StrictMath.cos(elevation)
                   - sine * (sun.x() * (float) StrictMath.cos(azimuth) + sun.z() * (float) StrictMath.sin(azimuth));
        return (float) StrictMath.atan2(up, right);
    }

    private float vary(float amount) {
        return 1 + amount * (2 * random.nextFloat() - 1);
    }

    private static Vector3 mix(Vector3 a, Vector3 b, float amount) {
        return a.multiply(1 - amount).add(b.multiply(amount));
    }

    private static Vector3 limit(Vector3 color) {
        return new Vector3(Math.min(1, color.x()), Math.min(1, color.y()), Math.min(1, color.z()));
    }

    private static float brightness(Vector3 color) {
        return 0.3f * color.x() + 0.59f * color.y() + 0.11f * color.z();
    }
}
