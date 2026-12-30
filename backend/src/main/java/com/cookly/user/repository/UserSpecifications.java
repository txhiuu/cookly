package com.cookly.user.repository;

import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserStatus;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * JPA Specifications for Admin user filtering without duplicate-row pagination issues.
 */
public final class UserSpecifications {

    private UserSpecifications() {
    }

    public static Specification<User> buildAdminFilter(
            String keyword,
            UserStatus status,
            RoleName role,
            Boolean emailVerified
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));

            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }

            if (emailVerified != null) {
                predicates.add(cb.equal(root.get("emailVerified"), emailVerified));
            }

            if (keyword != null && !keyword.isBlank()) {
                String pattern = "%" + escapeLike(keyword.trim().toLowerCase(Locale.ROOT)) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("email")), pattern, '\\'),
                        cb.like(cb.lower(root.get("username")), pattern, '\\'),
                        cb.like(cb.lower(root.get("fullName")), pattern, '\\')
                ));
            }

            if (role != null) {
                Subquery<Integer> roleSubquery = query.subquery(Integer.class);
                Root<UserRole> userRoleRoot = roleSubquery.from(UserRole.class);
                Join<UserRole, Role> roleJoin = userRoleRoot.join("role");
                roleSubquery.select(cb.literal(1))
                        .where(
                                cb.equal(userRoleRoot.get("user"), root),
                                cb.equal(roleJoin.get("name"), role)
                        );
                predicates.add(cb.exists(roleSubquery));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static String escapeLike(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
