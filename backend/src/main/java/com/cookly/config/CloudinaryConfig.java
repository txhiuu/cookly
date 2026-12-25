package com.cookly.config;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.cookly.media.config.MediaProperties;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.util.Timeout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

import java.util.Map;

/**
 * Registers externalized media configuration, fail-fast startup validation, and conditional
 * Cloudinary HTTP5 client wiring when {@code app.media.enabled=true}.
 */
@Configuration
@EnableConfigurationProperties(MediaProperties.class)
public class CloudinaryConfig {

    private static final Logger log = LoggerFactory.getLogger(CloudinaryConfig.class);
    private static final int MAX_TOTAL_CONNECTIONS = 50;
    private static final int MAX_CONNECTIONS_PER_ROUTE = 20;

    @Bean
    public InitializingBean mediaPropertiesStartupValidator(
            MediaProperties mediaProperties,
            Environment environment
    ) {
        return () -> {
            boolean prodProfile = environment.acceptsProfiles(Profiles.of("prod", "production"));
            boolean allowTestValues = environment.acceptsProfiles(Profiles.of("test"));
            mediaProperties.validateConfiguration(prodProfile, allowTestValues);
            log.info(
                    "Media configuration validated (enabled={}, strictAssetVerification={}, rootFolder={}, folderMode={}, secure={}, connectTimeoutSeconds={}, readTimeoutSeconds={}, uploadLeaseSeconds={}, cleanupEnabled={})",
                    mediaProperties.isEnabled(),
                    mediaProperties.isStrictAssetVerification(),
                    mediaProperties.getNormalizedRootFolder(),
                    mediaProperties.getCloudinary().getFolderMode(),
                    mediaProperties.getCloudinary().isSecure(),
                    mediaProperties.getCloudinary().getConnectTimeoutSeconds(),
                    mediaProperties.getCloudinary().getReadTimeoutSeconds(),
                    mediaProperties.getUploadLeaseSeconds(),
                    mediaProperties.getCleanup().isEnabled()
            );
        };
    }

    /**
     * Explicit Apache HttpClient 5 connection manager enforcing distinct connectTimeout and socket/readTimeout.
     * Kept separate from {@code Configuration.timeout} because Cloudinary {@code UploaderStrategy} overrides
     * {@code RequestConfig.connectTimeout} with {@code timeout} whenever {@code timeout > 0}.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "app.media", name = "enabled", havingValue = "true")
    public PoolingHttpClientConnectionManager cloudinaryHttpConnectionManager(MediaProperties mediaProperties) {
        MediaProperties.CloudinaryProperties cloudinaryProps = mediaProperties.getCloudinary();
        Timeout connectTimeout = Timeout.ofSeconds(cloudinaryProps.getConnectTimeoutSeconds());
        Timeout socketTimeout = Timeout.ofSeconds(cloudinaryProps.getReadTimeoutSeconds());

        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(connectTimeout)
                .setSocketTimeout(socketTimeout)
                .build();
        SocketConfig socketConfig = SocketConfig.custom()
                .setSoTimeout(socketTimeout)
                .build();

        return PoolingHttpClientConnectionManagerBuilder.create()
                .setDefaultConnectionConfig(connectionConfig)
                .setDefaultSocketConfig(socketConfig)
                .setMaxConnTotal(MAX_TOTAL_CONNECTIONS)
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_ROUTE)
                .build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "app.media", name = "enabled", havingValue = "true")
    public Cloudinary cloudinary(
            MediaProperties mediaProperties,
            PoolingHttpClientConnectionManager cloudinaryHttpConnectionManager,
            Environment environment
    ) {
        boolean prodProfile = environment.acceptsProfiles(Profiles.of("prod", "production"));
        boolean allowTestValues = environment.acceptsProfiles(Profiles.of("test"));
        mediaProperties.validateConfiguration(prodProfile, allowTestValues);

        MediaProperties.CloudinaryProperties cloudinaryProps = mediaProperties.getCloudinary();
        Map<String, Object> config = ObjectUtils.asMap(
                "cloud_name", cloudinaryProps.getCloudName().trim(),
                "api_key", cloudinaryProps.getApiKey().trim(),
                "api_secret", cloudinaryProps.getApiSecret().trim(),
                "secure", true,
                // Configuration.update(Map) only copies nested entries under "properties" into Configuration.properties
                "properties", ObjectUtils.asMap("connectionManager", cloudinaryHttpConnectionManager)
        );
        return new Cloudinary(config);
    }
}
