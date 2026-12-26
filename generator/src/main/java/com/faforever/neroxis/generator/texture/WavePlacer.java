package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.map.SCMap;
import com.faforever.neroxis.map.WaveGenerator;
import com.faforever.neroxis.util.vector.Vector3;

import java.util.Random;

/**
 * Puts foam along the shore and waves in front of it
 */
final class WavePlacer {
    private static final String SHORELINE = "/env/common/decals/shoreline/";
    private static final float HALF_PI = (float) (StrictMath.PI / 2);

    private final SCMap map;
    private final TerrainAnalysis terrain;
    private final float waterElevation;
    private final Random random;

    WavePlacer(SCMap map, TerrainAnalysis terrain, float waterElevation, long seed) {
        this.map = map;
        this.terrain = terrain;
        this.waterElevation = waterElevation;
        this.random = new Random(seed);
    }

    /**
     * Foam that sits on the shoreline and waves that roll towards it, with the values the maps of the game use
     */
    void place() {
        float[] smooth = terrain.heights.clone();
        terrain.blurInPlace(smooth, 2);
        int step = terrain.mapSize > 1024 ? 6 : 4;
        for (int y = step; y < terrain.mapSize - step; y += step) {
            for (int x = step; x < terrain.mapSize - step; x += step) {
                float px = x + step * (random.nextFloat() - 0.5f);
                float py = y + step * (random.nextFloat() - 0.5f);
                float slopeX = terrain.sample(smooth, px + 1, py) - terrain.sample(smooth, px - 1, py);
                float slopeY = terrain.sample(smooth, px, py + 1) - terrain.sample(smooth, px, py - 1);
                float slope = (float) StrictMath.sqrt(slopeX * slopeX + slopeY * slopeY) / 2;
                float depth = waterElevation - terrain.sample(terrain.heights, px, py);
                if (slope < 0.05f || Math.abs(depth) > slope * step * 0.75f) {
                    continue;
                }
                slopeX /= 2 * slope;
                slopeY /= 2 * slope;
                // On steep shores a small step already ends far up on land
                for (int i = 0; i < 4; i++) {
                    float correction = Math.max(-1, Math.min(1, depth / Math.max(0.15f, slope))) * 0.7f;
                    px += slopeX * correction;
                    py += slopeY * correction;
                    depth = waterElevation - terrain.sample(terrain.heights, px, py);
                }
                if (Math.abs(depth) > 0.4f) {
                    continue;
                }
                addWave("turbulance02_albedo.dds", px, py, slopeX, slopeY, -0.007f, 30, 70, 4.5f, 5.5f, 1.2f);
                float out = (1.1f - depth) / slope;
                float waveX = px - slopeX * out;
                float waveY = py - slopeY * out;
                float waveDepth = waterElevation - terrain.sample(terrain.heights, waveX, waveY);
                // Waves need some open water to come from
                if (waveDepth > 0.6f && waveDepth < 2.5f && random.nextInt(3) > 0
                    && terrain.sample(terrain.heights, waveX - slopeX * 9, waveY - slopeY * 9)
                       < waterElevation - 1.2f) {
                    addWave("turbulance03_albedo.dds", waveX, waveY, slopeX, slopeY, 0.02f, 110, 150, 8, 12, 4.8f);
                }
            }
        }
    }

    private void addWave(String picture, float x, float y, float uphillX, float uphillY, float speed, float lifeFirst,
                         float lifeSecond, float periodFirst, float periodSecond, float size) {
        if (x < 1 || y < 1 || x > terrain.mapSize - 1 || y > terrain.mapSize - 1) {
            return;
        }
        float rotation = HALF_PI - (float) StrictMath.atan2(uphillY, uphillX);
        WaveGenerator wave = new WaveGenerator(SHORELINE + picture, SHORELINE + "waveramptest.dds",
                                               new Vector3(x, waterElevation, y), rotation,
                                               new Vector3(uphillX * speed, 0, uphillY * speed));
        wave.setLifeTimeFirst(lifeFirst);
        wave.setLifeTimeSecond(lifeSecond);
        wave.setPeriodFirst(periodFirst);
        wave.setPeriodSecond(periodSecond);
        wave.setScaleFirst(0.3f + random.nextFloat() * 0.8f);
        wave.setScaleSecond(size * (0.9f + random.nextFloat() * 0.5f));
        wave.setFrameCount(1);
        wave.setFrameRateFirst(1);
        wave.setFrameRateSecond(0);
        wave.setStripCount(1);
        map.addWaveGenerator(wave);
    }
}
