package com.cookly.media.controller;

import com.cookly.auth.security.JwtService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.DisabledMediaStorageProvider;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.repository.MediaAssetRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.media.enabled=false",
        "app.media.strict-asset-verification=true"
})
class MediaDisabledProviderIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MediaStorageProvider mediaStorageProvider;

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE uploaded_by = ?", userId);
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldReturn503WhenCloudinaryDisabledWhileKeepingWp06ApisUnaffectedByStrictVerificationFlag() throws Exception {
        assertThat(mediaStorageProvider).isInstanceOf(DisabledMediaStorageProvider.class);

        UserResponse user = userService.createUser(
                new CreateUserRequest("wp07c.disabled@cookly.vn", null, "StrongPass!99", "Disabled Chef")
        );
        createdUserIds.add(user.id());
        String token = jwtService.generateAccessToken(user.id(), Set.of(RoleName.USER), 0L);

        byte[] pngBytes = createPngBytes(32, 32);
        MockMultipartFile file = new MockMultipartFile("file", "dish.png", "image/png", pngBytes);

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_STORAGE_DISABLED"));

        List<MediaAsset> rows = mediaAssetRepository.findAllByUploadedByAndStatus(user.id(), MediaAssetStatus.DELETED);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getLastError()).contains("MEDIA_STORAGE_DISABLED");

        // Verify WP06 public discovery remains unaffected by strictAssetVerification=true in WP07-C.
        mockMvc.perform(get("/api/v1/recipes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    private static byte[] createPngBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
