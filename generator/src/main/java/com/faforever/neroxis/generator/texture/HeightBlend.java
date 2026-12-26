package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.generator.texture.AdvancedTextureGenerator.Layer;

import java.util.Arrays;

import static com.faforever.neroxis.generator.texture.TerrainAnalysis.forEachRow;

/**
 * Finds the masks that make the Terrain4xx shaders show what the generator wants to be seen.
 * <p>
 * These shaders multiply the weight of every layer with the height in its texture, let the highest product win and fade
 * in what lies within the transition below it. So the masks are not what ends up on screen: a layer that is higher on
 * average, like rock, takes more than its weight, and small weights nearly vanish. This class runs the formula of the
 * shader over typical heights of each texture and adjusts the weights until the visible shares are right.
 */
final class HeightBlend {
    /**
     * Mean and spread of the height that the texture pack stores for each layer
     */
    private static final float[] MEAN = {0.48f, 0.51f, 0.69f, 0.59f, 0.62f, 0.45f, 0.45f};
    private static final float[] SPREAD = {0.11f, 0.12f, 0.16f, 0.16f, 0.19f, 0.07f, 0.07f};
    /**
     * Combinations of heights that meet in a texture, in units of the spread. Each column averages to zero
     */
    private static final float[][] SAMPLES = {
            {1.2f, -0.6f, 0.4f, -1.1f, 0.8f, -0.3f, 0.9f},
            {-0.9f, 1.1f, -0.5f, 0.6f, -1.2f, 0.9f, -0.4f},
            {0.5f, 0.7f, -1.3f, 1.2f, 0.3f, -1.1f, -1.0f},
            {-1.1f, -1.2f, 0.9f, 0.2f, 1.1f, 0.6f, 0.5f},
            {0.2f, 0.9f, 1.2f, -0.7f, -0.8f, 1.0f, -0.9f},
            {0.1f, -0.9f, -0.7f, -0.2f, -0.2f, -1.1f, 0.9f},
    };
    private static final int ITERATIONS = 8;

    private HeightBlend() {
    }

    /**
     * @param coverage   visible share of every layer per vertex, adding up to one
     * @param size       vertices per side
     * @param transition height transition that the shader uses
     * @return the weights to store in the masks, adding up to one
     */
    static float[][] solve(float[][] coverage, int size, float transition) {
        int layers = Layer.COUNT;
        float[][] heights = new float[SAMPLES.length][layers];
        for (int s = 0; s < SAMPLES.length; s++) {
            for (int k = 0; k < layers; k++) {
                heights[s][k] = MEAN[k] + SPREAD[k] * SAMPLES[s][k];
            }
        }
        float[][] result = new float[layers][size * size];
        forEachRow(size, y -> {
            float[] weight = new float[layers];
            float[] visible = new float[layers];
            float[] share = new float[layers];
            for (int i = y * size; i < (y + 1) * size; i++) {
                for (int k = 0; k < layers; k++) {
                    weight[k] = coverage[k][i];
                }
                for (int iteration = 0; iteration < ITERATIONS; iteration++) {
                    Arrays.fill(visible, 0);
                    for (float[] height : heights) {
                        blend(weight, height, transition, share);
                        for (int k = 0; k < layers; k++) {
                            visible[k] += share[k] / heights.length;
                        }
                    }
                    float total = 0;
                    for (int k = 0; k < layers; k++) {
                        if (weight[k] > 0) {
                            // The visible share grows with about the square of the weight
                            weight[k] *= (float) StrictMath.sqrt(coverage[k][i] / Math.max(1e-4f, visible[k]));
                        }
                        total += weight[k];
                    }
                    for (int k = 0; k < layers; k++) {
                        weight[k] /= total;
                    }
                }
                for (int k = 0; k < layers; k++) {
                    result[k][i] = weight[k];
                }
            }
        });
        return result;
    }

    /**
     * The same steps as terrain400HeightBlend in terrain.fx
     */
    private static void blend(float[] weight, float[] height, float transition, float[] share) {
        float highest = 0;
        for (int k = 0; k < weight.length; k++) {
            highest = Math.max(highest, weight[k] * height[k]);
        }
        float total = 0;
        for (int k = 0; k < weight.length; k++) {
            share[k] = (Math.max(weight[k] * height[k] + transition - highest, 0) + 0.01f * transition) * weight[k];
            total += share[k];
        }
        for (int k = 0; k < weight.length; k++) {
            share[k] /= total;
        }
    }
}
