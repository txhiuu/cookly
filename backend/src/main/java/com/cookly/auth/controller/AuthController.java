package com.cookly.auth.controller;

import com.cookly.auth.dto.AuthResponse;
import com.cookly.auth.dto.ChangePasswordRequest;
import com.cookly.auth.dto.EmailVerificationResponse;
import com.cookly.auth.dto.ForgotPasswordRequest;
import com.cookly.auth.dto.GoogleLoginRequest;
import com.cookly.auth.dto.LoginRequest;
import com.cookly.auth.dto.LogoutAllResponse;
import com.cookly.auth.dto.LogoutRequest;
import com.cookly.auth.dto.RefreshTokenRequest;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.dto.ResendVerificationRequest;
import com.cookly.auth.dto.ResetPasswordRequest;
import com.cookly.auth.dto.VerifyEmailRequest;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.auth.ratelimit.AuthRateLimitGuard;
import com.cookly.auth.security.ClientIpResolver;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.auth.security.CsrfTokenService;
import com.cookly.auth.security.CsrfTokenService.CsrfContextType;
import com.cookly.auth.security.SecurityCookieUtils;
import com.cookly.auth.security.SecurityCookieUtils.CookieLookup;
import com.cookly.auth.service.AuthService;
import com.cookly.auth.service.AuthSessionResult;
import com.cookly.auth.service.ClientRequestMetadata;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Unified authentication and session controller shared by Next.js Web (HttpOnly cookie +
 * Signed Double-Submit CSRF transport) and Expo Mobile (JSON body + SecureStore transport).
 */
@RestController
@RequestMapping("/api/v1/auth")
@Tag(
        name = "Authentication & Security",
        description = "Core registration, login, refresh rotation, logout, and current-user identity endpoints"
)
public class AuthController {

    private static final String TOKEN_TYPE_BEARER = "Bearer";

    private final AuthService authService;
    private final CsrfTokenService csrfTokenService;
    private final ClientIpResolver clientIpResolver;
    private final AuthRateLimitGuard authRateLimitGuard;

    public AuthController(
            AuthService authService,
            CsrfTokenService csrfTokenService,
            ClientIpResolver clientIpResolver,
            AuthRateLimitGuard authRateLimitGuard
    ) {
        this.authService = authService;
        this.csrfTokenService = csrfTokenService;
        this.clientIpResolver = clientIpResolver;
        this.authRateLimitGuard = authRateLimitGuard;
    }

    @PostMapping("/register")
    @Operation(
            summary = "Register a new user account",
            description = "Public (GUEST) endpoint creating a standard USER account and initial session."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(request.devicePlatform(), httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardRegister(metadata.ipAddress(), request.email());
        AuthSessionResult result = authService.register(request, platform, metadata);
        return buildSessionHttpResponse(HttpStatus.CREATED, "Account registered successfully", result, true);
    }

    @PostMapping("/login")
    @Operation(
            summary = "Authenticate with email and password",
            description = "Public (GUEST) endpoint verifying BCrypt credentials and issuing an Access + Refresh Token family."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(request.devicePlatform(), httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardLogin(metadata.ipAddress(), request.email());
        AuthSessionResult result = authService.login(request, platform, metadata);
        return buildSessionHttpResponse(HttpStatus.OK, "Logged in successfully", result, true);
    }

    @PostMapping("/oauth/google")
    @Operation(
            summary = "Authenticate or link account with Google ID Token",
            description = """
                    Public (GUEST) endpoint shared across Web, iOS, and Android. Verifies Google ID Token signature,
                    issuer, GOOGLE_CLIENT_IDS audience allowlist, expiration/issued-at timestamps, subject, and
                    email_verified=true on the Backend before resolving or safely linking user_auth_identities(GOOGLE)
                    without auto-linking unverified LOCAL accounts (Pre-Account Hijacking protection).
                    """
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Authenticated with Google successfully; issues Access Token and Web HttpOnly cookie or Mobile Refresh Token"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid request payload or conflicting Web cookie vs Mobile platform",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401",
                    description = "Invalid, expired, unverified Google ID token, or soft-deleted account (INVALID_GOOGLE_TOKEN / ACCOUNT_UNAVAILABLE)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "403",
                    description = "Locked/disabled account or invalid Web Origin / CSRF token (ACCOUNT_LOCKED / ACCOUNT_DISABLED / CSRF_TOKEN_INVALID / ORIGIN_NOT_ALLOWED)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409",
                    description = "Unverified existing local account cannot be auto-linked or conflicting Google subject (ACCOUNT_LINK_REQUIRES_VERIFICATION / GOOGLE_ACCOUNT_MISMATCH)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "503",
                    description = "Google OAuth is disabled/unconfigured or Google certificates could not be fetched (GOOGLE_OAUTH_NOT_CONFIGURED / GOOGLE_AUTH_UNAVAILABLE)",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))
            )
    })
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> googleLogin(
            @Valid @RequestBody GoogleLoginRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(request.devicePlatform(), httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardGoogleOAuth(metadata.ipAddress());
        AuthSessionResult result = authService.loginWithGoogle(request, platform, metadata);
        return buildSessionHttpResponse(HttpStatus.OK, "Logged in with Google successfully", result, true);
    }

    @PostMapping("/refresh")
    @Operation(
            summary = "Rotate Refresh Token and issue a new Access Token",
            description = "Public rotation endpoint using Web HttpOnly cookies (+ X-CSRF-TOKEN) or Mobile JSON body."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            @Valid @RequestBody(required = false) RefreshTokenRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(null, httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);

        String rawRefreshToken;
        UUID expectedWebFamilyId;
        if (platform == DevicePlatform.WEB) {
            if (!refreshCookie.isPresent()) {
                authRateLimitGuard.guardRefresh(metadata.ipAddress(), null, null);
                throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token cookie is missing");
            }
            rawRefreshToken = refreshCookie.value();
            expectedWebFamilyId = extractRequiredWebAuthFamilyId(httpRequest);
        } else {
            if (request == null || request.refreshToken() == null || request.refreshToken().isBlank()) {
                authRateLimitGuard.guardRefresh(metadata.ipAddress(), null, null);
                throw new BadRequestException("Refresh token must not be blank for mobile client");
            }
            rawRefreshToken = request.refreshToken().trim();
            expectedWebFamilyId = null;
        }

        authRateLimitGuard.guardRefresh(metadata.ipAddress(), expectedWebFamilyId, rawRefreshToken);

        AuthSessionResult result = authService.refresh(
                rawRefreshToken,
                platform,
                expectedWebFamilyId,
                metadata
        );
        // Preserve existing AUTH_SESSION CSRF token across refresh rotations within the same family.
        return buildSessionHttpResponse(HttpStatus.OK, "Token refreshed successfully", result, false);
    }

    @PostMapping("/logout")
    @Operation(
            summary = "Revoke current device refresh session",
            description = "Authenticated endpoint revoking the current device session family and clearing Web cookies.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @Valid @RequestBody(required = false) LogoutRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(null, httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardLogout(principal.getId(), metadata.ipAddress());

        String rawRefreshToken;
        UUID expectedWebFamilyId;
        if (platform == DevicePlatform.WEB) {
            if (!refreshCookie.isPresent()) {
                throw new UnauthorizedException("REFRESH_TOKEN_INVALID", "Refresh token cookie is missing");
            }
            rawRefreshToken = refreshCookie.value();
            expectedWebFamilyId = extractRequiredWebAuthFamilyId(httpRequest);
        } else {
            if (request == null || request.refreshToken() == null || request.refreshToken().isBlank()) {
                throw new BadRequestException("Refresh token must not be blank for mobile logout");
            }
            rawRefreshToken = request.refreshToken().trim();
            expectedWebFamilyId = null;
        }

        authService.logout(principal.getId(), rawRefreshToken, platform, expectedWebFamilyId);

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache");
        if (platform == DevicePlatform.WEB) {
            clearWebAuthCookies(builder);
        }
        return builder.body(ApiResponse.ok("Logged out successfully"));
    }

    @PostMapping("/logout-all")
    @Operation(
            summary = "Revoke all active refresh sessions across all devices",
            description = "Authenticated endpoint revoking all active refresh tokens of the current user.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    public ResponseEntity<ApiResponse<LogoutAllResponse>> logoutAll(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(null, httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardLogoutAll(principal.getId(), metadata.ipAddress());

        int revokedCount = authService.logoutAll(principal.getId());

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache");
        if (platform == DevicePlatform.WEB || refreshCookie.isPresent()) {
            clearWebAuthCookies(builder);
        }
        return builder.body(ApiResponse.ok(
                "Logged out from all devices successfully",
                new LogoutAllResponse(revokedCount)
        ));
    }

    @GetMapping("/me")
    @Operation(
            summary = "Get current authenticated user profile and roles",
            description = "Returns live user profile and authoritative PostgreSQL roles for the authenticated principal.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    public ResponseEntity<ApiResponse<UserResponse>> getCurrentUser(
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UserResponse profile = authService.getCurrentUser(principal.getId());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok("User profile retrieved successfully", profile));
    }

    @PostMapping("/email/verify")
    @Operation(
            summary = "Verify user email using a one-time verification token",
            description = "Public (GUEST) endpoint consuming a SHA-256 hashed single-use EMAIL_VERIFICATION token."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<EmailVerificationResponse>> verifyEmail(
            @Valid @RequestBody VerifyEmailRequest request,
            HttpServletRequest httpRequest
    ) {
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardEmailVerify(metadata.ipAddress());
        EmailVerificationResponse result = authService.verifyEmail(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Email verified successfully", result));
    }

    @PostMapping("/email/resend")
    @Operation(
            summary = "Resend email verification link",
            description = "Public (GUEST) endpoint returning a uniform neutral message regardless of email existence to prevent user enumeration."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<Void>> resendVerificationEmail(
            @Valid @RequestBody ResendVerificationRequest request,
            HttpServletRequest httpRequest
    ) {
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardEmailResend(metadata.ipAddress(), request.email());
        authService.resendVerificationEmail(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("If the account exists and is unverified, a verification email has been sent."));
    }

    @PostMapping("/password/forgot")
    @Operation(
            summary = "Initiate password reset by email",
            description = "Public (GUEST) endpoint returning a uniform neutral message regardless of email existence, verification status, or account lock/disable state."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardPasswordForgot(metadata.ipAddress(), request.email());
        authService.forgotPassword(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("If an account matches this email, a password reset link has been sent."));
    }

    @PostMapping("/password/reset")
    @Operation(
            summary = "Reset password with one-time token",
            description = "Public (GUEST) endpoint consuming a SHA-256 hashed single-use PASSWORD_RESET token, revoking all Refresh Tokens, and incrementing auth_version to invalidate all active Access Tokens."
    )
    @SecurityRequirements
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardPasswordReset(metadata.ipAddress());
        authService.resetPassword(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(ApiResponse.ok("Password has been reset successfully"));
    }

    @PostMapping("/password/change")
    @Operation(
            summary = "Change password for current authenticated account",
            description = "Authenticated endpoint verifying the current password for the principal in SecurityContext, revoking all Refresh Tokens, invalidating active Access Tokens via auth_version, and clearing Web cookies when present.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
    )
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        CookieLookup refreshCookie = lookupRefreshCookie(httpRequest);
        DevicePlatform platform = resolvePlatformGuardingCookieTransport(null, httpRequest, refreshCookie);
        ClientRequestMetadata metadata = extractMetadata(httpRequest);
        authRateLimitGuard.guardPasswordChange(principal.getId(), metadata.ipAddress());

        authService.changePassword(principal.getId(), request);

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache");
        if (platform == DevicePlatform.WEB || refreshCookie.isPresent()) {
            clearWebAuthCookies(builder);
        }
        return builder.body(ApiResponse.ok("Password changed successfully"));
    }

    private ResponseEntity<ApiResponse<AuthResponse>> buildSessionHttpResponse(
            HttpStatus status,
            String message,
            AuthSessionResult result,
            boolean rotateSessionCsrfCookie
    ) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache");

        String responseRefreshToken = result.rawRefreshToken();
        String responseCsrfToken = null;

        if (result.devicePlatform() == DevicePlatform.WEB) {
            responseRefreshToken = null;

            String authSessionId = csrfTokenService.formatAuthSessionId(result.tokenFamilyId());
            ResponseCookie refreshCookie = csrfTokenService.buildRefreshCookie(
                    result.rawRefreshToken(),
                    result.refreshExpiresIn()
            );
            ResponseCookie sessionBindingCookie = csrfTokenService.buildSessionBindingCookie(authSessionId);

            builder.header(HttpHeaders.SET_COOKIE, refreshCookie.toString());
            builder.header(HttpHeaders.SET_COOKIE, sessionBindingCookie.toString());

            if (rotateSessionCsrfCookie) {
                String authCsrfToken = csrfTokenService.generateSignedToken(
                        CsrfContextType.AUTH_SESSION,
                        authSessionId
                );
                ResponseCookie csrfCookie = csrfTokenService.buildCsrfCookie(authCsrfToken);
                builder.header(HttpHeaders.SET_COOKIE, csrfCookie.toString());
                responseCsrfToken = authCsrfToken;
            }
        }

        AuthResponse payload = new AuthResponse(
                result.accessToken(),
                TOKEN_TYPE_BEARER,
                result.accessExpiresIn(),
                responseRefreshToken,
                responseCsrfToken,
                result.user(),
                result.emailVerificationRequired()
        );
        return builder.body(ApiResponse.ok(message, payload));
    }

    private void clearWebAuthCookies(ResponseEntity.BodyBuilder builder) {
        builder.header(HttpHeaders.SET_COOKIE, csrfTokenService.clearRefreshCookie().toString());
        builder.header(HttpHeaders.SET_COOKIE, csrfTokenService.clearSessionBindingCookie().toString());
        builder.header(HttpHeaders.SET_COOKIE, csrfTokenService.clearCsrfCookie().toString());
    }

    private CookieLookup lookupRefreshCookie(HttpServletRequest request) {
        return SecurityCookieUtils.extractUniqueCookieValue(request, csrfTokenService.getRefreshCookieName());
    }

    private static DevicePlatform resolvePlatformGuardingCookieTransport(
            DevicePlatform bodyPlatform,
            HttpServletRequest httpRequest,
            CookieLookup refreshCookie
    ) {
        DevicePlatform platform = DevicePlatform.resolve(
                bodyPlatform,
                httpRequest.getHeader(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM)
        );
        if (refreshCookie.isPresent() && platform.isNativeMobile()) {
            // Prevents cookie-to-body refresh token exfiltration when a browser Auth Cookie is attached.
            throw new BadRequestException("Requests carrying Web Auth Cookies cannot declare a native Mobile platform");
        }
        return platform;
    }

    private UUID extractRequiredWebAuthFamilyId(HttpServletRequest httpRequest) {
        CookieLookup sessionCookie = SecurityCookieUtils.extractUniqueCookieValue(
                httpRequest,
                csrfTokenService.getSessionCookieName()
        );
        if (!sessionCookie.isPresent() || !csrfTokenService.isAuthSessionId(sessionCookie.value())) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Invalid or missing authenticated session binding");
        }
        String rawFamilyId = sessionCookie.value().substring(CsrfTokenService.AUTH_SESSION_SID_PREFIX.length());
        try {
            return UUID.fromString(rawFamilyId);
        } catch (IllegalArgumentException ex) {
            throw new ForbiddenException("CSRF_TOKEN_INVALID", "Invalid authenticated session binding identifier");
        }
    }

    private ClientRequestMetadata extractMetadata(HttpServletRequest request) {
        return new ClientRequestMetadata(
                request.getHeader(HttpHeaders.USER_AGENT),
                clientIpResolver.resolveClientIp(request)
        );
    }
}
