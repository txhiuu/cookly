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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@Service
public class VerificationTokenServiceImpl implements VerificationTokenService {

    private static final Logger log = LoggerFactory.getLogger(VerificationTokenServiceImpl.class);

    private static final String INVALID_OR_EXPIRED_VERIFICATION_MESSAGE =
            "Email verification token is invalid or has expired";
    private static final String INVALID_OR_EXPIRED_RESET_MESSAGE =
            "Password reset token is invalid or has expired";

    private final AuthVerificationTokenRepository verificationTokenRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final AuthVerificationProperties verificationProperties;
    private final Clock clock;

    public VerificationTokenServiceImpl(
            AuthVerificationTokenRepository verificationTokenRepository,
            UserRepository userRepository,
            EmailService emailService,
            AuthVerificationProperties verificationProperties,
            Clock clock
    ) {
        this.verificationTokenRepository = verificationTokenRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.verificationProperties = verificationProperties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public boolean dispatchEmailVerificationIfReady(User user, boolean honorCooldown) {
        Objects.requireNonNull(user, "user must not be null");
        if (user.isEmailVerified()) {
            return false;
        }
        return dispatchTokenIfReady(
                user,
                VerificationTokenType.EMAIL_VERIFICATION,
                verificationProperties.getEmailExpirationSeconds(),
                honorCooldown,
                rawToken -> emailService.sendEmailVerification(user.getEmail(), user.getFullName(), rawToken),
                "verification"
        );
    }

    @Override
    @Transactional
    public EmailVerificationResponse verifyEmail(String rawToken) {
        Instant now = clock.instant();
        UUID userId = lockAndConsumeToken(
                rawToken,
                VerificationTokenType.EMAIL_VERIFICATION,
                INVALID_OR_EXPIRED_VERIFICATION_MESSAGE,
                now
        );

        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new BadRequestException("INVALID_OR_EXPIRED_TOKEN", INVALID_OR_EXPIRED_VERIFICATION_MESSAGE));

        if (!user.isEmailVerified()) {
            user.markEmailVerified(now);
            userRepository.saveAndFlush(user);
        }

        return new EmailVerificationResponse(user.isEmailVerified(), user.getEmailVerifiedAt());
    }

    @Override
    @Transactional
    public boolean dispatchPasswordResetIfReady(User user, boolean honorCooldown) {
        Objects.requireNonNull(user, "user must not be null");
        return dispatchTokenIfReady(
                user,
                VerificationTokenType.PASSWORD_RESET,
                verificationProperties.getPasswordResetExpirationSeconds(),
                honorCooldown,
                rawToken -> emailService.sendPasswordReset(user.getEmail(), user.getFullName(), rawToken),
                "password reset"
        );
    }

    @Override
    @Transactional
    public UUID consumePasswordResetToken(String rawToken) {
        return lockAndConsumeToken(
                rawToken,
                VerificationTokenType.PASSWORD_RESET,
                INVALID_OR_EXPIRED_RESET_MESSAGE,
                clock.instant()
        );
    }

    @Override
    @Transactional
    public void invalidateUnusedPasswordResetTokens(UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        verificationTokenRepository.markAllUnusedAsUsed(
                userId,
                VerificationTokenType.PASSWORD_RESET,
                clock.instant()
        );
    }

    private boolean dispatchTokenIfReady(
            User user,
            VerificationTokenType tokenType,
            long ttlSeconds,
            boolean honorCooldown,
            Consumer<String> mailSenderAction,
            String emailPurpose
    ) {
        if (!emailService.isMailEnabled() || !user.isActive()) {
            return false;
        }

        Instant now = clock.instant();
        if (honorCooldown && isWithinResendCooldown(user, tokenType, now)) {
            return false;
        }

        verificationTokenRepository.markAllUnusedAsUsed(user.getId(), tokenType, now);

        String rawToken = TokenHashUtils.generateOpaqueToken();
        String tokenHash = TokenHashUtils.sha256(rawToken);
        Instant expiresAt = now.plusSeconds(ttlSeconds);

        AuthVerificationToken entity = verificationTokenRepository.saveAndFlush(
                new AuthVerificationToken(
                        user,
                        tokenHash,
                        tokenType,
                        expiresAt
                )
        );

        try {
            mailSenderAction.accept(rawToken);
            return true;
        } catch (MailException ex) {
            // Invalidates unsent token so failed SMTP attempts leave zero usable tokens behind.
            entity.markUsed(now);
            verificationTokenRepository.saveAndFlush(entity);
            log.error("Failed to send {} email for userId={}: {}", emailPurpose, user.getId(), ex.getMessage());
            return false;
        }
    }

    private UUID lockAndConsumeToken(
            String rawToken,
            VerificationTokenType expectedType,
            String invalidMessage,
            Instant now
    ) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BadRequestException("INVALID_OR_EXPIRED_TOKEN", invalidMessage);
        }

        String tokenHash = TokenHashUtils.sha256(rawToken.trim());
        AuthVerificationToken token = verificationTokenRepository.findForUpdateByTokenHash(tokenHash)
                .orElseThrow(() -> new BadRequestException("INVALID_OR_EXPIRED_TOKEN", invalidMessage));

        if (token.getTokenType() != expectedType
                || token.isUsed()
                || token.isExpired(now)) {
            throw new BadRequestException("INVALID_OR_EXPIRED_TOKEN", invalidMessage);
        }

        User user = userRepository.findByIdAndDeletedAtIsNull(token.getUser().getId())
                .orElseThrow(() -> new BadRequestException("INVALID_OR_EXPIRED_TOKEN", invalidMessage));

        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
        }

        token.markUsed(now);
        verificationTokenRepository.saveAndFlush(token);

        verificationTokenRepository.markAllUnusedAsUsed(user.getId(), expectedType, now);
        return user.getId();
    }

    private boolean isWithinResendCooldown(User user, VerificationTokenType tokenType, Instant now) {
        long cooldownSeconds = verificationProperties.getResendCooldownSeconds();
        if (cooldownSeconds <= 0) {
            return false;
        }
        Optional<AuthVerificationToken> latestUnused = verificationTokenRepository
                .findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                        user.getId(),
                        tokenType
                );
        if (latestUnused.isEmpty()) {
            return false;
        }
        AuthVerificationToken existing = latestUnused.get();
        return existing.getCreatedAt() != null
                && !existing.isExpired(now)
                && existing.getCreatedAt().plusSeconds(cooldownSeconds).isAfter(now);
    }
}
