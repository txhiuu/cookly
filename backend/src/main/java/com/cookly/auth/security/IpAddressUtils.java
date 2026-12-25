package com.cookly.auth.security;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Optional;

/**
 * Pure Java zero-DNS literal parser and RFC 5952 canonical formatter for IPv4 and IPv6 addresses.
 * Never delegates string parsing to OS DNS resolution.
 */
public final class IpAddressUtils {

    private static final int MAX_IP_LITERAL_LENGTH = 64;

    private IpAddressUtils() {
    }

    /**
     * Parses a strict IPv4 or IPv6 literal string without DNS resolution.
     * Rejects null, blank, whitespace, hostnames, leading-zero IPv4 octets, and zone identifiers.
     */
    public static Optional<InetAddress> parseLiteral(String rawAddress) {
        if (rawAddress == null || rawAddress.isBlank()) {
            return Optional.empty();
        }
        String candidate = rawAddress.trim();
        if (candidate.length() > MAX_IP_LITERAL_LENGTH) {
            return Optional.empty();
        }
        for (int i = 0; i < candidate.length(); i++) {
            char ch = candidate.charAt(i);
            if (!isAllowedIpCharacter(ch)) {
                return Optional.empty();
            }
        }

        byte[] bytes = candidate.indexOf(':') >= 0
                ? parseIpv6Bytes(candidate)
                : parseIpv4Bytes(candidate);
        if (bytes == null) {
            return Optional.empty();
        }

        try {
            return Optional.of(InetAddress.getByAddress(bytes));
        } catch (UnknownHostException ex) {
            return Optional.empty();
        }
    }

    /**
     * Formats an {@link InetAddress} into canonical lowercase representation
     * (IPv4 dotted-quad or RFC 5952 compressed IPv6).
     */
    public static String toCanonicalString(InetAddress address) {
        if (address instanceof Inet4Address) {
            return address.getHostAddress();
        }
        if (address instanceof Inet6Address) {
            return formatRfc5952(address.getAddress());
        }
        return address.getHostAddress();
    }

    private static boolean isAllowedIpCharacter(char ch) {
        return (ch >= '0' && ch <= '9')
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F')
                || ch == '.'
                || ch == ':';
    }

    private static byte[] parseIpv4Bytes(String literal) {
        String[] parts = literal.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        byte[] result = new byte[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            if (part.length() > 1 && part.charAt(0) == '0') {
                // Reject leading zeros to avoid octal vs decimal ambiguity across parsers.
                return null;
            }
            int value = 0;
            for (int j = 0; j < part.length(); j++) {
                char ch = part.charAt(j);
                if (ch < '0' || ch > '9') {
                    return null;
                }
                value = value * 10 + (ch - '0');
            }
            if (value > 255) {
                return null;
            }
            result[i] = (byte) value;
        }
        return result;
    }

    private static byte[] parseIpv6Bytes(String literal) {
        if (literal.indexOf(":::") >= 0) {
            return null;
        }
        if (literal.startsWith(":") && !literal.startsWith("::")) {
            return null;
        }
        if (literal.endsWith(":") && !literal.endsWith("::")) {
            return null;
        }

        int doubleColonIndex = literal.indexOf("::");
        if (doubleColonIndex >= 0 && literal.indexOf("::", doubleColonIndex + 2) >= 0) {
            return null;
        }

        String[] leftGroups;
        String[] rightGroups;
        if (doubleColonIndex >= 0) {
            String leftPart = literal.substring(0, doubleColonIndex);
            String rightPart = literal.substring(doubleColonIndex + 2);
            leftGroups = leftPart.isEmpty() ? new String[0] : leftPart.split(":", -1);
            rightGroups = rightPart.isEmpty() ? new String[0] : rightPart.split(":", -1);
        } else {
            leftGroups = literal.split(":", -1);
            rightGroups = new String[0];
        }

        byte[] embeddedIpv4 = null;
        int leftSlotCount = leftGroups.length;
        int rightSlotCount = rightGroups.length;

        if (rightGroups.length > 0 && rightGroups[rightGroups.length - 1].indexOf('.') >= 0) {
            embeddedIpv4 = parseIpv4Bytes(rightGroups[rightGroups.length - 1]);
            if (embeddedIpv4 == null) {
                return null;
            }
            rightSlotCount = rightGroups.length - 1 + 2;
        } else if (doubleColonIndex < 0 && leftGroups.length > 0 && leftGroups[leftGroups.length - 1].indexOf('.') >= 0) {
            embeddedIpv4 = parseIpv4Bytes(leftGroups[leftGroups.length - 1]);
            if (embeddedIpv4 == null) {
                return null;
            }
            leftSlotCount = leftGroups.length - 1 + 2;
        }

        int totalExplicitSlots = leftSlotCount + rightSlotCount;
        if (doubleColonIndex >= 0) {
            if (totalExplicitSlots >= 8) {
                return null;
            }
        } else if (totalExplicitSlots != 8) {
            return null;
        }

        int zeroFillSlots = doubleColonIndex >= 0 ? 8 - totalExplicitSlots : 0;
        byte[] result = new byte[16];
        int bytePos = 0;

        int leftHexCount = (doubleColonIndex < 0 && embeddedIpv4 != null) ? leftGroups.length - 1 : leftGroups.length;
        for (int i = 0; i < leftHexCount; i++) {
            int hextet = parseHextet(leftGroups[i]);
            if (hextet < 0) {
                return null;
            }
            result[bytePos++] = (byte) (hextet >>> 8);
            result[bytePos++] = (byte) hextet;
        }

        bytePos += zeroFillSlots * 2;

        int rightHexCount = (doubleColonIndex >= 0 && embeddedIpv4 != null) ? rightGroups.length - 1 : rightGroups.length;
        for (int i = 0; i < rightHexCount; i++) {
            int hextet = parseHextet(rightGroups[i]);
            if (hextet < 0) {
                return null;
            }
            result[bytePos++] = (byte) (hextet >>> 8);
            result[bytePos++] = (byte) hextet;
        }

        if (embeddedIpv4 != null) {
            System.arraycopy(embeddedIpv4, 0, result, bytePos, 4);
        }

        return result;
    }

    private static int parseHextet(String group) {
        if (group.isEmpty() || group.length() > 4) {
            return -1;
        }
        int value = 0;
        for (int i = 0; i < group.length(); i++) {
            char ch = group.charAt(i);
            int digit = Character.digit(ch, 16);
            if (digit < 0) {
                return -1;
            }
            value = (value << 4) | digit;
        }
        return value;
    }

    private static String formatRfc5952(byte[] bytes) {
        int[] hextets = new int[8];
        for (int i = 0; i < 8; i++) {
            hextets[i] = ((bytes[i * 2] & 0xFF) << 8) | (bytes[i * 2 + 1] & 0xFF);
        }

        int bestStart = -1;
        int bestLength = 0;
        int currentStart = -1;
        int currentLength = 0;
        for (int i = 0; i < 8; i++) {
            if (hextets[i] == 0) {
                if (currentStart < 0) {
                    currentStart = i;
                    currentLength = 1;
                } else {
                    currentLength++;
                }
                if (currentLength > bestLength) {
                    bestStart = currentStart;
                    bestLength = currentLength;
                }
            } else {
                currentStart = -1;
                currentLength = 0;
            }
        }
        if (bestLength < 2) {
            bestStart = -1;
            bestLength = 0;
        }

        StringBuilder out = new StringBuilder(39);
        int i = 0;
        while (i < 8) {
            if (i == bestStart) {
                out.append("::");
                i += bestLength;
                continue;
            }
            if (i > 0 && (bestStart < 0 || i != bestStart + bestLength)) {
                out.append(':');
            }
            out.append(Integer.toHexString(hextets[i]));
            i++;
        }
        return out.toString();
    }
}
