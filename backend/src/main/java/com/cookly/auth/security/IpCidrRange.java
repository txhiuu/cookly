package com.cookly.auth.security;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.Arrays;

/**
 * Immutable CIDR matcher supporting strict IPv4 (/1..32) and IPv6 (/1..128) subnets.
 * Disallows /0 wildcards so untrusted internet ranges cannot accidentally become trusted proxies.
 */
public final class IpCidrRange {

    private final byte[] networkBytes;
    private final int prefixLength;
    private final boolean ipv4;

    private IpCidrRange(byte[] networkBytes, int prefixLength, boolean ipv4) {
        this.networkBytes = networkBytes;
        this.prefixLength = prefixLength;
        this.ipv4 = ipv4;
    }

    public static IpCidrRange parse(String rawCidr) {
        if (rawCidr == null || rawCidr.isBlank()) {
            throw new IllegalStateException("Trusted proxy CIDR entry must not be blank");
        }
        String trimmed = rawCidr.trim();
        if (!trimmed.equals(rawCidr.trim()) || hasWhitespace(trimmed)) {
            throw new IllegalStateException("Trusted proxy CIDR entry contains invalid whitespace");
        }

        int slashIndex = trimmed.indexOf('/');
        String ipPart;
        Integer explicitPrefix = null;
        if (slashIndex >= 0) {
            if (trimmed.indexOf('/', slashIndex + 1) >= 0) {
                throw new IllegalStateException("Trusted proxy CIDR entry contains multiple '/' separators");
            }
            ipPart = trimmed.substring(0, slashIndex);
            String prefixPart = trimmed.substring(slashIndex + 1);
            if (prefixPart.isEmpty()) {
                throw new IllegalStateException("Trusted proxy CIDR prefix must not be empty");
            }
            try {
                explicitPrefix = Integer.parseInt(prefixPart);
            } catch (NumberFormatException ex) {
                throw new IllegalStateException("Trusted proxy CIDR prefix must be a valid integer", ex);
            }
        } else {
            ipPart = trimmed;
        }

        InetAddress address = IpAddressUtils.parseLiteral(ipPart)
                .orElseThrow(() -> new IllegalStateException("Trusted proxy CIDR contains invalid IP address"));

        boolean isIpv4 = address instanceof Inet4Address;
        int maxPrefix = isIpv4 ? 32 : 128;
        int resolvedPrefix = explicitPrefix != null ? explicitPrefix : maxPrefix;
        if (resolvedPrefix < 1 || resolvedPrefix > maxPrefix) {
            throw new IllegalStateException(
                    "Trusted proxy CIDR prefix must be between 1 and " + maxPrefix
            );
        }

        byte[] masked = applyPrefixMask(address.getAddress(), resolvedPrefix);
        return new IpCidrRange(masked, resolvedPrefix, isIpv4);
    }

    public boolean matches(InetAddress address) {
        if (address == null) {
            return false;
        }
        boolean addressIsIpv4 = address instanceof Inet4Address;
        if (ipv4 != addressIsIpv4) {
            return false;
        }
        byte[] candidateBytes = address.getAddress();
        if (candidateBytes.length != networkBytes.length) {
            return false;
        }

        int fullBytes = prefixLength / 8;
        for (int i = 0; i < fullBytes; i++) {
            if (candidateBytes[i] != networkBytes[i]) {
                return false;
            }
        }
        int remainingBits = prefixLength % 8;
        if (remainingBits == 0) {
            return true;
        }
        int mask = 0xFF << (8 - remainingBits);
        return (candidateBytes[fullBytes] & mask) == (networkBytes[fullBytes] & mask);
    }

    public int getPrefixLength() {
        return prefixLength;
    }

    public boolean isIpv4() {
        return ipv4;
    }

    private static byte[] applyPrefixMask(byte[] source, int prefixLength) {
        byte[] masked = Arrays.copyOf(source, source.length);
        int fullBytes = prefixLength / 8;
        int remainingBits = prefixLength % 8;
        if (fullBytes < masked.length) {
            if (remainingBits != 0) {
                int mask = 0xFF << (8 - remainingBits);
                masked[fullBytes] = (byte) (masked[fullBytes] & mask);
                fullBytes++;
            }
            for (int i = fullBytes; i < masked.length; i++) {
                masked[i] = 0;
            }
        }
        return masked;
    }

    private static boolean hasWhitespace(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isWhitespace(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        try {
            String host = IpAddressUtils.toCanonicalString(
                    ipv4 ? Inet4Address.getByAddress(networkBytes) : Inet6Address.getByAddress(networkBytes)
            );
            return host + "/" + prefixLength;
        } catch (Exception ex) {
            return "IpCidrRange[prefixLength=" + prefixLength + "]";
        }
    }
}
