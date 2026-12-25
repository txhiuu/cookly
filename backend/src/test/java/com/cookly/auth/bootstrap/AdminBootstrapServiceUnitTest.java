package com.cookly.auth.bootstrap;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.AdminBootstrapProperties;
import com.cookly.config.AdminBootstrapConfig;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapServiceUnitTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-25T05:00:00Z");
    private static final String STRONG_PASSWORD = "Cookly!Unit#Admin2026$Secret";
    private static final String EXPECTED_SECRET = "Z9x#mQ2x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";
    private static final String WRONG_SECRET = "W1x#mQ2x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private UserAuthIdentityRepository userAuthIdentityRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private BootstrapLockExecutor bootstrapLockExecutor;

    private AdminBootstrapProperties properties;
    private MockEnvironment environment;
    private AdminBootstrapServiceImpl service;

    @BeforeEach
    void setUp() {
        properties = new AdminBootstrapProperties();
        environment = new MockEnvironment();
        service = new AdminBootstrapServiceImpl(
                properties,
                userRepository,
                roleRepository,
                userRoleRepository,
                userAuthIdentityRepository,
                passwordEncoder,
                bootstrapLockExecutor,
                TransactionOperations.withoutTransaction(),
                environment,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldReturnDisabledAndSkipLockAndDatabaseWhenDisabled() {
        properties.setEnabled(false);

        AdminBootstrapResult result = service.bootstrapIfEnabled();

        assertThat(result.outcome()).isEqualTo(AdminBootstrapOutcome.DISABLED);
        assertThat(result.adminUserId()).isNull();
        verifyNoInteractions(
                bootstrapLockExecutor,
                userRoleRepository,
                userRepository,
                roleRepository,
                userAuthIdentityRepository,
                passwordEncoder
        );
    }

    @Test
    void shouldFailFastOnWrongBootstrapSecretBeforeLockOrDatabaseAccess() {
        configureValidProperties();
        properties.setExpectedSecret(EXPECTED_SECRET);
        properties.setSecret(WRONG_SECRET);

        assertThatThrownBy(() -> service.bootstrapIfEnabled())
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Admin bootstrap secret verification failed")
                .hasMessageNotContaining(STRONG_PASSWORD)
                .hasMessageNotContaining(EXPECTED_SECRET)
                .hasMessageNotContaining(WRONG_SECRET);

        verifyNoInteractions(bootstrapLockExecutor, userRoleRepository, userRepository, roleRepository);
    }

    @Test
    void shouldSkipBootstrapWhenActiveAdminAlreadyExists() {
        configureValidProperties();
        when(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).thenReturn(1L);

        AdminBootstrapResult result = service.bootstrapIfEnabled();

        assertThat(result.outcome()).isEqualTo(AdminBootstrapOutcome.SKIPPED_ADMIN_ALREADY_EXISTS);
        assertThat(result.adminUserId()).isNull();
        verify(bootstrapLockExecutor).acquireAdminBootstrapLock();
        verify(userRepository, never()).saveAndFlush(any());
        verifyNoInteractions(userAuthIdentityRepository, passwordEncoder);
    }

    @Test
    void shouldRefuseAutoPromotingExistingRegularUserEmailToAdmin() {
        configureValidProperties();
        when(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).thenReturn(0L);
        when(userRepository.existsByEmailIgnoreCase("first.admin@cookly.vn")).thenReturn(true);

        assertThatThrownBy(() -> service.bootstrapIfEnabled())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already exists")
                .hasMessageNotContaining("first.admin@cookly.vn")
                .hasMessageNotContaining(STRONG_PASSWORD);

        verify(bootstrapLockExecutor).acquireAdminBootstrapLock();
        verify(userRepository, never()).saveAndFlush(any());
        verifyNoInteractions(roleRepository, userAuthIdentityRepository, passwordEncoder);
    }

    @Test
    void shouldCreateVerifiedAdminWithUserAndAdminRolesLocalIdentityAndSafeLogs() {
        configureValidProperties();
        properties.setExpectedSecret(EXPECTED_SECRET);
        properties.setSecret(EXPECTED_SECRET);

        Role userRole = new Role(RoleName.USER, "User");
        Role adminRole = new Role(RoleName.ADMIN, "Admin");
        UUID generatedAdminId = UUID.randomUUID();

        when(userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN)).thenReturn(0L);
        when(userRepository.existsByEmailIgnoreCase("first.admin@cookly.vn")).thenReturn(false);
        when(userRepository.existsByUsernameIgnoreCase("cookly_root")).thenReturn(false);
        when(roleRepository.findByName(RoleName.USER)).thenReturn(Optional.of(userRole));
        when(roleRepository.findByName(RoleName.ADMIN)).thenReturn(Optional.of(adminRole));
        when(passwordEncoder.encode(STRONG_PASSWORD)).thenReturn("$2a$10$bcryptEncodedAdminHash");
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "id", generatedAdminId);
            return user;
        });

        Logger serviceLogger = (Logger) LoggerFactory.getLogger(AdminBootstrapServiceImpl.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        serviceLogger.addAppender(logAppender);

        try {
            AdminBootstrapResult result = service.bootstrapIfEnabled();

            assertThat(result.outcome()).isEqualTo(AdminBootstrapOutcome.CREATED);
            assertThat(result.adminUserId()).isEqualTo(generatedAdminId);

            verify(bootstrapLockExecutor).acquireAdminBootstrapLock();
            verify(passwordEncoder).encode(STRONG_PASSWORD);

            ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
            verify(userRepository).saveAndFlush(userCaptor.capture());
            User persisted = userCaptor.getValue();
            assertThat(persisted.getEmail()).isEqualTo("first.admin@cookly.vn");
            assertThat(persisted.getUsername()).isEqualTo("cookly_root");
            assertThat(persisted.getPasswordHash()).isEqualTo("$2a$10$bcryptEncodedAdminHash");
            assertThat(persisted.getFullName()).isEqualTo("Cookly First Admin");
            assertThat(persisted.getStatus()).isEqualTo(UserStatus.ACTIVE);
            assertThat(persisted.isEmailVerified()).isTrue();
            assertThat(persisted.getEmailVerifiedAt()).isEqualTo(FIXED_NOW);
            assertThat(persisted.getUserRoles())
                    .extracting(ur -> ur.getRole().getName())
                    .containsExactlyInAnyOrder(RoleName.USER, RoleName.ADMIN);

            ArgumentCaptor<UserAuthIdentity> identityCaptor = ArgumentCaptor.forClass(UserAuthIdentity.class);
            verify(userAuthIdentityRepository).saveAndFlush(identityCaptor.capture());
            UserAuthIdentity identity = identityCaptor.getValue();
            assertThat(identity.getProvider()).isEqualTo(AuthProvider.LOCAL);
            assertThat(identity.getProviderUserId()).isEqualTo(generatedAdminId.toString());
            assertThat(identity.getProviderEmail()).isEqualTo("first.admin@cookly.vn");

            List<String> loggedMessages = logAppender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertThat(loggedMessages).anyMatch(msg -> msg.contains(generatedAdminId.toString()));
            assertThat(loggedMessages).noneMatch(msg ->
                    msg.contains(STRONG_PASSWORD)
                            || msg.contains(EXPECTED_SECRET)
                            || msg.contains("first.admin@cookly.vn")
                            || msg.contains("cookly_root")
            );
        } finally {
            serviceLogger.detachAppender(logAppender);
        }
    }

    @Test
    void shouldDelegateExecutionFromApplicationRunnerToService() {
        AdminBootstrapService mockService = mock(AdminBootstrapService.class);
        AdminBootstrapRunner runner = new AdminBootstrapRunner(mockService);

        runner.run(new DefaultApplicationArguments());

        verify(mockService).bootstrapIfEnabled();
    }

    @Test
    void shouldFailFastAtStartupConfigValidationWhenWrongSecretProvided() throws Exception {
        AdminBootstrapConfig config = new AdminBootstrapConfig();
        configureValidProperties();
        properties.setExpectedSecret(EXPECTED_SECRET);
        properties.setSecret(WRONG_SECRET);

        var validator = config.adminBootstrapPropertiesStartupValidator(properties, environment);
        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Admin bootstrap secret verification failed");
    }

    private void configureValidProperties() {
        properties.setEnabled(true);
        properties.setEmail("First.Admin@Cookly.vn");
        properties.setUsername("cookly_root");
        properties.setPassword(STRONG_PASSWORD);
        properties.setFullName("Cookly First Admin");
    }
}
