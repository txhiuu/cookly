package com.cookly.auth.security;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenHashUtilsTest {

    @Test
    void shouldGenerateHighEntropyUrlSafeOpaqueTokens() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String rawToken = TokenHashUtils.generateOpaqueToken();
            assertThat(rawToken)
                    .isNotBlank()
                    .matches("^[A-Za-z0-9_-]+$")
                    .doesNotContain("=");

            byte[] decoded = Base64.getUrlDecoder().decode(rawToken);
            assertThat(decoded).hasSize(32); // 256 bits minimum
            tokens.add(rawToken);
        }

        assertThat(tokens).hasSize(100);

        String extendedToken = TokenHashUtils.generateOpaqueToken(64);
        assertThat(Base64.getUrlDecoder().decode(extendedToken)).hasSize(64);

        assertThatThrownBy(() -> TokenHashUtils.generateOpaqueToken(31))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TokenHashUtils.generateOpaqueToken(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldHashAndVerifyTokensUsingSha256InConstantTime() throws Exception {
        String rawToken = TokenHashUtils.generateOpaqueToken();
        String hashed = TokenHashUtils.sha256(rawToken);

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        String expectedHex = HexFormat.of().formatHex(md.digest(rawToken.getBytes(StandardCharsets.UTF_8)));

        assertThat(hashed)
                .hasSize(64)
                .matches("^[0-9a-f]{64}$")
                .isEqualTo(expectedHex)
                .isNotEqualTo(rawToken);

        assertThat(TokenHashUtils.matches(rawToken, hashed)).isTrue();
        assertThat(TokenHashUtils.matches(rawToken, hashed.toUpperCase())).isTrue();
        assertThat(TokenHashUtils.matches(rawToken + "tamper", hashed)).isFalse();
        assertThat(TokenHashUtils.matches(rawToken, "0".repeat(64))).isFalse();
        assertThat(TokenHashUtils.matches(null, hashed)).isFalse();
        assertThat(TokenHashUtils.matches("  ", hashed)).isFalse();
        assertThat(TokenHashUtils.matches(rawToken, null)).isFalse();
        assertThat(TokenHashUtils.matches(rawToken, " ")).isFalse();

        assertThatThrownBy(() -> TokenHashUtils.sha256(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TokenHashUtils.sha256("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
