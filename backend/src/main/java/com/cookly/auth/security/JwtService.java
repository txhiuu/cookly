package com.cookly.auth.security;

import com.cookly.common.exception.UnauthorizedException;
import com.cookly.user.entity.RoleName;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Core JWT Access Token generator, parser, and validator pinned strictly to HS256.
 * Role claims inside the JWT are non-authoritative; WP04-A2 resolves live DB authorities.
 */
@Service
public class JwtService {

    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_AUTH_VERSION = "auth_version";
    private static final String EXPECTED_ALGORITHM = Jwts.SIG.HS256.getId();

    private final SecretKey signingKey;
    private final JwtParser jwtParser;
    private final String issuer;
    private final String audience;
    private final long accessExpirationSeconds;
    private final long clockSkewSeconds;
    private final Clock clock;

    @Autowired
    public JwtService(JwtProperties properties, Clock clock) {
        Objects.requireNonNull(properties, "JwtProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");

        byte[] keyBytes = properties.validateAndDecodeSecret(true);
        this.signingKey = new SecretKeySpec(keyBytes, "HmacSHA256");
        this.issuer = properties.getIssuer().trim();
        this.audience = properties.getAudience().trim();
        this.accessExpirationSeconds = properties.getAccessExpirationSeconds();
        this.clockSkewSeconds = properties.getClockSkewSeconds();

        this.jwtParser = Jwts.parser()
                .verifyWith(this.signingKey)
                .requireIssuer(this.issuer)
                .requireAudience(this.audience)
                .clock(() -> Date.from(this.clock.instant()))
                .clockSkewSeconds(this.clockSkewSeconds)
                .build();
    }

    public JwtService(JwtProperties properties) {
        this(properties, Clock.systemUTC());
    }

    /**
     * Generates an HS256-signed JWT Access Token with minimal non-sensitive claims and authVersion = 0.
     */
    public String generateAccessToken(UUID userId, Collection<RoleName> roles) {
        return generateAccessToken(userId, roles, 0L);
    }

    /**
     * Generates an HS256-signed JWT Access Token with minimal non-sensitive claims and monotonic auth_version.
     */
    public String generateAccessToken(UUID userId, Collection<RoleName> roles, long authVersion) {
        Objects.requireNonNull(userId, "userId must not be null");
        if (authVersion < 0) {
            throw new IllegalArgumentException("authVersion must not be negative");
        }

        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plusSeconds(accessExpirationSeconds);
        String tokenId = UUID.randomUUID().toString();
        List<String> roleNames = roles == null
                ? List.of()
                : roles.stream()
                        .filter(Objects::nonNull)
                        .map(RoleName::name)
                        .distinct()
                        .sorted()
                        .toList();

        return Jwts.builder()
                .id(tokenId)
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(userId.toString())
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .claim(CLAIM_ROLES, roleNames)
                .claim(CLAIM_AUTH_VERSION, authVersion)
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Validates signature, pinned HS256 algorithm, issuer, audience, timestamps, subject, and token ID.
     */
    public AccessTokenClaims parseAndValidateAccessToken(String token) {
        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("Invalid or expired access token");
        }

        try {
            Jws<Claims> jws = jwtParser.parseSignedClaims(token);
            if (!EXPECTED_ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
                throw new UnauthorizedException("Invalid or expired access token");
            }
            return validateAndExtractClaims(jws);
        } catch (UnauthorizedException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
    }

    public boolean validateAccessToken(String token) {
        try {
            parseAndValidateAccessToken(token);
            return true;
        } catch (UnauthorizedException ex) {
            return false;
        }
    }

    public String extractSubject(String token) {
        return parseAndValidateAccessToken(token).subject();
    }

    public UUID extractUserId(String token) {
        return parseAndValidateAccessToken(token).userId();
    }

    public String extractTokenId(String token) {
        return parseAndValidateAccessToken(token).tokenId();
    }

    public String extractIssuer(String token) {
        return parseAndValidateAccessToken(token).issuer();
    }

    public Set<String> extractAudience(String token) {
        return parseAndValidateAccessToken(token).audience();
    }

    public Instant extractIssuedAt(String token) {
        return parseAndValidateAccessToken(token).issuedAt();
    }

    public Instant extractExpiration(String token) {
        return parseAndValidateAccessToken(token).expiresAt();
    }

    public List<String> extractRoles(String token) {
        return parseAndValidateAccessToken(token).roles();
    }

    public long extractAuthVersion(String token) {
        return parseAndValidateAccessToken(token).authVersion();
    }

    /**
     * Checks whether a properly signed HS256 token has expired.
     * Throws UnauthorizedException if the token signature, algorithm, issuer, audience, or structure is invalid.
     */
    public boolean isTokenExpired(String token) {
        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
        try {
            Jws<Claims> jws = jwtParser.parseSignedClaims(token);
            if (!EXPECTED_ALGORITHM.equals(jws.getHeader().getAlgorithm())) {
                throw new UnauthorizedException("Invalid or expired access token");
            }
            validateAndExtractClaims(jws);
            return false;
        } catch (ExpiredJwtException expiredEx) {
            if (!EXPECTED_ALGORITHM.equals(expiredEx.getHeader().getAlgorithm())) {
                throw new UnauthorizedException("Invalid or expired access token");
            }
            validateBasicStructure(expiredEx.getClaims());
            return true;
        } catch (UnauthorizedException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
    }

    private AccessTokenClaims validateAndExtractClaims(Jws<Claims> jws) {
        Claims claims = jws.getPayload();
        AccessTokenClaims parsed = validateBasicStructure(claims);

        Instant allowedLatestIssuedAt = clock.instant().plusSeconds(clockSkewSeconds);
        if (parsed.issuedAt().isAfter(allowedLatestIssuedAt)) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
        return parsed;
    }

    private static AccessTokenClaims validateBasicStructure(Claims claims) {
        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
        UUID userId = UUID.fromString(subject);

        String tokenId = claims.getId();
        if (tokenId == null || tokenId.isBlank()) {
            throw new UnauthorizedException("Invalid or expired access token");
        }

        Date issuedAtDate = claims.getIssuedAt();
        Date expirationDate = claims.getExpiration();
        if (issuedAtDate == null || expirationDate == null) {
            throw new UnauthorizedException("Invalid or expired access token");
        }

        Instant issuedAt = issuedAtDate.toInstant();
        Instant expiresAt = expirationDate.toInstant();
        if (!expiresAt.isAfter(issuedAt)) {
            throw new UnauthorizedException("Invalid or expired access token");
        }

        List<String> roles = extractRoleNames(claims.get(CLAIM_ROLES));
        long authVersion = extractAuthVersionClaim(claims.get(CLAIM_AUTH_VERSION));
        Set<String> audiences = claims.getAudience() == null ? Set.of() : claims.getAudience();

        return new AccessTokenClaims(
                userId,
                subject,
                tokenId,
                claims.getIssuer(),
                audiences,
                issuedAt,
                expiresAt,
                roles,
                authVersion
        );
    }

    private static long extractAuthVersionClaim(Object rawAuthVersion) {
        if (!(rawAuthVersion instanceof Integer || rawAuthVersion instanceof Long)) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
        long authVersion = ((Number) rawAuthVersion).longValue();
        if (authVersion < 0) {
            throw new UnauthorizedException("Invalid or expired access token");
        }
        return authVersion;
    }

    private static List<String> extractRoleNames(Object rawRoles) {
        if (rawRoles == null) {
            return List.of();
        }
        if (!(rawRoles instanceof Collection<?> collection)) {
            throw new IllegalArgumentException("Invalid roles claim format");
        }
        return collection.stream()
                .map(value -> {
                    if (!(value instanceof String roleName) || roleName.isBlank()) {
                        throw new IllegalArgumentException("Invalid role entry in JWT");
                    }
                    return roleName;
                })
                .distinct()
                .toList();
    }
}
