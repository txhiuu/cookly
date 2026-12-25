package com.cookly.media.config;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.cookly.config.CloudinaryConfig;
import com.cookly.media.provider.CloudinaryMediaStorageProvider;
import com.cookly.media.provider.DisabledMediaStorageProvider;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CloudinaryConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(
                    CloudinaryConfig.class,
                    CloudinaryMediaStorageProvider.class,
                    DisabledMediaStorageProvider.class
            );

    @Test
    void shouldBootWithoutCredentialsWhenMediaDisabledAndUseDisabledProvider() {
        contextRunner
                .withPropertyValues("app.media.enabled=false")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(Cloudinary.class);
                    assertThat(context).doesNotHaveBean(PoolingHttpClientConnectionManager.class);
                    assertThat(context).hasSingleBean(MediaStorageProvider.class);
                    assertThat(context.getBean(MediaStorageProvider.class))
                            .isInstanceOf(DisabledMediaStorageProvider.class);

                    MediaStorageProvider provider = context.getBean(MediaStorageProvider.class);
                    assertThatThrownBy(() -> provider.uploadImage(new byte[]{1, 2, 3}, "cookly/dev", "img1"))
                            .isInstanceOf(MediaStorageException.class)
                            .satisfies(ex -> {
                                MediaStorageException mse = (MediaStorageException) ex;
                                assertThat(mse.getErrorKind()).isEqualTo(MediaStorageErrorKind.DISABLED);
                                assertThat(mse.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                                assertThat(mse.getErrorCode()).isEqualTo("MEDIA_STORAGE_DISABLED");
                            });

                    assertThatThrownBy(() -> provider.destroyImage("cookly/dev/img1"))
                            .isInstanceOf(MediaStorageException.class)
                            .satisfies(ex -> {
                                MediaStorageException mse = (MediaStorageException) ex;
                                assertThat(mse.getErrorKind()).isEqualTo(MediaStorageErrorKind.DISABLED);
                                assertThat(mse.getErrorCode()).isEqualTo("MEDIA_STORAGE_DISABLED");
                            });
                });
    }

    @Test
    void shouldWireCloudinaryBeansWithSecureAndRedactCredentialsFromToString() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.root-folder=cookly/dev",
                        "app.media.cloudinary.cloud-name=cookly-cloud-acme9",
                        "app.media.cloudinary.api-key=key-alpha-123456",
                        "app.media.cloudinary.api-secret=secret-omega-987654",
                        "app.media.cloudinary.folder-mode=FIXED",
                        "app.media.cloudinary.secure=true",
                        "app.media.cloudinary.connect-timeout-seconds=10",
                        "app.media.cloudinary.read-timeout-seconds=30",
                        "app.media.upload-lease-seconds=120"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(PoolingHttpClientConnectionManager.class);
                    assertThat(context).hasSingleBean(Cloudinary.class);
                    assertThat(context).hasSingleBean(MediaStorageProvider.class);
                    assertThat(context.getBean(MediaStorageProvider.class))
                            .isInstanceOf(CloudinaryMediaStorageProvider.class);

                    Cloudinary cloudinary = context.getBean(Cloudinary.class);
                    PoolingHttpClientConnectionManager connManager =
                            context.getBean(PoolingHttpClientConnectionManager.class);

                    assertThat(cloudinary.config.secure).isTrue();
                    assertThat(cloudinary.config.timeout).isZero();
                    assertThat(cloudinary.config.properties).containsEntry("connectionManager", connManager);

                    MediaProperties properties = context.getBean(MediaProperties.class);
                    String serialized = properties.toString();
                    assertThat(serialized)
                            .doesNotContain("cookly-cloud-acme9")
                            .doesNotContain("key-alpha-123456")
                            .doesNotContain("secret-omega-987654")
                            .contains("cloudNameConfigured=true")
                            .contains("apiKeyConfigured=true")
                            .contains("apiSecretConfigured=true");
                });
    }

    @Test
    void shouldFailFastOnStartupWhenEnabledWithMissingOrPlaceholderCredentials() {
        contextRunner
                .withPropertyValues(
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=cloud-name-ok"
                )
                .run(context -> assertThat(context).hasFailed());

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=change_me_cloud",
                        "app.media.cloudinary.api-key=real-key-123",
                        "app.media.cloudinary.api-secret=real-secret-123"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("placeholder");
                });

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=test-only-cloud",
                        "app.media.cloudinary.api-key=real-key-123",
                        "app.media.cloudinary.api-secret=real-secret-123"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("test-only");
                });

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=test",
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=test-only-cloud",
                        "app.media.cloudinary.api-key=test-only-key",
                        "app.media.cloudinary.api-secret=test-only-secret",
                        "app.media.cloudinary.folder-mode=DYNAMIC"
                )
                .run(context -> assertThat(context).hasNotFailed());

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=real-cloud-99",
                        "app.media.cloudinary.api-key=real-key-123",
                        "app.media.cloudinary.api-secret=real-secret-123"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("CLOUDINARY_FOLDER_MODE");
                });

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.cloudinary.cloud-name=real-cloud-99",
                        "app.media.cloudinary.api-key=real-key-123",
                        "app.media.cloudinary.api-secret=real-secret-123",
                        "app.media.cloudinary.folder-mode=AUTO"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldEnforceValidationInvariantsIncludingProdAndLeaseMargin() {
        MediaProperties props = validProperties();

        props.getCloudinary().setSecure(false);
        assertThatThrownBy(() -> props.validateConfiguration(false, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOUDINARY_SECURE");

        props.getCloudinary().setSecure(true);
        props.setUploadLeaseSeconds(69); // connect(10) + read(30) + margin(30) = 70s
        assertThatThrownBy(() -> props.validateConfiguration(false, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_MEDIA_UPLOAD_LEASE_SECONDS");

        props.setUploadLeaseSeconds(120);
        props.setRootFolder("cookly/../prod");
        assertThatThrownBy(() -> props.validateConfiguration(false, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOUDINARY_ROOT_FOLDER");

        props.setRootFolder("cookly/local");
        props.getCloudinary().setFolderMode(null);
        assertThatThrownBy(() -> props.validateConfiguration(false, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CLOUDINARY_FOLDER_MODE");

        MediaProperties prodProps = validProperties();
        prodProps.setRootFolder("cookly/prod");
        prodProps.setStrictAssetVerification(false);
        assertThatThrownBy(() -> prodProps.validateConfiguration(true, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_MEDIA_STRICT_ASSET_VERIFICATION");

        prodProps.setStrictAssetVerification(true);
        prodProps.setRootFolder("cookly/dev");
        assertThatThrownBy(() -> prodProps.validateConfiguration(true, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("local dev/test folder defaults");

        prodProps.setRootFolder("cookly/prod");
        prodProps.validateConfiguration(true, false);
    }

    @Test
    void shouldEnforceHttpClient5SocketReadTimeoutAgainstLocalSilentSocket() throws Exception {
        CountDownLatch acceptedLatch = new CountDownLatch(1);
        CountDownLatch releaseServerLatch = new CountDownLatch(1);
        AtomicReference<Socket> acceptedSocket = new AtomicReference<>();

        try (ServerSocket serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread serverThread = new Thread(() -> {
                try {
                    Socket client = serverSocket.accept();
                    acceptedSocket.set(client);
                    acceptedLatch.countDown();
                    releaseServerLatch.await(10, TimeUnit.SECONDS);
                    client.close();
                } catch (Exception ignored) {
                }
            }, "test-silent-cloudinary-server");
            serverThread.setDaemon(true);
            serverThread.start();

            CloudinaryConfig config = new CloudinaryConfig();
            MediaProperties mediaProperties = validProperties();
            mediaProperties.getCloudinary().setConnectTimeoutSeconds(2);
            mediaProperties.getCloudinary().setReadTimeoutSeconds(1);
            mediaProperties.setUploadLeaseSeconds(60);

            try (PoolingHttpClientConnectionManager connManager = config.cloudinaryHttpConnectionManager(mediaProperties)) {
                Cloudinary cloudinary = config.cloudinary(
                        mediaProperties,
                        connManager,
                        new org.springframework.mock.env.MockEnvironment()
                );

                Instant start = Instant.now();
                assertThatThrownBy(() -> cloudinary.uploader().upload(
                        new byte[]{1, 2, 3, 4},
                        ObjectUtils.asMap(
                                "upload_prefix", "http://127.0.0.1:" + serverSocket.getLocalPort(),
                                "resource_type", "image"
                        )
                )).isInstanceOf(SocketTimeoutException.class);
                Duration elapsed = Duration.between(start, Instant.now());

                assertThat(acceptedLatch.await(2, TimeUnit.SECONDS)).isTrue();
                assertThat(elapsed).isBetween(Duration.ofMillis(700), Duration.ofSeconds(5));
            } finally {
                releaseServerLatch.countDown();
                Socket s = acceptedSocket.get();
                if (s != null && !s.isClosed()) {
                    s.close();
                }
            }
        }
    }

    @Test
    void shouldFailFastInProductionWhenMediaEnabledAndStrictAssetVerificationDisabled() {
        for (String prodProfile : java.util.List.of("prod", "production")) {
            contextRunner
                    .withPropertyValues(
                            "spring.profiles.active=" + prodProfile,
                            "app.media.enabled=true",
                            "app.media.strict-asset-verification=false",
                            "app.media.cleanup.enabled=true",
                            "app.media.root-folder=cookly/prod",
                            "app.media.cloudinary.cloud-name=cookly-prod-cloud9",
                            "app.media.cloudinary.api-key=prod-api-key-987654",
                            "app.media.cloudinary.api-secret=prod-api-secret-123456",
                            "app.media.cloudinary.folder-mode=FIXED",
                            "app.media.cloudinary.secure=true"
                    )
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure())
                                .rootCause()
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("APP_MEDIA_STRICT_ASSET_VERIFICATION");
                    });
        }
    }

    @Test
    void shouldFailFastInProductionWhenMediaEnabledAndCleanupDisabled() {
        for (String prodProfile : java.util.List.of("prod", "production")) {
            contextRunner
                    .withPropertyValues(
                            "spring.profiles.active=" + prodProfile,
                            "app.media.enabled=true",
                            "app.media.strict-asset-verification=true",
                            "app.media.cleanup.enabled=false",
                            "app.media.root-folder=cookly/prod",
                            "app.media.cloudinary.cloud-name=cookly-prod-cloud9",
                            "app.media.cloudinary.api-key=prod-api-key-987654",
                            "app.media.cloudinary.api-secret=prod-api-secret-123456",
                            "app.media.cloudinary.folder-mode=DYNAMIC",
                            "app.media.cloudinary.secure=true"
                    )
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure())
                                .rootCause()
                                .isInstanceOf(IllegalStateException.class)
                                .hasMessageContaining("APP_MEDIA_CLEANUP_ENABLED");
                    });
        }

        MediaProperties prodCleanupDisabled = validProperties();
        prodCleanupDisabled.setRootFolder("cookly/prod");
        prodCleanupDisabled.setStrictAssetVerification(true);
        prodCleanupDisabled.getCleanup().setEnabled(false);
        assertThatThrownBy(() -> prodCleanupDisabled.validateConfiguration(true, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_MEDIA_CLEANUP_ENABLED");
    }

    @Test
    void shouldBootInProductionWhenMediaEnabledWithStrictVerificationAndCleanupEnabledWithoutLiveCall() {
        for (String prodProfile : java.util.List.of("prod", "production")) {
            contextRunner
                    .withPropertyValues(
                            "spring.profiles.active=" + prodProfile,
                            "app.media.enabled=true",
                            "app.media.strict-asset-verification=true",
                            "app.media.cleanup.enabled=true",
                            "app.media.root-folder=cookly/prod",
                            "app.media.cloudinary.cloud-name=cookly-prod-cloud9",
                            "app.media.cloudinary.api-key=prod-api-key-987654",
                            "app.media.cloudinary.api-secret=prod-api-secret-123456",
                            "app.media.cloudinary.folder-mode=FIXED",
                            "app.media.cloudinary.secure=true"
                    )
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).hasSingleBean(Cloudinary.class);
                        assertThat(context.getBean(MediaStorageProvider.class))
                                .isInstanceOf(CloudinaryMediaStorageProvider.class);
                    });
        }
    }

    @Test
    void shouldAllowStrictVerificationDisabledInDevProfile() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=true",
                        "app.media.strict-asset-verification=false",
                        "app.media.cleanup.enabled=true",
                        "app.media.root-folder=cookly/dev",
                        "app.media.cloudinary.cloud-name=cookly-dev-cloud9",
                        "app.media.cloudinary.api-key=dev-api-key-123456",
                        "app.media.cloudinary.api-secret=dev-api-secret-654321",
                        "app.media.cloudinary.folder-mode=FIXED",
                        "app.media.cloudinary.secure=true"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(MediaStorageProvider.class))
                            .isInstanceOf(CloudinaryMediaStorageProvider.class);
                });

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=false",
                        "app.media.strict-asset-verification=false"
                )
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void shouldAllowCleanupDisabledInTestProfile() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=test",
                        "app.media.enabled=true",
                        "app.media.strict-asset-verification=false",
                        "app.media.cleanup.enabled=false",
                        "app.media.root-folder=cookly/test",
                        "app.media.cloudinary.cloud-name=test-only-cloud",
                        "app.media.cloudinary.api-key=test-only-key",
                        "app.media.cloudinary.api-secret=test-only-secret",
                        "app.media.cloudinary.folder-mode=DYNAMIC"
                )
                .run(context -> assertThat(context).hasNotFailed());

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=test",
                        "app.media.enabled=false",
                        "app.media.cleanup.enabled=false"
                )
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void shouldSkipUploadAndCleanupGuardsWhenMediaDisabled() {
        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.media.enabled=false",
                        "app.media.strict-asset-verification=false",
                        "app.media.cleanup.enabled=false"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(Cloudinary.class);
                    assertThat(context.getBean(MediaStorageProvider.class))
                            .isInstanceOf(DisabledMediaStorageProvider.class);
                });

        contextRunner
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.media.enabled=false",
                        "app.media.strict-asset-verification=true",
                        "app.media.root-folder=cookly/prod",
                        "app.media.cleanup.enabled=false"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(Cloudinary.class);
                    assertThat(context.getBean(MediaStorageProvider.class))
                            .isInstanceOf(DisabledMediaStorageProvider.class);
                });
    }

    private static MediaProperties validProperties() {
        MediaProperties properties = new MediaProperties();
        properties.setEnabled(true);
        properties.setStrictAssetVerification(false);
        properties.setRootFolder("cookly/local");
        properties.setUploadLeaseSeconds(120);
        properties.getCloudinary().setCloudName("cookly-cloud-unit");
        properties.getCloudinary().setApiKey("unit-api-key-123");
        properties.getCloudinary().setApiSecret("unit-api-secret-456");
        properties.getCloudinary().setFolderMode(CloudinaryFolderMode.FIXED);
        properties.getCloudinary().setSecure(true);
        properties.getCloudinary().setConnectTimeoutSeconds(10);
        properties.getCloudinary().setReadTimeoutSeconds(30);
        return properties;
    }
}
