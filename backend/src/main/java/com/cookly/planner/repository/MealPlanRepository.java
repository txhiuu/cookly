package com.cookly.planner.repository;

import com.cookly.planner.entity.MealPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MealPlanRepository extends JpaRepository<MealPlan, UUID> {

    Optional<MealPlan> findByIdAndDeletedAtIsNull(UUID id);

    @Query(
            value = "SELECT * FROM meal_plans WHERE id = :id AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<MealPlan> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    Optional<MealPlan> findFirstByUserIdAndDefaultPlanTrueAndDeletedAtIsNull(UUID userId);

    List<MealPlan> findAllByUserIdAndDeletedAtIsNullOrderByDefaultPlanDescCreatedAtAscIdAsc(UUID userId);
}
