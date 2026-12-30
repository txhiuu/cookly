package com.cookly.user.repository;

import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {

    Optional<User> findByIdAndDeletedAtIsNull(UUID id);

    @EntityGraph(attributePaths = {"userRoles", "userRoles.role"})
    Optional<User> findWithRolesByIdAndDeletedAtIsNull(UUID id);

    Optional<User> findByEmailIgnoreCaseAndDeletedAtIsNull(String email);

    @EntityGraph(attributePaths = {"userRoles", "userRoles.role"})
    Optional<User> findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(String email);

    @EntityGraph(attributePaths = {"userRoles", "userRoles.role"})
    Optional<User> findWithRolesByEmailIgnoreCase(String email);

    Optional<User> findByUsernameIgnoreCaseAndDeletedAtIsNull(String username);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndDeletedAtIsNull(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByUsernameIgnoreCaseAndDeletedAtIsNull(String username);

    boolean existsByUsernameIgnoreCaseAndIdNot(String username, UUID id);

    boolean existsByIdAndStatusAndDeletedAtIsNull(UUID id, UserStatus status);

    Optional<User> findByIdAndStatusAndDeletedAtIsNull(UUID id, UserStatus status);

    @Query(value = "SELECT * FROM users WHERE id = :id AND deleted_at IS NULL FOR UPDATE", nativeQuery = true)
    Optional<User> findByIdAndDeletedAtIsNullForUpdate(@Param("id") UUID id);

    @Query(value = """
            SELECT COUNT(*) AS "totalUsers",
                   COUNT(*) FILTER (WHERE status = 'ACTIVE') AS "activeUsers",
                   COUNT(*) FILTER (WHERE status = 'LOCKED') AS "lockedUsers",
                   COUNT(*) FILTER (WHERE status = 'DISABLED') AS "disabledUsers",
                   COUNT(*) FILTER (WHERE email_verified = TRUE) AS "emailVerifiedUsers"
            FROM users
            WHERE deleted_at IS NULL
            """, nativeQuery = true)
    UserAggregateCountsProjection fetchDashboardAggregateCounts();

    interface UserAggregateCountsProjection {
        long getTotalUsers();
        long getActiveUsers();
        long getLockedUsers();
        long getDisabledUsers();
        long getEmailVerifiedUsers();
    }
}
