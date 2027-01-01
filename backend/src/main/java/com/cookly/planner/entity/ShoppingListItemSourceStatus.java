package com.cookly.planner.entity;

/**
 * Sync status of a {@code shopping_list_items} row relative to its source Meal Plan (BR-53-05).
 */
public enum ShoppingListItemSourceStatus {
    ACTIVE,
    STALE_FROM_PLAN
}
