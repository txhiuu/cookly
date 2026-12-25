package com.cookly.auth.service;

import com.cookly.auth.dto.ChangePasswordRequest;
import com.cookly.auth.dto.ForgotPasswordRequest;
import com.cookly.auth.dto.GoogleLoginRequest;
import com.cookly.auth.dto.LoginRequest;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.dto.ResendVerificationRequest;
import com.cookly.auth.dto.ResetPasswordRequest;
import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.JwtProperties;
import com.cookly.auth.security.JwtService;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceUnitTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Mock
    private UserService userService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private VerificationTokenService verificationTokenService;

    @Mock
    private GoogleTokenVerifierService googleTokenVerifierService;

    @Mock
    private GoogleOAuthAccountService googleOAuthAccountService;

    private PasswordEncoder passwordEncoder;
    private JwtProperties jwtProperties;
    private JwtService jwtService;
    private AuthServiceImpl authService;
    private Clock fixedClock;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-12-22T05:00:00Z"), ZoneOffset.UTC);
        passwordEncoder = spy(new BCryptPasswordEncoder(4));
        jwtProperties = new JwtProperties();
        jwtProperties.setSecret(Base64.getEncoder().encodeToString("cookly-unit-jwt-key-32-bytes-long".getBytes()));
        jwtService = new JwtService(jwtProperties, fixedClock);

        authService = new AuthServiceImpl(
                userRepository,
                roleRepository,
                userAuthIdentityRepository,
                userService,
                new UserMapper(),
                passwordEncoder,
                jwtService,
                jwtProperties,
                refreshTokenService,
                verificationTokenService,
                googleTokenVerifierService,
                googleOAuthAccountService,
                TransactionOperations.withoutTransaction(),
                fixedClock
        );

        lenient().when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            if (u.getId() == null) {
                ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
            }
            return u;
        });
        lenient().when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void shouldRegisterUserWithLocalIdentityUserRoleOnlyAndIssueSession() {
        Role userRole = new Role(RoleName.USER, "Standard user");
        ReflectionTestUtils.setField(userRole, "id", UUID.randomUUID());

        when(userRepository.existsByEmailIgnoreCase("chef@cookly.vn")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("chef_an")).thenReturn(false);
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));
        when(refreshTokenService.issueInitialToken(any(User.class), eq(DevicePlatform.WEB), any()))
                .thenReturn(new RefreshTokenService.IssuedRefreshToken("raw-rt", UUID.randomUUID(), 604800L));

        AuthSessionResult result = authService.register(
                new RegisterRequest("  CHEF@Cookly.vn ", " chef_an ", "StrongPass!99", "Chef An", DevicePlatform.WEB),
                DevicePlatform.WEB,
                new ClientRequestMetadata("Chrome", "127.0.0.1")
        );

        assertThat(result.user().email()).isEqualTo("chef@cookly.vn");
        assertThat(result.user().username()).isEqualTo("chef_an");
        assertThat(result.user().roles()).containsExactly(RoleName.USER);
        assertThat(result.emailVerificationRequired()).isTrue();
        assertThat(result.accessToken()).isNotBlank();
        assertThat(result.rawRefreshToken()).isEqualTo("raw-rt");

        ArgumentCaptor<UserAuthIdentity> identityCaptor = ArgumentCaptor.forClass(UserAuthIdentity.class);
        verify(userAuthIdentityRepository).save(identityCaptor.capture());
        assertThat(identityCaptor.getValue().getProvider()).isEqualTo(AuthProvider.LOCAL);
        verify(verificationTokenService).dispatchEmailVerificationIfReady(any(User.class), eq(false));
    }

    @Test
    void shouldNotDispatchResendEmailForMissingVerifiedOrLockedAccounts() {
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("unknown@cookly.vn")).thenReturn(Optional.empty());
        authService.resendVerificationEmail(new ResendVerificationRequest("unknown@cookly.vn"));

        User verified = new User("verified@cookly.vn", null, "hash", "Verified");
        verified.markEmailVerified(fixedClock.instant());
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("verified@cookly.vn"))
                .thenReturn(Optional.of(verified));
        authService.resendVerificationEmail(new ResendVerificationRequest("verified@cookly.vn"));

        User locked = new User("locked.unverified@cookly.vn", null, "hash", "Locked Unverified");
        locked.setStatus(UserStatus.LOCKED);
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("locked.unverified@cookly.vn"))
                .thenReturn(Optional.of(locked));
        authService.resendVerificationEmail(new ResendVerificationRequest("locked.unverified@cookly.vn"));

        verify(verificationTokenService, never()).dispatchEmailVerificationIfReady(any(), eq(true));
    }

    @Test
    void shouldRejectDuplicateEmailOrUsernameOnRegisterWithSpecificConflictCodes() {
        when(userRepository.existsByEmailIgnoreCase("dup@cookly.vn")).thenReturn(true);
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("dup@cookly.vn", null, "StrongPass!99", "Dup", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(DuplicateResourceException.class)
                .hasFieldOrPropertyWithValue("errorCode", "EMAIL_ALREADY_EXISTS");

        when(userRepository.existsByEmailIgnoreCase("new@cookly.vn")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("taken")).thenReturn(true);
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("new@cookly.vn", "taken", "StrongPass!99", "New", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(DuplicateResourceException.class)
                .hasFieldOrPropertyWithValue("errorCode", "USERNAME_ALREADY_EXISTS");

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("weak@cookly.vn", null, "alllowercase", "Weak Pass User", DevicePlatform.IOS),
                DevicePlatform.IOS,
                null
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "WEAK_PASSWORD");
    }

    @Test
    void shouldPreventLoginUserEnumerationAndOnlyRevealLockStatusAfterValidPassword() {
        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("missing@cookly.vn")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(
                new LoginRequest("missing@cookly.vn", "SomePass!99", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_CREDENTIALS");
        verify(passwordEncoder).matches(eq("SomePass!99"), any(String.class));

        Role userRole = new Role(RoleName.USER, "Standard user");
        User lockedUser = new User("locked@cookly.vn", null, passwordEncoder.encode("Correct!99"), "Locked User");
        ReflectionTestUtils.setField(lockedUser, "id", UUID.randomUUID());
        lockedUser.assignRole(userRole);
        lockedUser.setStatus(UserStatus.LOCKED);
        when(userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull("locked@cookly.vn"))
                .thenReturn(Optional.of(lockedUser));

        // Wrong password on LOCKED account returns generic 401 INVALID_CREDENTIALS
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("locked@cookly.vn", "WrongPass!", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(UnauthorizedException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_CREDENTIALS");

        // Correct password on LOCKED account returns 403 ACCOUNT_LOCKED
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("locked@cookly.vn", "Correct!99", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_LOCKED");

        lockedUser.setStatus(UserStatus.DISABLED);
        assertThatThrownBy(() -> authService.login(
                new LoginRequest("locked@cookly.vn", "Correct!99", DevicePlatform.WEB),
                DevicePlatform.WEB,
                null
        )).isInstanceOf(ForbiddenException.class)
                .hasFieldOrPropertyWithValue("errorCode", "ACCOUNT_DISABLED");
    }

    @Test
    void shouldHandleForgotAndResetPasswordEnforcingPolicyLocalIdentityAndTokenInvalidation() {
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("missing@cookly.vn")).thenReturn(Optional.empty());
        authService.forgotPassword(new ForgotPasswordRequest("missing@cookly.vn"));

        User lockedUser = new User("locked@cookly.vn", null, "hash", "Locked");
        lockedUser.setStatus(UserStatus.LOCKED);
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("locked@cookly.vn"))
                .thenReturn(Optional.of(lockedUser));
        authService.forgotPassword(new ForgotPasswordRequest("locked@cookly.vn"));
        verify(verificationTokenService, never()).dispatchPasswordResetIfReady(any(), eq(true));

        // OAuth-only active user requesting password reset
        User oauthUser = new User("oauth.user@cookly.vn", null, null, "OAuth User");
        UUID userId = UUID.randomUUID();
        ReflectionTestUtils.setField(oauthUser, "id", userId);
        when(userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull("oauth.user@cookly.vn"))
                .thenReturn(Optional.of(oauthUser));
        authService.forgotPassword(new ForgotPasswordRequest("  OAuth.User@Cookly.vn "));
        verify(verificationTokenService).dispatchPasswordResetIfReady(oauthUser, true);

        // Weak password rejected BEFORE consuming reset token
        assertThatThrownBy(() -> authService.resetPassword(new ResetPasswordRequest("raw-token", "weak", null)))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "WEAK_PASSWORD");
        verify(verificationTokenService, never()).consumePasswordResetToken(any());

        // Confirmation mismatch rejected BEFORE consuming reset token
        assertThatThrownBy(() -> authService.resetPassword(new ResetPasswordRequest("raw-token", "StrongNew!99", "Different!99")))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "PASSWORD_CONFIRMATION_MISMATCH");

        // Valid reset creates LOCAL identity, increments auth_version, updates password, and revokes refresh tokens
        when(verificationTokenService.consumePasswordResetToken("raw-token")).thenReturn(userId);
        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(oauthUser));
        when(userAuthIdentityRepository.findByUserIdAndProvider(userId, AuthProvider.LOCAL))
                .thenReturn(Optional.empty());

        authService.resetPassword(new ResetPasswordRequest("raw-token", "StrongNew!99", "StrongNew!99"));

        assertThat(oauthUser.getAuthVersion()).isEqualTo(1L);
        assertThat(passwordEncoder.matches("StrongNew!99", oauthUser.getPasswordHash())).isTrue();
        verify(userAuthIdentityRepository).save(any(UserAuthIdentity.class));
        verify(refreshTokenService).revokeAllUserTokens(userId, RefreshToken.REASON_PASSWORD_RESET);
    }

    @Test
    void shouldValidateChangePasswordErrorsAndInvalidateTokensOnSuccess() {
        UUID userId = UUID.randomUUID();
        User oauthOnly = new User("oauth.only@cookly.vn", null, null, "OAuth Only");
        ReflectionTestUtils.setField(oauthOnly, "id", userId);
        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(oauthOnly));

        assertThatThrownBy(() -> authService.changePassword(
                userId,
                new ChangePasswordRequest("AnyPass!99", "NewStrong!99", "NewStrong!99")
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "LOCAL_PASSWORD_NOT_SET");

        User localUser = new User("local@cookly.vn", null, passwordEncoder.encode("OldStrong!99"), "Local User");
        ReflectionTestUtils.setField(localUser, "id", userId);
        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(localUser));

        assertThatThrownBy(() -> authService.changePassword(
                userId,
                new ChangePasswordRequest("WrongPass!99", "NewStrong!99", "NewStrong!99")
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_CURRENT_PASSWORD");

        assertThatThrownBy(() -> authService.changePassword(
                userId,
                new ChangePasswordRequest("OldStrong!99", "OldStrong!99", "OldStrong!99")
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "PASSWORD_SAME_AS_OLD");

        assertThatThrownBy(() -> authService.changePassword(
                userId,
                new ChangePasswordRequest("OldStrong!99", "NewStrong!99", "Mismatch!99")
        )).isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "PASSWORD_CONFIRMATION_MISMATCH");

        authService.changePassword(
                userId,
                new ChangePasswordRequest("OldStrong!99", "NewStrong!99", "NewStrong!99")
        );

        assertThat(localUser.getAuthVersion()).isEqualTo(1L);
        assertThat(passwordEncoder.matches("NewStrong!99", localUser.getPasswordHash())).isTrue();
        verify(refreshTokenService).revokeAllUserTokens(userId, RefreshToken.REASON_PASSWORD_CHANGED);
        verify(verificationTokenService).invalidateUnusedPasswordResetTokens(userId);
    }

    @Test
    void shouldRecoverFromConcurrentRaceOnGoogleLoginAndIssueVersionedSessionWithoutVerificationEmail() {
        UUID userId = UUID.randomUUID();
        Role userRole = new Role(RoleName.USER, "Standard user");
        User googleUser = new User("google.race@cookly.vn", null, null, "Google Race");
        ReflectionTestUtils.setField(googleUser, "id", userId);
        googleUser.markEmailVerified(fixedClock.instant());
        googleUser.assignRole(userRole);

        VerifiedGoogleUser verified = new VerifiedGoogleUser(
                "google-sub-race-1", "google.race@cookly.vn", true, "Google Race", "https://example.com/a.png"
        );
        when(googleTokenVerifierService.verify("google-id-token")).thenReturn(verified);
        when(googleOAuthAccountService.resolveOrLinkGoogleUser(verified))
                .thenThrow(new DataIntegrityViolationException("Simulated concurrent duplicate insert"))
                .thenReturn(userId);
        when(userRepository.findWithRolesByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(googleUser));
        when(refreshTokenService.issueInitialToken(eq(googleUser), eq(DevicePlatform.ANDROID), any()))
                .thenReturn(new RefreshTokenService.IssuedRefreshToken("rt-google", UUID.randomUUID(), 604800L));

        AuthSessionResult result = authService.loginWithGoogle(
                new GoogleLoginRequest("google-id-token", DevicePlatform.ANDROID),
                DevicePlatform.ANDROID,
                new ClientRequestMetadata("Expo", "127.0.0.1")
        );

        assertThat(result.user().id()).isEqualTo(userId);
        assertThat(result.emailVerificationRequired()).isFalse();
        assertThat(result.devicePlatform()).isEqualTo(DevicePlatform.ANDROID);
        assertThat(result.rawRefreshToken()).isEqualTo("rt-google");
        assertThat(jwtService.extractAuthVersion(result.accessToken())).isEqualTo(googleUser.getAuthVersion());
        verify(googleOAuthAccountService, org.mockito.Mockito.times(2)).resolveOrLinkGoogleUser(verified);
        verify(verificationTokenService, never()).dispatchEmailVerificationIfReady(any(), org.mockito.ArgumentMatchers.anyBoolean());
    }
}
