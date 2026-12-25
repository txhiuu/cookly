package com.cookly.ingredient.controller;

import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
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
class IngredientAdminControllerTest {

    @Mock
    private IngredientService ingredientService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        IngredientAdminController controller = new IngredientAdminController(ingredientService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void shouldRequireAdminRoleViaPreAuthorizeAnnotation() {
        PreAuthorize annotation = IngredientAdminController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void shouldDelegateAdminIngredientOperationsToIngredientService() throws Exception {
        UUID id = UUID.randomUUID();
        IngredientResponse dto = new IngredientResponse(
                id, "THIT_BO", "Thịt bò", "thit bo", "MEAT_SEAFOOD",
                "g", List.of("g", "kg"), null, null, true, Instant.now(), Instant.now()
        );

        when(ingredientService.searchIngredients(eq("bo"), eq("MEAT_SEAFOOD"), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(dto), PageRequest.of(0, 20), 1));
        when(ingredientService.getById(id)).thenReturn(dto);
        when(ingredientService.create(any(CreateIngredientRequest.class))).thenReturn(dto);
        when(ingredientService.update(eq(id), any(UpdateIngredientRequest.class))).thenReturn(dto);
        when(ingredientService.updateStatus(id, false)).thenReturn(
                new IngredientResponse(id, "THIT_BO", "Thịt bò", "thit bo", "MEAT_SEAFOOD",
                        "g", List.of("g", "kg"), null, null, false, dto.createdAt(), dto.updatedAt())
        );

        mockMvc.perform(get("/api/v1/admin/ingredients")
                        .param("q", "bo")
                        .param("ingredientGroup", "MEAT_SEAFOOD")
                        .param("active", "true")
                        .param("sort", "ingredientGroup,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("THIT_BO"));

        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(ingredientService).searchIngredients(eq("bo"), eq("MEAT_SEAFOOD"), eq(true), pageableCaptor.capture());
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.desc("ingredientGroup")));

        mockMvc.perform(get("/api/v1/admin/ingredients/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.normalizedName").value("thit bo"));

        mockMvc.perform(post("/api/v1/admin/ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"THIT_BO","name":"Thịt bò","ingredientGroup":"MEAT_SEAFOOD","defaultUnit":"g","allowedUnits":["kg"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/admin/ingredients/" + id)));

        mockMvc.perform(put("/api/v1/admin/ingredients/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"THIT_BO","name":"Thịt bò","ingredientGroup":"MEAT_SEAFOOD","defaultUnit":"g","allowedUnits":["kg"]}
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/ingredients/{id}/status", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(delete("/api/v1/admin/ingredients/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(ingredientService).softDelete(id);
    }

    @Test
    void shouldRejectDisallowedAdminIngredientSortFieldBeforeServiceCall() throws Exception {
        mockMvc.perform(get("/api/v1/admin/ingredients").param("sort", "deletedAt,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        verifyNoInteractions(ingredientService);
    }
}
