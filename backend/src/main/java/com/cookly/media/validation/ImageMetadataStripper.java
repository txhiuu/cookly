package com.cookly.media.validation;

import org.springframework.http.HttpStatus;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Set;

/**
 * Removes embedded image metadata (EXIF/GPS, IPTC/Photoshop IRB, XMP, JPEG comments, PNG text/time/eXIf
 * chunks, and WebP EXIF/XMP RIFF chunks) before validated bytes leave the backend.
 * When a JPEG carries a non-normal EXIF Orientation tag (2..8), pixels are rotated/flipped to canonical
 * upright orientation before re-encoding without metadata so portrait images never display sideways.
 */
public final class ImageMetadataStripper {

    private static final byte[] EXIF_APP1_PREFIX = new byte[]{'E', 'x', 'i', 'f', 0x00, 0x00};
    private static final byte[] ICC_APP2_PREFIX = new byte[]{'I', 'C', 'C', '_', 'P', 'R', 'O', 'F', 'I', 'L', 'E', 0x00};

    private static final Set<String> SAFE_PNG_CHUNKS = Set.of(
            "IHDR", "PLTE", "IDAT", "IEND",
            "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "hIST", "pHYs", "sPLT"
    );

    private static final int WEBP_VP8X_EXIF_FLAG = 0x08;
    private static final int WEBP_VP8X_XMP_FLAG = 0x04;
    private static final float JPEG_REENCODE_QUALITY = 0.92f;

    public StrippedImageResult stripSensitiveMetadata(
            DetectedImageFormat format,
            byte[] rawBytes,
            BufferedImage decodedImage
    ) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Image bytes must not be empty");
        }
        return switch (format) {
            case JPEG -> stripJpeg(rawBytes, decodedImage);
            case PNG -> stripPng(rawBytes, decodedImage.getWidth(), decodedImage.getHeight());
            case WEBP -> stripWebp(rawBytes, decodedImage.getWidth(), decodedImage.getHeight());
        };
    }

    private static StrippedImageResult stripJpeg(byte[] rawBytes, BufferedImage decodedImage) {
        if (rawBytes.length < 4 || (rawBytes[0] & 0xFF) != 0xFF || (rawBytes[1] & 0xFF) != 0xD8) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Invalid JPEG SOI header");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(rawBytes.length);
        out.write(0xFF);
        out.write(0xD8);

        int pos = 2;
        int len = rawBytes.length;
        boolean strippedAnySegment = false;
        boolean sawEoi = false;
        int detectedOrientation = 1;

        while (pos < len) {
            while (pos < len && (rawBytes[pos] & 0xFF) != 0xFF) {
                pos++;
            }
            while (pos < len && (rawBytes[pos] & 0xFF) == 0xFF) {
                pos++;
            }
            if (pos >= len) {
                break;
            }

            int marker = rawBytes[pos++] & 0xFF;
            if (marker == 0x00) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Unexpected JPEG stuffed marker");
            }
            if (marker == 0xD9) {
                out.write(0xFF);
                out.write(0xD9);
                sawEoi = true;
                break;
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                out.write(0xFF);
                out.write(marker);
                continue;
            }

            if (pos + 2 > len) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Truncated JPEG marker length");
            }
            int segmentLength = ((rawBytes[pos] & 0xFF) << 8) | (rawBytes[pos + 1] & 0xFF);
            if (segmentLength < 2 || pos + segmentLength > len) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Invalid JPEG segment length");
            }

            int payloadOffset = pos + 2;
            int payloadLength = segmentLength - 2;
            int nextPos = pos + segmentLength;

            if (marker == 0xDA) {
                out.write(0xFF);
                out.write(marker);
                out.write(rawBytes, pos, segmentLength);
                pos = copyEntropyScanUntilNextMarker(rawBytes, nextPos, out);
                continue;
            }

            if (shouldStripJpegMarker(marker, rawBytes, payloadOffset, payloadLength)) {
                strippedAnySegment = true;
                if (marker == 0xE1 && detectedOrientation == 1) {
                    detectedOrientation = extractExifOrientation(rawBytes, payloadOffset, payloadLength);
                }
            } else {
                out.write(0xFF);
                out.write(marker);
                out.write(rawBytes, pos, segmentLength);
            }
            pos = nextPos;
        }

        if (!sawEoi) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "JPEG stream missing EOI marker");
        }

        if (detectedOrientation >= 2 && detectedOrientation <= 8) {
            BufferedImage oriented = applyExifOrientation(decodedImage, detectedOrientation);
            byte[] reencoded = writeCleanJpeg(oriented);
            return new StrippedImageResult(reencoded, oriented.getWidth(), oriented.getHeight(), true);
        }

        boolean hadTrailingBytes = pos < len;
        if (!strippedAnySegment && !hadTrailingBytes) {
            return new StrippedImageResult(rawBytes, decodedImage.getWidth(), decodedImage.getHeight(), false);
        }

        return new StrippedImageResult(out.toByteArray(), decodedImage.getWidth(), decodedImage.getHeight(), true);
    }

    private static int copyEntropyScanUntilNextMarker(byte[] rawBytes, int scanStart, ByteArrayOutputStream out) {
        int i = scanStart;
        int len = rawBytes.length;
        while (i < len) {
            int b = rawBytes[i] & 0xFF;
            if (b != 0xFF) {
                out.write(b);
                i++;
                continue;
            }
            if (i + 1 >= len) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Truncated JPEG scan stream");
            }
            int next = rawBytes[i + 1] & 0xFF;
            if (next == 0x00 || (next >= 0xD0 && next <= 0xD7)) {
                out.write(0xFF);
                out.write(next);
                i += 2;
            } else if (next == 0xFF) {
                i++;
            } else {
                return i;
            }
        }
        throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Unterminated JPEG scan stream");
    }

    private static boolean shouldStripJpegMarker(int marker, byte[] bytes, int payloadOffset, int payloadLength) {
        if (marker == 0xE1 || marker == 0xED || marker == 0xEC || marker == 0xFE) {
            return true;
        }
        if ((marker >= 0xE3 && marker <= 0xEB) || marker == 0xEF) {
            return true;
        }
        if (marker == 0xE2) {
            return !startsWithBytes(bytes, payloadOffset, payloadLength, ICC_APP2_PREFIX);
        }
        return false;
    }

    private static int extractExifOrientation(byte[] bytes, int payloadOffset, int payloadLength) {
        if (!startsWithBytes(bytes, payloadOffset, payloadLength, EXIF_APP1_PREFIX)) {
            return 1;
        }
        int tiffStart = payloadOffset + EXIF_APP1_PREFIX.length;
        int tiffLength = payloadLength - EXIF_APP1_PREFIX.length;
        if (tiffLength < 8) {
            return 1;
        }

        boolean littleEndian;
        if (bytes[tiffStart] == 'I' && bytes[tiffStart + 1] == 'I') {
            littleEndian = true;
        } else if (bytes[tiffStart] == 'M' && bytes[tiffStart + 1] == 'M') {
            littleEndian = false;
        } else {
            return 1;
        }

        int magic = readUint16(bytes, tiffStart + 2, littleEndian);
        if (magic != 0x002A) {
            return 1;
        }

        long ifd0Offset = readUint32(bytes, tiffStart + 4, littleEndian);
        if (ifd0Offset < 8 || ifd0Offset + 2 > tiffLength) {
            return 1;
        }

        int entryCountOffset = tiffStart + (int) ifd0Offset;
        int entryCount = Math.min(readUint16(bytes, entryCountOffset, littleEndian), 256);
        int entriesStart = entryCountOffset + 2;
        if (entriesStart + (long) entryCount * 12 > tiffStart + tiffLength) {
            return 1;
        }

        for (int i = 0; i < entryCount; i++) {
            int entryPos = entriesStart + i * 12;
            int tag = readUint16(bytes, entryPos, littleEndian);
            if (tag == 0x0112) {
                int type = readUint16(bytes, entryPos + 2, littleEndian);
                long count = readUint32(bytes, entryPos + 4, littleEndian);
                if (type == 3 && count == 1) {
                    int orientation = readUint16(bytes, entryPos + 8, littleEndian);
                    return (orientation >= 1 && orientation <= 8) ? orientation : 1;
                }
                return 1;
            }
        }
        return 1;
    }

    private static BufferedImage applyExifOrientation(BufferedImage source, int orientation) {
        int srcW = source.getWidth();
        int srcH = source.getHeight();
        boolean swapAxes = orientation >= 5 && orientation <= 8;
        int dstW = swapAxes ? srcH : srcW;
        int dstH = swapAxes ? srcW : srcH;

        AffineTransform tx = new AffineTransform();
        switch (orientation) {
            case 2 -> {
                tx.scale(-1.0, 1.0);
                tx.translate(-srcW, 0);
            }
            case 3 -> {
                tx.translate(srcW, srcH);
                tx.rotate(Math.PI);
            }
            case 4 -> {
                tx.scale(1.0, -1.0);
                tx.translate(0, -srcH);
            }
            case 5 -> {
                tx.rotate(-Math.PI / 2.0);
                tx.scale(-1.0, 1.0);
            }
            case 6 -> {
                tx.translate(srcH, 0);
                tx.rotate(Math.PI / 2.0);
            }
            case 7 -> {
                tx.scale(-1.0, 1.0);
                tx.translate(-srcH, 0);
                tx.translate(0, srcW);
                tx.rotate(3.0 * Math.PI / 2.0);
            }
            case 8 -> {
                tx.translate(0, srcW);
                tx.rotate(3.0 * Math.PI / 2.0);
            }
            default -> {
            }
        }

        int targetType = source.getType() == BufferedImage.TYPE_BYTE_GRAY
                ? BufferedImage.TYPE_BYTE_GRAY
                : BufferedImage.TYPE_INT_RGB;
        BufferedImage output = new BufferedImage(dstW, dstH, targetType);
        Graphics2D g2d = output.createGraphics();
        try {
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2d.drawImage(source, tx, null);
        } finally {
            g2d.dispose();
        }
        return output;
    }

    private static byte[] writeCleanJpeg(BufferedImage image) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("JPEG ImageWriter unavailable");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_REENCODE_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
            ios.flush();
            return out.toByteArray();
        } catch (IOException ex) {
            throw new ImageValidationException(
                    HttpStatus.BAD_REQUEST,
                    "MEDIA_CORRUPT_IMAGE",
                    "Failed to canonicalize oriented JPEG image",
                    ex
            );
        } finally {
            writer.dispose();
        }
    }

    private static StrippedImageResult stripPng(byte[] rawBytes, int width, int height) {
        if (rawBytes.length < 8 + 12) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Truncated PNG header");
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(rawBytes.length);
        out.write(rawBytes, 0, 8);

        int pos = 8;
        boolean strippedAny = false;
        boolean sawIend = false;

        while (pos < rawBytes.length) {
            if (pos + 12 > rawBytes.length) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Truncated PNG chunk header");
            }
            long chunkLength = readUint32(rawBytes, pos, false);
            long totalChunkBytes = 12L + chunkLength;
            if (chunkLength > rawBytes.length - pos - 12L) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Invalid PNG chunk length");
            }

            String chunkType = new String(rawBytes, pos + 4, 4, StandardCharsets.US_ASCII);
            int totalInt = (int) totalChunkBytes;

            if (SAFE_PNG_CHUNKS.contains(chunkType)) {
                out.write(rawBytes, pos, totalInt);
            } else {
                strippedAny = true;
            }

            pos += totalInt;
            if ("IEND".equals(chunkType)) {
                sawIend = true;
                break;
            }
        }

        if (!sawIend) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "PNG stream missing IEND chunk");
        }

        boolean hadTrailingBytes = pos < rawBytes.length;
        if (!strippedAny && !hadTrailingBytes) {
            return new StrippedImageResult(rawBytes, width, height, false);
        }

        return new StrippedImageResult(out.toByteArray(), width, height, true);
    }

    private static StrippedImageResult stripWebp(byte[] rawBytes, int width, int height) {
        if (rawBytes.length < 12) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Truncated WebP RIFF container");
        }

        long declaredRiffPayload = readUint32(rawBytes, 4, true);
        long declaredTotalLength = Math.min(rawBytes.length, 8L + declaredRiffPayload);
        if (declaredRiffPayload < 4 || declaredTotalLength < 12) {
            throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Invalid WebP RIFF container size");
        }

        ByteArrayOutputStream chunksOut = new ByteArrayOutputStream(rawBytes.length);
        int pos = 12;
        boolean strippedAny = false;
        int vp8xOffsetInOut = -1;

        while (pos + 8L <= declaredTotalLength) {
            String fourCc = new String(rawBytes, pos, 4, StandardCharsets.US_ASCII);
            long payloadSize = readUint32(rawBytes, pos + 4, true);
            long paddedSize = payloadSize + (payloadSize & 1L);
            if (payloadSize > declaredTotalLength - pos - 8L || pos + 8L + paddedSize > rawBytes.length) {
                throw new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_CORRUPT_IMAGE", "Invalid WebP RIFF chunk size");
            }

            int totalChunkBytes = 8 + (int) paddedSize;
            if ("EXIF".equals(fourCc) || "XMP ".equals(fourCc)) {
                strippedAny = true;
            } else {
                if ("VP8X".equals(fourCc) && payloadSize >= 10) {
                    vp8xOffsetInOut = chunksOut.size();
                }
                chunksOut.write(rawBytes, pos, totalChunkBytes);
            }
            pos += totalChunkBytes;
        }

        boolean hadTrailingBytes = declaredTotalLength < rawBytes.length;
        if (!strippedAny && !hadTrailingBytes) {
            return new StrippedImageResult(rawBytes, width, height, false);
        }

        byte[] chunkBytes = chunksOut.toByteArray();
        if (vp8xOffsetInOut >= 0 && vp8xOffsetInOut + 8 < chunkBytes.length) {
            int flagsIndex = vp8xOffsetInOut + 8;
            chunkBytes[flagsIndex] = (byte) (chunkBytes[flagsIndex] & ~(WEBP_VP8X_EXIF_FLAG | WEBP_VP8X_XMP_FLAG));
        }

        byte[] result = new byte[12 + chunkBytes.length];
        System.arraycopy(rawBytes, 0, result, 0, 12);
        writeUint32LittleEndian(result, 4, 4L + chunkBytes.length);
        System.arraycopy(chunkBytes, 0, result, 12, chunkBytes.length);

        return new StrippedImageResult(result, width, height, true);
    }

    private static boolean startsWithBytes(byte[] bytes, int offset, int length, byte[] prefix) {
        if (length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static int readUint16(byte[] bytes, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
        }
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static long readUint32(byte[] bytes, int offset, boolean littleEndian) {
        if (littleEndian) {
            return (bytes[offset] & 0xFFL)
                    | ((bytes[offset + 1] & 0xFFL) << 8)
                    | ((bytes[offset + 2] & 0xFFL) << 16)
                    | ((bytes[offset + 3] & 0xFFL) << 24);
        }
        return ((bytes[offset] & 0xFFL) << 24)
                | ((bytes[offset + 1] & 0xFFL) << 16)
                | ((bytes[offset + 2] & 0xFFL) << 8)
                | (bytes[offset + 3] & 0xFFL);
    }

    private static void writeUint32LittleEndian(byte[] target, int offset, long value) {
        target[offset] = (byte) (value & 0xFF);
        target[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        target[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        target[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    public record StrippedImageResult(byte[] bytes, int width, int height, boolean modified) {
    }
}
