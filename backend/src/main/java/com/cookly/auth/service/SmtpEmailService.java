package com.cookly.auth.service;

import com.cookly.auth.security.CooklyMailProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Service
public class SmtpEmailService implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailService.class);

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final CooklyMailProperties mailProperties;

    public SmtpEmailService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            CooklyMailProperties mailProperties
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.mailProperties = mailProperties;
    }

    @Override
    public boolean isMailEnabled() {
        return mailProperties.isEnabled() && mailSenderProvider.getIfAvailable() != null;
    }

    @Override
    public void sendEmailVerification(String recipientEmail, String fullName, String rawVerificationToken) {
        String verificationUrl = buildActionUrl("/verify-email", rawVerificationToken);
        String safeName = escapeRecipientName(fullName);

        String htmlBody = """
                <div style="font-family: Arial, sans-serif; color: #302D27; background-color: #F5EFE4; padding: 24px;">
                  <div style="max-width: 560px; margin: 0 auto; background: #FFFFFF; border-radius: 8px; padding: 24px;">
                    <h2 style="color: #87977A; margin-top: 0;">COOKLY – Mỗi ngày một món ngon</h2>
                    <p>Xin chào %s,</p>
                    <p>Cảm ơn bạn đã đăng ký tài khoản Cookly. Vui lòng nhấn nút bên dưới để xác minh địa chỉ email của bạn:</p>
                    <p style="margin: 24px 0;">
                      <a href="%s" style="background-color: #D9825B; color: #FFFFFF; padding: 12px 20px; text-decoration: none; border-radius: 6px; font-weight: bold;">Xác minh Email</a>
                    </p>
                    <p style="font-size: 13px; color: #817A70;">Liên kết có hiệu lực một lần trong thời gian quy định. Nếu bạn không yêu cầu thao tác này, vui lòng bỏ qua email.</p>
                  </div>
                </div>
                """.formatted(safeName, HtmlUtils.htmlEscape(verificationUrl));

        sendHtmlEmail(recipientEmail, "Cookly - Xác minh địa chỉ email của bạn", htmlBody, "verification");
    }

    @Override
    public void sendPasswordReset(String recipientEmail, String fullName, String rawResetToken) {
        String resetUrl = buildActionUrl("/reset-password", rawResetToken);
        String safeName = escapeRecipientName(fullName);

        String htmlBody = """
                <div style="font-family: Arial, sans-serif; color: #302D27; background-color: #F5EFE4; padding: 24px;">
                  <div style="max-width: 560px; margin: 0 auto; background: #FFFFFF; border-radius: 8px; padding: 24px;">
                    <h2 style="color: #87977A; margin-top: 0;">COOKLY – Mỗi ngày một món ngon</h2>
                    <p>Xin chào %s,</p>
                    <p>Chúng tôi đã nhận được yêu cầu đặt lại mật khẩu cho tài khoản Cookly của bạn. Vui lòng nhấn nút bên dưới để tạo mật khẩu mới:</p>
                    <p style="margin: 24px 0;">
                      <a href="%s" style="background-color: #D9825B; color: #FFFFFF; padding: 12px 20px; text-decoration: none; border-radius: 6px; font-weight: bold;">Đặt lại mật khẩu</a>
                    </p>
                    <p style="font-size: 13px; color: #817A70;">Liên kết chỉ sử dụng được một lần và hết hạn sau 15 phút. Nếu bạn không yêu cầu thao tác này, hãy bỏ qua email và kiểm tra bảo mật tài khoản.</p>
                  </div>
                </div>
                """.formatted(safeName, HtmlUtils.htmlEscape(resetUrl));

        sendHtmlEmail(recipientEmail, "Cookly - Yêu cầu đặt lại mật khẩu", htmlBody, "password reset");
    }

    private void sendHtmlEmail(String recipientEmail, String subject, String htmlBody, String emailPurpose) {
        if (!mailProperties.isEnabled()) {
            log.debug("{} email dispatch skipped because app.mail.enabled is false", emailPurpose);
            return;
        }

        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            throw new IllegalStateException("JavaMailSender bean is unavailable while app.mail.enabled=true");
        }

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(mailProperties.getFrom().trim());
            helper.setTo(recipientEmail);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            mailSender.send(message);
        } catch (MessagingException ex) {
            throw new MailSendException("Failed to construct " + emailPurpose + " email message", ex);
        } catch (MailAuthenticationException ex) {
            throw ex;
        }
    }

    private String buildActionUrl(String path, String rawToken) {
        String baseUrl = mailProperties.validateAndNormalizeFrontendUrl();
        String encodedToken = URLEncoder.encode(rawToken, StandardCharsets.UTF_8);
        return baseUrl + path + "?token=" + encodedToken;
    }

    private static String escapeRecipientName(String fullName) {
        return fullName != null && !fullName.isBlank()
                ? HtmlUtils.htmlEscape(fullName.trim())
                : "bạn";
    }
}
