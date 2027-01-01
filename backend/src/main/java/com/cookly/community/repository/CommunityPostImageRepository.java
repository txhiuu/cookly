package com.cookly.community.repository;

import com.cookly.community.entity.CommunityPostImage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence gateway for {@link CommunityPostImage} rows and media reference checks.
 */
public interface CommunityPostImageRepository extends JpaRepository<CommunityPostImage, UUID> {

    List<CommunityPostImage> findAllByPost_IdOrderByDisplayOrderAsc(UUID postId);

    List<CommunityPostImage> findAllByPost_IdInOrderByPost_IdAscDisplayOrderAsc(Collection<UUID> postIds);

    boolean existsByCloudinaryPublicId(String cloudinaryPublicId);

    @Query("SELECT DISTINCT i.cloudinaryPublicId FROM CommunityPostImage i WHERE i.cloudinaryPublicId IN :publicIds")
    Set<String> findReferencedPublicIds(@Param("publicIds") Collection<String> publicIds);
}
