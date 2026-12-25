package com.cookly.auth.security;

import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Externalized Google OAuth verification settings shared across Web, iOS, and Android clients.
 * Client IDs must never be hardcoded in application source code.
 */
@Validated
@ConfigurationProperties(prefix = "app.oauth.google")
public class GoogleOAuthProperties {

    private static final List<String> DEFAULT_ISSUERS = List.of(
            "https://accounts.google.com",
            "accounts.google.com"
    );

    private static final List<String> PLACEHOLDER_MARKERS = List.of(
            "change_me",
            "changeme",
            "replace_with",
            "placeholder",
            "your_google_client_id",
            "your-google-client-id"
    );

    private boolean enabled = false;

    private List<String> clientIds = new ArrayList<>();

    private List<String> allowedIssuers = new ArrayList<>(DEFAULT_ISSUERS);

    @PositiveOrZero(message = "app.oauth.google.clock-skew-seconds must be zero or positive")
    private long clockSkewSeconds = 30L;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getClientIds() {
        return clientIds;
    }

    public void setClientIds(List<String> clientIds) {
        this.clientIds = clientIds == null ? new ArrayList<>() : new ArrayList<>(clientIds);
    }

    public List<String> getAllowedIssuers() {
        return allowedIssuers;
    }

    public void setAllowedIssuers(List<String> allowedIssuers) {
        this.allowedIssuers = allowedIssuers == null ? new ArrayList<>() : new ArrayList<>(allowedIssuers);
    }

    public long getClockSkewSeconds() {
        return clockSkewSeconds;
    }

    public void setClockSkewSeconds(long clockSkewSeconds) {
        this.clockSkewSeconds = clockSkewSeconds;
    }

    public List<String> getNormalizedClientIds() {
        if (clientIds == null || clientIds.isEmpty()) {
            return List.of();
        }
        return clientIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    public List<String> getNormalizedAllowedIssuers() {
        if (allowedIssuers == null || allowedIssuers.isEmpty()) {
            return DEFAULT_ISSUERS;
        }
        List<String> normalized = allowedIssuers.stream()
                .filter(iss -> iss != null && !iss.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
        return normalized.isEmpty() ? DEFAULT_ISSUERS : normalized;
    }

    public void validateConfiguration(boolean allowTestClientIds) {
        if (!enabled) {
            return;
        }
        List<String> normalized = getNormalizedClientIds();
        if (normalized.isEmpty()) {
            throw new IllegalStateException(
                    "GOOGLE_CLIENT_IDS must contain at least one configured client ID when APP_OAUTH_GOOGLE_ENABLED=true"
            );
        }
        for (String clientId : normalized) {
            String lower = clientId.toLowerCase(Locale.ROOT);
            for (String marker : PLACEHOLDER_MARKERS) {
                if (lower.contains(marker)) {
                    throw new IllegalStateException(
                            "GOOGLE_CLIENT_IDS contains a placeholder value and must not be used"
                    );
                }
            }
            if (!allowTestClientIds && lower.contains("cookly-test-only")) {
                throw new IllegalStateException(
                        "Test-only Google client IDs are forbidden outside the test profile"
                );
            }
        }
    }
}
