package com.cookly.auth.repository;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.AuthVerificationToken;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.entity.VerificationTokenType;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuthRepositoryIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private AuthVerificationTokenRepository authVerificationTokenRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void shouldPersistAndQueryV1AuthEntitiesAgainstPostgreSQLConstraints() {
        Role userRole = roleRepository.findByName(RoleName.USER).orElseThrow();
        User user = new User("repo.auth@cookly.vn", null, "hashed", "Repo Auth User");
        user.assignRole(userRole);
        User savedUser = userRepository.saveAndFlush(user);

        Instant now = Instant.now();
        UserAuthIdentity identity = new UserAuthIdentity(
                savedUser,
                AuthProvider.LOCAL,
                savedUser.getId().toString(),
                savedUser.getEmail(),
                now
        );
        userAuthIdentityRepository.saveAndFlush(identity);

        UUID familyId = UUID.randomUUID();
        RefreshToken first = new RefreshToken(
                savedUser,
                TokenHashUtils.sha256(TokenHashUtils.generateOpaqueToken()),
                familyId,
                DevicePlatform.WEB,
                "JUnit",
                "127.0.0.1",
                now.plusSeconds(3600)
        );
        first = refreshTokenRepository.saveAndFlush(first);

        RefreshToken second = new RefreshToken(
                savedUser,
                TokenHashUtils.sha256(TokenHashUtils.generateOpaqueToken()),
                familyId,
                DevicePlatform.WEB,
                "JUnit",
                "127.0.0.1",
                now.plusSeconds(3600)
        );
        second = refreshTokenRepository.saveAndFlush(second);
        first.markRotated(second, now);
        refreshTokenRepository.saveAndFlush(first);

        AuthVerificationToken verification = new AuthVerificationToken(
                savedUser,
                TokenHashUtils.sha256(TokenHashUtils.generateOpaqueToken()),
                VerificationTokenType.EMAIL_VERIFICATION,
                now.plusSeconds(86400)
        );
        authVerificationTokenRepository.saveAndFlush(verification);

        entityManager.clear();

        RefreshToken reloadedFirst = refreshTokenRepository.findById(first.getId()).orElseThrow();
        assertThat(reloadedFirst.isRevoked()).isTrue();
        assertThat(reloadedFirst.getRevokedReason()).isEqualTo(RefreshToken.REASON_ROTATED);
        assertThat(reloadedFirst.getReplacedByToken().getId()).isEqualTo(second.getId());

        assertThat(userAuthIdentityRepository.existsByUserIdAndProvider(savedUser.getId(), AuthProvider.LOCAL)).isTrue();
        assertThat(authVerificationTokenRepository.findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                savedUser.getId(), VerificationTokenType.EMAIL_VERIFICATION)).isPresent();

        // Verify V1 unique constraint on (user_id, provider)
        UserAuthIdentity duplicateProvider = new UserAuthIdentity(
                savedUser,
                AuthProvider.LOCAL,
                "other-uid",
                savedUser.getEmail(),
                now
        );
        assertThatThrownBy(() -> userAuthIdentityRepository.saveAndFlush(duplicateProvider))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
