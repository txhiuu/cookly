package com.cookly.media.provider;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import com.cloudinary.Util;
import com.cookly.media.config.CloudinaryFolderMode;
import com.cookly.media.config.MediaProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CloudinaryMediaStorageProviderTest {

    private static final String TEST_API_KEY = "test-only-key-482910";
    private static final String TEST_API_SECRET = "test-only-secret-xyz987";

    @Mock
    private Cloudinary cloudinary;

    @Mock
    private Uploader uploader;

    private MediaProperties properties;
    private CloudinaryMediaStorageProvider provider;
    private ListAppender<ILoggingEvent> logAppender;
    private Logger providerLogger;

    @BeforeEach
    void setUp() {
        properties = new MediaProperties();
        properties.setEnabled(true);
        properties.setRootFolder("cookly/test");
        properties.getCloudinary().setCloudName("test-only-cloud");
        properties.getCloudinary().setApiKey(TEST_API_KEY);
        properties.getCloudinary().setApiSecret(TEST_API_SECRET);
        properties.getCloudinary().setFolderMode(CloudinaryFolderMode.FIXED);

        provider = new CloudinaryMediaStorageProvider(cloudinary, properties);

        providerLogger = (Logger) LoggerFactory.getLogger(CloudinaryMediaStorageProvider.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        providerLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        if (providerLogger != null && logAppender != null) {
            providerLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadImageShouldSendSafeServerOptionsAndReturnHttpsMetadata() throws Exception {
        byte[] payload = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01};
        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", "cookly/test/recipes/srv-uuid-01",
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/cookly/test/recipes/srv-uuid-01.webp",
                "format", "WEBP",
                "width", 1200,
                "height", 800,
                "bytes", 94123L,
                "resource_type", "image"
        ));

        MediaUploadResult result = provider.uploadImage(payload, "cookly/test/recipes", "srv-uuid-01");

        ArgumentCaptor<Map<String, Object>> optionsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(uploader).upload(eq(payload), optionsCaptor.capture());

        Map<String, Object> options = optionsCaptor.getValue();
        assertThat(options)
                .containsEntry("resource_type", "image")
                .containsEntry("folder", "cookly/test/recipes")
                .containsEntry("public_id", "srv-uuid-01")
                .containsEntry("transformation", "fl_force_strip")
                .doesNotContainKey("asset_folder")
                .containsEntry("overwrite", Boolean.FALSE)
                .containsEntry("use_filename", Boolean.FALSE)
                .containsEntry("unique_filename", Boolean.FALSE)
                .containsEntry("return_error", Boolean.TRUE);
        assertThat(Util.buildUploadParams(options))
                .containsEntry("transformation", "fl_force_strip")
                .containsEntry("public_id", "srv-uuid-01")
                .containsEntry("folder", "cookly/test/recipes");

        assertThat(result.publicId()).isEqualTo("cookly/test/recipes/srv-uuid-01");
        assertThat(result.secureUrl()).startsWith("https://");
        assertThat(result.format()).isEqualTo("webp");
        assertThat(result.width()).isEqualTo(1200);
        assertThat(result.height()).isEqualTo(800);
        assertThat(result.bytes()).isEqualTo(94123L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadImageInDynamicFolderModeShouldUseAssetFolderFullPublicIdAndVerifyNoDuplicatePrefix() throws Exception {
        properties.getCloudinary().setFolderMode(CloudinaryFolderMode.DYNAMIC);
        CloudinaryMediaStorageProvider dynamicProvider = new CloudinaryMediaStorageProvider(cloudinary, properties);
        byte[] payload = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01};
        String folder = "cookly/test/recipes/2026/12";
        String leafId = "srv-uuid-dyn-01";
        String expectedFullId = folder + "/" + leafId;

        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", expectedFullId,
                "asset_folder", folder,
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/" + expectedFullId + ".jpg",
                "format", "jpg",
                "width", 800,
                "height", 600,
                "bytes", 42000L,
                "resource_type", "image"
        ));

        MediaUploadResult result = dynamicProvider.uploadImage(payload, folder, leafId);

        ArgumentCaptor<Map<String, Object>> optionsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(uploader).upload(eq(payload), optionsCaptor.capture());

        Map<String, Object> options = optionsCaptor.getValue();
        assertThat(options)
                .containsEntry("resource_type", "image")
                .containsEntry("asset_folder", folder)
                .containsEntry("public_id", expectedFullId)
                .containsEntry("transformation", "fl_force_strip")
                .doesNotContainKey("folder")
                .doesNotContainKey("use_asset_folder_as_public_id_prefix")
                .containsEntry("overwrite", Boolean.FALSE)
                .containsEntry("use_filename", Boolean.FALSE)
                .containsEntry("unique_filename", Boolean.FALSE)
                .containsEntry("return_error", Boolean.TRUE);
        assertThat(Util.buildUploadParams(options))
                .containsEntry("transformation", "fl_force_strip")
                .containsEntry("asset_folder", folder)
                .containsEntry("public_id", expectedFullId);

        assertThat(result.publicId()).isEqualTo(expectedFullId);
        assertThat(result.secureUrl()).startsWith("https://");
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadImageInDynamicFolderModeShouldRejectDoublePrefixedPublicIdOrMismatchedAssetFolder() throws Exception {
        properties.getCloudinary().setFolderMode(CloudinaryFolderMode.DYNAMIC);
        CloudinaryMediaStorageProvider dynamicProvider = new CloudinaryMediaStorageProvider(cloudinary, properties);
        byte[] payload = new byte[]{1, 2, 3};
        String folder = "cookly/test/recipes/2026/12";
        String leafId = "srv-uuid-dyn-02";
        String expectedFullId = folder + "/" + leafId;

        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", folder + "/" + expectedFullId,
                "asset_folder", folder,
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/dup.jpg",
                "format", "jpg",
                "width", 100,
                "height", 100,
                "bytes", 500L
        ));
        assertThatThrownBy(() -> dynamicProvider.uploadImage(payload, folder, leafId))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE"));

        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", expectedFullId,
                "asset_folder", "cookly/test/wrong",
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/wrong.jpg",
                "format", "jpg",
                "width", 100,
                "height", 100,
                "bytes", 500L
        ));
        assertThatThrownBy(() -> dynamicProvider.uploadImage(payload, folder, leafId))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE"));

        properties.getCloudinary().setFolderMode(null);
        CloudinaryMediaStorageProvider unconfiguredModeProvider = new CloudinaryMediaStorageProvider(cloudinary, properties);
        assertThatThrownBy(() -> unconfiguredModeProvider.uploadImage(payload, folder, leafId))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_CONFIGURATION, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_CONFIG_ERROR"));
    }

    @Test
    void uploadImageShouldRejectInvalidBytesFolderOrLeafPublicIdWithoutCallingSdk() {
        assertThatThrownBy(() -> provider.uploadImage(new byte[0], "cookly/test/recipes", "id1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_UPLOAD_EMPTY_BYTES"));

        assertThatThrownBy(() -> provider.uploadImage(new byte[]{1}, "cookly/testing/recipes", "id1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_INVALID_FOLDER"));

        assertThatThrownBy(() -> provider.uploadImage(new byte[]{1}, "cookly/test/../prod", "id1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_INVALID_FOLDER"));

        assertThatThrownBy(() -> provider.uploadImage(new byte[]{1}, "cookly/test/recipes", "bad/id"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_INVALID_PUBLIC_ID"));

        verifyNoInteractions(cloudinary);
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadImageShouldRejectHttpUrlMismatchedPublicIdOrInvalidMetadata() throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        when(cloudinary.uploader()).thenReturn(uploader);

        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", "cookly/test/recipes/id1",
                "secure_url", "http://res.cloudinary.com/demo/image/upload/v1/cookly/test/recipes/id1.jpg",
                "format", "jpg",
                "width", 100,
                "height", 100,
                "bytes", 500L
        ));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE"));

        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", "cookly/test/recipes/different api_secret=" + TEST_API_SECRET,
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/different.jpg",
                "format", "jpg",
                "width", 100,
                "height", 100,
                "bytes", 500L
        ));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id1"))
                .isInstanceOf(MediaPublicIdMismatchException.class)
                .satisfies(ex -> {
                    MediaPublicIdMismatchException mismatch = (MediaPublicIdMismatchException) ex;
                    assertKind(mismatch, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE");
                    assertThat(mismatch.getOperation()).isEqualTo("upload");
                    assertThat(mismatch.getExpectedPublicId()).isEqualTo("cookly/test/recipes/id1");
                    assertThat(mismatch.getProviderReportedPublicId())
                            .startsWith("cookly/test/recipes/different")
                            .doesNotContain(TEST_API_SECRET);
                })
                .hasMessageNotContaining(TEST_API_SECRET);

        when(uploader.upload(eq(payload), any(Map.class))).thenReturn(Map.of(
                "public_id", "cookly/test/recipes/id1",
                "secure_url", "https://res.cloudinary.com/demo/image/upload/v1/id1.mp4",
                "format", "mp4",
                "width", 100,
                "height", 100,
                "bytes", 500L,
                "resource_type", "video"
        ));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void destroyImageShouldSupportOkAndIdempotentNotFoundAndRejectUnknownResult() throws Exception {
        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.destroy(eq("cookly/test/recipes/img1"), any(Map.class)))
                .thenReturn(Map.of("result", "ok"))
                .thenReturn(Map.of("result", "not found"))
                .thenReturn(Map.of("result", "queued"));

        MediaDeleteResult okResult = provider.destroyImage("cookly/test/recipes/img1");
        assertThat(okResult.deleted()).isTrue();
        assertThat(okResult.notFound()).isFalse();
        assertThat(okResult.isCompleted()).isTrue();

        ArgumentCaptor<Map<String, Object>> optionsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(uploader).destroy(eq("cookly/test/recipes/img1"), optionsCaptor.capture());
        assertThat(optionsCaptor.getValue())
                .containsEntry("resource_type", "image")
                .containsEntry("invalidate", Boolean.TRUE)
                .containsEntry("return_error", Boolean.TRUE);

        MediaDeleteResult notFoundResult = provider.destroyImage("cookly/test/recipes/img1");
        assertThat(notFoundResult.deleted()).isFalse();
        assertThat(notFoundResult.notFound()).isTrue();
        assertThat(notFoundResult.isCompleted()).isTrue();

        assertThatThrownBy(() -> provider.destroyImage("cookly/test/recipes/img1"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UNEXPECTED_RESPONSE, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_INVALID_RESPONSE"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void shouldClassifyFailuresAndScrubSecretsFromExceptionsAndLogs() throws Exception {
        byte[] payload = new byte[]{1, 2, 3};
        when(cloudinary.uploader()).thenReturn(uploader);

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenThrow(new SocketTimeoutException("Read timed out api_secret=" + TEST_API_SECRET + " cloudinary://" + TEST_API_KEY + ":" + TEST_API_SECRET + "@cloud"));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-timeout"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.TIMEOUT, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_TIMEOUT"))
                .hasMessageNotContaining(TEST_API_SECRET)
                .hasMessageNotContaining(TEST_API_KEY);

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenThrow(new IOException("Connection reset"));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-io"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.IO_ERROR, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE"));

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenThrow(new IllegalArgumentException("Must supply api_key=" + TEST_API_KEY));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-cfg"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_CONFIGURATION, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_CONFIG_ERROR"));

        Map<String, Object> authError = new HashMap<>();
        authError.put("http_code", 401);
        authError.put("message", "Invalid Signature for api_key=" + TEST_API_KEY + " signature=deadbeef api_secret=" + TEST_API_SECRET);
        when(uploader.upload(eq(payload), any(Map.class)))
                .thenReturn(Map.of("error", authError));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-auth"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.AUTHENTICATION_ERROR, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_AUTH_ERROR"))
                .hasMessageNotContaining(TEST_API_SECRET)
                .hasMessageNotContaining(TEST_API_KEY);

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenReturn(Map.of("error", Map.of("http_code", 400, "message", "Invalid image file")));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-bad"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.INVALID_REQUEST, HttpStatus.BAD_REQUEST, "MEDIA_STORAGE_BAD_REQUEST"));

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenReturn(Map.of("error", Map.of("http_code", 429, "message", "Rate limit exceeded")));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-rate"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.RATE_LIMITED, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_RATE_LIMITED"));

        when(uploader.upload(eq(payload), any(Map.class)))
                .thenReturn(Map.of("error", Map.of("http_code", 503, "message", "Upstream overloaded")));
        assertThatThrownBy(() -> provider.uploadImage(payload, "cookly/test/recipes", "id-503"))
                .isInstanceOf(MediaStorageException.class)
                .satisfies(ex -> assertKind((MediaStorageException) ex, MediaStorageErrorKind.UPSTREAM_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE, "MEDIA_STORAGE_UNAVAILABLE"));

        assertThat(logAppender.list).isNotEmpty();
        assertThat(logAppender.list)
                .extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(msg -> {
                    assertThat(msg).doesNotContain(TEST_API_SECRET);
                    assertThat(msg).doesNotContain(TEST_API_KEY);
                    assertThat(msg).doesNotContain("cloudinary://");
                    assertThat(msg).doesNotContain("signature=deadbeef");
                });
    }

    private static void assertKind(
            MediaStorageException ex,
            MediaStorageErrorKind expectedKind,
            HttpStatus expectedStatus,
            String expectedCode
    ) {
        assertThat(ex.getErrorKind()).isEqualTo(expectedKind);
        assertThat(ex.getStatus()).isEqualTo(expectedStatus);
        assertThat(ex.getErrorCode()).isEqualTo(expectedCode);
    }
}
