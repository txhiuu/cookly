package com.cookly.category.controller;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.dto.UpdateCategoryRequest;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.category.service.CategoryService;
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
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CategoryAdminControllerTest {

    @Mock
    private CategoryService categoryService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CategoryAdminController controller = new CategoryAdminController(categoryService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldRequireAdminRoleViaPreAuthorizeAnnotation() {
        PreAuthorize annotation = CategoryAdminController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void shouldDelegateAdminCrudAndListOperationsToCategoryService() throws Exception {
        UUID id = UUID.randomUUID();
        CategoryResponse dto = new CategoryResponse(
                id, "MON_NUOC", "Món Nước", "mon-nuoc", "Mô tả",
                "https://res.cloudinary.com/demo/mon-nuoc.jpg", "cat/mon-nuoc", 1, true,
                Instant.now(), Instant.now()
        );

        when(categoryService.searchCategories(eq("nuoc"), eq(false), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(dto), PageRequest.of(0, 20), 1));
        when(categoryService.getById(id)).thenReturn(dto);
        when(categoryService.create(any(CreateCategoryRequest.class))).thenReturn(dto);
        when(categoryService.update(eq(id), any(UpdateCategoryRequest.class))).thenReturn(dto);
        when(categoryService.updateStatus(id, false)).thenReturn(
                new CategoryResponse(id, "MON_NUOC", "Món Nước", "mon-nuoc", "Mô tả",
                        "https://res.cloudinary.com/demo/mon-nuoc.jpg", "cat/mon-nuoc", 1, false,
                        dto.createdAt(), dto.updatedAt())
        );

        mockMvc.perform(get("/api/v1/admin/categories")
                        .param("q", "nuoc")
                        .param("active", "false")
                        .param("sort", "code,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("MON_NUOC"));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(categoryService).searchCategories(eq("nuoc"), eq(false), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.desc("code")));

        mockMvc.perform(get("/api/v1/admin/categories/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id.toString()));

        mockMvc.perform(post("/api/v1/admin/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"MON_NUOC","name":"Món Nước","description":"Mô tả"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/admin/categories/" + id)))
                .andExpect(jsonPath("$.data.id").value(id.toString()));

        mockMvc.perform(put("/api/v1/admin/categories/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"MON_NUOC","name":"Món Nước","description":"Mô tả"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("MON_NUOC"));

        mockMvc.perform(patch("/api/v1/admin/categories/{id}/status", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(delete("/api/v1/admin/categories/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(categoryService).softDelete(id);
    }

    @Test
    void shouldRejectDisallowedAdminCategorySortFieldBeforeServiceCall() throws Exception {
        mockMvc.perform(get("/api/v1/admin/categories").param("sort", "deletedAt,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        verifyNoInteractions(categoryService);
    }
}
