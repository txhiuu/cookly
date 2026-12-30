package com.cookly.admin.controller;

import com.cookly.admin.dto.AdminDashboardSummaryResponse;
import com.cookly.admin.service.AdminDashboardService;
import com.cookly.common.exception.GlobalExceptionHandler;
import jakarta.validation.Validation;
import jakarta.validation.executable.ExecutableValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminDashboardControllerTest {

    @Mock
    private AdminDashboardService adminDashboardService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AdminDashboardController controller = new AdminDashboardController(adminDashboardService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldRequireAdminRoleViaPreAuthorizeAnnotation() {
        PreAuthorize annotation = AdminDashboardController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void shouldReturnDashboardSummaryWithDefaultAndBoundedQueueLimit() throws Exception {
        AdminDashboardSummaryResponse summary = new AdminDashboardSummaryResponse(
                new AdminDashboardSummaryResponse.RecipeStats(
                        12, 2, 3, 5, 1, 1, 2,
                        new AdminDashboardSummaryResponse.RecipeSourceStats(4, 3, 5)
                ),
                new AdminDashboardSummaryResponse.UserStats(10, 8, 1, 1, 7, 2),
                new AdminDashboardSummaryResponse.CatalogStats(6, 5, 1, 30, 28, 2),
                new AdminDashboardSummaryResponse.MediaStats(15, 1, 2, 10, 1, 1, 0),
                List.of()
        );
        when(adminDashboardService.getSummary(5)).thenReturn(summary);
        when(adminDashboardService.getSummary(10)).thenReturn(summary);

        mockMvc.perform(get("/api/v1/admin/dashboard/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.recipes.published").value(5))
                .andExpect(jsonPath("$.data.recipes.archived").value(1))
                .andExpect(jsonPath("$.data.recipes.softDeleted").value(2))
                .andExpect(jsonPath("$.data.users.activeAdmins").value(2))
                .andExpect(jsonPath("$.data.media.attached").value(10));
        verify(adminDashboardService).getSummary(5);

        mockMvc.perform(get("/api/v1/admin/dashboard/summary").param("queueLimit", "10"))
                .andExpect(status().isOk());
        verify(adminDashboardService).getSummary(10);
    }

    @Test
    void shouldRejectOutOfRangeQueueLimit() throws Exception {
        AdminDashboardController controller = new AdminDashboardController(adminDashboardService);
        ExecutableValidator executableValidator = Validation.buildDefaultValidatorFactory()
                .getValidator()
                .forExecutables();
        Method method = AdminDashboardController.class.getMethod("getSummary", int.class);

        assertThat(executableValidator.validateParameters(controller, method, new Object[]{0})).isNotEmpty();
        assertThat(executableValidator.validateParameters(controller, method, new Object[]{21})).isNotEmpty();
        assertThat(executableValidator.validateParameters(controller, method, new Object[]{5})).isEmpty();

        verifyNoInteractions(adminDashboardService);
    }
}
