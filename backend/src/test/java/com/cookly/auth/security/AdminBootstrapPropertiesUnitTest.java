package com.cookly.auth.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminBootstrapPropertiesUnitTest {

    private static final String VALID_STRONG_PASSWORD = "Cookly!Bootstrap#2026$Strong";
    private static final String VALID_SECRET_ALPHA = "A9k#mQ2x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";
    private static final String VALID_SECRET_BETA = "B1x#mQ2x!vZ7pL4wR8tN3bY6cF1dH5jK0nP";

    @Test
    void shouldAllowEmptyConfigurationWhenBootstrapDisabled() {
        AdminBootstrapProperties properties = new AdminBootstrapProperties();
        properties.setEnabled(false);

        assertThatCode(() -> properties.validateConfiguration(false)).doesNotThrowAnyException();
        assertThat(properties.toString())
                .contains("enabled=false")
                .doesNotContain("password")
                .doesNotContain("secret=");
    }

    @Test
    void shouldAcceptValidConfigurationWithoutExpectedSecretGate() {
        AdminBootstrapProperties properties = validEnabledProperties();

        assertThatCode(() -> properties.validateConfiguration(false)).doesNotThrowAnyException();
        assertThat(properties.getNormalizedEmail()).isEqualTo("founder.admin@cookly.vn");
        assertThat(properties.getNormalizedFullName()).isEqualTo("Cookly Founder");
        assertThat(properties.getNormalizedUsername()).isEqualTo("cookly_founder");
    }

    @Test
    void shouldAcceptValidConfigurationWithMatchingExpectedSecret() {
        AdminBootstrapProperties properties = validEnabledProperties();
        properties.setExpectedSecret(VALID_SECRET_ALPHA);
        properties.setSecret("  " + VALID_SECRET_ALPHA + "  ");

        assertThatCode(() -> properties.validateConfiguration(false)).doesNotThrowAnyException();
        assertThat(properties.toString())
                .doesNotContain(VALID_STRONG_PASSWORD)
                .doesNotContain(VALID_SECRET_ALPHA)
                .doesNotContain("founder.admin@cookly.vn");
    }

    @Test
    void shouldRejectInvalidEmailAndFullNameAndUsernameWithoutLeakingValues() {
        AdminBootstrapProperties badEmail = validEnabledProperties();
        badEmail.setEmail("invalid-email-address");
        assertThatThrownBy(() -> badEmail.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_EMAIL")
                .hasMessageNotContaining("invalid-email-address");

        AdminBootstrapProperties blankFullName = validEnabledProperties();
        blankFullName.setFullName("   ");
        assertThatThrownBy(() -> blankFullName.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_FULL_NAME");

        AdminBootstrapProperties badUsername = validEnabledProperties();
        badUsername.setUsername("bad username!");
        assertThatThrownBy(() -> badUsername.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_USERNAME")
                .hasMessageNotContaining("bad username!");
    }

    @Test
    void shouldRejectWeakShortOrPlaceholderAdminPasswordsWithoutLeakingRawValue() {
        String shortPass = "Ab1!short";
        AdminBootstrapProperties shortProps = validEnabledProperties();
        shortProps.setPassword(shortPass);
        assertThatThrownBy(() -> shortProps.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("12")
                .hasMessageNotContaining(shortPass);

        String missingSpecial = "StrongPassword12345";
        AdminBootstrapProperties noSpecialProps = validEnabledProperties();
        noSpecialProps.setPassword(missingSpecial);
        assertThatThrownBy(() -> noSpecialProps.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("special character")
                .hasMessageNotContaining(missingSpecial);

        String placeholderPass = "Change_Me!Strong2026";
        AdminBootstrapProperties placeholderProps = validEnabledProperties();
        placeholderProps.setPassword(placeholderPass);
        assertThatThrownBy(() -> placeholderProps.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder")
                .hasMessageNotContaining(placeholderPass);

        String testOnlyPass = "Test-Only!Strong2026";
        AdminBootstrapProperties testOnlyProps = validEnabledProperties();
        testOnlyProps.setPassword(testOnlyPass);
        assertThatThrownBy(() -> testOnlyProps.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test")
                .hasMessageNotContaining(testOnlyPass);

        assertThatCode(() -> testOnlyProps.validateConfiguration(true)).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectMissingWrongShortOrPlaceholderBootstrapSecretWithoutLeakingSecrets() {
        AdminBootstrapProperties missingSecret = validEnabledProperties();
        missingSecret.setExpectedSecret(VALID_SECRET_ALPHA);
        missingSecret.setSecret(" ");
        assertThatThrownBy(() -> missingSecret.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_BOOTSTRAP_ADMIN_SECRET")
                .hasMessageNotContaining(VALID_SECRET_ALPHA);

        AdminBootstrapProperties wrongSecret = validEnabledProperties();
        wrongSecret.setExpectedSecret(VALID_SECRET_ALPHA);
        wrongSecret.setSecret(VALID_SECRET_BETA);
        assertThatThrownBy(() -> wrongSecret.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Admin bootstrap secret verification failed")
                .hasMessageNotContaining(VALID_SECRET_ALPHA)
                .hasMessageNotContaining(VALID_SECRET_BETA);

        AdminBootstrapProperties shortSecret = validEnabledProperties();
        shortSecret.setSecret("too-short-secret");
        assertThatThrownBy(() -> shortSecret.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32")
                .hasMessageNotContaining("too-short-secret");

        AdminBootstrapProperties placeholderSecret = validEnabledProperties();
        placeholderSecret.setSecret("placeholder-secret-value-exceeding-32-chars");
        assertThatThrownBy(() -> placeholderSecret.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder");

        AdminBootstrapProperties testOnlySecret = validEnabledProperties();
        testOnlySecret.setSecret("test-only-bootstrap-secret-exceeding-32-chars!");
        assertThatThrownBy(() -> testOnlySecret.validateConfiguration(false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("test");
    }

    private static AdminBootstrapProperties validEnabledProperties() {
        AdminBootstrapProperties properties = new AdminBootstrapProperties();
        properties.setEnabled(true);
        properties.setEmail("  Founder.Admin@Cookly.vn ");
        properties.setPassword(VALID_STRONG_PASSWORD);
        properties.setFullName("  Cookly Founder  ");
        properties.setUsername("  cookly_founder  ");
        return properties;
    }
}
