package com.cookly.auth.bootstrap;

import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies real Spring Boot startup execution of {@link AdminBootstrapRunner} and
 * {@link com.cookly.config.AdminBootstrapConfig} when environment bootstrap properties are enabled.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "app.security.bootstrap-admin.enabled=true",
        "app.security.bootstrap-admin.email=" + AdminBootstrapStartupIntegrationTest.STARTUP_ADMIN_EMAIL,
        "app.security.bootstrap-admin.password=" + AdminBootstrapStartupIntegrationTest.STARTUP_ADMIN_PASSWORD,
        "app.security.bootstrap-admin.full-name=Startup Bootstrapped Admin",
        "app.security.bootstrap-admin.expected-secret=" + AdminBootstrapStartupIntegrationTest.STARTUP_SECRET,
        "app.security.bootstrap-admin.secret=" + AdminBootstrapStartupIntegrationTest.STARTUP_SECRET
})
class AdminBootstrapStartupIntegrationTest {

    static final String STARTUP_ADMIN_EMAIL = "startup.admin@cookly-bootstrap.test";
    static final String STARTUP_ADMIN_PASSWORD = "Cookly!Startup#Admin2026$Strong";
    static final String STARTUP_SECRET = "S8k#mQ2x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @AfterAll
    void removeStartupBootstrappedAdmin() {
        transactionTemplate.executeWithoutResult(status ->
                userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(STARTUP_ADMIN_EMAIL)
                        .ifPresent(user -> {
                            userRepository.delete(user);
                            userRepository.flush();
                        })
        );
    }

    @Test
    void shouldAutomaticallyBootstrapFirstAdminDuringApplicationStartup() {
        User admin = userRepository.findWithRolesByEmailIgnoreCaseAndDeletedAtIsNull(STARTUP_ADMIN_EMAIL)
                .orElseThrow();

        assertThat(admin.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(admin.isEmailVerified()).isTrue();
        assertThat(passwordEncoder.matches(STARTUP_ADMIN_PASSWORD, admin.getPasswordHash())).isTrue();
        assertThat(admin.getUserRoles())
                .extracting(ur -> ur.getRole().getName())
                .containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);
        assertThat(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).isEqualTo(1L);
    }
}
