package com.cookly.media.validation;

import com.cookly.media.config.MediaProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageValidationServiceTest {

    // Canonical 1x1 lossless WebP (RIFF/WEBP + VP8L) valid bitstream verified with TwelveMonkeys imageio-webp 3.15.3
    private static final byte[] VALID_1X1_VP8L_WEBP = new byte[]{
            0x52, 0x49, 0x46, 0x46, 0x1A, 0x00, 0x00, 0x00,
            0x57, 0x45, 0x42, 0x50, 0x56, 0x50, 0x38, 0x4C,
            0x0E, 0x00, 0x00, 0x00, 0x2F, 0x00, 0x00, 0x00,
            0x10, 0x07, 0x10, 0x11, 0x11, (byte) 0x88, (byte) 0x88, (byte) 0xFE,
            0x07, 0x00
    };

    private MediaProperties mediaProperties;
    private ImageValidationService service;

    @BeforeEach
    void setUp() {
        mediaProperties = new MediaProperties();
        service = new ImageValidationService(mediaProperties);
    }

    @Test
    void shouldAcceptValidJpegPngAndLosslessWebpImages() throws Exception {
        byte[] jpegBytes = createRealImage("jpg", 32, 24, BufferedImage.TYPE_INT_RGB);
        ValidatedImage jpeg = service.validateMultipart(
                new MockMultipartFile("file", "pho.jpg", "image/jpeg", jpegBytes)
        );
        assertThat(jpeg.format()).isEqualTo(DetectedImageFormat.JPEG);
        assertThat(jpeg.width()).isEqualTo(32);
        assertThat(jpeg.height()).isEqualTo(24);
        assertThat(jpeg.sizeBytes()).isEqualTo(jpegBytes.length);

        byte[] pngBytes = createRealImage("png", 40, 20, BufferedImage.TYPE_INT_ARGB);
        ValidatedImage png = service.validateMultipart(
                new MockMultipartFile("file", "banh-mi.png", "image/png", pngBytes)
        );
        assertThat(png.format()).isEqualTo(DetectedImageFormat.PNG);
        assertThat(png.width()).isEqualTo(40);
        assertThat(png.height()).isEqualTo(20);

        ValidatedImage webp = service.validateMultipart(
                new MockMultipartFile("file", "bun-cha.webp", "image/webp", VALID_1X1_VP8L_WEBP)
        );
        assertThat(webp.format()).isEqualTo(DetectedImageFormat.WEBP);
        assertThat(webp.width()).isEqualTo(1);
        assertThat(webp.height()).isEqualTo(1);
        assertThat(webp.sizeBytes()).isEqualTo(VALID_1X1_VP8L_WEBP.length);
    }

    @Test
    void shouldRejectMimeSpoofingWrongExtensionsAndSvgGifHtmlXmlPayloads() throws Exception {
        byte[] realJpeg = createRealImage("jpg", 16, 16, BufferedImage.TYPE_INT_RGB);
        byte[] realPng = createRealImage("png", 16, 16, BufferedImage.TYPE_INT_ARGB);

        assertValidationFailure(
                new MockMultipartFile("file", "spoof.png", "image/png", realJpeg),
                HttpStatus.BAD_REQUEST,
                "MEDIA_MIME_MISMATCH"
        );
        assertValidationFailure(
                new MockMultipartFile("file", "spoof.jpg", "image/svg+xml", realPng),
                HttpStatus.BAD_REQUEST,
                "MEDIA_MIME_MISMATCH"
        );

        assertValidationFailure(
                new MockMultipartFile("file", "evil.jpg", "image/jpeg",
                        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8)),
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT"
        );
        assertValidationFailure(
                new MockMultipartFile("file", "page.jpg", "image/jpeg",
                        "<!DOCTYPE html><html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8)),
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT"
        );
        assertValidationFailure(
                new MockMultipartFile("file", "config.png", "image/png",
                        "<?xml version=\"1.0\"?><root/>".getBytes(StandardCharsets.UTF_8)),
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT"
        );
        assertValidationFailure(
                new MockMultipartFile("file", "anim.gif", "image/gif",
                        "GIF89a\u0001\u0000\u0001\u0000\u0080\u0000\u0000".getBytes(StandardCharsets.ISO_8859_1)),
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT"
        );
    }

    @Test
    void shouldRejectCorruptMagicHeadersAndTruncatedWebpBitstreams() {
        byte[] fakePng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03};
        assertValidationFailure(
                new MockMultipartFile("file", "corrupt.png", "image/png", fakePng),
                HttpStatus.BAD_REQUEST,
                "MEDIA_CORRUPT_IMAGE"
        );

        byte[] fakeJpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x11, 0x22, 0x33};
        assertValidationFailure(
                new MockMultipartFile("file", "corrupt.jpg", "image/jpeg", fakeJpeg),
                HttpStatus.BAD_REQUEST,
                "MEDIA_CORRUPT_IMAGE"
        );

        byte[] fakeWebp = "RIFF\u0018\u0000\u0000\u0000WEBPVP8 \u0004\u0000\u0000\u0000BAD!".getBytes(StandardCharsets.ISO_8859_1);
        assertValidationFailure(
                new MockMultipartFile("file", "corrupt.webp", "image/webp", fakeWebp),
                HttpStatus.BAD_REQUEST,
                "MEDIA_CORRUPT_IMAGE"
        );

        // Animated WebP (VP8X with animation bit 0x02 set) must be rejected cleanly.
        byte[] animatedWebp = new byte[]{
                'R', 'I', 'F', 'F', 0x20, 0x00, 0x00, 0x00,
                'W', 'E', 'B', 'P', 'V', 'P', '8', 'X',
                0x0A, 0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00,
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        assertValidationFailure(
                new MockMultipartFile("file", "anim.webp", "image/webp", animatedWebp),
                HttpStatus.BAD_REQUEST,
                "MEDIA_UNSUPPORTED_FORMAT"
        );
    }

    @Test
    void shouldRejectEmptyAbnormalFilenameAndSizeLimitsWithoutCallingGetBytes() throws Exception {
        assertValidationFailure(
                new MockMultipartFile("file", "empty.png", "image/png", new byte[0]),
                HttpStatus.BAD_REQUEST,
                "MEDIA_EMPTY_FILE"
        );

        assertValidationFailure(
                new MockMultipartFile("file", "../../../etc/passwd.png", "image/png", new byte[]{1}),
                HttpStatus.BAD_REQUEST,
                "MEDIA_INVALID_FILENAME"
        );
        assertValidationFailure(
                new MockMultipartFile("file", "bad\0name.png", "image/png", new byte[]{1}),
                HttpStatus.BAD_REQUEST,
                "MEDIA_INVALID_FILENAME"
        );

        byte[] overLimit = new byte[(int) mediaProperties.getMaxFileSizeBytes() + 1];
        MultipartFile oversizedGuardedFile = new SizeGuardedMultipartFile("big.png", "image/png", overLimit, overLimit.length);
        assertValidationFailure(oversizedGuardedFile, HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_FILE_TOO_LARGE");

        // Exact 5 MB (5,242,880 bytes) real PNG is accepted prior to metadata stripping and returned clean;
        // 5,242,881 bytes fails with 413 without calling getBytes()
        byte[] realSmallPng = createRealImage("png", 64, 64, BufferedImage.TYPE_INT_ARGB);
        byte[] exact5MbPng = padPngWithTextChunk(realSmallPng, (int) mediaProperties.getMaxFileSizeBytes());
        ValidatedImage exact5Mb = service.validateMultipart(
                new SizeGuardedMultipartFile("exact5mb.png", "image/png", exact5MbPng, exact5MbPng.length)
        );
        assertThat(exact5Mb.width()).isEqualTo(64);
        assertThat(exact5Mb.height()).isEqualTo(64);
        assertThat(exact5Mb.sizeBytes()).isEqualTo(exact5Mb.bytes().length);
        assertThat(new String(exact5Mb.bytes(), StandardCharsets.ISO_8859_1)).doesNotContain("tEXt");
        assertThat(exact5Mb.sizeBytes()).isLessThan(exact5MbPng.length);

        byte[] over5MbByOne = new byte[exact5MbPng.length + 1];
        System.arraycopy(exact5MbPng, 0, over5MbByOne, 0, exact5MbPng.length);
        assertValidationFailure(
                new SizeGuardedMultipartFile("over1byte.png", "image/png", over5MbByOne, over5MbByOne.length),
                HttpStatus.PAYLOAD_TOO_LARGE,
                "MEDIA_FILE_TOO_LARGE"
        );
        // Also verify stream-declared size spoofing (lies about size <= 5MB while streaming 5MB+1 bytes) stops at 413
        assertValidationFailure(
                new SizeGuardedMultipartFile("lied-size.png", "image/png", over5MbByOne, exact5MbPng.length),
                HttpStatus.PAYLOAD_TOO_LARGE,
                "MEDIA_FILE_TOO_LARGE"
        );
    }

    @Test
    void shouldRejectWidthHeightAndTotalPixelBombsBeforeFullRasterAllocation() throws Exception {
        byte[] widePngHeader = createSyntheticPngIhdrOnly(4097, 100);
        assertValidationFailure(
                new MockMultipartFile("file", "wide.png", "image/png", widePngHeader),
                HttpStatus.BAD_REQUEST,
                "MEDIA_IMAGE_DIMENSIONS_EXCEEDED"
        );

        byte[] tallPngHeader = createSyntheticPngIhdrOnly(100, 4097);
        assertValidationFailure(
                new MockMultipartFile("file", "tall.png", "image/png", tallPngHeader),
                HttpStatus.BAD_REQUEST,
                "MEDIA_IMAGE_DIMENSIONS_EXCEEDED"
        );

        // Enforce independent max-pixel limit check even if maxWidth/maxHeight allow slightly larger single dimension.
        mediaProperties.setMaxImageWidth(8192);
        mediaProperties.setMaxImageHeight(8192);
        mediaProperties.setMaxImagePixels(16_777_216L);
        byte[] pixelBombWithinEdgeLimits = createSyntheticPngIhdrOnly(4097, 4097); // 16,785,409 pixels > 16,777,216
        assertValidationFailure(
                new MockMultipartFile("file", "pixels.png", "image/png", pixelBombWithinEdgeLimits),
                HttpStatus.BAD_REQUEST,
                "MEDIA_IMAGE_DIMENSIONS_EXCEEDED"
        );

        // Huge decompression bomb (50000 x 50000) must fail quickly pre-allocation instead of exhausting heap.
        byte[] hugeBomb = createSyntheticPngIhdrOnly(50_000, 50_000);
        Instant start = Instant.now();
        assertValidationFailure(
                new MockMultipartFile("file", "bomb.png", "image/png", hugeBomb),
                HttpStatus.BAD_REQUEST,
                "MEDIA_IMAGE_DIMENSIONS_EXCEEDED"
        );
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(1));
    }

    @Test
    void shouldStripSensitiveExifGpsIptcXmpAndCommentMetadataFromJpegPngAndWebp() throws Exception {
        byte[] baseJpeg = createRealImage("jpg", 32, 20, BufferedImage.TYPE_INT_RGB);
        byte[] dirtyJpeg = injectJpegMetadataSegments(
                baseJpeg,
                1,
                "GPS_LAT=10.762622_CAM=PixelTest",
                "IPTC_SECRET_LOCATION_HCMC",
                "XMP_SECRET_CREATOR_AUTHOR"
        );

        ValidatedImage cleanJpeg = service.validateMultipart(
                new MockMultipartFile("file", "dish-gps.jpg", "image/jpeg", dirtyJpeg)
        );
        assertThat(cleanJpeg.format()).isEqualTo(DetectedImageFormat.JPEG);
        assertThat(cleanJpeg.width()).isEqualTo(32);
        assertThat(cleanJpeg.height()).isEqualTo(20);
        String cleanJpegAscii = new String(cleanJpeg.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(cleanJpegAscii)
                .doesNotContain("Exif")
                .doesNotContain("GPS_LAT")
                .doesNotContain("IPTC_SECRET_LOCATION")
                .doesNotContain("Photoshop 3.0")
                .doesNotContain("ns.adobe.com/xap")
                .doesNotContain("XMP_SECRET_CREATOR")
                .doesNotContain("PRIVATE_COMMENT_PHONE");
        BufferedImage decodedCleanJpeg = ImageIO.read(new ByteArrayInputStream(cleanJpeg.bytes()));
        assertThat(decodedCleanJpeg).isNotNull();
        assertThat(decodedCleanJpeg.getWidth()).isEqualTo(32);
        assertThat(decodedCleanJpeg.getHeight()).isEqualTo(20);

        // Portrait EXIF Orientation=6 (rotate 90 deg CW): pixels are rotated upright (32x20 -> 20x32) before EXIF removal.
        byte[] rotatedJpeg = injectJpegMetadataSegments(baseJpeg, 6, "GPS_PORTRAIT_SECRET", null, null);
        ValidatedImage orientedJpeg = service.validateBytes(rotatedJpeg, "portrait.jpg");
        assertThat(orientedJpeg.width()).isEqualTo(20);
        assertThat(orientedJpeg.height()).isEqualTo(32);
        assertThat(new String(orientedJpeg.bytes(), StandardCharsets.ISO_8859_1))
                .doesNotContain("Exif")
                .doesNotContain("GPS_PORTRAIT_SECRET");

        // PNG eXIf + iTXt chunks are removed while preserving lossless pixel decode.
        byte[] dirtyPng = injectPngMetadataChunks(
                createRealImage("png", 28, 18, BufferedImage.TYPE_INT_ARGB),
                "Exif\0\0GPS=Secret",
                "SecretXmpPng"
        );
        ValidatedImage cleanPng = service.validateMultipart(
                new MockMultipartFile("file", "dish.png", "image/png", dirtyPng)
        );
        String cleanPngAscii = new String(cleanPng.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(cleanPngAscii)
                .doesNotContain("eXIf")
                .doesNotContain("tEXt")
                .doesNotContain("iTXt")
                .doesNotContain("GPS=Secret")
                .doesNotContain("SecretXmpPng");
        BufferedImage decodedCleanPng = ImageIO.read(new ByteArrayInputStream(cleanPng.bytes()));
        assertThat(decodedCleanPng).isNotNull();
        assertThat(decodedCleanPng.getWidth()).isEqualTo(28);
        assertThat(decodedCleanPng.getHeight()).isEqualTo(18);

        // Extended static WebP with VP8X + EXIF + XMP chunks: strips chunks, clears EXIF/XMP flags, still decodes 1x1.
        byte[] dirtyWebp = buildExtendedStaticWebpWithExifAndXmp(
                VALID_1X1_VP8L_WEBP,
                "Exif\0\0WEBP_GPS_SECRET".getBytes(StandardCharsets.ISO_8859_1),
                "<x:xmpmeta>WEBP_XMP_SECRET</x:xmpmeta>".getBytes(StandardCharsets.UTF_8)
        );
        ValidatedImage cleanWebp = service.validateMultipart(
                new MockMultipartFile("file", "dish.webp", "image/webp", dirtyWebp)
        );
        assertThat(cleanWebp.format()).isEqualTo(DetectedImageFormat.WEBP);
        assertThat(cleanWebp.width()).isEqualTo(1);
        assertThat(cleanWebp.height()).isEqualTo(1);
        String cleanWebpAscii = new String(cleanWebp.bytes(), StandardCharsets.ISO_8859_1);
        assertThat(cleanWebpAscii)
                .doesNotContain("WEBP_GPS_SECRET")
                .doesNotContain("WEBP_XMP_SECRET");
        assertThat(findWebpChunk(cleanWebp.bytes(), "EXIF")).isFalse();
        assertThat(findWebpChunk(cleanWebp.bytes(), "XMP ")).isFalse();
    }

    private void assertValidationFailure(MultipartFile file, HttpStatus expectedStatus, String expectedCode) {
        assertThatThrownBy(() -> service.validateMultipart(file))
                .isInstanceOf(ImageValidationException.class)
                .satisfies(ex -> {
                    ImageValidationException ive = (ImageValidationException) ex;
                    assertThat(ive.getStatus()).isEqualTo(expectedStatus);
                    assertThat(ive.getErrorCode()).isEqualTo(expectedCode);
                });
    }

    private static byte[] createRealImage(String format, int width, int height, int imageType) throws IOException {
        BufferedImage img = new BufferedImage(width, height, imageType);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(210, 90, 40));
        g.fillRect(0, 0, width, height);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(img, format, out)) {
            throw new IllegalStateException("No ImageIO writer for " + format);
        }
        return out.toByteArray();
    }

    private static byte[] padPngWithTextChunk(byte[] validPng, int targetTotalBytes) throws IOException {
        int iendLength = 12; // 4-byte len + "IEND" + 4-byte CRC
        int chunkOverhead = 12; // 4-byte len + "tEXt" + 4-byte CRC
        int dataLength = targetTotalBytes - validPng.length - chunkOverhead;
        if (dataLength <= 4) {
            throw new IllegalArgumentException("Target size too small for padding chunk");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(targetTotalBytes);
        out.write(validPng, 0, validPng.length - iendLength);

        byte[] type = "tEXt".getBytes(StandardCharsets.US_ASCII);
        byte[] data = new byte[dataLength];
        data[0] = 'p';
        data[1] = 'a';
        data[2] = 'd';
        data[3] = 0; // null separator between PNG tEXt keyword & text value
        for (int i = 4; i < dataLength; i++) {
            data[i] = 'a';
        }
        try (DataOutputStream dos = new DataOutputStream(out)) {
            dos.writeInt(data.length);
            dos.write(type);
            dos.write(data);
            CRC32 crc = new CRC32();
            crc.update(type);
            crc.update(data);
            dos.writeInt((int) crc.getValue());
        }
        out.write(validPng, validPng.length - iendLength, iendLength);
        return out.toByteArray();
    }

    private static byte[] createSyntheticPngIhdrOnly(int width, int height) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
        ByteArrayOutputStream ihdrData = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(ihdrData)) {
            dos.writeInt(width);
            dos.writeInt(height);
            dos.writeByte(8); // bit depth
            dos.writeByte(2); // RGB
            dos.writeByte(0);
            dos.writeByte(0);
            dos.writeByte(0);
        }
        byte[] payload = ihdrData.toByteArray();
        try (DataOutputStream chunk = new DataOutputStream(out)) {
            chunk.writeInt(payload.length);
            byte[] type = "IHDR".getBytes(StandardCharsets.US_ASCII);
            chunk.write(type);
            chunk.write(payload);
            CRC32 crc = new CRC32();
            crc.update(type);
            crc.update(payload);
            chunk.writeInt((int) crc.getValue());
        }
        return out.toByteArray();
    }

    private static byte[] injectJpegMetadataSegments(
            byte[] jpeg,
            int exifOrientation,
            String exifGpsText,
            String iptcText,
            String xmpText
    ) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(jpeg.length + 512);
        out.write(jpeg, 0, 2); // SOI FF D8

        // APP1 EXIF with minimal little-endian TIFF Orientation + GPS ASCII tag payload
        byte[] exifTextBytes = (exifGpsText != null ? exifGpsText : "EXIF_DATA").getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream exifPayload = new ByteArrayOutputStream();
        exifPayload.write("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        exifPayload.write(new byte[]{'I', 'I', 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00}); // TIFF header, IFD0 at 8
        exifPayload.write(new byte[]{0x01, 0x00}); // 1 entry in IFD0
        exifPayload.write(new byte[]{0x12, 0x01, 0x03, 0x00, 0x01, 0x00, 0x00, 0x00}); // Orientation SHORT(1)
        exifPayload.write(new byte[]{(byte) exifOrientation, 0x00, 0x00, 0x00});
        exifPayload.write(new byte[]{0x00, 0x00, 0x00, 0x00}); // next IFD = 0
        exifPayload.write(exifTextBytes);
        writeJpegSegment(out, 0xE1, exifPayload.toByteArray());

        if (xmpText != null) {
            byte[] xmpPayload = ("http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>" + xmpText + "</x:xmpmeta>")
                    .getBytes(StandardCharsets.UTF_8);
            writeJpegSegment(out, 0xE1, xmpPayload);
        }
        if (iptcText != null) {
            byte[] iptcPayload = ("Photoshop 3.0\0" + iptcText).getBytes(StandardCharsets.UTF_8);
            writeJpegSegment(out, 0xED, iptcPayload);
        }
        writeJpegSegment(out, 0xFE, "PRIVATE_COMMENT_PHONE:+84000111222".getBytes(StandardCharsets.US_ASCII));

        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static void writeJpegSegment(ByteArrayOutputStream out, int markerByte, byte[] payload) throws IOException {
        int segLen = payload.length + 2;
        out.write(0xFF);
        out.write(markerByte);
        out.write((segLen >>> 8) & 0xFF);
        out.write(segLen & 0xFF);
        out.write(payload);
    }

    private static byte[] injectPngMetadataChunks(byte[] validPng, String exifText, String xmpText) throws IOException {
        int iendLength = 12;
        ByteArrayOutputStream out = new ByteArrayOutputStream(validPng.length + 128);
        out.write(validPng, 0, validPng.length - iendLength);
        writePngChunk(out, "eXIf", exifText.getBytes(StandardCharsets.ISO_8859_1));
        writePngChunk(out, "iTXt", ("XML:com.adobe.xmp\0\0\0\0\0" + xmpText).getBytes(StandardCharsets.UTF_8));
        out.write(validPng, validPng.length - iendLength, iendLength);
        return out.toByteArray();
    }

    private static void writePngChunk(ByteArrayOutputStream out, String typeName, byte[] data) throws IOException {
        byte[] type = typeName.getBytes(StandardCharsets.US_ASCII);
        try (DataOutputStream dos = new DataOutputStream(out)) {
            dos.writeInt(data.length);
            dos.write(type);
            dos.write(data);
            CRC32 crc = new CRC32();
            crc.update(type);
            crc.update(data);
            dos.writeInt((int) crc.getValue());
        }
    }

    private static byte[] buildExtendedStaticWebpWithExifAndXmp(byte[] vp8lWebp, byte[] exifBytes, byte[] xmpBytes)
            throws IOException {
        // Extract existing VP8L chunk starting at offset 12
        int vp8lLen = vp8lWebp.length - 12;
        ByteArrayOutputStream chunks = new ByteArrayOutputStream();
        // VP8X (size 10): flags = EXIF(0x08) | XMP(0x04), 1x1 pixels (width-1=0, height-1=0)
        chunks.write("VP8X".getBytes(StandardCharsets.US_ASCII));
        writeLeInt(chunks, 10);
        chunks.write(new byte[]{0x0C, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00});
        chunks.write(vp8lWebp, 12, vp8lLen);
        writeWebpChunk(chunks, "EXIF", exifBytes);
        writeWebpChunk(chunks, "XMP ", xmpBytes);

        byte[] chunkBytes = chunks.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream(12 + chunkBytes.length);
        out.write("RIFF".getBytes(StandardCharsets.US_ASCII));
        writeLeInt(out, 4 + chunkBytes.length);
        out.write("WEBP".getBytes(StandardCharsets.US_ASCII));
        out.write(chunkBytes);
        return out.toByteArray();
    }

    private static void writeWebpChunk(ByteArrayOutputStream out, String fourCc, byte[] data) throws IOException {
        out.write(fourCc.getBytes(StandardCharsets.US_ASCII));
        writeLeInt(out, data.length);
        out.write(data);
        if ((data.length & 1) == 1) {
            out.write(0);
        }
    }

    private static void writeLeInt(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static boolean findWebpChunk(byte[] webp, String targetFourCc) {
        int pos = 12;
        while (pos + 8 <= webp.length) {
            String fourCc = new String(webp, pos, 4, StandardCharsets.US_ASCII);
            int size = (webp[pos + 4] & 0xFF)
                    | ((webp[pos + 5] & 0xFF) << 8)
                    | ((webp[pos + 6] & 0xFF) << 16)
                    | ((webp[pos + 7] & 0xFF) << 24);
            if (targetFourCc.equals(fourCc)) {
                return true;
            }
            pos += 8 + size + (size & 1);
        }
        return false;
    }

    private static final class SizeGuardedMultipartFile implements MultipartFile {
        private final String filename;
        private final String contentType;
        private final byte[] bytes;
        private final long declaredSize;

        private SizeGuardedMultipartFile(String filename, String contentType, byte[] bytes, long declaredSize) {
            this.filename = filename;
            this.contentType = contentType;
            this.bytes = bytes;
            this.declaredSize = declaredSize;
        }

        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return filename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return declaredSize <= 0; }
        @Override public long getSize() { return declaredSize; }
        @Override public byte[] getBytes() { throw new AssertionError("getBytes() must never be called before size checks"); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public void transferTo(java.io.File dest) { throw new UnsupportedOperationException(); }
    }
}
