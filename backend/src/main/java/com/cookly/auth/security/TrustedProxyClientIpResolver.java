package com.cookly.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Resolves the trustworthy client IP address using right-to-left trust-boundary hop peeling
 * against configured {@link TrustedProxyProperties}.
 * Never logs raw untrusted header payloads to prevent log injection and log amplification.
 */
@Component
public class TrustedProxyClientIpResolver implements ClientIpResolver {

    private static final Logger log = LoggerFactory.getLogger(TrustedProxyClientIpResolver.class);

    public static final String HEADER_X_FORWARDED_FOR = "X-Forwarded-For";
    public static final String HEADER_FORWARDED = "Forwarded";
    public static final String HEADER_X_REAL_IP = "X-Real-IP";

    private static final int MAX_TCP_PORT = 65535;

    private final TrustedProxyProperties properties;
    private volatile CompiledCidrs compiledCidrs;

    public TrustedProxyClientIpResolver(TrustedProxyProperties properties) {
        this.properties = properties;
        this.compiledCidrs = compileCidrs(properties.getCidrs());
    }

    @Override
    public ClientIpResolutionResult resolve(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("HttpServletRequest must not be null");
        }

        InetAddress remoteAddress = IpAddressUtils.parseLiteral(request.getRemoteAddr())
                .orElseThrow(() -> new IllegalStateException("Request remote peer address is missing or invalid"));
        String canonicalRemoteIp = IpAddressUtils.toCanonicalString(remoteAddress);

        List<IpCidrRange> trustedRanges = getTrustedRanges();
        if (trustedRanges.isEmpty() || !matchesAnyRange(remoteAddress, trustedRanges)) {
            return new ClientIpResolutionResult(
                    canonicalRemoteIp,
                    canonicalRemoteIp,
                    false,
                    false,
                    false,
                    null
            );
        }

        List<String> xffValues = extractHeaderValues(request, HEADER_X_FORWARDED_FOR);
        List<String> forwardedValues = extractHeaderValues(request, HEADER_FORWARDED);
        List<String> realIpValues = extractHeaderValues(request, HEADER_X_REAL_IP);

        if (xffValues.size() > 1) {
            return invalidFallback(canonicalRemoteIp, "DUPLICATE_X_FORWARDED_FOR");
        }
        if (forwardedValues.size() > 1) {
            return invalidFallback(canonicalRemoteIp, "DUPLICATE_FORWARDED_HEADER");
        }
        if (realIpValues.size() > 1) {
            return invalidFallback(canonicalRemoteIp, "DUPLICATE_X_REAL_IP");
        }

        if (!xffValues.isEmpty()) {
            return resolveFromXForwardedFor(xffValues.get(0), canonicalRemoteIp, trustedRanges);
        }
        if (!forwardedValues.isEmpty()) {
            return resolveFromForwardedHeader(forwardedValues.get(0), canonicalRemoteIp, trustedRanges);
        }
        if (!realIpValues.isEmpty()) {
            return resolveFromXRealIp(realIpValues.get(0), canonicalRemoteIp, trustedRanges);
        }

        return new ClientIpResolutionResult(
                canonicalRemoteIp,
                canonicalRemoteIp,
                true,
                false,
                false,
                null
        );
    }

    private ClientIpResolutionResult resolveFromXForwardedFor(
            String rawHeader,
            String canonicalRemoteIp,
            List<IpCidrRange> trustedRanges
    ) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return invalidFallback(canonicalRemoteIp, "XFF_MALFORMED");
        }
        if (rawHeader.length() > properties.getMaxHeaderLength()) {
            return invalidFallback(canonicalRemoteIp, "XFF_HEADER_TOO_LONG");
        }

        String[] rawHops = rawHeader.split(",", -1);
        if (rawHops.length > properties.getMaxHops()) {
            return invalidFallback(canonicalRemoteIp, "XFF_TOO_MANY_HOPS");
        }

        return peelRightToLeft(rawHops, false, canonicalRemoteIp, trustedRanges, "XFF_MALFORMED");
    }

    private ClientIpResolutionResult resolveFromForwardedHeader(
            String rawHeader,
            String canonicalRemoteIp,
            List<IpCidrRange> trustedRanges
    ) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return invalidFallback(canonicalRemoteIp, "FORWARDED_MALFORMED");
        }
        if (rawHeader.length() > properties.getMaxHeaderLength()) {
            return invalidFallback(canonicalRemoteIp, "FORWARDED_HEADER_TOO_LONG");
        }

        List<String> elements = splitCommaOutsideQuotes(rawHeader);
        if (elements == null || elements.isEmpty()) {
            return invalidFallback(canonicalRemoteIp, "FORWARDED_MALFORMED");
        }
        if (elements.size() > properties.getMaxHops()) {
            return invalidFallback(canonicalRemoteIp, "FORWARDED_TOO_MANY_HOPS");
        }

        String[] extractedForTokens = new String[elements.size()];
        for (int i = 0; i < elements.size(); i++) {
            String forToken = extractForParameter(elements.get(i));
            if (forToken == null) {
                extractedForTokens[i] = "";
            } else {
                extractedForTokens[i] = forToken;
            }
        }

        return peelRightToLeft(extractedForTokens, true, canonicalRemoteIp, trustedRanges, "FORWARDED_MALFORMED");
    }

    private ClientIpResolutionResult resolveFromXRealIp(
            String rawHeader,
            String canonicalRemoteIp,
            List<IpCidrRange> trustedRanges
    ) {
        if (rawHeader == null || rawHeader.isBlank()) {
            return invalidFallback(canonicalRemoteIp, "X_REAL_IP_MALFORMED");
        }
        if (rawHeader.length() > properties.getMaxHeaderLength()) {
            return invalidFallback(canonicalRemoteIp, "X_REAL_IP_TOO_LONG");
        }
        Optional<InetAddress> parsed = IpAddressUtils.parseLiteral(rawHeader.trim());
        if (parsed.isEmpty()) {
            return invalidFallback(canonicalRemoteIp, "X_REAL_IP_MALFORMED");
        }
        InetAddress address = parsed.get();
        if (matchesAnyRange(address, trustedRanges)) {
            return invalidFallback(canonicalRemoteIp, "NO_UNTRUSTED_CLIENT_HOP");
        }
        return new ClientIpResolutionResult(
                IpAddressUtils.toCanonicalString(address),
                canonicalRemoteIp,
                true,
                true,
                false,
                null
        );
    }

    private ClientIpResolutionResult peelRightToLeft(
            String[] hops,
            boolean allowRfc7239ForSyntax,
            String canonicalRemoteIp,
            List<IpCidrRange> trustedRanges,
            String malformedCode
    ) {
        for (int i = hops.length - 1; i >= 0; i--) {
            Optional<InetAddress> parsed = allowRfc7239ForSyntax
                    ? parseRfc7239ForIp(hops[i])
                    : IpAddressUtils.parseLiteral(hops[i].trim());
            if (parsed.isEmpty()) {
                return invalidFallback(canonicalRemoteIp, malformedCode);
            }
            InetAddress hopAddress = parsed.get();
            if (!matchesAnyRange(hopAddress, trustedRanges)) {
                return new ClientIpResolutionResult(
                        IpAddressUtils.toCanonicalString(hopAddress),
                        canonicalRemoteIp,
                        true,
                        true,
                        false,
                        null
                );
            }
        }
        return invalidFallback(canonicalRemoteIp, "NO_UNTRUSTED_CLIENT_HOP");
    }

    private ClientIpResolutionResult invalidFallback(String canonicalRemoteIp, String reason) {
        log.warn("Ignored invalid forwarded header from trusted proxy peerIp={}, reason={}", canonicalRemoteIp, reason);
        return new ClientIpResolutionResult(
                canonicalRemoteIp,
                canonicalRemoteIp,
                true,
                false,
                true,
                reason
        );
    }

    private List<IpCidrRange> getTrustedRanges() {
        List<String> current = properties.getCidrs();
        List<String> snapshot = current == null ? List.of() : List.copyOf(current);
        CompiledCidrs cached = this.compiledCidrs;
        if (!cached.sourceCidrs().equals(snapshot)) {
            cached = compileCidrs(snapshot);
            this.compiledCidrs = cached;
        }
        return cached.ranges();
    }

    private static CompiledCidrs compileCidrs(List<String> cidrs) {
        List<String> snapshot = cidrs == null ? List.of() : List.copyOf(cidrs);
        if (snapshot.isEmpty()) {
            return new CompiledCidrs(List.of(), List.of());
        }
        List<IpCidrRange> ranges = new ArrayList<>(snapshot.size());
        for (String raw : snapshot) {
            ranges.add(IpCidrRange.parse(raw));
        }
        return new CompiledCidrs(snapshot, List.copyOf(ranges));
    }

    private static boolean matchesAnyRange(InetAddress address, List<IpCidrRange> ranges) {
        for (IpCidrRange range : ranges) {
            if (range.matches(address)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> extractHeaderValues(HttpServletRequest request, String headerName) {
        Enumeration<String> headerValues = request.getHeaders(headerName);
        if (headerValues == null) {
            return List.of();
        }
        List<String> values = Collections.list(headerValues);
        return values.isEmpty() ? List.of() : values;
    }

    private static List<String> splitCommaOutsideQuotes(String raw) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
                current.append(ch);
            } else if (ch == ',' && !inQuotes) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        if (inQuotes) {
            return null;
        }
        parts.add(current.toString());
        return parts;
    }

    private static String extractForParameter(String element) {
        if (element == null || element.isBlank()) {
            return null;
        }
        String[] params = element.split(";", -1);
        String found = null;
        for (String param : params) {
            String trimmed = param.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            int eq = trimmed.indexOf('=');
            if (eq <= 0) {
                return null;
            }
            String key = trimmed.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String val = trimmed.substring(eq + 1).trim();
            if ("for".equals(key)) {
                if (found != null) {
                    return null;
                }
                found = val;
            }
        }
        return found;
    }

    private static Optional<InetAddress> parseRfc7239ForIp(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        String value = rawToken.trim();
        if (value.startsWith("\"") || value.endsWith("\"")) {
            if (value.length() < 2 || !value.startsWith("\"") || !value.endsWith("\"")) {
                return Optional.empty();
            }
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.isEmpty() || "unknown".equalsIgnoreCase(value) || value.startsWith("_")) {
            return Optional.empty();
        }
        if (value.startsWith("[")) {
            int closeIdx = value.indexOf(']');
            if (closeIdx <= 1) {
                return Optional.empty();
            }
            String ipInside = value.substring(1, closeIdx);
            String remainder = value.substring(closeIdx + 1);
            if (!remainder.isEmpty()) {
                if (!remainder.startsWith(":") || !isValidPort(remainder.substring(1))) {
                    return Optional.empty();
                }
            }
            Optional<InetAddress> addr = IpAddressUtils.parseLiteral(ipInside);
            return addr.filter(a -> a instanceof java.net.Inet6Address);
        }

        int firstColon = value.indexOf(':');
        if (firstColon >= 0 && value.indexOf(':', firstColon + 1) < 0 && value.indexOf('.') >= 0) {
            String hostPart = value.substring(0, firstColon);
            String portPart = value.substring(firstColon + 1);
            if (!isValidPort(portPart)) {
                return Optional.empty();
            }
            return IpAddressUtils.parseLiteral(hostPart);
        }

        return IpAddressUtils.parseLiteral(value);
    }

    private static boolean isValidPort(String portText) {
        if (portText == null || portText.isEmpty() || portText.length() > 5) {
            return false;
        }
        int port = 0;
        for (int i = 0; i < portText.length(); i++) {
            char ch = portText.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
            port = port * 10 + (ch - '0');
        }
        return port >= 1 && port <= MAX_TCP_PORT;
    }

    private record CompiledCidrs(List<String> sourceCidrs, List<IpCidrRange> ranges) {
    }
}
