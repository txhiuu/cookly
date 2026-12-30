package com.cookly.admin.controller;

import com.cookly.admin.service.AdminUserService;
import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminUserControllerTest {

    @Mock
    private AdminUserService adminUserService;

    private MockMvc mockMvc;
    private UUID adminId;

    @BeforeEach
    void setUp() {
        AdminUserController controller = new AdminUserController(adminUserService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        adminId = UUID.randomUUID();
        CooklyUserPrincipal principal = mock(CooklyUserPrincipal.class);
        lenient().when(principal.getId()).thenReturn(adminId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                )
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldRequireAdminRoleViaPreAuthorizeAnnotation() {
        PreAuthorize annotation = AdminUserController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void shouldDelegateUserListingFilteringDetailAndMutations() throws Exception {
        UUID targetId = UUID.randomUUID();
        UserResponse userDto = new UserResponse(
                targetId,
                "chef@cookly.vn",
                "chef_cookly",
                "Chef Cookly",
                null,
                null,
                UserStatus.ACTIVE,
                true,
                Instant.now(),
                Instant.now(),
                Set.of(RoleName.USER),
                Instant.now(),
                Instant.now(),
                0L
        );

        when(adminUserService.searchUsers(eq("chef"), eq(UserStatus.ACTIVE), eq(RoleName.USER), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(userDto), PageRequest.of(0, 20), 1));
        when(adminUserService.getUser(targetId)).thenReturn(userDto);
        when(adminUserService.updateUserStatus(targetId, UserStatus.LOCKED, 0L, adminId)).thenReturn(userDto);
        when(adminUserService.replaceUserRoles(targetId, Set.of(RoleName.USER, RoleName.ADMIN), 0L, adminId)).thenReturn(userDto);

        mockMvc.perform(get("/api/v1/admin/users")
                        .param("q", "chef")
                        .param("status", "ACTIVE")
                        .param("role", "USER")
                        .param("emailVerified", "true")
                        .param("sort", "email,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].email").value("chef@cookly.vn"))
                .andExpect(jsonPath("$.data[0].adminVersion").value(0))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(adminUserService).searchUsers(
                eq("chef"), eq(UserStatus.ACTIVE), eq(RoleName.USER), eq(true), pageableCaptor.capture()
        );
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("email")));

        mockMvc.perform(get("/api/v1/admin/users/{id}", targetId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(targetId.toString()))
                .andExpect(jsonPath("$.data.adminVersion").value(0));

        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk());
        verify(adminUserService).updateUserStatus(targetId, UserStatus.LOCKED, 0L, adminId);

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", targetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\",\"ADMIN\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isOk());
        verify(adminUserService).replaceUserRoles(targetId, Set.of(RoleName.USER, RoleName.ADMIN), 0L, adminId);
    }

    @Test
    void shouldRejectDisallowedSortMissingOrNegativeAdminVersionEmptyRolesAndMapErrors() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users").param("sort", "passwordHash,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Missing or negative expectedAdminVersion MUST be rejected (400 VALIDATION_ERROR)
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":-2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("expectedAdminVersion"));

        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[],\"expectedAdminVersion\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        verifyNoInteractions(adminUserService);

        when(adminUserService.updateUserStatus(adminId, UserStatus.LOCKED, 0L, adminId))
                .thenThrow(new UnprocessableEntityException("SELF_ADMIN_ACTION_NOT_ALLOWED", "Self lock disallowed"));
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", adminId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"LOCKED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("SELF_ADMIN_ACTION_NOT_ALLOWED"));

        UUID otherAdminId = UUID.randomUUID();
        when(adminUserService.replaceUserRoles(otherAdminId, Set.of(RoleName.USER), 0L, adminId))
                .thenThrow(new ConflictException("LAST_ACTIVE_ADMIN_REQUIRED", "Last admin"));
        mockMvc.perform(put("/api/v1/admin/users/{id}/roles", otherAdminId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"USER\"],\"expectedAdminVersion\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("LAST_ACTIVE_ADMIN_REQUIRED"));

        UUID staleTargetId = UUID.randomUUID();
        when(adminUserService.updateUserStatus(staleTargetId, UserStatus.DISABLED, 1L, adminId))
                .thenThrow(new ConflictException("USER_VERSION_CONFLICT", "Stale admin version"));
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", staleTargetId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\",\"expectedAdminVersion\":1}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("USER_VERSION_CONFLICT"));

        SecurityContextHolder.clearContext();
        mockMvc.perform(patch("/api/v1/admin/users/{id}/status", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\",\"expectedAdminVersion\":0}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));
    }
}
