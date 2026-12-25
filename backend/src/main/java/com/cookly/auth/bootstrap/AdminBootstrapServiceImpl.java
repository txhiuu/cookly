package com.cookly.auth.bootstrap;

import com.cookly.auth.entity.AuthProvider;
import com.cookly.auth.entity.UserAuthIdentity;
import com.cookly.auth.repository.UserAuthIdentityRepository;
import com.cookly.auth.security.AdminBootstrapProperties;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.RoleRepository;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.repository.UserRoleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Coordinates safe, idempotent, multi-instance-serialized first ADMIN account creation.
 * Never logs credentials, secrets, or bootstrap PII, and never auto-promotes existing USER accounts.
 */
@Service
public class AdminBootstrapServiceImpl implements AdminBootstrapService {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapServiceImpl.class);

    private final AdminBootstrapProperties properties;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final UserAuthIdentityRepository userAuthIdentityRepository;
    private final PasswordEncoder passwordEncoder;
    private final BootstrapLockExecutor bootstrapLockExecutor;
    private final TransactionOperations transactionOperations;
    private final Environment environment;
    private final Clock clock;

    public AdminBootstrapServiceImpl(
            AdminBootstrapProperties properties,
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserRoleRepository userRoleRepository,
            UserAuthIdentityRepository userAuthIdentityRepository,
            PasswordEncoder passwordEncoder,
            BootstrapLockExecutor bootstrapLockExecutor,
            TransactionOperations transactionOperations,
            Environment environment,
            Clock clock
    ) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository must not be null");
        this.roleRepository = Objects.requireNonNull(roleRepository, "roleRepository must not be null");
        this.userRoleRepository = Objects.requireNonNull(userRoleRepository, "userRoleRepository must not be null");
        this.userAuthIdentityRepository = Objects.requireNonNull(
                userAuthIdentityRepository,
                "userAuthIdentityRepository must not be null"
        );
        this.passwordEncoder = Objects.requireNonNull(passwordEncoder, "passwordEncoder must not be null");
        this.bootstrapLockExecutor = Objects.requireNonNull(
                bootstrapLockExecutor,
                "bootstrapLockExecutor must not be null"
        );
        this.transactionOperations = Objects.requireNonNull(
                transactionOperations,
                "transactionOperations must not be null"
        );
        this.environment = Objects.requireNonNull(environment, "environment must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public AdminBootstrapResult bootstrapIfEnabled() {
        if (!properties.isEnabled()) {
            return new AdminBootstrapResult(AdminBootstrapOutcome.DISABLED, null);
        }

        boolean allowTestCredentials = environment.acceptsProfiles(Profiles.of("test"));
        properties.validateConfiguration(allowTestCredentials);

        AdminBootstrapResult result = transactionOperations.execute(status -> executeBootstrapInTransaction());
        if (result == null) {
            throw new IllegalStateException("Admin bootstrap transaction did not produce a result");
        }
        return result;
    }

    private AdminBootstrapResult executeBootstrapInTransaction() {
        bootstrapLockExecutor.acquireAdminBootstrapLock();

        if (userRoleRepository.countNonDeletedUsersByRoleName(RoleName.ADMIN) > 0) {
            log.info("First admin bootstrap skipped because an active ADMIN account already exists");
            return new AdminBootstrapResult(AdminBootstrapOutcome.SKIPPED_ADMIN_ALREADY_EXISTS, null);
        }

        String normalizedEmail = properties.getNormalizedEmail();
        String normalizedUsername = properties.getNormalizedUsername();
        String normalizedFullName = properties.getNormalizedFullName();

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new IllegalStateException(
                    "Cannot bootstrap first ADMIN: an account with the configured bootstrap email already exists"
            );
        }
        if (normalizedUsername != null && userRepository.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw new IllegalStateException(
                    "Cannot bootstrap first ADMIN: configured bootstrap username is already taken"
            );
        }

        Role userRole = roleRepository.findByName(RoleName.USER)
                .orElseThrow(() -> new IllegalStateException("System role USER is not configured"));
        Role adminRole = roleRepository.findByName(RoleName.ADMIN)
                .orElseThrow(() -> new IllegalStateException("System role ADMIN is not configured"));

        Instant now = clock.instant();
        String passwordHash = passwordEncoder.encode(properties.getPassword());

        User admin = new User(normalizedEmail, normalizedUsername, passwordHash, normalizedFullName);
        admin.setStatus(UserStatus.ACTIVE);
        admin.markEmailVerified(now);
        admin.assignRole(userRole);
        admin.assignRole(adminRole);

        User savedAdmin = userRepository.saveAndFlush(admin);

        UserAuthIdentity localIdentity = new UserAuthIdentity(
                savedAdmin,
                AuthProvider.LOCAL,
                savedAdmin.getId().toString(),
                savedAdmin.getEmail(),
                null
        );
        userAuthIdentityRepository.saveAndFlush(localIdentity);

        log.info("First ADMIN account bootstrapped successfully (userId={})", savedAdmin.getId());
        return new AdminBootstrapResult(AdminBootstrapOutcome.CREATED, savedAdmin.getId());
    }
}
