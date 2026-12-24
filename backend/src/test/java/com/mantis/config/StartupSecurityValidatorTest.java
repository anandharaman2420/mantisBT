package com.mantis.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartupSecurityValidatorTest {
    private final MockEnvironment prod = new MockEnvironment().withProperty(
            "spring.profiles.active", "prod");

    private StartupSecurityValidator validator(MockEnvironment env, String jwt, String admin, String db, String cors) {
        return new StartupSecurityValidator(env, jwt, admin, db, cors);
    }

    @Test
    void nonProductionProfilesKeepDevelopmentDefaults() {
        MockEnvironment dev = new MockEnvironment();
        assertThatCode(() -> validator(dev, "short", "root", "root", "*").afterPropertiesSet())
                .doesNotThrowAnyException();
    }

    @Test
    void productionAcceptsStrongExplicitSecrets() {
        assertThatCode(() -> validator(prod,
                "a-very-long-random-signing-secret-with-no-placeholder-words-42",
                "strong-admin-pass-987",
                "strong-db-pass-987",
                "https://bugs.example.com").afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void productionRejectsDevelopmentJwtSecretAndDefaultPasswords() {
        assertThatThrownBy(() -> validator(prod,
                "change-this-secret-change-this-secret-change-this-123456",
                "root",
                "mantis",
                "http://localhost:8081").afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageContaining("ADMIN_PASSWORD")
                .hasMessageContaining("DB_PASSWORD");
    }

    @Test
    void productionRejectsPlaceholderAndWildcardCors() {
        assertThatThrownBy(() -> validator(prod,
                "change-me-to-a-long-random-string-at-least-32-chars",
                "change-me-admin-password",
                "change-me-db-password",
                "*").afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("placeholder")
                .hasMessageContaining("CORS_ORIGINS");
    }
}
