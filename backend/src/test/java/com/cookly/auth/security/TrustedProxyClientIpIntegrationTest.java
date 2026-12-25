package com.cookly.auth.security;

import com.cookly.auth.entity.RefreshToken;
import com.cookly.auth.repository.RefreshTokenRepository;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.security.trusted-proxy.cidrs=10.0.0.0/8,172.16.0.0/12,fd00::/8",
        "app.security.trusted-proxy.max-header-length=1024",
        "app.security.trusted-proxy.max-hops=8"
})
class TrustedProxyClientIpIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private final List<UUID> createdUserIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID userId : createdUserIds) {
                userRepository.findById(userId).ifPresent(user -> {
                    userRepository.delete(user);
                    userRepository.flush();
                });
            }
        });
        createdUserIds.clear();
    }

    @Test
    void shouldIgnoreSpoofedForwardedHeadersFromUntrustedPeer() throws Exception {
        String email = uniqueEmail("untrusted.peer");
        String body = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "TrustedProxy!2026",
                "fullName", "Direct Peer User",
                "devicePlatform", "IOS"
        ));

        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr("198.51.100.42");
                            return req;
                        })
                        .header("X-Client-Platform", "IOS")
                        .header("X-Forwarded-For", "8.8.8.8, 1.1.1.1")
                        .header("X-Real-IP", "9.9.9.9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        createdUserIds.add(UUID.fromString(json.path("data").path("user").path("id").asString()));
        String rawRefreshToken = json.path("data").path("refreshToken").asString();

        RefreshToken persisted = refreshTokenRepository.findByTokenHash(TokenHashUtils.sha256(rawRefreshToken))
                .orElseThrow();
        assertThat(persisted.getIpAddress()).isEqualTo("198.51.100.42");
    }

    @Test
    void shouldResolveRealClientIpThroughMultiProxyChainAndCanonicalizeIpv6InPostgres() throws Exception {
        String email = uniqueEmail("multi.proxy");
        String registerBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "TrustedProxy!2026",
                "fullName", "Proxy Chain User",
                "devicePlatform", "IOS"
        ));

        MvcResult registerResult = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr("10.10.1.5");
                            return req;
                        })
                        .header("X-Client-Platform", "IOS")
                        .header("X-Forwarded-For", "8.8.4.4, 203.0.113.77, 172.16.5.20")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode regJson = objectMapper.readTree(registerResult.getResponse().getContentAsString());
        createdUserIds.add(UUID.fromString(regJson.path("data").path("user").path("id").asString()));
        RefreshToken regToken = refreshTokenRepository.findByTokenHash(
                TokenHashUtils.sha256(regJson.path("data").path("refreshToken").asString())
        ).orElseThrow();
        assertThat(regToken.getIpAddress()).isEqualTo("203.0.113.77");

        // Next request arrives over trusted IPv6 relay with uncompressed IPv6 client address
        String loginBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "TrustedProxy!2026",
                "devicePlatform", "IOS"
        ));
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .with(req -> {
                            req.setRemoteAddr("fd00:10::2");
                            return req;
                        })
                        .header("X-Client-Platform", "IOS")
                        .header("X-Forwarded-For", "2001:0DB8:0000:0000:0000:0000:0000:0042, fd00:20::9")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode loginJson = objectMapper.readTree(loginResult.getResponse().getContentAsString());
        RefreshToken loginToken = refreshTokenRepository.findByTokenHash(
                TokenHashUtils.sha256(loginJson.path("data").path("refreshToken").asString())
        ).orElseThrow();
        assertThat(loginToken.getIpAddress()).isEqualTo("2001:db8::42");
    }

    @Test
    void shouldFallbackToTrustedPeerIpWhenDuplicateForwardedHeadersSent() throws Exception {
        String email = uniqueEmail("dup.header");
        String registerBody = objectMapper.writeValueAsString(Map.of(
                "email", email,
                "password", "TrustedProxy!2026",
                "fullName", "Duplicate Header User",
                "devicePlatform", "IOS"
        ));

        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .with(req -> {
                            req.setRemoteAddr("10.10.1.9");
                            return req;
                        })
                        .header("X-Client-Platform", "IOS")
                        .header("X-Forwarded-For", "1.1.1.1")
                        .header("X-Forwarded-For", "203.0.113.88")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        createdUserIds.add(UUID.fromString(json.path("data").path("user").path("id").asString()));
        RefreshToken persisted = refreshTokenRepository.findByTokenHash(
                TokenHashUtils.sha256(json.path("data").path("refreshToken").asString())
        ).orElseThrow();
        assertThat(persisted.getIpAddress()).isEqualTo("10.10.1.9");

        // Refresh flow with malformed XFF falls back safely to direct trusted peer IP
        String refreshBody = objectMapper.writeValueAsString(Map.of(
                "refreshToken", json.path("data").path("refreshToken").asString(),
                "devicePlatform", "IOS"
        ));
        MvcResult refreshResult = mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(req -> {
                            req.setRemoteAddr("10.10.1.12");
                            return req;
                        })
                        .header("X-Client-Platform", "IOS")
                        .header("X-Forwarded-For", "172.16.0.9, malformed-ip")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(refreshBody))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode refreshJson = objectMapper.readTree(refreshResult.getResponse().getContentAsString());
        RefreshToken rotated = refreshTokenRepository.findByTokenHash(
                TokenHashUtils.sha256(refreshJson.path("data").path("refreshToken").asString())
        ).orElseThrow();
        assertThat(rotated.getIpAddress()).isEqualTo("10.10.1.12");
    }

    private static String uniqueEmail(String prefix) {
        return prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly-proxy.test";
    }
}
