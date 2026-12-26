package com.faforever.neroxis.util;

import com.faforever.neroxis.mask.FloatMask;
import com.faforever.neroxis.mask.NormalMask;
import com.faforever.neroxis.mask.Vector4Mask;
import com.faforever.neroxis.util.dds.DDSHeader;
import com.faforever.neroxis.util.jsquish.Squish;
import com.faforever.neroxis.util.serial.biome.LightingSettings;
import com.faforever.neroxis.util.vector.Vector2;
import com.faforever.neroxis.util.vector.Vector3;
import com.faforever.neroxis.util.vector.Vector4;

import javax.imageio.ImageIO;
import java.awt.Point;
import java.awt.Transparency;
import java.awt.geom.AffineTransform;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.stream.IntStream;

import static com.faforever.neroxis.util.jsquish.Squish.compressImage;

public class ImageUtil {
    public static boolean compareImages(BufferedImage imgA, BufferedImage imgB) {
        if (imgA.getWidth() != imgB.getWidth() || imgA.getHeight() != imgB.getHeight()) {
            return false;
        }

        int width = imgA.getWidth();
        int height = imgA.getHeight();
        int[] pixelsA = imgA.getRaster().getPixels(0, 0, width, height, (int[]) null);
        int[] pixelsB = imgB.getRaster().getPixels(0, 0, width, height, (int[]) null);

        return Arrays.equals(pixelsA, pixelsB);
    }

    public static int[] getImagePixels(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        return image.getRaster().getPixels(0, 0, width, height, (int[]) null);
    }

    public static BufferedImage readImage(String resource) throws IOException {
        try (InputStream inputStream = ResourceUtil.getResourceAsStream(resource)) {
            if (inputStream == null) {
                throw new IOException("File not found: " + resource);
            }
            return ImageIO.read(inputStream);
        }
    }

    public static BufferedImage scaleImage(BufferedImage image, int width, int height) {
        width = StrictMath.max(width, 1);
        height = StrictMath.max(height, 1);
        BufferedImage imageScaled = new BufferedImage(width, height, image.getType());
        AffineTransform at = new AffineTransform();
        at.scale((double) width / image.getWidth(), (double) height / image.getHeight());
        AffineTransformOp scaleOp = new AffineTransformOp(at, AffineTransformOp.TYPE_BILINEAR);
        scaleOp.filter(image, imageScaled);
        return imageScaled;
    }

    public static BufferedImage rotateImage(BufferedImage image, float radians) {
        BufferedImage imageScaled = new BufferedImage(image.getWidth(), image.getHeight(), image.getType());
        AffineTransform at = new AffineTransform();
        at.rotate(radians, image.getWidth() / 2d, image.getHeight() / 2d);
        AffineTransformOp rotateOp = new AffineTransformOp(at, AffineTransformOp.TYPE_BILINEAR);
        rotateOp.filter(image, imageScaled);
        return imageScaled;
    }

    public static BufferedImage insertImageIntoNewImageOfSize(BufferedImage image, int width, int height,
                                                              Vector2 locToInsertTopLeft) {
        BufferedImage newImage = new BufferedImage(width, height, image.getType());
        WritableRaster newImageRaster = newImage.getRaster();
        Raster imageRaster = image.getData();
        for (int x = 0; x < image.getWidth(); x++) {
            for (int y = 0; y < image.getHeight(); y++) {
                int newX = x + (int) locToInsertTopLeft.x();
                int newY = y + (int) locToInsertTopLeft.y();
                if (inImageBounds(newX, newY, newImage)) {
                    newImageRaster.setPixel(newX, newY, imageRaster.getPixel(x, y, new int[image.getColorModel()
                                                                                                .getNumComponents()]));
                }
            }
        }
        return newImage;
    }

    public static boolean inImageBounds(int x, int y, BufferedImage image) {
        return x >= 0 && x < image.getWidth() && y >= 0 && y < image.getHeight();
    }

    public static void writeNormalDDS(NormalMask imageMask, Path path) throws IOException {
        int size = imageMask.getSize();
        int length = size * size * 4;
        ByteBuffer imageBytes = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                Vector3 value = imageMask.get(x, y);
                byte xV = (byte) StrictMath.min(StrictMath.max((128 * value.x() + 128), 0), 255);
                byte yV = (byte) StrictMath.min(StrictMath.max((128 * (1 - value.y()) + 127), 0), 255);
                byte zV = (byte) StrictMath.min(StrictMath.max((128 * value.z() + 128), 0), 255);
                imageBytes.put(yV);
                imageBytes.put(zV);
                imageBytes.put((byte) 0);
                imageBytes.put(xV);
            }
        }
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(imageMask.getSize());
        ddsHeader.setHeight(imageMask.getSize());
        ddsHeader.setFourCC("DXT5");
        byte[] compressedData = compressImage(imageBytes.array(), ddsHeader.getWidth(), ddsHeader.getHeight(), null,
                                              Squish.CompressionType.DXT5);
        Files.write(path, ddsHeader.toBytes(), StandardOpenOption.CREATE);
        Files.write(path, compressedData, StandardOpenOption.APPEND);
    }

    public static void writeCompressedDDS(BufferedImage image, Path path) throws IOException {
        int size = image.getHeight();
        int length = size * size * 4;
        Raster imageRaster = image.getData();
        ByteBuffer imageBytes = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int[] values = imageRaster.getPixel(x, y, new int[4]);
                for (int val : values) {
                    imageBytes.put((byte) val);
                }
            }
        }
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setFourCC("DXT5");
        byte[] compressedData = compressImage(imageBytes.array(), ddsHeader.getWidth(), ddsHeader.getHeight(), null,
                                              Squish.CompressionType.DXT5);
        // If we don't do this we get weird results when the file already exists
        Files.deleteIfExists(path);
        Files.write(path, ddsHeader.toBytes(), StandardOpenOption.CREATE);
        Files.write(path, compressedData, StandardOpenOption.APPEND);
    }

    public static void writeRawDDS(BufferedImage image, Path path) throws IOException {
        int size = image.getHeight();
        int length = size * size * 4;
        Raster imageRaster = image.getData();
        ByteBuffer imageBytes = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int[] values = imageRaster.getPixel(x, y, new int[4]);
                imageBytes.put((byte) values[2]);
                imageBytes.put((byte) values[1]);
                imageBytes.put((byte) values[0]);
                imageBytes.put((byte) values[3]);
            }
        }
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setRGBBitCount(32);
        ddsHeader.setBBitMask(0x000000FF);
        ddsHeader.setGBitMask(0x0000FF00);
        ddsHeader.setRBitMask(0x00FF0000);
        ddsHeader.setABitMask(0xFF000000);

        // If we don't do this we get weird results when the file already exists
        Files.deleteIfExists(path);
        Files.write(path, ddsHeader.toBytes(), StandardOpenOption.CREATE);
        Files.write(path, imageBytes.array(), StandardOpenOption.APPEND);
    }

    /**
     * Writes an uncompressed texture with all mip levels, so it neither flickers from afar nor loses precision
     */
    public static void writeMipMappedDDS(BufferedImage image, Path path) throws IOException {
        int size = image.getWidth();
        int levels = 32 - Integer.numberOfLeadingZeros(size);
        int[] level = image.getRGB(0, 0, size, size, null, 0, size);
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setRGBBitCount(32);
        ddsHeader.setBBitMask(0x000000FF);
        ddsHeader.setGBitMask(0x0000FF00);
        ddsHeader.setRBitMask(0x00FF0000);
        ddsHeader.setABitMask(0xFF000000);
        byte[] header = ddsHeader.toBytes();
        ByteBuffer headerBuffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        headerBuffer.putInt(8, headerBuffer.getInt(8) | DDSHeader.MIPMAPCOUNT_FLAG);
        headerBuffer.putInt(28, levels);
        headerBuffer.putInt(108, headerBuffer.getInt(108) | DDSHeader.COMPLEX_FLAG | DDSHeader.MIPMAP_FLAG);
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), 1 << 16)) {
            out.write(header);
            while (true) {
                ByteBuffer bytes = ByteBuffer.allocate(size * size * 4).order(ByteOrder.LITTLE_ENDIAN);
                bytes.asIntBuffer().put(level);
                out.write(bytes.array());
                if (size == 1) {
                    break;
                }
                level = halve(level, size);
                size /= 2;
            }
        }
    }

    /**
     * @param channels red, green, blue and alpha from 0 to 255. The size has to be a power of two
     * @return a compressed texture with all mip levels down to a single block
     */
    public static byte[] createMipMappedDXT5(int size, float[]... channels) {
        int levels = Math.max(1, 30 - Integer.numberOfLeadingZeros(size));
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setFourCC("DXT5");
        ByteBuffer header = ByteBuffer.wrap(ddsHeader.toBytes()).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(8, header.getInt(8) | DDSHeader.MIPMAPCOUNT_FLAG | DDSHeader.LINEARSIZE_FLAG);
        header.putInt(20, size * size);
        header.putInt(28, levels);
        header.putInt(108, header.getInt(108) | DDSHeader.COMPLEX_FLAG | DDSHeader.MIPMAP_FLAG);
        ByteArrayOutputStream out = new ByteArrayOutputStream(size * size * 4 / 3 + 256);
        out.writeBytes(header.array());
        float[][] level = channels;
        for (int levelSize = size; levelSize >= 4; levelSize /= 2) {
            out.writeBytes(compressDXT5(level, levelSize));
            if (levelSize > 4) {
                level = halve(level, levelSize);
            }
        }
        return out.toByteArray();
    }

    private static byte[] compressDXT5(float[][] channels, int size) {
        // One byte for each pixel, so a row of blocks takes as many bytes as four rows have pixels
        byte[] result = new byte[size * size];
        IntStream.range(0, size / 4).parallel().forEach(row -> {
            byte[] pixels = new byte[size * 4 * 4];
            for (int i = 0; i < size * 4; i++) {
                for (int channel = 0; channel < 4; channel++) {
                    pixels[4 * i + channel] = (byte) Math.clamp(
                            StrictMath.round(channels[channel][row * size * 4 + i]), 0, 255);
                }
            }
            byte[] blocks = compressImage(pixels, size, 4, null, Squish.CompressionType.DXT5,
                                          Squish.CompressionMethod.RANGE_FIT, Squish.CompressionMetric.UNIFORM, false);
            for (int block = 0; block < size / 4; block++) {
                fillSingleColor(pixels, block * 4, size, blocks, block * 16);
            }
            System.arraycopy(blocks, 0, result, row * size * 4, blocks.length);
        });
        return result;
    }

    /**
     * Squish leaves blocks black that have only one color
     */
    private static void fillSingleColor(byte[] pixels, int column, int width, byte[] blocks, int offset) {
        int first = 4 * column;
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                for (int channel = 0; channel < 3; channel++) {
                    if (pixels[4 * (y * width + column + x) + channel] != pixels[first + channel]) {
                        return;
                    }
                }
            }
        }
        int red = ((pixels[first] & 0xff) * 31 + 127) / 255;
        int green = ((pixels[first + 1] & 0xff) * 63 + 127) / 255;
        int blue = ((pixels[first + 2] & 0xff) * 31 + 127) / 255;
        int color = red << 11 | green << 5 | blue;
        // Both colors are the same and all pixels use the first
        ByteBuffer.wrap(blocks, offset + 8, 8).order(ByteOrder.LITTLE_ENDIAN)
                  .putShort((short) color).putShort((short) color).putInt(0);
    }

    private static float[][] halve(float[][] channels, int size) {
        int half = size / 2;
        float[][] result = new float[channels.length][half * half];
        for (int channel = 0; channel < channels.length; channel++) {
            float[] from = channels[channel];
            float[] to = result[channel];
            for (int y = 0; y < half; y++) {
                for (int x = 0; x < half; x++) {
                    int i = 2 * y * size + 2 * x;
                    to[y * half + x] = (from[i] + from[i + 1] + from[i + size] + from[i + size + 1]) / 4;
                }
            }
        }
        return result;
    }

    /**
     * @return an uncompressed texture without mip levels
     */
    public static byte[] createRawDDS(int size, int[] argb) {
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setRGBBitCount(32);
        ddsHeader.setBBitMask(0x000000FF);
        ddsHeader.setGBitMask(0x0000FF00);
        ddsHeader.setRBitMask(0x00FF0000);
        ddsHeader.setABitMask(0xFF000000);
        byte[] header = ddsHeader.toBytes();
        ByteBuffer bytes = ByteBuffer.allocate(header.length + argb.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        bytes.put(header).asIntBuffer().put(argb);
        return bytes.array();
    }

    /**
     * @param faces square pictures in the order +x, -x, +y, -y, +z, -z
     */
    public static void writeCubeDDS(int[][] faces, Path path) throws IOException {
        int size = Integer.highestOneBit((int) Math.round(Math.sqrt(faces[0].length)));
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setRGBBitCount(32);
        ddsHeader.setBBitMask(0x000000FF);
        ddsHeader.setGBitMask(0x0000FF00);
        ddsHeader.setRBitMask(0x00FF0000);
        ddsHeader.setABitMask(0xFF000000);
        byte[] header = ddsHeader.toBytes();
        ByteBuffer headerBuffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        headerBuffer.putInt(8, headerBuffer.getInt(8) | DDSHeader.MIPMAPCOUNT_FLAG);
        headerBuffer.putInt(28, 32 - Integer.numberOfLeadingZeros(size));
        headerBuffer.putInt(108, headerBuffer.getInt(108) | DDSHeader.COMPLEX_FLAG | DDSHeader.MIPMAP_FLAG);
        // Cube map with all six sides
        headerBuffer.putInt(112, 0xFE00);
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path), 1 << 16)) {
            out.write(header);
            for (int[] face : faces) {
                int[] level = face;
                for (int levelSize = size; levelSize >= 1; levelSize /= 2) {
                    ByteBuffer bytes = ByteBuffer.allocate(levelSize * levelSize * 4).order(ByteOrder.LITTLE_ENDIAN);
                    bytes.asIntBuffer().put(level);
                    out.write(bytes.array());
                    if (levelSize > 1) {
                        level = halve(level, levelSize);
                    }
                }
            }
        }
    }

    private static int[] halve(int[] pixels, int size) {
        int half = size / 2;
        int[] result = new int[half * half];
        for (int y = 0; y < half; y++) {
            for (int x = 0; x < half; x++) {
                int a = pixels[2 * y * size + 2 * x];
                int b = pixels[2 * y * size + 2 * x + 1];
                int c = pixels[(2 * y + 1) * size + 2 * x];
                int d = pixels[(2 * y + 1) * size + 2 * x + 1];
                int pixel = 0;
                for (int shift = 0; shift < 32; shift += 8) {
                    int sum = (a >>> shift & 0xff) + (b >>> shift & 0xff) + (c >>> shift & 0xff) + (d >>> shift & 0xff);
                    pixel |= (sum + 2) / 4 << shift;
                }
                result[y * half + x] = pixel;
            }
        }
        return result;
    }

    public static BufferedImage getMapInfoTexture(FloatMask waterDepth, FloatMask shadowMask) {
        FloatMask waterDepthCopy = waterDepth.copy().resample(shadowMask.getSize());
        int size = shadowMask.getSize();
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        WritableRaster imageRaster = image.getRaster();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int xV = (byte) StrictMath.min(StrictMath.max(waterDepthCopy.get(x, y) * 255, 0), 255);
                int yV = (byte) 255;  // ambient occlusion channel
                int wV = (byte) StrictMath.min(StrictMath.max(shadowMask.get(x, y) * 255, 0), 255);
                imageRaster.setPixel(x, y, new int[]{xV, yV, yV, wV});
            }
        }
        return image;
    }

    public static BufferedImage getMapNormalTexture(NormalMask normalMask) {
        int size = normalMask.getSize();
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        WritableRaster imageRaster = image.getRaster();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                Vector3 normalValue = normalMask.get(x, y);
                int xV = (byte) StrictMath.min(StrictMath.max(128 * normalValue.x() + 127, 0), 255);
                int zV = (byte) StrictMath.min(StrictMath.max(128 * normalValue.z() + 127, 0), 255);
                imageRaster.setPixel(x, y, new int[]{zV, zV, zV, xV});
            }
        }
        return image;
    }

    public static byte[] compressNormal(NormalMask mask) {
        int size = mask.getSize();
        int length = size * size * 4;
        ByteBuffer imageByteBuffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                Vector3 value = mask.get(x, y);
                int xV = (byte) StrictMath.min(StrictMath.max((128 * value.x() + 128), 0), 255);
                int yV = (byte) StrictMath.min(StrictMath.max((255 * (1 - value.y())), 0), 255);
                int zV = (byte) StrictMath.min(StrictMath.max((128 * value.z() + 128), 0), 255);
                imageByteBuffer.put((byte) yV);
                imageByteBuffer.put((byte) zV);
                imageByteBuffer.put((byte) 0);
                imageByteBuffer.put((byte) xV);
            }
        }
        return getCompressedDDSImageBytes(size, imageByteBuffer);
    }

    public static byte[] compressShadow(FloatMask mask, LightingSettings lightingSettings) {
        int size = mask.getSize();
        int length = size * size * 4;
        Vector3 shadowFillColor = lightingSettings.shadowFillColor()
                                                  .add(lightingSettings.sunAmbience())
                                                  .divide(4);
        float opacityScale = lightingSettings.lightingMultiplier() / 4;
        ByteBuffer imageByteBuffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                float value = mask.get(x, y);
                int r = (byte) StrictMath.min(StrictMath.max(shadowFillColor.x() * 128, 0), 255);
                int g = (byte) StrictMath.min(StrictMath.max(shadowFillColor.y() * 128, 0), 255);
                int b = (byte) StrictMath.min(StrictMath.max(shadowFillColor.z() * 128, 0), 255);
                int a = (byte) StrictMath.min(StrictMath.max((1 - value) * opacityScale * 255, 0), 255);
                imageByteBuffer.put((byte) r);
                imageByteBuffer.put((byte) g);
                imageByteBuffer.put((byte) b);
                imageByteBuffer.put((byte) a);
            }
        }
        return getCompressedDDSImageBytes(size, imageByteBuffer);
    }

    public static BufferedImage normalToARGB(NormalMask mask) {
        int size = mask.getSize();
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        WritableRaster imageRaster = image.getRaster();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                Vector3 value = mask.get(x, y);
                int xV = (byte) StrictMath.min(StrictMath.max((128 * value.x() + 128), 0), 255);
                int yV = (byte) StrictMath.min(StrictMath.max((255 * (1 - value.y())), 0), 255);
                int zV = (byte) StrictMath.min(StrictMath.max((128 * value.z() + 128), 0), 255);
                imageRaster.setPixel(x, y, new int[]{yV, zV, 0, xV});
            }
        }
        return image;
    }

    public static byte[] compressVector4(Vector4Mask mask) {
        int size = mask.getSize();
        int length = size * size * 4;
        ByteBuffer imageByteBuffer = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                Vector4 value = mask.get(x, y);
                int xV = (byte) StrictMath.min(StrictMath.max(value.x(), 0), 255);
                int yV = (byte) StrictMath.min(StrictMath.max(value.y(), 0), 255);
                int zV = (byte) StrictMath.min(StrictMath.max(value.z(), 0), 255);
                int wV = (byte) StrictMath.min(StrictMath.max(value.w(), 0), 255);
                imageByteBuffer.put((byte) xV);
                imageByteBuffer.put((byte) yV);
                imageByteBuffer.put((byte) zV);
                imageByteBuffer.put((byte) wV);
            }
        }
        return getCompressedDDSImageBytes(size, imageByteBuffer);
    }

    private static byte[] getCompressedDDSImageBytes(int size, ByteBuffer imageByteBuffer) {
        DDSHeader ddsHeader = new DDSHeader();
        ddsHeader.setWidth(size);
        ddsHeader.setHeight(size);
        ddsHeader.setFourCC("DXT5");
        ddsHeader.toBytes();
        byte[] headerBytes = ddsHeader.toBytes();
        byte[] imageBytes = compressImage(imageByteBuffer.array(), ddsHeader.getWidth(), ddsHeader.getHeight(), null,
                                          Squish.CompressionType.DXT5, Squish.CompressionMethod.RANGE_FIT);
        int headerLength = headerBytes.length;
        int imageLength = imageBytes.length;
        byte[] allBytes = Arrays.copyOf(headerBytes, headerLength + imageLength);
        System.arraycopy(imageBytes, 0, allBytes, headerLength, imageLength);
        return allBytes;
    }

    public static void writeAutoScaledPNGFromMasks(FloatMask redMask, FloatMask greenMask, FloatMask blueMask,
                                                   Path path) throws IOException {
        float scaleMultiplier = 255 / StrictMath.max(StrictMath.max(redMask.getMax(), greenMask.getMax()),
                                                     blueMask.getMax());
        writePNGFromMasks(redMask, greenMask, blueMask, scaleMultiplier, path);
    }

    public static void writePNGFromMasks(FloatMask redMask, FloatMask greenMask, FloatMask blueMask,
                                         float scaleMultiplier, Path path) throws IOException {
        int size = redMask.getSize();
        if (size != greenMask.getSize() || size != blueMask.getSize()) {
            throw new IllegalArgumentException("Masks not the same size: redMask is "
                                               + redMask.getSize()
                                               + ", greenMask is "
                                               + greenMask.getSize()
                                               + " and blueMask is "
                                               + blueMask.getSize());
        }
        int length = size * size * 3;
        int index = 0;
        final byte[] byteArray = new byte[length];
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                byte redByte = (byte) ((Float) (redMask.get(x, y) * scaleMultiplier)).intValue();
                byte greenByte = (byte) ((Float) (greenMask.get(x, y) * scaleMultiplier)).intValue();
                byte blueByte = (byte) ((Float) (blueMask.get(x, y) * scaleMultiplier)).intValue();
                byteArray[index] = redByte;
                index += 1;
                byteArray[index] = greenByte;
                index += 1;
                byteArray[index] = blueByte;
                index += 1;
            }
        }
        DataBuffer buffer = new DataBufferByte(byteArray, byteArray.length);
        WritableRaster raster = Raster.createInterleavedRaster(buffer, size, size, 3 * size, 3, new int[]{0, 1, 2},
                                                               new Point(0, 0));
        ColorModel colorModel = new ComponentColorModel(ColorModel.getRGBdefault().getColorSpace(), false, true,
                                                        Transparency.TRANSLUCENT, DataBuffer.TYPE_BYTE);
        BufferedImage image = new BufferedImage(colorModel, raster, true, null);
        ImageIO.write(image, "png", path.toFile());
        System.out.println("PNG created at " + path);
    }

    public static void writePNGFromMask(FloatMask mask, float scaleMultiplier, Path path) throws IOException {
        writePNGFromMasks(mask, mask, mask, scaleMultiplier, path);
    }

    public static void writeAutoScaledPNGFromMask(FloatMask mask, Path path) throws IOException {
        float scaleMultiplier = 255 / mask.getMax();
        writePNGFromMasks(mask, mask, mask, scaleMultiplier, path);
    }

    public static boolean inImageBounds(Vector2 position, BufferedImage image) {
        return inImageBounds((int) position.x(), (int) position.y(), image);
    }
}
