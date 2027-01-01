package com.cookly.planner.service;

import com.cookly.planner.dto.ShoppingListDtos;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface ShoppingListService {

    Page<ShoppingListDtos.ShoppingListSummaryResponse> listShoppingLists(UUID userId, Pageable pageable);

    ShoppingListDtos.ShoppingListDetailResponse getShoppingList(UUID userId, UUID listId);

    ShoppingListDtos.ShoppingListDetailResponse createManualShoppingList(
            UUID userId,
            ShoppingListDtos.CreateShoppingListRequest request
    );

    ShoppingListDtos.GenerateShoppingListResult generateFromMealPlan(
            UUID userId,
            ShoppingListDtos.GenerateShoppingListFromMealPlanRequest request
    );

    ShoppingListDtos.ShoppingListDetailResponse regenerateShoppingList(
            UUID userId,
            UUID listId,
            ShoppingListDtos.RegenerateShoppingListRequest request
    );

    ShoppingListDtos.ShoppingListItemResponse addManualItem(
            UUID userId,
            UUID listId,
            ShoppingListDtos.CreateManualShoppingListItemRequest request
    );

    ShoppingListDtos.ShoppingListItemResponse updateItem(
            UUID userId,
            UUID listId,
            UUID itemId,
            ShoppingListDtos.UpdateShoppingListItemRequest request
    );

    void deleteItem(UUID userId, UUID listId, UUID itemId);

    void deleteShoppingList(UUID userId, UUID listId);
}
