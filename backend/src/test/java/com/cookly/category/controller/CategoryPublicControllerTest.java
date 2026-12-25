package com.cookly.category.controller;

import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.service.CategoryService;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.ResourceNotFoundException;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class CategoryPublicControllerTest {

    @Mock
    private CategoryService categoryService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CategoryPublicController controller = new CategoryPublicController(categoryService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldListActiveCategoriesWithDefaultPaginationAndCustomSort() throws Exception {
        CategorySummaryResponse dto = new CategorySummaryResponse(
                UUID.randomUUID(),
                "MON_NUOC",
                "Món Nước",
                "mon-nuoc",
                "Phở và bún",
                "https://res.cloudinary.com/demo/mon-nuoc.jpg",
                1
        );
        when(categoryService.listActiveCategories(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(dto), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/categories")
                        .param("sort", "name,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].slug").value("mon-nuoc"))
                .andExpect(jsonPath("$.meta.totalElements").value(1))
                .andExpect(jsonPath("$.meta.size").value(20));

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(categoryService).listActiveCategories(captor.capture());
        assertThat(captor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.desc("name")));
    }

    @Test
    void shouldRejectDisallowedSortFieldBeforeCallingService() throws Exception {
        mockMvc.perform(get("/api/v1/categories")
                        .param("sort", "deletedAt,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        verifyNoInteractions(categoryService);
    }

    @Test
    void shouldReturnCategoryBySlugOrNotFoundError() throws Exception {
        when(categoryService.getActiveBySlug("missing")).thenThrow(new ResourceNotFoundException("Category not found"));

        mockMvc.perform(get("/api/v1/categories/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }
}
