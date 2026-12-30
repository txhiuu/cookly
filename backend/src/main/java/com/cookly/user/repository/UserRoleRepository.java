package com.cookly.user.repository;

import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserRoleId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface UserRoleRepository extends JpaRepository<UserRole, UserRoleId> {

    @Query("""
            SELECT ur
            FROM UserRole ur
            JOIN FETCH ur.role
            WHERE ur.user.id = :userId
              AND ur.user.deletedAt IS NULL
            """)
    List<UserRole> findAllByUserIdWithRole(@Param("userId") UUID userId);

    @Query("""
            SELECT r.name
            FROM UserRole ur
            JOIN ur.role r
            WHERE ur.user.id = :userId
              AND ur.user.deletedAt IS NULL
            """)
    Set<RoleName> findRoleNamesByUserId(@Param("userId") UUID userId);

    @Query("""
            SELECT COUNT(DISTINCT ur.user.id)
            FROM UserRole ur
            WHERE ur.role.name = :roleName
              AND ur.user.deletedAt IS NULL
            """)
    long countNonDeletedUsersByRoleName(@Param("roleName") RoleName roleName);

    boolean existsByIdUserIdAndRoleName(UUID userId, RoleName roleName);

    @Query("""
            SELECT ur
            FROM UserRole ur
            JOIN FETCH ur.role
            WHERE ur.user.id IN :userIds
              AND ur.user.deletedAt IS NULL
            """)
    List<UserRole> findAllWithRoleByUserIdIn(@Param("userIds") Collection<UUID> userIds);

    @Query("""
            SELECT COUNT(DISTINCT ur.user.id)
            FROM UserRole ur
            WHERE ur.role.name = :roleName
              AND ur.user.status = com.cookly.user.entity.UserStatus.ACTIVE
              AND ur.user.deletedAt IS NULL
            """)
    long countActiveNonDeletedUsersByRoleName(@Param("roleName") RoleName roleName);
}
