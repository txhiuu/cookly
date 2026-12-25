package com.cookly.media.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.security.MediaRateLimitGuard;
import com.cookly.media.service.MediaService;
import com.cookly.media.validation.ImageValidationException;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class MediaControllerTest {

    @Mock
    private MediaService mediaService;

    @Mock
    private MediaRateLimitGuard mediaRateLimitGuard;

    private MockMvc mockMvc;
    private UUID currentUserId;

    @BeforeEach
    void setUp() {
        MediaController controller = new MediaController(mediaService, mediaRateLimitGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        setAuthenticatedPrincipal(RoleName.USER);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldDeclareIsAuthenticatedOnController() {
        PreAuthorize annotation = MediaController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("isAuthenticated()");
    }

    @Test
    void shouldReturnUnauthorizedWhenGuestPrincipalIsMissing() throws Exception {
        SecurityContextHolder.clearContext();
        MockMultipartFile file = new MockMultipartFile("file", "dish.jpg", "image/jpeg", new byte[]{1, 2, 3});

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        verifyNoInteractions(mediaService, mediaRateLimitGuard);
    }

    @Test
    void shouldAllowUserToUploadRecipeImage201AndAdminAllScopes() throws Exception {
        UUID assetId = UUID.randomUUID();
        MediaUploadResponse response = new MediaUploadResponse(
                assetId,
                "cookly/test/recipes/2026/12/uuid-1",
                "https://res.cloudinary.com/demo/image/upload/v1/cookly/test/recipes/2026/12/uuid-1.jpg",
                "jpg",
                1200,
                800,
                25000L,
                MediaAssetScope.RECIPE_IMAGE,
                MediaAssetStatus.STAGED,
                Instant.parse("2026-12-26T10:15:30Z")
        );
        when(mediaService.uploadStaged(eq(currentUserId), eq(false), eq(MediaAssetScope.RECIPE_IMAGE), any()))
                .thenReturn(response);

        MockMultipartFile file = new MockMultipartFile("file", "dish.jpg", "image/jpeg", new byte[]{1, 2, 3});
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("/api/v1/media/images/staged/" + assetId)))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.assetId").value(assetId.toString()))
                .andExpect(jsonPath("$.data.status").value("STAGED"))
                .andExpect(jsonPath("$.data.scope").value("RECIPE_IMAGE"));

        verify(mediaRateLimitGuard).guardUpload(eq(currentUserId), any(HttpServletRequest.class));

        setAuthenticatedPrincipal(RoleName.ADMIN);
        MediaUploadResponse adminCategoryRes = new MediaUploadResponse(
                assetId,
                "cookly/test/categories/2026/12/uuid-2",
                "https://res.cloudinary.com/demo/image/upload/v1/cat.png",
                "png",
                512,
                512,
                12000L,
                MediaAssetScope.CATEGORY_IMAGE,
                MediaAssetStatus.STAGED,
                Instant.parse("2026-12-26T10:15:30Z")
        );
        when(mediaService.uploadStaged(eq(currentUserId), eq(true), eq(MediaAssetScope.CATEGORY_IMAGE), any()))
                .thenReturn(adminCategoryRes);

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file)
                        .param("scope", "CATEGORY_IMAGE"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.scope").value("CATEGORY_IMAGE"));
    }

    @Test
    void shouldRejectUserUploadingCategoryScopeInvalidMultipartOversizedUnsupportedAndRateLimited() throws Exception {
        MockMultipartFile file1 = new MockMultipartFile("file", "cat.png", "image/png", new byte[]{1, 2});
        MockMultipartFile file2 = new MockMultipartFile("file", "cat2.png", "image/png", new byte[]{3, 4});

        when(mediaService.uploadStaged(eq(currentUserId), eq(false), eq(MediaAssetScope.CATEGORY_IMAGE), any()))
                .thenThrow(new ForbiddenException("MEDIA_SCOPE_FORBIDDEN", "Only administrators may upload CATEGORY_IMAGE assets"));
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .param("scope", "CATEGORY_IMAGE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_SCOPE_FORBIDDEN"));

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .file(file2)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_MULTIPLE_FILES_NOT_ALLOWED"));

        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .param("scope", "USER_AVATAR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_MEDIA_SCOPE"));

        mockMvc.perform(multipart("/api/v1/media/images")
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_FILE_REQUIRED"));

        when(mediaService.uploadStaged(eq(currentUserId), eq(false), eq(MediaAssetScope.RECIPE_IMAGE), any()))
                .thenThrow(new ImageValidationException(HttpStatus.PAYLOAD_TOO_LARGE, "MEDIA_FILE_TOO_LARGE", "Too large"));
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_FILE_TOO_LARGE"));

        when(mediaService.uploadStaged(eq(currentUserId), eq(false), eq(MediaAssetScope.RECIPE_IMAGE), any()))
                .thenThrow(new ImageValidationException(HttpStatus.BAD_REQUEST, "MEDIA_UNSUPPORTED_FORMAT", "Unsupported"));
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_UNSUPPORTED_FORMAT"));

        doThrow(new TooManyRequestsException(42L))
                .when(mediaRateLimitGuard)
                .guardUpload(eq(currentUserId), any(HttpServletRequest.class));
        mockMvc.perform(multipart("/api/v1/media/images")
                        .file(file1)
                        .param("scope", "RECIPE_IMAGE"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "42"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        var req = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/v1/media/images");
        var maxExResp = new GlobalExceptionHandler().handleMaxUploadSizeExceeded(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(6_291_456L),
                req
        );
        assertThat(maxExResp.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(maxExResp.getBody()).isNotNull();
        assertThat(maxExResp.getBody().errorCode()).isEqualTo("MEDIA_FILE_TOO_LARGE");
    }

    @Test
    void shouldHandleDiscardStagedAssetStates() throws Exception {
        UUID assetId = UUID.randomUUID();
        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", assetId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true));
        verify(mediaService).discardStagedAsset(currentUserId, false, assetId);

        doThrow(new ForbiddenException("MEDIA_ASSET_FORBIDDEN", "Not owner"))
                .when(mediaService).discardStagedAsset(currentUserId, false, assetId);
        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", assetId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_FORBIDDEN"));

        doThrow(new ConflictException("MEDIA_ASSET_ALREADY_ATTACHED", "Attached"))
                .when(mediaService).discardStagedAsset(currentUserId, false, assetId);
        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", assetId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_ALREADY_ATTACHED"));

        doThrow(new ResourceNotFoundException("MEDIA_ASSET_NOT_FOUND", "Not found"))
                .when(mediaService).discardStagedAsset(currentUserId, false, assetId);
        mockMvc.perform(delete("/api/v1/media/images/staged/{assetId}", assetId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("MEDIA_ASSET_NOT_FOUND"));
    }

    private void setAuthenticatedPrincipal(RoleName roleName) {
        currentUserId = UUID.randomUUID();
        User user = new User("media@cookly.vn", "media_u", "$2a$10$hash", "Media User");
        ReflectionTestUtils.setField(user, "id", currentUserId);
        Role role = new Role(roleName, roleName.name());
        ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
        user.assignRole(role);

        CooklyUserPrincipal principal = CooklyUserPrincipal.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );
    }
}
