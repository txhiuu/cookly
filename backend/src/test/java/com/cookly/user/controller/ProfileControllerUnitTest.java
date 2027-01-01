package com.cookly.user.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.user.dto.UpdateUserProfileRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.security.UserRateLimitGuard;
import com.cookly.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ProfileControllerUnitTest {

    @Mock
    private UserService userService;

    @Mock
    private UserRateLimitGuard userRateLimitGuard;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        ProfileController controller = new ProfileController(userService, userRateLimitGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldRejectUnauthenticatedRequestsToProfile() throws Exception {
        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"Guest"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        verifyNoInteractions(userService, userRateLimitGuard);
    }

    @Test
    void shouldUsePrincipalIdOnlyRunRateLimitFirstAndMapConflictsAndValidationErrors() throws Exception {
        UUID principalId = UUID.randomUUID();
        setAuthenticatedPrincipal(principalId);

        UserResponse response = new UserResponse(
                principalId,
                "chef@cookly.vn",
                "chef_minh",
                "Đầu Bếp Minh",
                null,
                "Yêu món Bắc",
                UserStatus.ACTIVE,
                true,
                Instant.now(),
                Instant.now(),
                Set.of(RoleName.USER),
                Instant.now(),
                Instant.now(),
                0L
        );

        when(userService.getById(principalId)).thenReturn(response);
        mockMvc.perform(get("/api/v1/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(principalId.toString()))
                .andExpect(jsonPath("$.data.username").value("chef_minh"));

        when(userService.updateProfile(eq(principalId), any(UpdateUserProfileRequest.class))).thenReturn(response);

        // Even if payload contains spoofed userId, controller binds only UpdateUserProfileRequest and uses principalId
        UUID spoofedOtherUserId = UUID.randomUUID();
        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "userId": "%s",
                                  "username": "chef_minh",
                                  "fullName": "Đầu Bếp Minh",
                                  "bio": "Yêu món Bắc",
                                  "avatarUrl": null
                                }
                                """.formatted(spoofedOtherUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(principalId.toString()));

        InOrder order = inOrder(userRateLimitGuard, userService);
        order.verify(userRateLimitGuard).guardProfileWrite(eq(principalId), any(HttpServletRequest.class));
        order.verify(userService).updateProfile(eq(principalId), any(UpdateUserProfileRequest.class));

        // Bean validation failure (invalid username & blank fullName)
        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"ab","fullName":" "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Duplicate username conflict
        when(userService.updateProfile(eq(principalId), any(UpdateUserProfileRequest.class)))
                .thenThrow(new DuplicateResourceException("USERNAME_ALREADY_EXISTS", "Username is already taken"));
        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"taken_chef","fullName":"Đầu Bếp Minh"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USERNAME_ALREADY_EXISTS"));

        // Rate limit exceeded -> 429 before service call
        doThrow(new TooManyRequestsException(30))
                .when(userRateLimitGuard).guardProfileWrite(eq(principalId), any(HttpServletRequest.class));
        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"chef_minh","fullName":"Đầu Bếp Minh"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        // Html injection error
        doThrow(new BadRequestException("INVALID_TEXT_INPUT", "Invalid HTML"))
                .when(userRateLimitGuard).guardProfileWrite(eq(principalId), any(HttpServletRequest.class));
        mockMvc.perform(put("/api/v1/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"chef_minh","fullName":"Đầu Bếp"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_TEXT_INPUT"));

        verify(userService).getById(principalId);
    }

    private void setAuthenticatedPrincipal(UUID userId) {
        User user = new User("chef@cookly.vn", "chef_minh", "$2a$10$hash", "Đầu Bếp Minh");
        ReflectionTestUtils.setField(user, "id", userId);
        Role role = new Role(RoleName.USER, "USER");
        ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
        user.assignRole(role);
        CooklyUserPrincipal principal = CooklyUserPrincipal.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );
    }
}
