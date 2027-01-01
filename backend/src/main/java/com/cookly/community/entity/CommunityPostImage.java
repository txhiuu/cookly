package com.cookly.community.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.Hibernate;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Persisted showcase image attached to a {@link CommunityPost} (V15 {@code community_post_images}).
 */
@Entity
@Table(name = "community_post_images")
public class CommunityPostImage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false, updatable = false)
    private CommunityPost post;

    @Column(name = "post_id", insertable = false, updatable = false)
    private UUID postId;

    @Column(name = "image_url", nullable = false, length = 500)
    private String imageUrl;

    @Column(name = "cloudinary_public_id", nullable = false, length = 255)
    private String cloudinaryPublicId;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CommunityPostImage() {
    }

    public CommunityPostImage(String imageUrl, String cloudinaryPublicId, int displayOrder, Instant createdAt) {
        this.imageUrl = Objects.requireNonNull(imageUrl, "imageUrl must not be null");
        this.cloudinaryPublicId = Objects.requireNonNull(cloudinaryPublicId, "cloudinaryPublicId must not be null");
        this.displayOrder = displayOrder;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    void assignPost(CommunityPost post) {
        this.post = Objects.requireNonNull(post, "post must not be null");
    }

    public UUID getId() {
        return id;
    }

    public CommunityPost getPost() {
        return post;
    }

    public UUID getPostId() {
        return postId != null ? postId : (post != null ? post.getId() : null);
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public String getCloudinaryPublicId() {
        return cloudinaryPublicId;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || Hibernate.getClass(this) != Hibernate.getClass(o)) {
            return false;
        }
        CommunityPostImage that = (CommunityPostImage) o;
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Hibernate.getClass(this).hashCode();
    }
}
