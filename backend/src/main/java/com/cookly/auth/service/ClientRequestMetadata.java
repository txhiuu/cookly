package com.cookly.auth.service;

/**
 * Truncated transport metadata recorded alongside refresh token audit records.
 */
public record ClientRequestMetadata(
        String userAgent,
        String ipAddress
) {
    private static final int MAX_USER_AGENT_LENGTH = 500;
    private static final int MAX_IP_LENGTH = 45;

    public ClientRequestMetadata {
        userAgent = truncate(userAgent, MAX_USER_AGENT_LENGTH);
        ipAddress = truncate(ipAddress, MAX_IP_LENGTH);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
