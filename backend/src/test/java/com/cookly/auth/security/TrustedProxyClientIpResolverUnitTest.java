package com.cookly.auth.security;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.config.TrustedProxyConfig;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.InetAddress;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrustedProxyClientIpResolverUnitTest {

    @Test
    void shouldParseAndCanonicalizeStrictIpv4AndIpv6LiteralsWithoutDns() {
        InetAddress ipv4 = IpAddressUtils.parseLiteral("203.0.113.195").orElseThrow();
        assertThat(IpAddressUtils.toCanonicalString(ipv4)).isEqualTo("203.0.113.195");

        InetAddress fullIpv6 = IpAddressUtils.parseLiteral("2001:0DB8:0000:0000:0001:0000:0000:0001").orElseThrow();
        assertThat(IpAddressUtils.toCanonicalString(fullIpv6)).isEqualTo("2001:db8::1:0:0:1");

        InetAddress loopbackV6 = IpAddressUtils.parseLiteral("0:0:0:0:0:0:0:1").orElseThrow();
        assertThat(IpAddressUtils.toCanonicalString(loopbackV6)).isEqualTo("::1");

        InetAddress mappedV4 = IpAddressUtils.parseLiteral("::ffff:198.51.100.7").orElseThrow();
        assertThat(IpAddressUtils.toCanonicalString(mappedV4)).isEqualTo("198.51.100.7");

        assertThat(IpAddressUtils.parseLiteral("010.0.0.1")).isEmpty();
        assertThat(IpAddressUtils.parseLiteral("999.0.0.1")).isEmpty();
        assertThat(IpAddressUtils.parseLiteral("evil.example.com")).isEmpty();
        assertThat(IpAddressUtils.parseLiteral("2001:db8:::1")).isEmpty();
        assertThat(IpAddressUtils.parseLiteral("1:2:3:4:5:6:7::8")).isEmpty();
        assertThat(IpAddressUtils.parseLiteral("fe80::1%eth0")).isEmpty();
    }

    @Test
    void shouldValidateTrustedProxyCidrsAndFailFastOnMalformedOrWildcardSubnets() {
        TrustedProxyProperties validProps = new TrustedProxyProperties();
        validProps.setCidrs(List.of("10.0.0.5/8", "172.16.0.0/12", "192.168.1.10", "2001:db8:1::/64"));
        List<IpCidrRange> ranges = validProps.parseAndValidateCidrs();
        assertThat(ranges).hasSize(4);
        assertThat(ranges.get(0).toString()).isEqualTo("10.0.0.0/8");
        assertThat(ranges.get(2).toString()).isEqualTo("192.168.1.10/32");
        assertThat(ranges.get(3).toString()).isEqualTo("2001:db8:1::/64");

        TrustedProxyConfig config = new TrustedProxyConfig();
        assertThatCode(() -> config.trustedProxyPropertiesStartupValidator(validProps).afterPropertiesSet())
                .doesNotThrowAnyException();

        for (String invalidCidr : List.of(
                "",
                " ",
                "0.0.0.0/0",
                "::/0",
                "10.0.0.0/33",
                "10.0.0.0/-1",
                "2001:db8::/129",
                "10.0.0.0/abc",
                "not-a-cidr/24",
                "10.0.0.0/24/1"
        )) {
            TrustedProxyProperties badProps = new TrustedProxyProperties();
            badProps.setCidrs(List.of(invalidCidr));
            assertThatThrownBy(() -> config.trustedProxyPropertiesStartupValidator(badProps).afterPropertiesSet())
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void shouldUseRemotePeerWhenProxyListEmptyOrDirectPeerNotTrustedEvenIfHeadersSpoofed() {
        TrustedProxyProperties emptyProps = new TrustedProxyProperties();
        TrustedProxyClientIpResolver noProxyResolver = new TrustedProxyClientIpResolver(emptyProps);

        MockHttpServletRequest directRequest = new MockHttpServletRequest();
        directRequest.setRemoteAddr("198.51.100.25");
        directRequest.addHeader("X-Forwarded-For", "8.8.8.8");
        directRequest.addHeader("Forwarded", "for=1.1.1.1");
        directRequest.addHeader("X-Real-IP", "9.9.9.9");

        ClientIpResolutionResult resultNoProxy = noProxyResolver.resolve(directRequest);
        assertThat(resultNoProxy.clientIp()).isEqualTo("198.51.100.25");
        assertThat(resultNoProxy.fromTrustedProxy()).isFalse();
        assertThat(resultNoProxy.forwardedHeaderUsed()).isFalse();
        assertThat(resultNoProxy.invalidForwardedHeader()).isFalse();

        TrustedProxyProperties proxyProps = new TrustedProxyProperties();
        proxyProps.setCidrs(List.of("10.0.0.0/8"));
        TrustedProxyClientIpResolver proxyResolver = new TrustedProxyClientIpResolver(proxyProps);

        ClientIpResolutionResult resultUntrustedPeer = proxyResolver.resolve(directRequest);
        assertThat(resultUntrustedPeer.clientIp()).isEqualTo("198.51.100.25");
        assertThat(resultUntrustedPeer.fromTrustedProxy()).isFalse();
        assertThat(resultUntrustedPeer.forwardedHeaderUsed()).isFalse();
    }

    @Test
    void shouldPeelMultiProxyChainRightToLeftForIpv4Ipv6Rfc7239AndXRealIp() {
        TrustedProxyProperties props = new TrustedProxyProperties();
        props.setCidrs(List.of("10.0.0.0/8", "172.16.0.0/12", "fd00::/8"));
        TrustedProxyClientIpResolver resolver = new TrustedProxyClientIpResolver(props);

        // Multi-proxy chain where leftmost IP is attacker-spoofed and middle hop is authentic client
        MockHttpServletRequest multiProxyReq = new MockHttpServletRequest();
        multiProxyReq.setRemoteAddr("10.10.2.8");
        multiProxyReq.addHeader("X-Forwarded-For", "8.8.8.8, 203.0.113.55, 172.16.0.12, 10.1.2.3");

        ClientIpResolutionResult xffResult = resolver.resolve(multiProxyReq);
        assertThat(xffResult.clientIp()).isEqualTo("203.0.113.55");
        assertThat(xffResult.directPeerIp()).isEqualTo("10.10.2.8");
        assertThat(xffResult.fromTrustedProxy()).isTrue();
        assertThat(xffResult.forwardedHeaderUsed()).isTrue();
        assertThat(xffResult.invalidForwardedHeader()).isFalse();

        // Attacker injects malformed left token before edge proxy appends real IP: right-to-left still recovers real IP
        MockHttpServletRequest spoofGarbageLeftReq = new MockHttpServletRequest();
        spoofGarbageLeftReq.setRemoteAddr("10.10.2.8");
        spoofGarbageLeftReq.addHeader("X-Forwarded-For", "spoofed-junk, 198.51.100.88");
        assertThat(resolver.resolve(spoofGarbageLeftReq).clientIp()).isEqualTo("198.51.100.88");

        // RFC 7239 Forwarded with bracketed quoted IPv6 + port and trusted IPv6 relay
        MockHttpServletRequest forwardedReq = new MockHttpServletRequest();
        forwardedReq.setRemoteAddr("fd00:1::5");
        forwardedReq.addHeader("Forwarded", "for=\"[2001:0DB8:0000:0000:0000:0000:0000:0042]:4711\";proto=https, for=10.20.0.1");
        ClientIpResolutionResult forwardedResult = resolver.resolve(forwardedReq);
        assertThat(forwardedResult.clientIp()).isEqualTo("2001:db8::42");
        assertThat(forwardedResult.directPeerIp()).isEqualTo("fd00:1::5");
        assertThat(forwardedResult.forwardedHeaderUsed()).isTrue();

        // X-Real-IP fallback when XFF & Forwarded are absent
        MockHttpServletRequest realIpReq = new MockHttpServletRequest();
        realIpReq.setRemoteAddr("10.0.0.2");
        realIpReq.addHeader("X-Real-IP", "2001:db8:0:0::9");
        ClientIpResolutionResult realIpResult = resolver.resolve(realIpReq);
        assertThat(realIpResult.clientIp()).isEqualTo("2001:db8::9");
        assertThat(realIpResult.forwardedHeaderUsed()).isTrue();
    }

    @Test
    void shouldFallbackToRemotePeerOnDuplicateMalformedOrOversizedHeadersWithoutLoggingRawHeader() {
        TrustedProxyProperties props = new TrustedProxyProperties();
        props.setCidrs(List.of("10.0.0.0/8"));
        props.setMaxHeaderLength(80);
        props.setMaxHops(3);
        TrustedProxyClientIpResolver resolver = new TrustedProxyClientIpResolver(props);

        Logger logger = (Logger) LoggerFactory.getLogger(TrustedProxyClientIpResolver.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            // 1. Duplicate X-Forwarded-For headers
            MockHttpServletRequest dupXff = new MockHttpServletRequest();
            dupXff.setRemoteAddr("10.0.0.10");
            dupXff.addHeader("X-Forwarded-For", "1.1.1.1");
            dupXff.addHeader("X-Forwarded-For", "203.0.113.10");
            ClientIpResolutionResult dupRes = resolver.resolve(dupXff);
            assertThat(dupRes.clientIp()).isEqualTo("10.0.0.10");
            assertThat(dupRes.invalidForwardedHeader()).isTrue();
            assertThat(dupRes.fallbackReason()).isEqualTo("DUPLICATE_X_FORWARDED_FOR");

            // 2. Duplicate Forwarded headers
            MockHttpServletRequest dupFwd = new MockHttpServletRequest();
            dupFwd.setRemoteAddr("10.0.0.10");
            dupFwd.addHeader("Forwarded", "for=1.1.1.1");
            dupFwd.addHeader("Forwarded", "for=2.2.2.2");
            assertThat(resolver.resolve(dupFwd).fallbackReason()).isEqualTo("DUPLICATE_FORWARDED_HEADER");

            // 3. Duplicate X-Real-IP headers
            MockHttpServletRequest dupRealIp = new MockHttpServletRequest();
            dupRealIp.setRemoteAddr("10.0.0.10");
            dupRealIp.addHeader("X-Real-IP", "1.1.1.1");
            dupRealIp.addHeader("X-Real-IP", "2.2.2.2");
            assertThat(resolver.resolve(dupRealIp).fallbackReason()).isEqualTo("DUPLICATE_X_REAL_IP");

            // 4. Malformed rightmost or trusted-boundary hop
            MockHttpServletRequest malformedReq = new MockHttpServletRequest();
            malformedReq.setRemoteAddr("10.0.0.10");
            malformedReq.addHeader("X-Forwarded-For", "crlf-malformed-token, 10.0.0.2");
            ClientIpResolutionResult malformedRes = resolver.resolve(malformedReq);
            assertThat(malformedRes.clientIp()).isEqualTo("10.0.0.10");
            assertThat(malformedRes.invalidForwardedHeader()).isTrue();
            assertThat(malformedRes.fallbackReason()).isEqualTo("XFF_MALFORMED");

            // 5. All hops belong to trusted proxies (no untrusted client hop)
            MockHttpServletRequest allTrustedReq = new MockHttpServletRequest();
            allTrustedReq.setRemoteAddr("10.0.0.10");
            allTrustedReq.addHeader("X-Forwarded-For", "10.0.0.1, 10.0.0.2");
            assertThat(resolver.resolve(allTrustedReq).fallbackReason()).isEqualTo("NO_UNTRUSTED_CLIENT_HOP");

            // 6. Header exceeds maxHeaderLength
            MockHttpServletRequest longReq = new MockHttpServletRequest();
            longReq.setRemoteAddr("10.0.0.10");
            longReq.addHeader("X-Forwarded-For", "203.0.113.10, " + "10.0.0.1, ".repeat(10));
            assertThat(resolver.resolve(longReq).fallbackReason()).isEqualTo("XFF_HEADER_TOO_LONG");

            // 7. Header exceeds maxHops
            MockHttpServletRequest manyHopsReq = new MockHttpServletRequest();
            manyHopsReq.setRemoteAddr("10.0.0.10");
            manyHopsReq.addHeader("X-Forwarded-For", "203.0.113.1, 10.0.0.1, 10.0.0.2, 10.0.0.3");
            assertThat(resolver.resolve(manyHopsReq).fallbackReason()).isEqualTo("XFF_TOO_MANY_HOPS");

            // Ensure untrusted raw header text is never echoed in logs
            List<String> logMessages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(logMessages).noneMatch(msg -> msg.contains("crlf-malformed-token"));
        } finally {
            logger.detachAppender(appender);
        }
    }
}
