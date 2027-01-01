package com.cookly.planner.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Request-level idempotency ledger for {@code generate-from-meal-plan} (V18, ADR-041).
 */
@Entity
@Table(name = "shopping_list_idempotency_records")
public class ShoppingListIdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "request_payload_hash", nullable = false, updatable = false, length = 64)
    private String requestPayloadHash;

    @Column(name = "shopping_list_id", nullable = false, updatable = false)
    private UUID shoppingListId;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ShoppingListIdempotencyRecord() {
    }

    public ShoppingListIdempotencyRecord(
            UUID userId,
            String idempotencyKey,
            String requestPayloadHash,
            UUID shoppingListId,
            Instant expiresAt,
            Instant createdAt
    ) {
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
        this.requestPayloadHash = Objects.requireNonNull(requestPayloadHash, "requestPayloadHash must not be null");
        this.shoppingListId = Objects.requireNonNull(shoppingListId, "shoppingListId must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    @PrePersist
    void ensureCreatedAt() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getRequestPayloadHash() {
        return requestPayloadHash;
    }

    public UUID getShoppingListId() {
        return shoppingListId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
