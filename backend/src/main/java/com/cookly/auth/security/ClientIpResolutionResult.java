package com.cookly.auth.security;

/**
 * Result of resolving the client IP address against configured trusted proxy boundaries.
 */
public record ClientIpResolutionResult(
        String clientIp,
        String directPeerIp,
        boolean fromTrustedProxy,
        boolean forwardedHeaderUsed,
        boolean invalidForwardedHeader,
        String fallbackReason
) {
}
