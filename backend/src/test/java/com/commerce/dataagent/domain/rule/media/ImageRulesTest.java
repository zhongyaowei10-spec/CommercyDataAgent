package com.commerce.dataagent.domain.rule.media;

import com.commerce.dataagent.domain.rule.media.ImageRules.Format;
import com.commerce.dataagent.domain.rule.media.ImageRules.Inspection;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证 JDK 21 加固定 WebP 依赖后的实际静态解码能力，以及规则边界。 */
class ImageRulesTest {

    private static final MediaLimits LIMITS = new MediaLimits(5L * 1024 * 1024, 8192, 20_000_000L, 10);

    @Test
    void jpegPngAndWebpStaticImagesDecodeToTheirHeaderDimensions() throws Exception {
        for (Format format : Format.values()) {
            Inspection inspection = ImageRules.inspect(image(format, 32, 24), format.contentType(), LIMITS);

            assertEquals(format, inspection.format());
            assertEquals(32, inspection.width());
            assertEquals(24, inspection.height());
            assertEquals(64, inspection.sha256().length());
        }
    }

    @Test
    void declaredContentTypeMustMatchActualFile() throws Exception {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(image(Format.PNG, 8, 8), "image/jpeg", LIMITS));

        assertTrue(failure.getMessage().contains("不一致"));
    }

    @Test
    void svgGifAndTruncatedDataAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>"
                        .getBytes(StandardCharsets.UTF_8), "image/png", LIMITS));
        assertThrows(IllegalArgumentException.class, () -> ImageRules.inspect(
                "GIF89a".getBytes(StandardCharsets.US_ASCII), "image/gif", LIMITS));
        assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(new byte[]{1, 2, 3}, "image/png", LIMITS));
    }

    @Test
    void animatedWebpFlagIsRejectedBeforeDecoding() {
        byte[] animated = new byte[30];
        System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, animated, 0, 4);
        putLittleEndian(animated, 4, 22);
        System.arraycopy("WEBPVP8X".getBytes(StandardCharsets.US_ASCII), 0, animated, 8, 8);
        putLittleEndian(animated, 16, 10);
        animated[20] = 0x02;

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(animated, "image/webp", LIMITS));

        assertTrue(failure.getMessage().contains("动画"));
    }

    @Test
    void dimensionAndPixelLimitsAreCheckedFromHeader() {
        byte[] wide = pngHeader(9000, 1);
        byte[] heavy = pngHeader(5000, 4001);

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(wide, "image/png", LIMITS)).getMessage().contains("8192"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(heavy, "image/png", LIMITS)).getMessage().contains("2000 万"));
    }

    @Test
    void byteLimitIsAppliedBeforeAnyParsing() {
        byte[] oversized = new byte[(int) LIMITS.maxBytes() + 1];
        System.arraycopy(pngHeader(8, 8), 0, oversized, 0, 24);

        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> ImageRules.inspect(oversized, "image/png", LIMITS)).getMessage().contains("5MiB"));
    }

    private static byte[] image(Format format, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, new Color(40, 90, 160).getRGB());
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format.extension(), output), format + " 写入器不可用");
        return output.toByteArray();
    }

    private static byte[] pngHeader(int width, int height) {
        byte[] data = new byte[24];
        byte[] magic = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        System.arraycopy(magic, 0, data, 0, magic.length);
        putBigEndian(data, 16, width);
        putBigEndian(data, 20, height);
        return data;
    }

    private static void putBigEndian(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }

    private static void putLittleEndian(byte[] data, int offset, int value) {
        data[offset] = (byte) value;
        data[offset + 1] = (byte) (value >>> 8);
        data[offset + 2] = (byte) (value >>> 16);
        data[offset + 3] = (byte) (value >>> 24);
    }
}
