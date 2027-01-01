package com.cookly.planner.repository;

import com.cookly.planner.entity.MealPlanEntry;
import com.cookly.planner.entity.MealSlot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MealPlanEntryRepository extends JpaRepository<MealPlanEntry, UUID> {

    @Query("""
            SELECT e FROM MealPlanEntry e
            WHERE e.mealPlan.id = :planId
              AND e.planDate >= :fromDate
              AND e.planDate <= :toDate
            ORDER BY e.planDate ASC,
              CASE e.mealSlot
                WHEN com.cookly.planner.entity.MealSlot.BREAKFAST THEN 1
                WHEN com.cookly.planner.entity.MealSlot.LUNCH THEN 2
                ELSE 3
              END ASC,
              e.id ASC
            """)
    List<MealPlanEntry> findAllInDateRangeOrdered(
            @Param("planId") UUID planId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    Optional<MealPlanEntry> findByIdAndMealPlanId(UUID id, UUID mealPlanId);

    Optional<MealPlanEntry> findByMealPlanIdAndPlanDateAndMealSlot(
            UUID mealPlanId,
            LocalDate planDate,
            MealSlot mealSlot
    );

    @Query(
            value = "SELECT * FROM meal_plan_entries WHERE id = :entryId AND meal_plan_id = :planId FOR UPDATE",
            nativeQuery = true
    )
    Optional<MealPlanEntry> findByIdAndMealPlanIdForUpdate(
            @Param("entryId") UUID entryId,
            @Param("planId") UUID planId
    );
}
