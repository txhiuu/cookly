package com.cookly.ingredient.controller;

import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.service.IngredientService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class IngredientPublicControllerTest {

    @Mock
    private IngredientService ingredientService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        IngredientPublicController controller = new IngredientPublicController(ingredientService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldForwardSearchParametersAndDefaultAutocompletePageSize() throws Exception {
        IngredientSummaryResponse dto = new IngredientSummaryResponse(
                UUID.randomUUID(),
                "THIT_BO",
                "Thịt bò",
                "MEAT_SEAFOOD",
                "g",
                List.of("g", "kg"),
                null
        );
        when(ingredientService.searchActiveIngredients(eq("thit bo"), eq("MEAT_SEAFOOD"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(dto), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/ingredients")
                        .param("q", "thit bo")
                        .param("ingredientGroup", "MEAT_SEAFOOD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].code").value("THIT_BO"))
                .andExpect(jsonPath("$.meta.size").value(10));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(ingredientService).searchActiveIngredients(eq("thit bo"), eq("MEAT_SEAFOOD"), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(10);
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("name")));
    }

    @Test
    void shouldRejectDisallowedPublicSortFieldBeforeCallingService() throws Exception {
        mockMvc.perform(get("/api/v1/ingredients")
                        .param("sort", "normalizedName,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        verifyNoInteractions(ingredientService);
    }
}
