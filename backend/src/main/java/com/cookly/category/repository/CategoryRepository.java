package com.cookly.category.repository;

import org.springframework.data.jpa.repository.Query;

import com.cookly.category.entity.Category;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID>, JpaSpecificationExecutor<Category> {

    Optional<Category> findByIdAndDeletedAtIsNull(UUID id);

    Optional<Category> findByCodeIgnoreCaseAndDeletedAtIsNull(String code);

    Optional<Category> findBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    Optional<Category> findByIdAndActiveTrueAndDeletedAtIsNull(UUID id);

    Optional<Category> findByCodeIgnoreCaseAndActiveTrueAndDeletedAtIsNull(String code);

    @Query("SELECT c FROM Category c WHERE LOWER(c.code) IN :lowerCodes AND c.deletedAt IS NULL")
    List<Category> findAllNonDeletedByLowerCodes(@Param("lowerCodes") Collection<String> lowerCodes);

    Optional<Category> findBySlugIgnoreCaseAndActiveTrueAndDeletedAtIsNull(String slug);

    List<Category> findAllByActiveTrueAndDeletedAtIsNullOrderBySortOrderAscNameAsc();

    Page<Category> findAllByActiveTrueAndDeletedAtIsNull(Pageable pageable);

    boolean existsByCodeIgnoreCaseAndDeletedAtIsNull(String code);

    boolean existsByCodeIgnoreCaseAndDeletedAtIsNullAndIdNot(String code, UUID id);

    boolean existsByNameIgnoreCaseAndDeletedAtIsNull(String name);

    boolean existsByNameIgnoreCaseAndDeletedAtIsNullAndIdNot(String name, UUID id);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNull(String slug);

    boolean existsBySlugIgnoreCaseAndDeletedAtIsNullAndIdNot(String slug, UUID id);

    // Explicit native FOR UPDATE ensures strict PostgreSQL row-exclusive locking (blocking even FK FOR KEY SHARE)
    // because Hibernate 7 PostgreSQLDialect emits FOR NO KEY UPDATE for LockModeType.PESSIMISTIC_WRITE.
    @Query(
            value = "SELECT * FROM categories WHERE id = :id AND deleted_at IS NULL FOR UPDATE",
            nativeQuery = true
    )
    Optional<Category> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT c FROM Category c WHERE c.id = :id AND c.active = true AND c.deletedAt IS NULL")
    Optional<Category> findByIdAndActiveTrueAndDeletedAtIsNullForShare(@Param("id") UUID id);

    boolean existsByImagePublicId(String imagePublicId);

    @Query("SELECT DISTINCT c.imagePublicId FROM Category c WHERE c.imagePublicId IN :publicIds")
    Set<String> findReferencedImagePublicIds(@Param("publicIds") Collection<String> publicIds);

    @Query(value = """
            SELECT COUNT(*) FILTER (WHERE deleted_at IS NULL) AS "totalCount",
                   COUNT(*) FILTER (WHERE deleted_at IS NULL AND is_active = TRUE) AS "activeCount",
                   COUNT(*) FILTER (WHERE deleted_at IS NULL AND is_active = FALSE) AS "inactiveCount"
            FROM categories
            """, nativeQuery = true)
    CategoryAggregateCountsProjection fetchDashboardAggregateCounts();

    interface CategoryAggregateCountsProjection {
        long getTotalCount();
        long getActiveCount();
        long getInactiveCount();
    }
}
