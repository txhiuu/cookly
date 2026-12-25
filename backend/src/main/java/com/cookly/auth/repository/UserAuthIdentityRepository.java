package com.cookly.auth.repository;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.UserAuthIdentity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserAuthIdentityRepository extends JpaRepository<UserAuthIdentity, UUID> {

    Optional<UserAuthIdentity> findByProviderAndProviderUserId(AuthProvider provider, String providerUserId);

    @EntityGraph(attributePaths = {"user"})
    Optional<UserAuthIdentity> findWithUserByProviderAndProviderUserId(AuthProvider provider, String providerUserId);

    Optional<UserAuthIdentity> findByUserIdAndProvider(UUID userId, AuthProvider provider);

    boolean existsByUserIdAndProvider(UUID userId, AuthProvider provider);
}
