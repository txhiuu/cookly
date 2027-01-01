package com.cookly.planner.repository;

import com.cookly.planner.entity.ShoppingListItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ShoppingListItemRepository extends JpaRepository<ShoppingListItem, UUID> {

    List<ShoppingListItem> findAllByShoppingListIdOrderByIngredientGroupAscSortOrderAscCreatedAtAscIdAsc(
            UUID shoppingListId
    );

    Optional<ShoppingListItem> findByIdAndShoppingListId(UUID id, UUID shoppingListId);

    @Query(
            value = "SELECT * FROM shopping_list_items WHERE id = :itemId AND shopping_list_id = :listId FOR UPDATE",
            nativeQuery = true
    )
    Optional<ShoppingListItem> findByIdAndShoppingListIdForUpdate(
            @Param("itemId") UUID itemId,
            @Param("listId") UUID listId
    );

    @Query("""
            SELECT
                i.shoppingList.id AS shoppingListId,
                COUNT(i.id) AS totalItemsCount,
                COALESCE(SUM(CASE WHEN i.checked = true THEN 1L ELSE 0L END), 0L) AS checkedItemsCount,
                COALESCE(SUM(CASE WHEN i.sourceStatus = com.cookly.planner.entity.ShoppingListItemSourceStatus.STALE_FROM_PLAN THEN 1L ELSE 0L END), 0L) AS staleItemsCount
            FROM ShoppingListItem i
            WHERE i.shoppingList.id IN :listIds
            GROUP BY i.shoppingList.id
            """)
    List<ShoppingListCountsProjection> summarizeCountsByShoppingListIdIn(@Param("listIds") Collection<UUID> listIds);

    interface ShoppingListCountsProjection {
        UUID getShoppingListId();

        long getTotalItemsCount();

        long getCheckedItemsCount();

        long getStaleItemsCount();
    }
}
