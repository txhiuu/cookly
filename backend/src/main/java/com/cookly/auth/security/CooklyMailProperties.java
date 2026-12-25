package com.cookly.auth.security;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Externalized mail dispatch settings; SMTP credentials remain strictly in Spring Mail env vars.
 */
@Validated
@ConfigurationProperties(prefix = "app.mail")
public class CooklyMailProperties {

    private boolean enabled = false;

    @NotBlank(message = "app.mail.from must not be blank")
    @Email(message = "app.mail.from must be a valid email address")
    private String from = "no-reply@cookly.vn";

    @NotBlank(message = "app.mail.frontend-url must not be blank")
    private String frontendUrl = "http://localhost:3000";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getFrom() {
        return from;
    }

    public void setFrom(String from) {
        this.from = from;
    }

    public String getFrontendUrl() {
        return frontendUrl;
    }

    public void setFrontendUrl(String frontendUrl) {
        this.frontendUrl = frontendUrl;
    }

    public String validateAndNormalizeFrontendUrl() {
        if (frontendUrl == null || frontendUrl.isBlank()) {
            throw new IllegalStateException("APP_FRONTEND_URL must not be blank");
        }
        String trimmed = frontendUrl.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new IllegalStateException("APP_FRONTEND_URL is not a valid HTTP/HTTPS URL", ex);
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if ((!"http".equals(scheme) && !"https".equals(scheme))
                || uri.getHost() == null
                || uri.getHost().isBlank()
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {
            throw new IllegalStateException("APP_FRONTEND_URL must be a clean http(s) base URL");
        }
        return trimmed;
    }
}
