package com.faforever.neroxis.generator.texture;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Operations on square pictures that repeat in both directions. Sums always run in the same order, so the result is the
 * same on every computer.
 */
final class TileMath {
    private static final int EXP_STEPS = 256;
    private static final int EXP_LIMIT = 60;
    private static final float[] EXP = new float[2 * EXP_LIMIT * EXP_STEPS + 2];

    static {
        for (int i = 0; i < EXP.length; i++) {
            EXP[i] = (float) StrictMath.exp((double) i / EXP_STEPS - EXP_LIMIT);
        }
    }

    private TileMath() {
    }

    /**
     * Fast and the same on every platform, for -60 to 60
     */
    static float exp(float x) {
        float position = (Math.clamp(x, -EXP_LIMIT, EXP_LIMIT) + EXP_LIMIT) * EXP_STEPS;
        int i = (int) position;
        return EXP[i] + (EXP[i + 1] - EXP[i]) * (position - i);
    }

    static double mean(float[] values) {
        double sum = 0;
        for (float value : values) {
            sum += value;
        }
        return sum / values.length;
    }

    static double deviation(float[]... planes) {
        double sum = 0;
        double squares = 0;
        long count = 0;
        for (float[] plane : planes) {
            for (float value : plane) {
                sum += value;
                squares += (double) value * value;
            }
            count += plane.length;
        }
        return StrictMath.sqrt(Math.max(0, squares / count - sum / count * (sum / count)));
    }

    /**
     * Resizes with a Lanczos filter
     */
    static float[] resize(float[] plane, int from, int to) {
        if (from == to) {
            return plane;
        }
        return resizeRows(resizeRows(plane, from, from, to), to, from, to);
    }

    /**
     * Resizes the rows and swaps rows and columns
     */
    private static float[] resizeRows(float[] plane, int rows, int from, int to) {
        double scale = (double) from / to;
        double support = 3 * Math.max(1, scale);
        int taps = (int) StrictMath.ceil(support) * 2 + 1;
        float[] weights = new float[to * taps];
        int[] starts = new int[to];
        for (int x = 0; x < to; x++) {
            double center = (x + 0.5) * scale - 0.5;
            starts[x] = (int) StrictMath.floor(center) - taps / 2;
            double total = 0;
            double[] row = new double[taps];
            for (int i = 0; i < taps; i++) {
                row[i] = lanczos((starts[x] + i - center) / Math.max(1, scale));
                total += row[i];
            }
            for (int i = 0; i < taps; i++) {
                weights[x * taps + i] = (float) (row[i] / total);
            }
        }
        float[] result = new float[to * rows];
        IntStream.range(0, rows).parallel().forEach(y -> {
            for (int x = 0; x < to; x++) {
                float sum = 0;
                for (int i = 0; i < taps; i++) {
                    sum += plane[y * from + Math.floorMod(starts[x] + i, from)] * weights[x * taps + i];
                }
                result[x * rows + y] = sum;
            }
        });
        return result;
    }

    private static double lanczos(double x) {
        if (x == 0) {
            return 1;
        }
        if (x <= -3 || x >= 3) {
            return 0;
        }
        double angle = StrictMath.PI * x;
        return 3 * StrictMath.sin(angle) * StrictMath.sin(angle / 3) / (angle * angle);
    }

    /**
     * Gaussian blur, wide ones are approximated by three box blurs
     */
    static float[] blur(float[] plane, int size, double sigma) {
        return blurRows(blurRows(plane, size, sigma), size, sigma);
    }

    private static float[] blurRows(float[] plane, int size, double sigma) {
        float[] result = new float[size * size];
        int box = (int) StrictMath.round((StrictMath.sqrt(4 * sigma * sigma + 1) - 1) / 2);
        int radius = (int) StrictMath.ceil(4 * sigma);
        float[] kernel = new float[2 * radius + 1];
        double total = 0;
        for (int i = -radius; i <= radius; i++) {
            total += StrictMath.exp(-i * i / (2 * sigma * sigma));
        }
        for (int i = -radius; i <= radius; i++) {
            kernel[i + radius] = (float) (StrictMath.exp(-i * i / (2 * sigma * sigma)) / total);
        }
        IntStream.range(0, size).parallel().forEach(y -> {
            float[] row = Arrays.copyOfRange(plane, y * size, (y + 1) * size);
            if (sigma > 4) {
                for (int pass = 0; pass < 3; pass++) {
                    row = boxBlur(row, box);
                }
                for (int x = 0; x < size; x++) {
                    result[x * size + y] = row[x];
                }
                return;
            }
            for (int x = 0; x < size; x++) {
                float sum = 0;
                for (int i = -radius; i <= radius; i++) {
                    sum += row[Math.floorMod(x + i, size)] * kernel[i + radius];
                }
                result[x * size + y] = sum;
            }
        });
        return result;
    }

    private static float[] boxBlur(float[] row, int radius) {
        int size = row.length;
        float[] result = new float[size];
        double sum = 0;
        for (int i = -radius; i <= radius; i++) {
            sum += row[Math.floorMod(i, size)];
        }
        for (int x = 0; x < size; x++) {
            result[x] = (float) (sum / (2 * radius + 1));
            sum += row[Math.floorMod(x + radius + 1, size)] - row[Math.floorMod(x - radius, size)];
        }
        return result;
    }

    /**
     * Replaces every value by its rank, from 0 for the lowest to 1 for the highest
     */
    static float[] rank(float[] plane) {
        long[] keys = new long[plane.length];
        for (int i = 0; i < plane.length; i++) {
            int bits = Float.floatToIntBits(plane[i]);
            // Negative floats sort the wrong way round as integers
            int order = bits ^ (bits >> 31 & 0x7fffffff);
            keys[i] = (long) order << 32 | i;
        }
        Arrays.parallelSort(keys);
        float[] result = new float[plane.length];
        for (int i = 0; i < keys.length; i++) {
            result[(int) keys[i]] = (float) i / (keys.length - 1);
        }
        return result;
    }

    /**
     * Averages blocks of pixels, so the size has to be a multiple of the new one
     */
    static float[] shrink(float[] plane, int from, int to) {
        int step = from / to;
        float[] result = new float[to * to];
        IntStream.range(0, to).parallel().forEach(y -> {
            for (int x = 0; x < to; x++) {
                float sum = 0;
                for (int dy = 0; dy < step; dy++) {
                    for (int dx = 0; dx < step; dx++) {
                        sum += plane[(y * step + dy) * from + x * step + dx];
                    }
                }
                result[y * to + x] = sum / (step * step);
            }
        });
        return result;
    }
}
