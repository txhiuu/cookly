package com.cookly.common.util;

import com.cookly.common.exception.BadRequestException;

import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Shared normalization helpers for user identifiers, Vietnamese text search, slugs, codes, and URLs.
 */
public final class NormalizationUtils {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern MULTISPACE = Pattern.compile("[\\s\\p{Zs}]+");
    private static final Pattern NON_ASCII_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern EDGE_HYPHENS = Pattern.compile("^-+|-+$");
    private static final Pattern HTML_TAG_PATTERN = Pattern.compile("<\\s*/?\\s*[a-zA-Z!][^>]*>");
    private static final Pattern JAVASCRIPT_URI_PATTERN = Pattern.compile("javascript\\s*:", Pattern.CASE_INSENSITIVE);

    private NormalizationUtils() {
    }

    public static String normalizeEmail(String email) {
        if (email == null) {
            return null;
        }
        String trimmed = email.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String trimToNull(String value, int maxLength, String fieldName) {
        String trimmed = trimToNull(value);
        if (trimmed != null && trimmed.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    public static String collapseWhitespace(String value) {
        if (value == null) {
            return null;
        }
        String collapsed = MULTISPACE.matcher(value.trim()).replaceAll(" ").trim();
        return collapsed.isEmpty() ? null : collapsed;
    }

    /**
     * Folds Vietnamese diacritics (including đ/Đ) into plain ASCII base letters while preserving case.
     */
    public static String stripVietnameseAccents(String value) {
        if (value == null) {
            return null;
        }
        String replacedD = value.replace('đ', 'd').replace('Đ', 'D');
        String decomposed = Normalizer.normalize(replacedD, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(decomposed).replaceAll("");
    }

    /**
     * Produces a canonical lowercase ASCII search key (`a-z0-9` tokens separated by single spaces)
     * suitable for duplicate detection and PostgreSQL {@code pg_trgm} matching.
     */
    public static String normalizeSearchText(String value) {
        if (value == null) {
            return null;
        }
        String folded = stripVietnameseAccents(value).toLowerCase(Locale.ROOT);
        String alnumOnly = NON_ASCII_ALNUM.matcher(folded).replaceAll(" ").trim();
        return alnumOnly.isEmpty() ? null : alnumOnly;
    }

    /**
     * Generates a lowercase {@code kebab-case} URL slug from arbitrary Vietnamese or ASCII text.
     */
    public static String generateSlug(String value) {
        if (value == null) {
            return null;
        }
        String folded = stripVietnameseAccents(value).toLowerCase(Locale.ROOT);
        String hyphenated = NON_ASCII_ALNUM.matcher(folded).replaceAll("-");
        String slug = EDGE_HYPHENS.matcher(hyphenated).replaceAll("");
        return slug.isEmpty() ? null : slug;
    }

    public static String normalizeCode(String code) {
        String trimmed = trimToNull(code);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    public static String normalizeHttpUrl(String rawUrl, String fieldName) {
        String trimmed = trimToNull(rawUrl);
        if (trimmed == null) {
            return null;
        }
        if (trimmed.length() > 2048) {
            throw new BadRequestException(fieldName + " must not exceed 2048 characters");
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                throw new BadRequestException(fieldName + " must use http or https scheme");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BadRequestException(fieldName + " must include a valid host");
            }
            return trimmed;
        } catch (URISyntaxException ex) {
            throw new BadRequestException(fieldName + " must be a valid URL");
        }
    }

    /**
     * Returns a sanitized http/https URL or {@code null} if invalid, preventing malformed schemes in public DTOs.
     */
    public static String safeHttpUrlOrNull(String rawUrl) {
        try {
            return normalizeHttpUrl(rawUrl, "imageUrl");
        } catch (BadRequestException ex) {
            return null;
        }
    }

    /**
     * Escapes SQL LIKE wildcards ({@code \}, {@code %}, {@code _}) using backslash as the escape character.
     */
    public static String escapeSqlLike(String value) {
        if (value == null) {
            return null;
        }
        return value
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    /**
     * Rejects raw HTML tags or {@code javascript:} directives in catalog text inputs.
     */
    public static String rejectHtmlMarkup(String value, String fieldName) {
        if (value == null) {
            return null;
        }
        if (HTML_TAG_PATTERN.matcher(value).find() || JAVASCRIPT_URI_PATTERN.matcher(value).find()) {
            throw new BadRequestException(
                    "INVALID_TEXT_INPUT",
                    fieldName + " must not contain HTML markup or script directives"
            );
        }
        return value;
    }
}
