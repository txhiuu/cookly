package com.cookly.auth.security;

import com.cookly.common.exception.UnauthorizedException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Stateless JWT Bearer authentication filter.
 * Validates the token via JwtService, reloads live user status and authorities from PostgreSQL,
 * and marks failed Bearer attempts compatibly with WP04-A3 AuthenticationEntryPoint integration.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    public static final String BEARER_PREFIX = "Bearer";
    public static final String ERROR_CODE_INVALID_TOKEN = "INVALID_ACCESS_TOKEN";
    public static final String ERROR_CODE_ACCOUNT_LOCKED = "ACCOUNT_LOCKED";
    public static final String ERROR_CODE_ACCOUNT_DISABLED = "ACCOUNT_DISABLED";

    public static final String AUTH_FAILURE_EXCEPTION_ATTRIBUTE =
            JwtAuthenticationFilter.class.getName() + ".AUTH_FAILURE_EXCEPTION";
    public static final String AUTH_FAILURE_CODE_ATTRIBUTE =
            JwtAuthenticationFilter.class.getName() + ".AUTH_FAILURE_CODE";
    public static final String AUTH_FAILURE_STATUS_ATTRIBUTE =
            JwtAuthenticationFilter.class.getName() + ".AUTH_FAILURE_STATUS";

    private final JwtService jwtService;
    private final CooklyUserDetailsService userDetailsService;
    private final AuthenticationEntryPoint authenticationEntryPoint;

    @Autowired
    public JwtAuthenticationFilter(
            JwtService jwtService,
            CooklyUserDetailsService userDetailsService,
            ObjectProvider<AuthenticationEntryPoint> authenticationEntryPointProvider
    ) {
        this(
                jwtService,
                userDetailsService,
                authenticationEntryPointProvider != null ? authenticationEntryPointProvider.getIfAvailable() : null
        );
    }

    public JwtAuthenticationFilter(
            JwtService jwtService,
            CooklyUserDetailsService userDetailsService,
            AuthenticationEntryPoint authenticationEntryPoint
    ) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
        this.authenticationEntryPoint = authenticationEntryPoint;
    }

    public JwtAuthenticationFilter(
            JwtService jwtService,
            CooklyUserDetailsService userDetailsService
    ) {
        this(jwtService, userDetailsService, (AuthenticationEntryPoint) null);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorizationHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        BearerExtractionResult extraction = extractBearerToken(authorizationHeader);

        if (!extraction.bearerSchemePresent()) {
            filterChain.doFilter(request, response);
            return;
        }

        if (extraction.token() == null) {
            handleAuthenticationFailure(
                    request,
                    response,
                    new BadCredentialsException("Bearer access token is missing"),
                    ERROR_CODE_INVALID_TOKEN,
                    HttpServletResponse.SC_UNAUTHORIZED
            );
            return;
        }

        try {
            AccessTokenClaims claims = jwtService.parseAndValidateAccessToken(extraction.token());
            UUID userId = claims.userId();

            // Always reload active status, auth_version, and fresh authorities from PostgreSQL; ignore JWT roles claim.
            CooklyUserPrincipal principal = userDetailsService.loadActiveUserById(userId);
            if (claims.authVersion() != principal.getAuthVersion()) {
                handleAuthenticationFailure(
                        request,
                        response,
                        new BadCredentialsException("Access token is no longer valid"),
                        ERROR_CODE_INVALID_TOKEN,
                        HttpServletResponse.SC_UNAUTHORIZED
                );
                return;
            }

            Authentication existingAuth = SecurityContextHolder.getContext().getAuthentication();
            if (existingAuth == null
                    || !existingAuth.isAuthenticated()
                    || existingAuth instanceof AnonymousAuthenticationToken) {
                UsernamePasswordAuthenticationToken authentication =
                        UsernamePasswordAuthenticationToken.authenticated(
                                principal,
                                null,
                                principal.getAuthorities()
                        );
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(authentication);
                SecurityContextHolder.setContext(context);
            }

            filterChain.doFilter(request, response);
        } catch (UnauthorizedException | UsernameNotFoundException ex) {
            handleAuthenticationFailure(
                    request,
                    response,
                    new BadCredentialsException("Invalid or expired access token"),
                    ERROR_CODE_INVALID_TOKEN,
                    HttpServletResponse.SC_UNAUTHORIZED
            );
        } catch (LockedException ex) {
            handleAuthenticationFailure(
                    request,
                    response,
                    new LockedException("User account is locked"),
                    ERROR_CODE_ACCOUNT_LOCKED,
                    HttpServletResponse.SC_FORBIDDEN
            );
        } catch (DisabledException ex) {
            handleAuthenticationFailure(
                    request,
                    response,
                    new DisabledException("User account is disabled"),
                    ERROR_CODE_ACCOUNT_DISABLED,
                    HttpServletResponse.SC_FORBIDDEN
            );
        } catch (AuthenticationException ex) {
            handleAuthenticationFailure(
                    request,
                    response,
                    new BadCredentialsException("Authentication failed"),
                    ERROR_CODE_INVALID_TOKEN,
                    HttpServletResponse.SC_UNAUTHORIZED
            );
        } catch (RuntimeException ex) {
            SecurityContextHolder.clearContext();
            throw ex;
        }
    }

    private void handleAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException,
            String errorCode,
            int httpStatus
    ) throws ServletException, IOException {
        SecurityContextHolder.clearContext();
        request.setAttribute(AUTH_FAILURE_EXCEPTION_ATTRIBUTE, authException);
        request.setAttribute(AUTH_FAILURE_CODE_ATTRIBUTE, errorCode);
        request.setAttribute(AUTH_FAILURE_STATUS_ATTRIBUTE, httpStatus);

        log.debug("Rejected Bearer authentication with code={} status={}", errorCode, httpStatus);

        if (authenticationEntryPoint != null) {
            authenticationEntryPoint.commence(request, response, authException);
            return;
        }

        response.setStatus(httpStatus);
    }

    private static BearerExtractionResult extractBearerToken(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return BearerExtractionResult.absent();
        }
        String trimmed = authorizationHeader.trim();
        if (trimmed.equalsIgnoreCase(BEARER_PREFIX)) {
            return BearerExtractionResult.missingToken();
        }
        if (trimmed.length() > BEARER_PREFIX.length()
                && trimmed.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())
                && Character.isWhitespace(trimmed.charAt(BEARER_PREFIX.length()))) {
            String token = trimmed.substring(BEARER_PREFIX.length()).trim();
            return token.isEmpty()
                    ? BearerExtractionResult.missingToken()
                    : BearerExtractionResult.present(token);
        }
        return BearerExtractionResult.absent();
    }

    private record BearerExtractionResult(boolean bearerSchemePresent, String token) {

        private static BearerExtractionResult absent() {
            return new BearerExtractionResult(false, null);
        }

        private static BearerExtractionResult missingToken() {
            return new BearerExtractionResult(true, null);
        }

        private static BearerExtractionResult present(String token) {
            return new BearerExtractionResult(true, token);
        }
    }
}
