package com.cookly.auth.service;

import com.cookly.auth.security.CooklyMailProperties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmtpEmailServiceUnitTest {

    @Test
    @SuppressWarnings("unchecked")
    void shouldSkipDeliveryWhenDisabledAndEscapeHtmlContentWhenEnabled() throws Exception {
        CooklyMailProperties props = new CooklyMailProperties();
        props.setEnabled(false);
        props.setFrom("no-reply@cookly.vn");
        props.setFrontendUrl("https://cookly.vn/");

        JavaMailSender mailSender = mock(JavaMailSender.class);
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        SmtpEmailService disabledService = new SmtpEmailService(provider, props);
        assertThat(disabledService.isMailEnabled()).isFalse();
        disabledService.sendEmailVerification("user@cookly.vn", "Chef", "raw-secret-token");
        verify(mailSender, never()).send(any(MimeMessage.class));

        props.setEnabled(true);
        MimeMessage mimeMessage = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(mimeMessage);

        SmtpEmailService enabledService = new SmtpEmailService(provider, props);
        assertThat(enabledService.isMailEnabled()).isTrue();
        enabledService.sendEmailVerification("user@cookly.vn", "<script>Chef</script>", "tok_123+abc");

        verify(mailSender).send(mimeMessage);
        assertThat(mimeMessage.getSubject()).contains("Xác minh");
        String body = (String) mimeMessage.getContent();
        assertThat(body)
                .contains("&lt;script&gt;Chef&lt;/script&gt;")
                .doesNotContain("<script>")
                .contains("https://cookly.vn/verify-email?token=tok_123%2Babc");

        props.setEnabled(false);
        SmtpEmailService disabledReset = new SmtpEmailService(provider, props);
        disabledReset.sendPasswordReset("user@cookly.vn", "Chef", "raw-reset-token");
        verify(mailSender, times(1)).send(any(MimeMessage.class));

        props.setEnabled(true);
        MimeMessage resetMessage = new MimeMessage((Session) null);
        when(mailSender.createMimeMessage()).thenReturn(resetMessage);
        SmtpEmailService enabledReset = new SmtpEmailService(provider, props);
        enabledReset.sendPasswordReset("user@cookly.vn", "<b>Bếp</b>", "rst_1/2=3");

        verify(mailSender, times(2)).send(any(MimeMessage.class));
        assertThat(resetMessage.getSubject()).contains("đặt lại mật khẩu");
        assertThat(String.valueOf(resetMessage.getContent()))
                .contains("&lt;b&gt;Bếp&lt;/b&gt;")
                .contains("https://cookly.vn/reset-password?token=rst_1%2F2%3D3");
    }

    @Test
    void shouldRejectInvalidFrontendUrlsAtValidationTime() {
        CooklyMailProperties invalidScheme = new CooklyMailProperties();
        invalidScheme.setFrontendUrl("javascript:alert(1)");
        assertThatThrownBy(invalidScheme::validateAndNormalizeFrontendUrl)
                .isInstanceOf(IllegalStateException.class);

        CooklyMailProperties withQuery = new CooklyMailProperties();
        withQuery.setFrontendUrl("https://cookly.vn?evil=1");
        assertThatThrownBy(withQuery::validateAndNormalizeFrontendUrl)
                .isInstanceOf(IllegalStateException.class);
    }
}
