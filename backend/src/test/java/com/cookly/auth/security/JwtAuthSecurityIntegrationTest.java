package com.cookly.auth.security;

import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import com.cookly.user.entity.UserStatus;
import com.cookly.user.repository.UserRepository;
import com.cookly.user.service.UserService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class JwtAuthSecurityIntegrationTest {

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CooklyUserDetailsService userDetailsService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Autowired
    private EntityManager entityManager;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldLoadRolesViaSingleEntityGraphQueryAndReflectDatabaseAuthorityChanges() throws Exception {
        UserResponse created = userService.createUser(
                new CreateUserRequest("Auth.Integ@Cookly.vn", null, "StrongPass!99", "Auth Integration Chef")
        );
        UUID userId = created.id();

        entityManager.flush();
        entityManager.clear();

        SessionFactory sessionFactory = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class);
        Statistics stats = sessionFactory.getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        CooklyUserPrincipal byEmail = (CooklyUserPrincipal) userDetailsService.loadUserByUsername("  AUTH.INTEG@COOKLY.VN ");
        assertThat(byEmail.getId()).isEqualTo(userId);
        assertThat(byEmail.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1L);

        // Token was issued when user was only USER, then DB promotes user to ADMIN
        String userOnlyToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER));
        userService.assignRole(userId, RoleName.ADMIN);
        entityManager.flush();
        entityManager.clear();

        stats.clear();
        MockHttpServletRequest promotedReq = new MockHttpServletRequest();
        promotedReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + userOnlyToken);
        MockHttpServletResponse promotedRes = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();

        jwtAuthenticationFilter.doFilter(promotedReq, promotedRes, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth).isNotNull();
        assertThat(auth.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1L);

        // Demote ADMIN back to USER; token claiming ADMIN must not retain ADMIN authority
        SecurityContextHolder.clearContext();
        String adminClaimToken = jwtService.generateAccessToken(userId, List.of(RoleName.ADMIN));
        userService.removeRole(userId, RoleName.ADMIN);
        entityManager.flush();
        entityManager.clear();

        MockHttpServletRequest demotedReq = new MockHttpServletRequest();
        demotedReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + adminClaimToken);
        MockHttpServletResponse demotedRes = new MockHttpServletResponse();

        jwtAuthenticationFilter.doFilter(demotedReq, demotedRes, new MockFilterChain());

        Authentication demotedAuth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(demotedAuth).isNotNull();
        assertThat(demotedAuth.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_USER");
    }

    @Test
    void shouldRejectLockedDisabledAndSoftDeletedUsersAgainstPostgresDespiteUnexpiredJwt() throws Exception {
        UserResponse created = userService.createUser(
                new CreateUserRequest("Status.Check@Cookly.vn", null, "StrongPass!99", "Status Check User")
        );
        UUID userId = created.id();
        String validToken = jwtService.generateAccessToken(userId, List.of(RoleName.USER));

        // 1. LOCKED in PostgreSQL -> rejected even while JWT is unexpired
        User user = userRepository.findByIdAndDeletedAtIsNull(userId).orElseThrow();
        user.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(user);
        entityManager.clear();

        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(userId))
                .isInstanceOf(LockedException.class);

        MockHttpServletRequest lockedReq = new MockHttpServletRequest();
        lockedReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + validToken);
        MockHttpServletResponse lockedRes = new MockHttpServletResponse();
        jwtAuthenticationFilter.doFilter(lockedReq, lockedRes, new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(lockedRes.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);

        // 2. DISABLED in PostgreSQL -> rejected even while JWT is unexpired
        user = userRepository.findByIdAndDeletedAtIsNull(userId).orElseThrow();
        user.setStatus(UserStatus.DISABLED);
        userRepository.saveAndFlush(user);
        entityManager.clear();

        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(userId))
                .isInstanceOf(DisabledException.class);

        MockHttpServletRequest disabledReq = new MockHttpServletRequest();
        disabledReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + validToken);
        MockHttpServletResponse disabledRes = new MockHttpServletResponse();
        jwtAuthenticationFilter.doFilter(disabledReq, disabledRes, new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(disabledRes.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);

        // 3. Soft-deleted in PostgreSQL -> rejected cleanly on both lookup paths and filter
        user = userRepository.findByIdAndDeletedAtIsNull(userId).orElseThrow();
        user.softDelete();
        userRepository.saveAndFlush(user);
        entityManager.clear();

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("status.check@cookly.vn"))
                .isInstanceOf(UsernameNotFoundException.class);
        assertThatThrownBy(() -> userDetailsService.loadActiveUserById(userId))
                .isInstanceOf(UsernameNotFoundException.class);

        MockHttpServletRequest deletedReq = new MockHttpServletRequest();
        deletedReq.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + validToken);
        MockHttpServletResponse deletedRes = new MockHttpServletResponse();
        jwtAuthenticationFilter.doFilter(deletedReq, deletedRes, new MockFilterChain());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(deletedRes.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
    }
}
