package com.cookly.user.service;

import com.cookly.media.service.MediaActorAuthorizationPort;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Adapter implementing {@link MediaActorAuthorizationPort} in the {@code user} module ({@code user -> media})
 * so internal media uploads verify live user state without reversing module dependencies.
 */
@Service
public class UserMediaActorAuthorizationAdapter implements MediaActorAuthorizationPort {

    private final UserRepository userRepository;

    public UserMediaActorAuthorizationAdapter(UserRepository userRepository) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MediaActorAuthority> findActorAuthority(UUID actorId) {
        if (actorId == null) {
            return Optional.empty();
        }
        return userRepository.findWithRolesByIdAndDeletedAtIsNull(actorId)
                .map(UserMediaActorAuthorizationAdapter::toAuthority);
    }

    private static MediaActorAuthority toAuthority(User actor) {
        boolean active = !actor.isDeleted() && actor.getStatus() == UserStatus.ACTIVE;
        boolean admin = actor.getUserRoles().stream()
                .anyMatch(ur -> ur != null && ur.getRole() != null && ur.getRole().getName() == RoleName.ADMIN);
        return new MediaActorAuthority(actor.getId(), active, admin);
    }
}
