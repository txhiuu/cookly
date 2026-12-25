package com.cookly.auth.security;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

/**
 * Externalized trusted reverse-proxy CIDR settings.
 * Empty CIDR list disables forwarded-header trust and strictly enforces the direct peer address.
 */
@Validated
@ConfigurationProperties(prefix = "app.security.trusted-proxy")
public class TrustedProxyProperties {

    public static final int DEFAULT_MAX_HEADER_LENGTH = 1024;
    public static final int DEFAULT_MAX_HOPS = 16;

    private List<String> cidrs = new ArrayList<>();

    @Min(value = 64, message = "app.security.trusted-proxy.max-header-length must be at least 64")
    @Max(value = 16384, message = "app.security.trusted-proxy.max-header-length must not exceed 16384")
    private int maxHeaderLength = DEFAULT_MAX_HEADER_LENGTH;

    @Min(value = 1, message = "app.security.trusted-proxy.max-hops must be at least 1")
    @Max(value = 64, message = "app.security.trusted-proxy.max-hops must not exceed 64")
    private int maxHops = DEFAULT_MAX_HOPS;

    public List<String> getCidrs() {
        return cidrs;
    }

    public void setCidrs(List<String> cidrs) {
        this.cidrs = cidrs == null ? new ArrayList<>() : new ArrayList<>(cidrs);
    }

    public int getMaxHeaderLength() {
        return maxHeaderLength;
    }

    public void setMaxHeaderLength(int maxHeaderLength) {
        this.maxHeaderLength = maxHeaderLength;
    }

    public int getMaxHops() {
        return maxHops;
    }

    public void setMaxHops(int maxHops) {
        this.maxHops = maxHops;
    }

    public List<IpCidrRange> parseAndValidateCidrs() {
        if (cidrs == null || cidrs.isEmpty()) {
            return List.of();
        }
        List<IpCidrRange> parsed = new ArrayList<>(cidrs.size());
        for (String rawCidr : cidrs) {
            parsed.add(IpCidrRange.parse(rawCidr));
        }
        return List.copyOf(parsed);
    }
}
