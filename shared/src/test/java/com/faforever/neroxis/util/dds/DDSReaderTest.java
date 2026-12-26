package com.faforever.neroxis.util.dds;

import com.faforever.neroxis.util.ImageUtil;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class DDSReaderTest {
    @Test
    void blocksWithAlphaHaveNoTransparentBlack() {
        byte[] texture = ImageUtil.createMipMappedDXT5(4, new float[16], new float[16], new float[16], new float[16]);
        // Both colors of the block are white and every pixel uses the last of the four colors
        Arrays.fill(texture, 136, 144, (byte) 0xff);

        int[] pixels = DDSReader.read(texture, DDSReader.ARGB, 0);

        int[] white = new int[16];
        Arrays.fill(white, 0xffffff);
        assertArrayEquals(white, pixels);
    }

    @Test
    void compressedTextureKeepsItsColors() {
        float[][] channels = new float[4][64];
        for (int channel = 0; channel < 4; channel++) {
            Arrays.fill(channels[channel], 40 + 50 * channel);
        }

        byte[] texture = ImageUtil.createMipMappedDXT5(8, channels);

        assertEquals(128 + 64 + 16, texture.length);
        for (int level = 0; level < 2; level++) {
            for (int pixel : DDSReader.read(texture, DDSReader.ARGB, level)) {
                assertEquals(190, pixel >>> 24, 1);
                assertEquals(40, pixel >> 16 & 0xff, 4);
                assertEquals(90, pixel >> 8 & 0xff, 4);
                assertEquals(140, pixel & 0xff, 4);
            }
        }
    }
}
