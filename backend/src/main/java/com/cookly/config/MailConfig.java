package com.cookly.config;

import com.cookly.auth.security.AuthVerificationProperties;
import com.cookly.auth.security.CooklyMailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Registers externalized verification and SMTP delivery properties with fail-fast startup checks.
 */
@Configuration
@EnableConfigurationProperties({AuthVerificationProperties.class, CooklyMailProperties.class})
public class MailConfig {

    private static final Logger log = LoggerFactory.getLogger(MailConfig.class);

    @Bean
    public InitializingBean mailPropertiesStartupValidator(
            CooklyMailProperties mailProperties,
            AuthVerificationProperties verificationProperties,
            ObjectProvider<JavaMailSender> mailSenderProvider,
            Environment environment
    ) {
        return () -> {
            mailProperties.validateAndNormalizeFrontendUrl();
            String mailHost = environment.getProperty("spring.mail.host");
            if (mailProperties.isEnabled()
                    && (mailSenderProvider.getIfAvailable() == null || mailHost == null || mailHost.isBlank())) {
                throw new IllegalStateException(
                        "MAIL_HOST and JavaMailSender must be configured when APP_MAIL_ENABLED=true"
                );
            }
            log.info(
                    "Auth verification & mail config validated (mailEnabled={}, emailTtlSeconds={}, cooldownSeconds={})",
                    mailProperties.isEnabled(),
                    verificationProperties.getEmailExpirationSeconds(),
                    verificationProperties.getResendCooldownSeconds()
            );
        };
    }
}
