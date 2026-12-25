package com.cookly.auth.service;

import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceUnitTest {

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private UserRepository userRepository;

    private JwtProperties jwtProperties;
    private MutableClock clock;
    private RefreshTokenServiceImpl service;

    @BeforeEach
    void setUp() {
        jwtProperties = new JwtProperties();
        jwtProperties.setRefreshExpirationSeconds(604800L);
        jwtProperties.setRefreshConcurrencyGraceSeconds(5L);
        clock = new MutableClock(Instant.parse("2026-12-22T05:00:00Z"));
        service = new RefreshTokenServiceImpl(refreshTokenRepository, userRepository, jwtProperties, clock);

        lenient().when(refreshTokenRepository.saveAndFlush(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken entity = inv.getArgument(0);
            if (entity.getId() == null) {
                ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
            }
            return entity;
        });
    }

    @Test
    void shouldStoreOnlySha256DigestAndTruncateLongMetadataWhenIssuingInitialToken() {
        User user = createActiveUser();
        String longUa = "U".repeat(700);
        String longIp = "1".repeat(60);

        RefreshTokenService.IssuedRefreshToken issued = service.issueInitialToken(
                user,
                DevicePlatform.WEB,
                new ClientRequestMetadata(longUa, longIp)
        );

        assertThat(issued.rawRefreshToken()).isNotBlank();
        assertThat(issued.tokenFamilyId()).isNotNull();
        assertThat(issued.expiresInSeconds()).isEqualTo(604800L);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).saveAndFlush(captor.capture());
        RefreshToken persisted = captor.getValue();
        assertThat(persisted.getTokenHash()).isEqualTo(TokenHashUtils.sha256(issued.rawRefreshToken()));
        assertThat(persisted.getTokenHash()).isNotEqualTo(issued.rawRefreshToken());
        assertThat(persisted.getUserAgent()).hasSize(500);
        assertThat(persisted.getIpAddress()).hasSize(45);
        assertThat(persisted.getDevicePlatform()).isEqualTo(DevicePlatform.WEB);
    }

    @Test
    void shouldRotateValidTokenWithinSameFamilyAndLinkReplacement() {
        User user = createActiveUser();
        String rawOld = TokenHashUtils.generateOpaqueToken();
        UUID familyId = UUID.randomUUID();
        RefreshToken oldToken = createToken(user, rawOld, familyId, DevicePlatform.WEB, clock.instant().plusSeconds(3600));

        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(rawOld))).thenReturn(Optional.of(oldToken));
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));

        RefreshTokenService.RotatedRefreshToken rotated = service.rotateRefreshToken(
                rawOld,
                DevicePlatform.WEB,
                familyId,
                new ClientRequestMetadata("NextWeb", "127.0.0.1")
        );

        assertThat(rotated.tokenFamilyId()).isEqualTo(familyId);
        assertThat(rotated.rawRefreshToken()).isNotEqualTo(rawOld);
        assertThat(oldToken.isRevoked()).isTrue();
        assertThat(oldToken.getRevokedReason()).isEqualTo(RefreshToken.REASON_ROTATED);
        assertThat(oldToken.getReplacedByToken()).isNotNull();
        assertThat(oldToken.getReplacedByToken().getTokenHash()).isEqualTo(TokenHashUtils.sha256(rotated.rawRefreshToken()));
    }

    @Test
    void shouldReturn409ConflictWithoutRevokingFamilyWithinConcurrencyGraceWindow() {
        User user = createActiveUser();
        String rawOld = TokenHashUtils.generateOpaqueToken();
        UUID familyId = UUID.randomUUID();
        RefreshToken oldToken = createToken(user, rawOld, familyId, DevicePlatform.IOS, clock.instant().plusSeconds(3600));
        RefreshToken activeReplacement = createToken(user, TokenHashUtils.generateOpaqueToken(), familyId, DevicePlatform.IOS, clock.instant().plusSeconds(3600));
        oldToken.markRotated(activeReplacement, clock.instant().minusSeconds(2));

        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(rawOld))).thenReturn(Optional.of(oldToken));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawOld, DevicePlatform.IOS, null, null))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REFRESH_CONCURRENT_CONFLICT");

        verify(refreshTokenRepository, never()).revokeActiveTokensInFamily(any(), any(), any());
    }

    @Test
    void shouldRevokeEntireFamilyWhenRevokedTokenReusedOutsideGraceWindow() {
        User user = createActiveUser();
        String rawOld = TokenHashUtils.generateOpaqueToken();
        UUID familyId = UUID.randomUUID();
        RefreshToken oldToken = createToken(user, rawOld, familyId, DevicePlatform.WEB, clock.instant().plusSeconds(3600));
        RefreshToken activeReplacement = createToken(user, TokenHashUtils.generateOpaqueToken(), familyId, DevicePlatform.WEB, clock.instant().plusSeconds(3600));
        oldToken.markRotated(activeReplacement, clock.instant().minusSeconds(10));

        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(rawOld))).thenReturn(Optional.of(oldToken));

        assertThatThrownBy(() -> service.rotateRefreshToken(rawOld, DevicePlatform.WEB, familyId, null))
                .isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REFRESH_TOKEN_REUSED");

        verify(refreshTokenRepository).revokeActiveTokensInFamily(familyId, clock.instant(), RefreshToken.REASON_REUSE_DETECTED);
    }

    @Test
    void shouldRejectExpiredTokenPlatformMismatchCrossFamilyAndInactiveUserWithoutRotating() {
        User user = createActiveUser();
        UUID familyA = UUID.randomUUID();
        UUID familyB = UUID.randomUUID();
        String raw = TokenHashUtils.generateOpaqueToken();

        RefreshToken expired = createToken(user, raw, familyA, DevicePlatform.WEB, clock.instant().minusSeconds(1));
        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(raw))).thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> service.rotateRefreshToken(raw, DevicePlatform.WEB, familyA, null))
                .isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REFRESH_TOKEN_EXPIRED");

        RefreshToken active = createToken(user, raw, familyA, DevicePlatform.WEB, clock.instant().plusSeconds(600));
        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(raw))).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> service.rotateRefreshToken(raw, DevicePlatform.WEB, familyB, null))
                .isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "CSRF_TOKEN_INVALID");

        assertThatThrownBy(() -> service.rotateRefreshToken(raw, DevicePlatform.IOS, null, null))
                .isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REFRESH_TOKEN_INVALID");

        user.setStatus(UserStatus.LOCKED);
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> service.rotateRefreshToken(raw, DevicePlatform.WEB, familyA, null))
                .isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_LOCKED");

        verify(refreshTokenRepository, never()).saveAndFlush(any());
    }

    @Test
    void shouldEnforceOwnershipAndRevokeSingleOrAllSessionsOnLogout() {
        User owner = createActiveUser();
        UUID otherUserId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        String raw = TokenHashUtils.generateOpaqueToken();
        RefreshToken active = createToken(owner, raw, familyId, DevicePlatform.ANDROID, clock.instant().plusSeconds(600));

        when(refreshTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(raw))).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> service.revokeSessionByRefreshToken(otherUserId, raw, DevicePlatform.ANDROID, null))
                .isInstanceOf(ForbiddenException.class);

        service.revokeSessionByRefreshToken(owner.getId(), raw, DevicePlatform.ANDROID, null);
        verify(refreshTokenRepository).revokeActiveTokensInFamily(familyId, clock.instant(), RefreshToken.REASON_LOGOUT);

        when(refreshTokenRepository.revokeAllActiveTokensByUserId(owner.getId(), clock.instant(), RefreshToken.REASON_LOGOUT_ALL))
                .thenReturn(3);
        assertThat(service.revokeAllUserTokens(owner.getId(), RefreshToken.REASON_LOGOUT_ALL)).isEqualTo(3);
    }

    private static User createActiveUser() {
        User user = new User("unit@cookly.vn", null, "bcrypt", "Unit User");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }

    private static RefreshToken createToken(
            User user,
            String rawToken,
            UUID familyId,
            DevicePlatform platform,
            Instant expiresAt
    ) {
        RefreshToken token = new RefreshToken(
                user,
                TokenHashUtils.sha256(rawToken),
                familyId,
                platform,
                "JUnit",
                "127.0.0.1",
                expiresAt
        );
        ReflectionTestUtils.setField(token, "id", UUID.randomUUID());
        return token;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initial) {
            this.instant = initial;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
