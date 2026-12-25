package com.cookly.auth.controller;

import com.cookly.auth.entity.AuthVerificationToken;
import com.cookly.auth.entity.VerificationTokenType;
import com.cookly.auth.repository.AuthVerificationTokenRepository;
import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.TokenHashUtils;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.mail.host=smtp.cookly.test",
        "app.mail.enabled=true",
        "app.mail.from=no-reply@cookly.vn",
        "app.mail.frontend-url=https://cookly.vn",
        "app.security.verification.email-expiration-seconds=86400",
        "app.security.verification.resend-cooldown-seconds=60"
})
class EmailVerificationIntegrationTest {

    private static final Pattern VERIFY_TOKEN_PATTERN = Pattern.compile("verify-email\\?token=([^\"&\\s]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthVerificationTokenRepository verificationTokenRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private JavaMailSender javaMailSender;

    private final List<String> createdEmails = new ArrayList<>();

    @BeforeEach
    void setUpMailSender() {
        reset(javaMailSender);
        when(javaMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
    }

    @AfterEach
    void cleanUp() {
        transactionTemplate.executeWithoutResult(status -> {
            for (String email : createdEmails) {
                userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(email)
                        .ifPresent(user -> {
                            userRepository.delete(user);
                            userRepository.flush();
                        });
            }
        });
        createdEmails.clear();
    }

    @Test
    void shouldDispatchHashedVerificationOnRegisterVerifyOnceAndRejectReplay() throws Exception {
        String email = uniqueEmail("verify.e2e");

        mockMvc.perform(post("/api/v1/auth/register")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "StrongPass!99",
                                  "fullName": "Verify E2E User"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.user.emailVerified").value(false))
                .andExpect(jsonPath("$.data.emailVerificationRequired").value(true));

        ArgumentCaptor<MimeMessage> mailCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, times(1)).send(mailCaptor.capture());

        String rawToken = extractTokenFromMimeMessage(mailCaptor.getValue());
        User user = userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(email).orElseThrow();
        assertThat(user.isEmailVerified()).isFalse();

        // PostgreSQL must persist ONLY SHA-256 hex digest, never the raw token
        AuthVerificationToken dbToken = verificationTokenRepository.findByTokenHash(TokenHashUtils.sha256(rawToken))
                .orElseThrow();
        assertThat(dbToken.getTokenHash()).isNotEqualTo(rawToken);
        assertThat(dbToken.isUsed()).isFalse();

        // First verification succeeds and marks email_verified=true & used_at != null
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(rawToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.emailVerified").value(true))
                .andExpect(jsonPath("$.data.emailVerifiedAt").isNotEmpty());

        User verifiedUser = userRepository.findByIdAndDeletedAtIsNull(user.getId()).orElseThrow();
        assertThat(verifiedUser.isEmailVerified()).isTrue();
        assertThat(verifiedUser.getEmailVerifiedAt()).isNotNull();
        assertThat(verificationTokenRepository.findById(dbToken.getId()).orElseThrow().isUsed()).isTrue();

        // Replay of already-used token rejected cleanly with 400
        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(rawToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        // Further resend on already-verified email stays neutral 200 without dispatching mail
        mockMvc.perform(post("/api/v1/auth/email/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If the account exists and is unverified, a verification email has been sent."));
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));
    }

    @Test
    void shouldHonorResendCooldownPreventUserEnumerationAndRejectExpiredOrWrongHashTokens() throws Exception {
        String email = uniqueEmail("resend.cooldown");

        // Unknown email returns exact same neutral 200 response
        mockMvc.perform(post("/api/v1/auth/email/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody." + UUID.randomUUID() + "@cookly.vn\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If the account exists and is unverified, a verification email has been sent."));
        verify(javaMailSender, never()).send(any(MimeMessage.class));

        // Register creates 1st verification email (t=0)
        mockMvc.perform(post("/api/v1/auth/register")
                        .header(CookieCsrfValidationFilter.HEADER_CLIENT_PLATFORM, "IOS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "StrongPass!99",
                                  "fullName": "Cooldown User"
                                }
                                """.formatted(email)))
                .andExpect(status().isCreated());
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));

        // Immediate resend within 60s cooldown stays neutral 200 and suppresses duplicate email dispatch
        mockMvc.perform(post("/api/v1/auth/email/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If the account exists and is unverified, a verification email has been sent."));
        verify(javaMailSender, times(1)).send(any(MimeMessage.class));

        // Seed an expired token manually in DB and verify rejection without verifying account
        User user = userRepository.findByEmailIgnoreCaseAndDeletedAtIsNull(email).orElseThrow();
        String expiredRaw = TokenHashUtils.generateOpaqueToken();
        transactionTemplate.executeWithoutResult(status -> {
            verificationTokenRepository.markAllUnusedAsUsed(user.getId(), VerificationTokenType.EMAIL_VERIFICATION, Instant.now());
            verificationTokenRepository.save(new AuthVerificationToken(
                    user,
                    TokenHashUtils.sha256(expiredRaw),
                    VerificationTokenType.EMAIL_VERIFICATION,
                    Instant.now().minusSeconds(30)
            ));
        });

        mockMvc.perform(post("/api/v1/auth/email/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"%s\"}".formatted(expiredRaw)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_OR_EXPIRED_TOKEN"));

        // Resend now (latest token is expired so cooldown is bypassed!) with SMTP failure does not leave usable token
        doThrow(new MailSendException("SMTP timeout")).when(javaMailSender).send(any(MimeMessage.class));
        mockMvc.perform(post("/api/v1/auth/email/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\"}".formatted(email)))
                .andExpect(status().isOk());

        assertThat(verificationTokenRepository
                .findFirstByUserIdAndTokenTypeAndUsedAtIsNullOrderByCreatedAtDesc(
                        user.getId(), VerificationTokenType.EMAIL_VERIFICATION))
                .isEmpty();
        assertThat(userRepository.findByIdAndDeletedAtIsNull(user.getId()).orElseThrow().isEmailVerified()).isFalse();
    }

    private String uniqueEmail(String prefix) {
        String email = prefix + "." + UUID.randomUUID().toString().substring(0, 8) + "@cookly.vn";
        createdEmails.add(email);
        return email;
    }

    private static String extractTokenFromMimeMessage(MimeMessage message) throws Exception {
        String html = String.valueOf(message.getContent());
        Matcher matcher = VERIFY_TOKEN_PATTERN.matcher(html);
        assertThat(matcher.find()).as("Verification email HTML must contain verification link").isTrue();
        return URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8);
    }
}
