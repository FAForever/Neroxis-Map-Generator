package com.faforever.neroxis.generator.texture;

/**
 * Seeded smooth noise that can be sampled at any position. Uses plain float arithmetic only, so the result is the
 * same on every platform.
 */
public final class ValueNoise {
    private final int seed;

    public ValueNoise(long seed) {
        this.seed = (int) (seed ^ (seed >>> 32));
    }

    static int hash(int x, int y, int seed) {
        int h = seed ^ (x * 0x27d4eb2d) ^ (y * 0x165667b1);
        h = (h ^ (h >>> 15)) * 0x85ebca6b;
        h = (h ^ (h >>> 13)) * 0xc2b2ae35;
        return h ^ (h >>> 16);
    }

    static float unit(int hash) {
        return (hash >>> 8) * (1f / (1 << 24));
    }

    static int floor(float value) {
        int truncated = (int) value;
        return value < truncated ? truncated - 1 : truncated;
    }

    /**
     * @return smooth noise between 0 and 1 with one feature per unit
     */
    public float at(float x, float y) {
        int x0 = floor(x);
        int y0 = floor(y);
        float fx = x - x0;
        float fy = y - y0;
        float u = fx * fx * fx * (fx * (fx * 6 - 15) + 10);
        float v = fy * fy * fy * (fy * (fy * 6 - 15) + 10);
        float a = unit(hash(x0, y0, seed));
        float b = unit(hash(x0 + 1, y0, seed));
        float c = unit(hash(x0, y0 + 1, seed));
        float d = unit(hash(x0 + 1, y0 + 1, seed));
        return (a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v;
    }

    /**
     * Like {@link #fractal} but without the straight edges along its grid, for shapes that are large on the map
     */
    public float smooth(float x, float y, int octaves) {
        float sum = fractal(x, y, octaves) + fractal(0.8f * x - 0.6f * y + 71.3f, 0.6f * x + 0.8f * y + 13.9f, octaves)
                    + fractal(0.28f * x + 0.96f * y - 37.1f, -0.96f * x + 0.28f * y + 58.7f, octaves);
        // The sum of three varies less than one of them
        return 0.5f + (sum / 3 - 0.5f) * 1.7f;
    }

    /**
     * @return several octaves of noise between 0 and 1, centered on 0.5. Every octave is rotated so the grid the noise
     * is built on does not show
     */
    public float fractal(float x, float y, int octaves) {
        float sum = 0;
        float amplitude = 0.5f;
        float total = 0;
        for (int i = 0; i < octaves; i++) {
            sum += at(x, y) * amplitude;
            total += amplitude;
            amplitude *= 0.5f;
            float rotatedX = 1.6f * x - 1.2f * y + 17.3f;
            y = 1.2f * x + 1.6f * y + 9.7f;
            x = rotatedX;
        }
        return sum / total;
    }
}
