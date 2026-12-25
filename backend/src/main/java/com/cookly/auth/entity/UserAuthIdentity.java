package com.cookly.auth.entity;

import com.cookly.common.entity.BaseEntity;
import com.cookly.user.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * JPA entity mapped strictly to PostgreSQL `user_auth_identities` (V1).
 */
@Entity
@Table(name = "user_auth_identities")
public class UserAuthIdentity extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30)
    private AuthProvider provider;

    @Column(name = "provider_user_id", nullable = false, length = 255)
    private String providerUserId;

    @Column(name = "provider_email", length = 255)
    private String providerEmail;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    protected UserAuthIdentity() {
    }

    public UserAuthIdentity(
            User user,
            AuthProvider provider,
            String providerUserId,
            String providerEmail,
            Instant lastUsedAt
    ) {
        this.user = Objects.requireNonNull(user, "user must not be null");
        this.provider = Objects.requireNonNull(provider, "provider must not be null");
        this.providerUserId = Objects.requireNonNull(providerUserId, "providerUserId must not be null");
        this.providerEmail = providerEmail;
        this.lastUsedAt = lastUsedAt;
    }

    public void markUsed(Instant usedAt, String providerEmail) {
        this.lastUsedAt = usedAt;
        if (providerEmail != null && !providerEmail.isBlank()) {
            this.providerEmail = providerEmail;
        }
    }

    public User getUser() {
        return user;
    }

    public AuthProvider getProvider() {
        return provider;
    }

    public String getProviderUserId() {
        return providerUserId;
    }

    public String getProviderEmail() {
        return providerEmail;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }
}
