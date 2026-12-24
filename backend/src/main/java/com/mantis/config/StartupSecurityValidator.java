package com.mantis.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Fails fast on unsafe production configuration.
 *
 * Active only when the {@code prod} profile is enabled, so local development and the H2 test
 * suite keep their existing convenience defaults. Production must never start with known default
 * credentials, a placeholder/short JWT secret, a wildcard CORS origin or missing seed credentials.
 */
@Component
public class StartupSecurityValidator implements InitializingBean {
    static final int MIN_JWT_SECRET_LENGTH = 32;
    static final int MIN_PASSWORD_LENGTH = 12;

    private static final Set<String> COMMON_DEFAULTS = Set.of(
            "root", "password", "postgres", "mantis", "admin", "administrator",
            "change-me", "changeme", "change-this-secret-change-this-secret-change-this-123456",
            "change-me-to-a-long-random-string-at-least-32-chars");
    private static final Pattern PLACEHOLDER = Pattern.compile("(?i)(change[-_ ]?me|changeme|replace[-_ ]?me|example|your[-_ ]?secret)");

    private final Environment environment;
    private final String jwtSecret;
    private final String adminPassword;
    private final String dbPassword;
    private final String corsOrigins;

    public StartupSecurityValidator(Environment environment,
                                    @Value("${app.jwt.secret}") String jwtSecret,
                                    @Value("${app.seed.admin-password}") String adminPassword,
                                    @Value("${spring.datasource.password}") String dbPassword,
                                    @Value("${app.cors-origins}") String corsOrigins) {
        this.environment = environment;
        this.jwtSecret = jwtSecret;
        this.adminPassword = adminPassword;
        this.dbPassword = dbPassword;
        this.corsOrigins = corsOrigins;
    }

    @Override
    public void afterPropertiesSet() {
        if (!environment.acceptsProfiles(Profiles.of("prod"))) {
            return;
        }
        StringBuilder errors = new StringBuilder();
        requireSecret(errors, "JWT_SECRET", jwtSecret, MIN_JWT_SECRET_LENGTH, true);
        requireSecret(errors, "ADMIN_PASSWORD (app.seed.admin-password)", adminPassword, MIN_PASSWORD_LENGTH, true);
        requireSecret(errors, "DB_PASSWORD (spring.datasource.password)", dbPassword, MIN_PASSWORD_LENGTH, true);
        if (corsOrigins == null || corsOrigins.isBlank()) {
            errors.append("- CORS_ORIGINS must list explicit allowed origins\n");
        } else if (Arrays.stream(corsOrigins.split(",")).map(String::trim).anyMatch(origin -> origin.isEmpty() || origin.equals("*"))) {
            errors.append("- CORS_ORIGINS must not be empty or contain a wildcard '*'\n");
        }
        if (errors.length() > 0) {
            throw new IllegalStateException("Unsafe production configuration; refusing to start:\n" + errors);
        }
    }

    private static void requireSecret(StringBuilder errors, String name, String value, int minLength, boolean checkPlaceholder) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.length() < minLength) {
            errors.append("- ").append(name).append(" must be at least ").append(minLength).append(" characters\n");
            return;
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (COMMON_DEFAULTS.contains(lower) || (checkPlaceholder && PLACEHOLDER.matcher(lower).find())) {
            errors.append("- ").append(name).append(" must not use a default or placeholder value\n");
        }
    }
}
