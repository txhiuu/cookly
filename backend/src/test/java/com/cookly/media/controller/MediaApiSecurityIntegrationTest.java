package com.cookly.media.controller;

import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.JwtService;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MediaApiSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    @AfterEach
    void cleanup() {
        reset(mediaStorageProvider);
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
    void shouldEnforceNoPublicAccessRbacForgedClaimsOwnerDiscardAndAttachedConflict() throws Exception {
        byte[] validPng = createPngBytes(48, 36);
        MockMultipartFile pngFile = new MockMultipartFile("file", "pho.png", "image/png", validPng);

        // 1. GUEST has no access to media upload or staged delete (401)
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        UserResponse owner = createUser("wp07c.sec.owner@cookly.vn", "Media Owner");
        UserResponse other = createUser("wp07c.sec.other@cookly.vn", "Media Other");
        UserResponse admin = createAdmin("wp07c.sec.admin@cookly.vn", "Media Admin");

        String ownerToken = jwtService.generateAccessToken(owner.id(), Set.of(RoleName.USER), 0L);
        String otherToken = jwtService.generateAccessToken(other.id(), Set.of(RoleName.USER), 0L);
        String forgedAdminToken = buildForgedAdminJwt(other.id());
        String adminToken = jwtService.generateAccessToken(admin.id(), Set.of(RoleName.USER, RoleName.ADMIN), 0L);

        // 2. USER (even with forged JWT admin claim) cannot upload CATEGORY_IMAGE or INGREDIENT_IMAGE
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "CATEGORY_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + forgedAdminToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_FORBIDDEN"));

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "INGREDIENT_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_FORBIDDEN"));

        // 3. Invalid image payload (SVG claiming JPEG) rejected cleanly with 400
        MockMultipartFile svgAsJpg = new MockMultipartFile(
                "file", "bad.jpg", "image/jpeg",
                "<svg><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8)
        );
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(svgAsJpg)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_UNSUPPORTED_FORMAT"));

        // 4. USER uploads valid RECIPE_IMAGE -> 201 STAGED
        when(mediaStorageProvider.uploadImage(any(byte[].class), anyString(), anyString()))
                .thenAnswer(inv -> {
                    String fullId = inv.getArgument(1) + "/" + inv.getArgument(2);
                    return new MediaUploadResult(
                            fullId,
                            "https://res.cloudinary.com/demo/image/upload/v1/" + fullId + ".png",
                            "png", 48, 36, validPng.length
                    );
                });

        MvcResult uploadResult = mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.status").value("STAGED"))
                .andExpect(jsonPath("$.data.scope").value("RECIPE_IMAGE"))
                .andReturn();

        JsonNode body = objectMapper.readTree(uploadResult.getResponse().getContentAsString());
        UUID ownerAssetId = UUID.fromString(body.path("data").path("assetId").asString());
        String ownerPublicId = body.path("data").path("publicId").asString();

        // 5. Non-owner USER cannot discard owner's STAGED asset (403)
        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", ownerAssetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));

        // 6. Owner successfully discards STAGED asset (200 -> DELETED)
        when(mediaStorageProvider.destroyImage(ownerPublicId))
                .thenReturn(new MediaDeleteResult(ownerPublicId, true, false, "ok"));

        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", ownerAssetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        assertThat(mediaAssetRepository.findById(ownerAssetId).orElseThrow().getStatus())
                .isEqualTo(MediaAssetStatus.DELETED);

        // 7. ADMIN uploads CATEGORY_IMAGE -> 201, mark ATTACHED -> DELETE returns 409 CONFLICT
        MvcResult adminUpload = mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "CATEGORY_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.scope").value("CATEGORY_IMAGE"))
                .andReturn();
        UUID attachedAssetId = UUID.fromString(
                objectMapper.readTree(adminUpload.getResponse().getContentAsString())
                        .path("data").path("assetId").asString()
        );

        transactionTemplate.executeWithoutResult(status -> {
            MediaAsset asset = mediaAssetRepository.findById(attachedAssetId).orElseThrow();
            asset.markAttached(Instant.now());
            mediaAssetRepository.saveAndFlush(asset);
        });

        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", attachedAssetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_ALREADY_ATTACHED"));

        // 8. LOCKED account rejected with 403 by JwtAuthenticationFilter
        transactionTemplate.executeWithoutResult(status -> {
            var lockedUser = userRepository.findById(owner.id()).orElseThrow();
            lockedUser.setStatus(UserStatus.LOCKED);
            userRepository.saveAndFlush(lockedUser);
        });
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(pngFile)
                        .param("scope", "RECIPE_IMAGE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCOUNT_LOCKED"));
    }

    private String buildForgedAdminJwt(UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(jwtProperties.getIssuer())
                .audience().add(jwtProperties.getAudience()).and()
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .claim("auth_version", 0L)
                .claim("roles", List.of("USER", "ADMIN"))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.getSecret())), Jwts.SIG.HS256)
                .compact();
    }

    private UserResponse createUser(String email, String fullName) {
        UserResponse created = userService.createUser(new CreateUserRequest(email, null, "StrongPass!99", fullName));
        createdUserIds.add(created.id());
        return created;
    }

    private UserResponse createAdmin(String email, String fullName) {
        UserResponse created = createUser(email, fullName);
        userService.assignRole(created.id(), RoleName.ADMIN);
        return created;
    }

    private static byte[] createPngBytes(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(180, 75, 25));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
