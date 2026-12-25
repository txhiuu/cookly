package com.cookly.auth.security;

import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Internal Spring Security UserDetails projection backed by PostgreSQL User & Role state.
 * Must never be serialized or returned directly from REST controllers.
 */
public final class CooklyUserPrincipal implements UserDetails {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final String email;
    private final transient String passwordHash;
    private final String fullName;
    private final UserStatus status;
    private final long authVersion;
    private final boolean deleted;
    private final Set<RoleName> roles;
    private final Set<GrantedAuthority> authorities;

    private CooklyUserPrincipal(
            UUID id,
            String email,
            String passwordHash,
            String fullName,
            UserStatus status,
            long authVersion,
            boolean deleted,
            Set<RoleName> roles,
            Set<GrantedAuthority> authorities
    ) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.email = Objects.requireNonNull(email, "email must not be null");
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.authVersion = authVersion;
        this.deleted = deleted;
        this.roles = Collections.unmodifiableSet(roles);
        this.authorities = Collections.unmodifiableSet(authorities);
    }

    /**
     * Maps a fetched User entity (with roles loaded) into an immutable security principal snapshot.
     */
    public static CooklyUserPrincipal from(User user) {
        Objects.requireNonNull(user, "user must not be null");
        UUID userId = Objects.requireNonNull(user.getId(), "user.id must not be null");

        EnumSet<RoleName> roleNames = EnumSet.noneOf(RoleName.class);
        Set<GrantedAuthority> grantedAuthorities = new LinkedHashSet<>();

        for (UserRole userRole : user.getUserRoles()) {
            if (userRole != null && userRole.getRole() != null && userRole.getRole().getName() != null) {
                RoleName roleName = userRole.getRole().getName();
                roleNames.add(roleName);
                grantedAuthorities.add(new SimpleGrantedAuthority("ROLE_" + roleName.name()));
            }
        }

        return new CooklyUserPrincipal(
                userId,
                user.getEmail(),
                user.getPasswordHash(),
                user.getFullName(),
                user.getStatus(),
                user.getAuthVersion(),
                user.isDeleted(),
                roleNames,
                grantedAuthorities
        );
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getFullName() {
        return fullName;
    }

    public UserStatus getStatus() {
        return status;
    }

    public long getAuthVersion() {
        return authVersion;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public Set<RoleName> getRoles() {
        return roles;
    }

    public boolean isActiveAccount() {
        return !deleted && status == UserStatus.ACTIVE;
    }

    @Override
    @JsonIgnore
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return status != UserStatus.LOCKED;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return isActiveAccount();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CooklyUserPrincipal that)) {
            return false;
        }
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    @Override
    public String toString() {
        return "CooklyUserPrincipal{id=" + id + ", status=" + status + ", authVersion=" + authVersion + ", roles=" + roles + "}";
    }
}
