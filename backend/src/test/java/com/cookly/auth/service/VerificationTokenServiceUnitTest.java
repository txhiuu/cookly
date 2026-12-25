package com.cookly.auth.service;

import com.cookly.auth.dto.EmailVerificationResponse;
import com.cookly.auth.entity.AuthVerificationToken;
import com.cookly.auth.entity.VerificationTokenType;
import com.cookly.auth.repository.AuthVerificationTokenRepository;
import com.cookly.auth.security.AuthVerificationProperties;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSendException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VerificationTokenServiceUnitTest {

    @Mock
    private AuthVerificationTokenRepository verificationTokenRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EmailService emailService;

    private AuthVerificationProperties properties;
    private Clock clock;
    private VerificationTokenServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new AuthVerificationProperties();
        properties.setEmailExpirationSeconds(86400L);
        properties.setResendCooldownSeconds(60L);
        clock = Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), ZoneOffset.UTC);
        service = new VerificationTokenServiceImpl(
                verificationTokenRepository,
                userRepository,
                emailService,
                properties,
                clock
        );

        lenient().when(verificationTokenRepository.saveAndFlush(any(AuthVerificationToken.class))).thenAnswer(inv -> {
            AuthVerificationToken entity = inv.getArgument(0);
            if (entity.getId() == null) {
                ReflectionTestUtils.setField(entity, "id", UUID.randomUUID());
            }
            return entity;
        });
    }

    @Test
    void shouldHashGeneratedTokenWithSha256InvalidatePreviousAndSendEmailWhenEnabled() {
        User user = createActiveUnverifiedUser();
        when(emailService.isMailEnabled()).thenReturn(true);

        boolean dispatched = service.dispatchEmailVerificationIfReady(user, false);

        assertThat(dispatched).isTrue();
        verify(verificationTokenRepository).markAllUnusedAsUsed(
                user.getId(), VerificationTokenType.EMAIL_VERIFICATION, clock.instant());

        ArgumentCaptor<AuthVerificationToken> savedCaptor = ArgumentCaptor.forClass(AuthVerificationToken.class);
        verify(verificationTokenRepository).saveAndFlush(savedCaptor.capture());

        ArgumentCaptor<String> rawTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmailVerification(eq(user.getEmail()), eq(user.getFullName()), rawTokenCaptor.capture());

        String rawToken = rawTokenCaptor.getValue();
        AuthVerificationToken saved = savedCaptor.getValue();
        assertThat(rawToken).isNotBlank();
        assertThat(saved.getTokenHash()).isEqualTo(TokenHashUtils.sha256(rawToken));
        assertThat(saved.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(saved.getTokenType()).isEqualTo(VerificationTokenType.EMAIL_VERIFICATION);
        assertThat(saved.getExpiresAt()).isEqualTo(clock.instant().plusSeconds(86400L));
    }

    @Test
    void shouldSuppressDispatchWhenDisabledWithinCooldownOrWhenSmtpFails() {
        User user = createActiveUnverifiedUser();

        when(emailService.isMailEnabled()).thenReturn(false);
        assertThat(service.dispatchEmailVerificationIfReady(user, true)).isFalse();
        verify(verificationTokenRepository, never()).saveAndFlush(any());

        when(emailService.isMailEnabled()).thenReturn(true);
        AuthVerificationToken recent = new AuthVerificationToken(
                user, "hash", VerificationTokenType.EMAIL_VERIFICATION, clock.instant().plusSeconds(3600));
        ReflectionTestUtils.setField(recent, "createdAt", clock.instant().minusSeconds(20));
        when(verificationTokenRepository.findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                user.getId(), VerificationTokenType.EMAIL_VERIFICATION)).thenReturn(Optional.of(recent));

        assertThat(service.dispatchEmailVerificationIfReady(user, true)).isFalse();
        verify(emailService, never()).sendEmailVerification(any(), any(), any());

        // When SMTP throws MailException, token must immediately be marked used so it cannot verify anything
        when(verificationTokenRepository.findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                user.getId(), VerificationTokenType.EMAIL_VERIFICATION)).thenReturn(Optional.empty());
        doThrow(new MailSendException("SMTP down")).when(emailService).sendEmailVerification(any(), any(), any());

        assertThat(service.dispatchEmailVerificationIfReady(user, true)).isFalse();
        ArgumentCaptor<AuthVerificationToken> savedCaptor = ArgumentCaptor.forClass(AuthVerificationToken.class);
        verify(verificationTokenRepository, org.mockito.Mockito.times(2)).saveAndFlush(savedCaptor.capture());
        assertThat(savedCaptor.getValue().isUsed()).isTrue();
    }

    @Test
    void shouldVerifyValidTokenOnceAndRejectExpiredUsedWrongTypeOrLockedAccount() {
        User user = createActiveUnverifiedUser();
        String rawToken = TokenHashUtils.generateOpaqueToken();
        AuthVerificationToken validToken = new AuthVerificationToken(
                user, TokenHashUtils.sha256(rawToken), VerificationTokenType.EMAIL_VERIFICATION, clock.instant().plusSeconds(300));

        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(rawToken)))
                .thenReturn(Optional.of(validToken));
        when(userRepository.findByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        EmailVerificationResponse response = service.verifyEmail(rawToken);

        assertThat(response.emailVerified()).isTrue();
        assertThat(response.emailVerifiedAt()).isEqualTo(clock.instant());
        assertThat(validToken.isUsed()).isTrue();

        // Replay of now-used token rejected
        assertThatThrownBy(() -> service.verifyEmail(rawToken))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_OR_EXPIRED_TOKEN");

        // Expired token rejected
        String expiredRaw = TokenHashUtils.generateOpaqueToken();
        AuthVerificationToken expiredToken = new AuthVerificationToken(
                user, TokenHashUtils.sha256(expiredRaw), VerificationTokenType.EMAIL_VERIFICATION, clock.instant().minusSeconds(1));
        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(expiredRaw)))
                .thenReturn(Optional.of(expiredToken));
        assertThatThrownBy(() -> service.verifyEmail(expiredRaw))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_OR_EXPIRED_TOKEN");

        // Password reset token rejected on email verification endpoint
        String resetRaw = TokenHashUtils.generateOpaqueToken();
        AuthVerificationToken resetToken = new AuthVerificationToken(
                user, TokenHashUtils.sha256(resetRaw), VerificationTokenType.PASSWORD_RESET, clock.instant().plusSeconds(300));
        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(resetRaw)))
                .thenReturn(Optional.of(resetToken));
        assertThatThrownBy(() -> service.verifyEmail(resetRaw))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_OR_EXPIRED_TOKEN");

        // Locked user cannot verify email
        User lockedUser = createActiveUnverifiedUser();
        lockedUser.setStatus(UserStatus.LOCKED);
        String lockedRaw = TokenHashUtils.generateOpaqueToken();
        AuthVerificationToken lockedToken = new AuthVerificationToken(
                lockedUser, TokenHashUtils.sha256(lockedRaw), VerificationTokenType.EMAIL_VERIFICATION, clock.instant().plusSeconds(300));
        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(lockedRaw)))
                .thenReturn(Optional.of(lockedToken));
        when(userRepository.findByIdAndDeletedAtIsNull(lockedUser.getId())).thenReturn(Optional.of(lockedUser));

        assertThatThrownBy(() -> service.verifyEmail(lockedRaw))
                .isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_LOCKED");
    }

    @Test
    void shouldDispatchPasswordResetWithSeparateTtlAndCooldownAndConsumeSingleUse() {
        User user = createActiveUnverifiedUser();
        when(emailService.isMailEnabled()).thenReturn(true);

        // Email verification cooldown does not block password reset dispatch
        AuthVerificationToken emailToken = new AuthVerificationToken(
                user, "email-hash", VerificationTokenType.EMAIL_VERIFICATION, clock.instant().plusSeconds(3600));
        ReflectionTestUtils.setField(emailToken, "createdAt", clock.instant().minusSeconds(5));
        lenient().when(verificationTokenRepository.findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                user.getId(), VerificationTokenType.EMAIL_VERIFICATION)).thenReturn(Optional.of(emailToken));
        when(verificationTokenRepository.findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                user.getId(), VerificationTokenType.PASSWORD_RESET)).thenReturn(Optional.empty());

        assertThat(service.dispatchPasswordResetIfReady(user, true)).isTrue();
        verify(verificationTokenRepository).markAllUnusedAsUsed(
                user.getId(), VerificationTokenType.PASSWORD_RESET, clock.instant());

        ArgumentCaptor<AuthVerificationToken> savedCaptor = ArgumentCaptor.forClass(AuthVerificationToken.class);
        verify(verificationTokenRepository).saveAndFlush(savedCaptor.capture());
        ArgumentCaptor<String> rawCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordReset(eq(user.getEmail()), eq(user.getFullName()), rawCaptor.capture());

        String rawReset = rawCaptor.getValue();
        AuthVerificationToken savedReset = savedCaptor.getValue();
        assertThat(savedReset.getTokenType()).isEqualTo(VerificationTokenType.PASSWORD_RESET);
        assertThat(savedReset.getTokenHash()).isEqualTo(TokenHashUtils.sha256(rawReset));
        assertThat(savedReset.getExpiresAt()).isEqualTo(clock.instant().plusSeconds(900L));

        // EMAIL_VERIFICATION token cannot be consumed as PASSWORD_RESET
        String verifyRaw = TokenHashUtils.generateOpaqueToken();
        AuthVerificationToken wrongTypeToken = new AuthVerificationToken(
                user, TokenHashUtils.sha256(verifyRaw), VerificationTokenType.EMAIL_VERIFICATION, clock.instant().plusSeconds(300));
        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(verifyRaw)))
                .thenReturn(Optional.of(wrongTypeToken));
        assertThatThrownBy(() -> service.consumePasswordResetToken(verifyRaw))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_OR_EXPIRED_TOKEN");

        // Consume valid PASSWORD_RESET token once
        when(verificationTokenRepository.findForUpdateByTokenHash(TokenHashUtils.sha256(rawReset)))
                .thenReturn(Optional.of(savedReset));
        when(userRepository.findByIdAndDeletedAtIsNull(user.getId())).thenReturn(Optional.of(user));

        assertThat(service.consumePasswordResetToken(rawReset)).isEqualTo(user.getId());
        assertThat(savedReset.isUsed()).isTrue();
        assertThatThrownBy(() -> service.consumePasswordResetToken(rawReset))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_OR_EXPIRED_TOKEN");

        service.invalidateUnusedPasswordResetTokens(user.getId());
        verify(verificationTokenRepository, org.mockito.Mockito.times(3))
                .markAllUnusedAsUsed(user.getId(), VerificationTokenType.PASSWORD_RESET, clock.instant());
    }

    private static User createActiveUnverifiedUser() {
        User user = new User("verify@cookly.vn", null, "bcrypt", "Verify User");
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        return user;
    }
}
