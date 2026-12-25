package com.cookly.category.service;

import java.util.UUID;

/**
 * Service Provider Interface owned by the {@code category} module allowing downstream modules
 * (such as {@code recipe}) to veto category soft deletion while references still exist,
 * without introducing a compile-time dependency from {@code category} onto {@code recipe}.
 */
public interface CategoryDeletionGuard {

    void assertCanSoftDelete(UUID categoryId);
}
