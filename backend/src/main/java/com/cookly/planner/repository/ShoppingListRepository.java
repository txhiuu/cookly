package com.cookly.planner.repository;

import com.cookly.planner.entity.ShoppingList;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ShoppingListRepository extends JpaRepository<ShoppingList, UUID> {

    Optional<ShoppingList> findByIdAndDeletedAtIsNull(UUID id);

    @Query(
            value = "SELECT * FROM shopping_lists WHERE id = :id AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<ShoppingList> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    Page<ShoppingList> findAllByUserIdAndDeletedAtIsNull(UUID userId, Pageable pageable);
}
