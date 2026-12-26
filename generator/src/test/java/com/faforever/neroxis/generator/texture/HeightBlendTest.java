package com.faforever.neroxis.generator.texture;

import com.faforever.neroxis.generator.texture.AdvancedTextureGenerator.Layer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class HeightBlendTest {
    @Test
    void singleLayerKeepsItsFullWeight() {
        float[][] coverage = new float[Layer.COUNT][1];
        coverage[Layer.CLIFF.ordinal()][0] = 1;

        float[][] weights = HeightBlend.solve(coverage, 1, 0.5f);

        assertEquals(1, weights[Layer.CLIFF.ordinal()][0], 1e-4f);
    }

    @Test
    void lowerLayerNeedsMoreWeightToBeSeenAsMuch() {
        float[][] coverage = new float[Layer.COUNT][1];
        coverage[Layer.GROUND.ordinal()][0] = 0.5f;
        coverage[Layer.CLIFF.ordinal()][0] = 0.5f;

        float[][] weights = HeightBlend.solve(coverage, 1, 0.5f);

        assertTrue(weights[Layer.GROUND.ordinal()][0] > weights[Layer.CLIFF.ordinal()][0]);
        assertEquals(1, weights[Layer.GROUND.ordinal()][0] + weights[Layer.CLIFF.ordinal()][0], 1e-4f);
    }
}
