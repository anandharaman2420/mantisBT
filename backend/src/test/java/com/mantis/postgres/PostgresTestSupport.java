package com.mantis.postgres;

import org.flywaydb.core.Flyway;

/** Shared helpers for the real PostgreSQL integration tests (profile {@code postgres-it}). */
public final class PostgresTestSupport {
    private PostgresTestSupport() {}

    public static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required environment variable " + name
                    + " for the postgres-it profile. See docs/PRODUCTION_RUNBOOK.md.");
        }
        return value;
    }

    public static String requiredJdbcUrl(String name) {
        String url = requiredEnv(name);
        if (!url.startsWith("jdbc:postgresql://")) {
            throw new IllegalStateException(name + " must be a jdbc:postgresql:// URL for real PostgreSQL tests");
        }
        return url;
    }

    public static String user() {
        return requiredEnv("PG_IT_USER");
    }

    public static String password() {
        return requiredEnv("PG_IT_PASSWORD");
    }

    public static Flyway flyway(String url, String target) {
        var config = Flyway.configure()
                .dataSource(url, user(), password())
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .cleanDisabled(false);
        if (target != null) config.target(target);
        return config.load();
    }

    public static void clean(String url) {
        flyway(url, null).clean();
    }
}
