package com.cookly.auth.service;

import com.cookly.auth.dto.ChangePasswordRequest;
import com.cookly.auth.dto.EmailVerificationResponse;
import com.cookly.auth.dto.ForgotPasswordRequest;
import com.cookly.auth.dto.GoogleLoginRequest;
import com.cookly.auth.dto.LoginRequest;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.dto.ResendVerificationRequest;
import com.cookly.auth.dto.ResetPasswordRequest;
import com.cookly.auth.dto.VerifyEmailRequest;
import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.JwtService;
import com.cookly.auth.security.PasswordPolicyValidator;
import com.cookly.auth.service.RefreshTokenService.IssuedRefreshToken;
import com.cookly.auth.service.RefreshTokenService.RotatedRefreshToken;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.BusinessException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserRole;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserAuthIdentityRepository userAuthIdentityRepository;
    private final UserService userService;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final RefreshTokenService refreshTokenService;
    private final VerificationTokenService verificationTokenService;
    private final GoogleTokenVerifierService googleTokenVerifierService;
    private final GoogleOAuthAccountService googleOAuthAccountService;
    private final TransactionOperations transactionOperations;
    private final Clock clock;
    private final String dummyBcryptHash;

    public AuthServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserAuthIdentityRepository userAuthIdentityRepository,
            UserService userService,
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            JwtProperties jwtProperties,
            RefreshTokenService refreshTokenService,
            VerificationTokenService verificationTokenService,
            GoogleTokenVerifierService googleTokenVerifierService,
            GoogleOAuthAccountService googleOAuthAccountService,
            TransactionOperations transactionOperations,
            Clock clock
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userAuthIdentityRepository = userAuthIdentityRepository;
        this.userService = userService;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.refreshTokenService = refreshTokenService;
        this.verificationTokenService = verificationTokenService;
        this.googleTokenVerifierService = googleTokenVerifierService;
        this.googleOAuthAccountService = googleOAuthAccountService;
        this.transactionOperations = transactionOperations;
        this.clock = clock;
        // Pre-computed dummy BCrypt hash mitigates timing-based email enumeration on unknown logins.
        this.dummyBcryptHash = passwordEncoder.encode("cookly-constant-time-login-guard");
    }

    @Override
    @Transactional
    public AuthSessionResult register(
            RegisterRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    ) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(request.email());
        if (normalizedEmail == null) {
            throw new BadRequestException("Email must not be blank");
        }
        String normalizedUsername = NormalizationUtils.trimToNull(request.username());
        String fullName = NormalizationUtils.trimToNull(request.fullName());
        if (fullName == null) {
            throw new BadRequestException("Full name must not be blank");
        }
        if (request.password() == null || request.password().isBlank()) {
            throw new BadRequestException("Password must not be blank");
        }
        PasswordPolicyValidator.validateOrThrow(request.password());

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("EMAIL_ALREADY_EXISTS", "Email is already registered");
        }
        if (normalizedUsername != null && userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new DuplicateResourceException("USERNAME_ALREADY_EXISTS", "Username is already taken");
        }

        Role defaultUserRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new ResourceNotFoundException("System role USER is not configured"));

        Instant now = clock.instant();
        String passwordHash = passwordEncoder.encode(request.password());

        User user = new User(normalizedEmail, normalizedUsername, passwordHash, fullName);
        user.setLastLoginAt(now);
        user.assignRole(defaultUserRole);
        User savedUser = userRepository.saveAndFlush(user);

        UserAuthIdentity localIdentity = new UserAuthIdentity(
                savedUser,
                AuthProvider.LOCAL,
                savedUser.getId().toString(),
                savedUser.getEmail(),
                now
        );
        userAuthIdentityRepository.save(localIdentity);

        return buildSessionResult(savedUser, devicePlatform, metadata, true);
    }

    @Override
    @Transactional
    public AuthSessionResult login(
            LoginRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    ) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(request.email());
        if (normalizedEmail == null || request.password() == null || request.password().isBlank()) {
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        User user = userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(normalizedEmail).orElse(null);
        if (user == null || user.getPasswordHash() == null) {
            passwordEncoder.matches(request.password(), dummyBcryptHash);
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Invalid email or password");
        }

        // Check LOCKED/DISABLED only after matching credentials to prevent pre-auth account enumeration.
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
        }

        Instant now = clock.instant();
        user.setLastLoginAt(now);
        User savedUser = userRepository.save(user);

        upsertLocalIdentity(savedUser, now);

        return buildSessionResult(savedUser, devicePlatform, metadata, true);
    }

    @Override
    public AuthSessionResult loginWithGoogle(
            GoogleLoginRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    ) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(devicePlatform, "devicePlatform must not be null");

        // Verify cryptographic signature and OIDC claims before opening any database transaction.
        VerifiedGoogleUser verified = googleTokenVerifierService.verify(request.idToken());
        UUID userId = resolveGoogleUserIdWithRaceRetry(verified);

        return transactionOperations.execute(status -> {
            User liveUser = userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)
                    .orElseThrow(() -> new UnauthorizedException("ACCOUNT_UNAVAILABLE", "User account is no longer active"));
            if (liveUser.getStatus() == UserStatus.LOCKED) {
                throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
            }
            if (liveUser.getStatus() == UserStatus.DISABLED) {
                throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
            }
            return buildSessionResult(liveUser, devicePlatform, metadata, false);
        });
    }

    private UUID resolveGoogleUserIdWithRaceRetry(VerifiedGoogleUser verified) {
        try {
            return googleOAuthAccountService.resolveOrLinkGoogleUser(verified);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent first-time Google login or email link committed in parallel; reload committed identity safely.
            return googleOAuthAccountService.resolveOrLinkGoogleUser(verified);
        }
    }

    private AuthSessionResult buildSessionResult(
            User user,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata,
            boolean dispatchVerificationIfUnverified
    ) {
        IssuedRefreshToken refresh = refreshTokenService.issueInitialToken(user, devicePlatform, metadata);
        Set<RoleName> roles = extractRoleNames(user);
        String accessToken = jwtService.generateAccessToken(user.getId(), roles, user.getAuthVersion());
        UserResponse userResponse = userMapper.toResponse(user, roles);

        if (dispatchVerificationIfUnverified && !user.isEmailVerified()) {
            // Never marks email_verified=true prematurely when SMTP is disabled or delivery fails.
            verificationTokenService.dispatchEmailVerificationIfReady(user, false);
        }

        return new AuthSessionResult(
                accessToken,
                jwtProperties.getAccessExpirationSeconds(),
                refresh.rawRefreshToken(),
                refresh.expiresInSeconds(),
                refresh.tokenFamilyId(),
                devicePlatform,
                userResponse,
                !user.isEmailVerified()
        );
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthSessionResult refresh(
            String rawRefreshToken,
            DevicePlatform devicePlatform,
            UUID expectedWebSessionFamilyId,
            ClientRequestMetadata metadata
    ) {
        RotatedRefreshToken rotated = refreshTokenService.rotateRefreshToken(
                rawRefreshToken,
                devicePlatform,
                expectedWebSessionFamilyId,
                metadata
        );

        User liveUser = rotated.user();
        Set<RoleName> liveRoles = extractRoleNames(liveUser);
        String accessToken = jwtService.generateAccessToken(liveUser.getId(), liveRoles, liveUser.getAuthVersion());

        return new AuthSessionResult(
                accessToken,
                jwtProperties.getAccessExpirationSeconds(),
                rotated.rawRefreshToken(),
                rotated.expiresInSeconds(),
                rotated.tokenFamilyId(),
                devicePlatform,
                userMapper.toResponse(liveUser, liveRoles),
                !liveUser.isEmailVerified()
        );
    }

    @Override
    @Transactional(noRollbackFor = BusinessException.class)
    public void logout(
            UUID currentUserId,
            String rawRefreshToken,
            DevicePlatform devicePlatform,
            UUID expectedWebSessionFamilyId
    ) {
        refreshTokenService.revokeSessionByRefreshToken(
                currentUserId,
                rawRefreshToken,
                devicePlatform,
                expectedWebSessionFamilyId
        );
    }

    @Override
    @Transactional
    public int logoutAll(UUID currentUserId) {
        userService.assertUserActive(currentUserId);
        return refreshTokenService.revokeAllUserTokens(currentUserId, RefreshToken.REASON_LOGOUT_ALL);
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getCurrentUser(UUID currentUserId) {
        return userService.getById(currentUserId);
    }

    @Override
    @Transactional
    public EmailVerificationResponse verifyEmail(VerifyEmailRequest request) {
        return verificationTokenService.verifyEmail(request.token());
    }

    @Override
    @Transactional
    public void resendVerificationEmail(ResendVerificationRequest request) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(request.email());
        if (normalizedEmail == null) {
            return;
        }
        userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(normalizedEmail)
                .filter(User::isActive)
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> verificationTokenService.dispatchEmailVerificationIfReady(user, true));
    }

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        String normalizedEmail = NormalizationUtils.normalizeEmail(request.email());
        if (normalizedEmail == null) {
            return;
        }
        userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(normalizedEmail)
                .filter(User::isActive)
                .ifPresent(user -> verificationTokenService.dispatchPasswordResetIfReady(user, true));
    }

    @Override
    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        if (request.confirmPassword() != null && !Objects.equals(request.newPassword(), request.confirmPassword())) {
            throw new BadRequestException(
                    "PASSWORD_CONFIRMATION_MISMATCH",
                    "New password and confirm password must match"
            );
        }
        PasswordPolicyValidator.validateOrThrow(request.newPassword());

        UUID userId = verificationTokenService.consumePasswordResetToken(request.token());
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new BadRequestException(
                        "INVALID_OR_EXPIRED_TOKEN",
                        "Password reset token is invalid or has expired"
                ));

        Instant now = clock.instant();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.incrementAuthVersion();
        User savedUser = userRepository.saveAndFlush(user);

        upsertLocalIdentity(savedUser, now);
        refreshTokenService.revokeAllUserTokens(savedUser.getId(), RefreshToken.REASON_PASSWORD_RESET);
    }

    @Override
    @Transactional
    public void changePassword(UUID currentUserId, ChangePasswordRequest request) {
        Objects.requireNonNull(currentUserId, "currentUserId must not be null");
        if (!Objects.equals(request.newPassword(), request.confirmPassword())) {
            throw new BadRequestException(
                    "PASSWORD_CONFIRMATION_MISMATCH",
                    "New password and confirm password must match"
            );
        }
        PasswordPolicyValidator.validateOrThrow(request.newPassword());

        User user = userRepository.findByIdAndDeletedAtIsNull(currentUserId)
                .orElseThrow(() -> new UnauthorizedException("User account could not be found"));

        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ForbiddenException("ACCOUNT_LOCKED", "User account is locked");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            throw new ForbiddenException("ACCOUNT_DISABLED", "User account is disabled");
        }
        if (user.getPasswordHash() == null || user.getPasswordHash().isBlank()) {
            throw new BadRequestException(
                    "LOCAL_PASSWORD_NOT_SET",
                    "Local password is not configured for this account"
            );
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException(
                    "INVALID_CURRENT_PASSWORD",
                    "Current password is incorrect"
            );
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BadRequestException(
                    "PASSWORD_SAME_AS_OLD",
                    "New password must be different from the current password"
            );
        }

        Instant now = clock.instant();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.incrementAuthVersion();
        User savedUser = userRepository.saveAndFlush(user);

        upsertLocalIdentity(savedUser, now);
        refreshTokenService.revokeAllUserTokens(savedUser.getId(), RefreshToken.REASON_PASSWORD_CHANGED);
        verificationTokenService.invalidateUnusedPasswordResetTokens(savedUser.getId());
    }

    private void upsertLocalIdentity(User user, Instant now) {
        userAuthIdentityRepository.findByUserIdAndProvider(user.getId(), AuthProvider.LOCAL)
                .ifPresentOrElse(
                        identity -> {
                            identity.markUsed(now, user.getEmail());
                            userAuthIdentityRepository.save(identity);
                        },
                        () -> userAuthIdentityRepository.save(new UserAuthIdentity(
                                user,
                                AuthProvider.LOCAL,
                                user.getId().toString(),
                                user.getEmail(),
                                now
                        ))
                );
    }

    private static Set<RoleName> extractRoleNames(User user) {
        return user.getUserRoles().stream()
                .map(UserRole::getRole)
                .map(Role::getName)
                .collect(Collectors.toUnmodifiableSet());
    }
}
