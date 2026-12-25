package com.cookly.media.controller;

import com.cookly.auth.ratelimit.RateLimitKeyGenerator;
import com.cookly.auth.ratelimit.RateLimitScope;
import com.cookly.auth.security.JwtService;
import com.cookly.auth.security.RateLimitProperties;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.rate-limit.enabled=true",
        "app.security.rate-limit.hmac-secret=Y29va2x5LXRlc3Qtb25seS1yYXRlLWxpbWl0LWhtYWMta2V5LTIwMjYtMzJieXRlcyE=",
        "app.security.trusted-proxy.cidrs=10.0.0.0/8",
        "app.security.rate-limit.policies.media-upload-user.capacity=2",
        "app.security.rate-limit.policies.media-upload-user.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.media-upload-user.cooldown-seconds=0",
        "app.security.rate-limit.policies.media-upload-ip.capacity=4",
        "app.security.rate-limit.policies.media-upload-ip.refill-rate-per-second=0.01",
        "app.security.rate-limit.policies.media-upload-ip.cooldown-seconds=0"
})
class MediaRateLimitPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitKeyGenerator keyGenerator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.update("DELETE FROM rate_limit_buckets");
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldEnforcePostgresTokenBucketAndReturn429WithRetryAfterAndHashedKeys() throws Exception {
        UserResponse user = userService.createUser(
                new CreateUserRequest("wp07c.ratelimit@cookly.vn", null, "StrongPass!99", "Rate Chef")
        );
        createdUserIds.add(user.id());
        String token = jwtService.generateAccessToken(user.id(), Set.of(RoleName.USER), 0L);

        byte[] pngBytes = createPngBytes(32, 32);
        MockMultipartFile file = new MockMultipartFile("file", "dish.png", "image/png", pngBytes);

        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullId + ".png",
                            "png", 32, 32, pngBytes.length
                    );
                });

        String trustedProxyPeer = "10.0.1.50";
        String clientIp = "203.0.113.77";

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(multipart("/api/v1/media/images")
                            .file(file)
                            .param("scope", "RECIPE_IMAGE")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .header("X-Forwarded-For", clientIp)
                            .with(req -> {
                                req.setRemoteAddr(trustedProxyPeer);
                                return req;
                            }))
                    .andExpect(status().isCreated());
        }

        // 3rd request hits USER bucket capacity=2 and returns HTTP 429 + Retry-After + Cache-Control: no-store
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Forwarded-For", clientIp)
                        .with(req -> {
                            req.setRemoteAddr(trustedProxyPeer);
                            return req;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        String expectedUserBucket = keyGenerator.deriveStorageBucketKey(
                rateLimitProperties.getPolicies().toMediaUploadUserPolicy(),
                RateLimitScope.USER,
                user.id().toString()
        );
        String expectedIpBucket = keyGenerator.deriveStorageBucketKey(
                rateLimitProperties.getPolicies().toMediaUploadIpPolicy(),
                RateLimitScope.IP,
                clientIp
        );

        List<String> bucketKeys = jdbcTemplate.queryForList(
                "SELECT bucket_key FROM rate_limit_buckets",
                String.class
        );
        assertThat(bucketKeys).contains(expectedUserBucket, expectedIpBucket);
        assertThat(bucketKeys).allSatisfy(k -> {
            assertThat(k).doesNotContain(clientIp);
            assertThat(k).doesNotContain(user.id().toString());
        });
    }

    private static byte[] createPngBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.ORANGE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
