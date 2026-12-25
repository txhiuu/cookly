package com.cookly.auth.entity;

import com.cookly.common.exception.BadRequestException;

import java.util.Locale;

/**
 * Client device platform controlling Refresh Token transport:
 * WEB uses HttpOnly cookies + Signed CSRF, while IOS/ANDROID use JSON body + SecureStore.
 */
public enum DevicePlatform {
    WEB,
    IOS,
    ANDROID;

    public boolean isNativeMobile() {
        return this == IOS || this == ANDROID;
    }

    public static DevicePlatform parseHeaderOrNull(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        String normalized = headerValue.trim().toUpperCase(Locale.ROOT);
        try {
            return DevicePlatform.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("Unsupported X-Client-Platform value: " + headerValue.trim());
        }
    }

    public static DevicePlatform resolve(DevicePlatform bodyPlatform, String headerValue) {
        DevicePlatform headerPlatform = parseHeaderOrNull(headerValue);
        if (headerPlatform != null && bodyPlatform != null && headerPlatform != bodyPlatform) {
            throw new BadRequestException("Conflicting client platform between header and request body");
        }
        if (headerPlatform != null) {
            return headerPlatform;
        }
        return bodyPlatform != null ? bodyPlatform : WEB;
    }
}
