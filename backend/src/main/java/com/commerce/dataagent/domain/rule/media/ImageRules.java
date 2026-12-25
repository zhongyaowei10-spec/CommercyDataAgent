package com.commerce.dataagent.domain.rule.media;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/** 图片内容校验：先看魔数与头部尺寸，再实际解码并确认只有一帧。 */
public final class ImageRules {

    /** 按文件内容判定的格式，扩展名与声明类型都不作为依据。 */
    public enum Format {
        JPEG("image/jpeg", "jpg", "JPEG"),
        PNG("image/png", "png", "PNG"),
        WEBP("image/webp", "webp", "WEBP");

        private final String contentType;
        private final String extension;
        private final String readerName;

        Format(String contentType, String extension, String readerName) {
            this.contentType = contentType;
            this.extension = extension;
            this.readerName = readerName;
        }

        public String contentType() {
            return contentType;
        }

        public String extension() {
            return extension;
        }

        String readerName() {
            return readerName;
        }
    }

    /** 校验通过后的图片事实，供元数据落库与生成 objectKey。 */
    public record Inspection(Format format, int width, int height, byte[] digest) {
        public String sha256() {
            return HexFormat.of().formatHex(digest);
        }
    }

    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};

    private ImageRules() {
    }

    public static Inspection inspect(byte[] data, String declaredContentType, MediaLimits limits) {
        if (data == null || data.length == 0) {
            throw invalid("请上传图片文件。");
        }
        if (data.length > limits.maxBytes()) {
            throw invalid("图片文件大小超过 5MiB 上限。");
        }
        Format format = sniffFormat(data);
        if (declaredContentType == null || !format.contentType().equals(declaredContentType.trim().toLowerCase())) {
            throw invalid("声明的图片类型与文件内容不一致。");
        }
        int[] dimensions = headerDimensions(data, format);
        int width = dimensions[0];
        int height = dimensions[1];
        if (width <= 0 || height <= 0 || width > limits.maxDimension() || height > limits.maxDimension()) {
            throw invalid("图片边长超过 8192 像素上限。");
        }
        if ((long) width * height > limits.maxPixels()) {
            throw invalid("图片总像素超过 2000 万上限。");
        }
        decodeOnce(data, format, width, height);
        return new Inspection(format, width, height, sha256(data));
    }

    private static Format sniffFormat(byte[] data) {
        if (startsWith(data, PNG_MAGIC)) {
            return Format.PNG;
        }
        if (startsWith(data, JPEG_MAGIC)) {
            return Format.JPEG;
        }
        if (data.length >= 12 && startsWith(data, "RIFF".getBytes(StandardCharsets.US_ASCII))
                && startsWith(at(data, 8), "WEBP".getBytes(StandardCharsets.US_ASCII))) {
            return Format.WEBP;
        }
        if (startsWith(data, "<svg".getBytes(StandardCharsets.US_ASCII))
                || startsWith(data, "<?xml".getBytes(StandardCharsets.US_ASCII))) {
            throw invalid("不支持 SVG 图片。");
        }
        if (startsWith(data, "GIF8".getBytes(StandardCharsets.US_ASCII))) {
            throw invalid("不支持 GIF 动画或该图片格式。");
        }
        throw invalid("仅支持 JPEG、PNG 与静态 WebP 图片。");
    }

    private static int[] headerDimensions(byte[] data, Format format) {
        return switch (format) {
            case PNG -> pngDimensions(data);
            case JPEG -> jpegDimensions(data);
            case WEBP -> webpDimensions(data);
        };
    }

    private static int[] pngDimensions(byte[] data) {
        if (data.length < 24) {
            throw invalid("PNG 图片头部不完整。");
        }
        return new int[]{(int) readIntBigEndian(data, 16), (int) readIntBigEndian(data, 20)};
    }

    private static int[] jpegDimensions(byte[] data) {
        int offset = 2;
        while (offset + 9 < data.length) {
            if ((data[offset] & 0xFF) != 0xFF) {
                offset++;
                continue;
            }
            int marker = data[offset + 1] & 0xFF;
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                offset += 2;
                continue;
            }
            if (isStartOfFrame(marker)) {
                return new int[]{readBigEndianShort(data, offset + 7), readBigEndianShort(data, offset + 5)};
            }
            if (marker == 0xDA || marker == 0xD9) {
                break;
            }
            int length = readBigEndianShort(data, offset + 2);
            if (length < 2) {
                break;
            }
            offset += 2 + length;
        }
        throw invalid("无法读取 JPEG 图片尺寸。");
    }

    private static boolean isStartOfFrame(int marker) {
        return marker == 0xC0 || marker == 0xC1 || marker == 0xC2 || marker == 0xC3
                || marker == 0xC5 || marker == 0xC6 || marker == 0xC7 || marker == 0xC9
                || marker == 0xCA || marker == 0xCB || marker == 0xCD || marker == 0xCE || marker == 0xCF;
    }

    private static int[] webpDimensions(byte[] data) {
        if (data.length < 30 || data.length < 20 + readIntLittleEndian(data, 16)) {
            throw invalid("WebP 图片头部不完整。");
        }
        String chunk = new String(data, 12, 4, StandardCharsets.US_ASCII);
        return switch (chunk) {
            case "VP8 " -> new int[]{readUnsignedShort(data, 26) & 0x3FFF, readUnsignedShort(data, 28) & 0x3FFF};
            case "VP8L" -> losslessDimensions(data);
            case "VP8X" -> extendedDimensions(data);
            default -> throw invalid("不支持的 WebP 图片类型。");
        };
    }

    private static int[] losslessDimensions(byte[] data) {
        if (data[20] != 0x2F) {
            throw invalid("WebP 无损图片头部无效。");
        }
        long bits = readIntLittleEndian(data, 21) & 0xFFFFFFFFL;
        int width = (int) ((bits & 0x3FFF) + 1);
        int height = (int) (((bits >> 14) & 0x3FFF) + 1);
        return new int[]{width, height};
    }

    private static int[] extendedDimensions(byte[] data) {
        if ((data[20] & 0x02) != 0 || contains(data, "ANIM") || contains(data, "ANMF")) {
            throw invalid("不支持动画 WebP 图片。");
        }
        int width = (int) (readUnsignedByte(data, 24) | (readUnsignedByte(data, 25) << 8)
                | (readUnsignedByte(data, 26) << 16)) + 1;
        int height = (int) (readUnsignedByte(data, 27) | (readUnsignedByte(data, 28) << 8)
                | (readUnsignedByte(data, 29) << 16)) + 1;
        return new int[]{width, height};
    }

    private static void decodeOnce(byte[] data, Format format, int width, int height) {
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            while (readers.hasNext()) {
                ImageReader reader = readers.next();
                try {
                    if (!reader.getFormatName().equalsIgnoreCase(format.readerName())) {
                        continue;
                    }
                    reader.setInput(stream);
                    if (reader.getNumImages(true) != 1) {
                        throw invalid("图片包含多帧，仅接受静态图片。");
                    }
                    BufferedImage image = reader.read(0);
                    if (image == null || image.getWidth() != width || image.getHeight() != height) {
                        throw invalid("图片实际解码结果与头部尺寸不一致。");
                    }
                    return;
                } finally {
                    reader.dispose();
                }
            }
        } catch (java.io.IOException failure) {
            throw invalid("图片无法解码或内容已损坏。");
        }
        throw invalid("没有可用的图片解码器。");
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("当前 JDK 缺少 SHA-256。", impossible);
        }
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int index = 0; index < prefix.length; index++) {
            if (data[index] != prefix[index]) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(byte[] data, String text) {
        byte[] needle = text.getBytes(StandardCharsets.US_ASCII);
        for (int index = 0; index + needle.length <= data.length; index++) {
            if (startsWith(at(data, index), needle)) {
                return true;
            }
        }
        return false;
    }

    private static byte[] at(byte[] data, int offset) {
        byte[] part = new byte[data.length - offset];
        System.arraycopy(data, offset, part, 0, part.length);
        return part;
    }

    private static long readIntBigEndian(byte[] data, int offset) {
        return ((long) (data[offset] & 0xFF) << 24) | ((long) (data[offset + 1] & 0xFF) << 16)
                | ((long) (data[offset + 2] & 0xFF) << 8) | (data[offset + 3] & 0xFF);
    }

    private static long readIntLittleEndian(byte[] data, int offset) {
        return (data[offset] & 0xFFL) | ((data[offset + 1] & 0xFFL) << 8)
                | ((data[offset + 2] & 0xFFL) << 16) | ((data[offset + 3] & 0xFFL) << 24);
    }

    private static int readUnsignedShort(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static int readBigEndianShort(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
    }

    private static int readUnsignedByte(byte[] data, int offset) {
        return data[offset] & 0xFF;
    }
}
