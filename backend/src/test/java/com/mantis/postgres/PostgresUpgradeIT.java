package com.mantis.postgres;

import com.mantis.repo.AttachmentRepository;
import com.mantis.repo.IssueRepository;
import com.mantis.repo.ProjectRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Upgrade test for a real "Phase 11" database that was created by Hibernate (full legacy tables,
 * Flyway history only at V1/V2) and already contains application data. Flyway then applies V3
 * and V4 additively and Hibernate starts in {@code ddl-auto=validate} mode against the upgraded
 * schema. The legacy rows (including attachment bytes, Agile events, dashboards, import jobs,
 * tags, news, saved filters, API tokens, custom fields and users) must remain untouched while
 * V4 attaches every tenant root to the deterministic default organization and backfills
 * memberships (legacy access_level >= 90 to OWNER, otherwise MEMBER; only the built-in
 * {@code administrator} identity is explicitly marked as platform admin).
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "app.security.login-throttle.enabled=false",
        "app.api.rate-limit.enabled=false",
        "app.seed.admin-password=unused-upgrade-password",
        "app.seed.sample-data=false"
})
class PostgresUpgradeIT {
    private static final String LEGACY_USER = "legacy_admin";
    private static final String REGULAR_USER = "regular_user";
    private static final String BUILTIN_ADMIN = "administrator";
    private static final String LEGACY_TOKEN_HASH = "legacy-token-hash-phase11";
    private static final String LEGACY_FIELD = "Legacy Field";
    private static final String LEGACY_PROJECT = "Legacy Project";
    private static final String LEGACY_SUMMARY = "Legacy issue before V3";
    private static final byte[] LEGACY_ATTACHMENT = new byte[]{9, 8, 7, 6, 5, -1};

    @DynamicPropertySource
    static void upgradedLegacyDatabase(DynamicPropertyRegistry registry) {
        String url = PostgresTestSupport.requiredJdbcUrl("PG_IT_UPGRADE_URL");
        prepareLegacyDatabase(url);
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", PostgresTestSupport::user);
        registry.add("spring.datasource.password", PostgresTestSupport::password);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired IssueRepository issues;
    @Autowired AttachmentRepository attachments;
    @Autowired ProjectRepository projects;

    @Test
    void v4UpgradedLegacySchemaBackfillsOrganizationsAndPreservesData() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '3' and success = true", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '4' and success = true", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from mantis_organization_table where slug = 'default'", Integer.class)).isEqualTo(1);
        Long defaultOrgId = jdbc.queryForObject(
                "select id from mantis_organization_table where slug = 'default'", Long.class);
        Long projectId = jdbc.queryForObject(
                "select id from mantis_project_table where name = ?", Long.class, LEGACY_PROJECT);
        assertThat(projects.existsByName(LEGACY_PROJECT)).isTrue();
        assertThat(jdbc.queryForObject("select organization_id from mantis_project_table where id = ?",
                Long.class, projectId)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_custom_field_table where name = ?",
                Long.class, LEGACY_FIELD)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_tag_table where name = 'Legacy Tag'",
                Long.class)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_news_table where headline = 'Legacy News'",
                Long.class)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_filters_table where name = 'Legacy Filter'",
                Long.class)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_user_api_token_table where token_hash = ?",
                Long.class, LEGACY_TOKEN_HASH)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject(
                "select organization_id from mantis_agile_issue_event_table where source = 'legacy-seed'",
                Long.class)).isEqualTo(defaultOrgId);
        assertThat(jdbc.queryForObject("""
                select count(*) from mantis_user_table u
                where not exists (
                    select 1 from mantis_organization_member_table m
                    where m.organization_id = ? and m.user_id = u.id and m.active = true
                )
                """, Integer.class, defaultOrgId)).isZero();

        Long legacyUserId = jdbc.queryForObject(
                "select id from mantis_user_table where username = ?", Long.class, LEGACY_USER);
        assertThat(membershipRole(defaultOrgId, legacyUserId)).isEqualTo("OWNER");
        assertThat(jdbc.queryForObject(
                "select access_level from mantis_user_table where id = ?", Integer.class, legacyUserId)).isEqualTo(90);
        assertThat(jdbc.queryForObject(
                "select platform_admin from mantis_user_table where id = ?", Boolean.class, legacyUserId)).isFalse();

        Long regularUserId = jdbc.queryForObject(
                "select id from mantis_user_table where username = ?", Long.class, REGULAR_USER);
        assertThat(membershipRole(defaultOrgId, regularUserId)).isEqualTo("MEMBER");
        assertThat(jdbc.queryForObject(
                "select platform_admin from mantis_user_table where id = ?", Boolean.class, regularUserId)).isFalse();

        Long builtinAdminId = jdbc.queryForObject(
                "select id from mantis_user_table where username = ?", Long.class, BUILTIN_ADMIN);
        assertThat(membershipRole(defaultOrgId, builtinAdminId)).isEqualTo("OWNER");
        assertThat(jdbc.queryForObject(
                "select platform_admin from mantis_user_table where id = ?", Boolean.class, builtinAdminId)).isTrue();

        Long issueId = jdbc.queryForObject(
                "select id from mantis_bug_table where external_key = 'LEGACY-1'", Long.class);
        var issue = issues.findById(issueId).orElseThrow();
        assertThat(issue.getSummary()).isEqualTo(LEGACY_SUMMARY);
        assertThat(issue.getExternalKey()).isEqualTo("LEGACY-1");
        assertThat(attachments.findByIssueId(issueId)).singleElement().satisfies(a -> {
            assertThat(a.getFilename()).isEqualTo("legacy.bin");
            assertThat(a.getContent()).containsExactly(LEGACY_ATTACHMENT);
        });

        assertThat(jdbc.queryForObject("select count(*) from mantis_user_table where username = ?",
                Integer.class, LEGACY_USER)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_agile_issue_event_table where source = 'legacy-seed'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_dashboard_table where name = 'Legacy Dashboard'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_import_job_table where filename = 'legacy-import.xlsx'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_custom_field_string_table where value = 'legacy-value'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_tag_table where name = 'Legacy Tag'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_news_table where headline = 'Legacy News'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_filters_table where name = 'Legacy Filter'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_user_api_token_table where token_hash = ?",
                Integer.class, LEGACY_TOKEN_HASH)).isEqualTo(1);
    }

    @Test
    void v4IsIdempotentWhenFlywayRunsAgain() {
        Flyway flyway = PostgresTestSupport.flyway(
                PostgresTestSupport.requiredJdbcUrl("PG_IT_UPGRADE_URL"), null);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        flyway.validate();
    }

    private String membershipRole(Long organizationId, Long userId) {
        return jdbc.queryForObject("""
                select role from mantis_organization_member_table
                where organization_id = ? and user_id = ? and active = true
                """, String.class, organizationId, userId);
    }

    private static void prepareLegacyDatabase(String url) {
        PostgresTestSupport.clean(url);
        // Establish genuine Flyway history at V1/V2 with correct checksums.
        PostgresTestSupport.flyway(url, "2").migrate();
        try (Connection connection = DriverManager.getConnection(url, PostgresTestSupport.user(), PostgresTestSupport.password())) {
            // Replace the partial fresh V1/V2 objects with the full schema Hibernate created
            // in a real Phase 11 installation, keeping flyway_schema_history intact.
            List<String> tables = new ArrayList<>();
            try (Statement st = connection.createStatement();
                 ResultSet rs = st.executeQuery("select tablename from pg_tables where schemaname = 'public' and tablename <> 'flyway_schema_history'")) {
                while (rs.next()) tables.add(rs.getString(1));
            }
            try (Statement st = connection.createStatement()) {
                for (String table : tables) st.execute("drop table if exists \"" + table + "\" cascade");
            }
            String legacySchema = readResource("/db/legacy-phase11-schema.sql");
            try (Statement st = connection.createStatement()) {
                for (String statement : legacySchema.split(";")) {
                    if (!statement.isBlank()) st.execute(statement);
                }
            }
            insertLegacyData(connection);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to prepare legacy Phase 11 PostgreSQL fixture", e);
        }
    }

    private static void insertLegacyData(Connection connection) throws Exception {
        long userId = insertLegacyUser(connection, LEGACY_USER, 90);
        insertLegacyUser(connection, REGULAR_USER, 25);
        insertLegacyUser(connection, BUILTIN_ADMIN, 90);
        long projectId;
        try (PreparedStatement ps = connection.prepareStatement(
                "insert into mantis_project_table (name, description, enabled, status, methodology, inherit_parent) values (?,?,?,?,?,?) returning id")) {
            ps.setString(1, LEGACY_PROJECT);
            ps.setString(2, "Existing data that must survive V3");
            ps.setBoolean(3, true);
            ps.setInt(4, 10);
            ps.setInt(5, 10);
            ps.setBoolean(6, true);
            try (ResultSet rs = ps.executeQuery()) { rs.next(); projectId = rs.getLong(1); }
        }
        long issueId;
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_bug_table
                  (project_id, reporter_id, description, summary, priority, severity, reproducibility, projection,
                   resolution, eta, sticky, status, issue_type, view_state, audit_backfilled, external_key)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """)) {
            ps.setLong(1, projectId); ps.setLong(2, userId); ps.setString(3, "legacy description");
            ps.setString(4, LEGACY_SUMMARY); ps.setInt(5, 30); ps.setInt(6, 50); ps.setInt(7, 10); ps.setInt(8, 10);
            ps.setInt(9, 10); ps.setInt(10, 0); ps.setBoolean(11, false); ps.setInt(12, 10); ps.setInt(13, 10);
            ps.setInt(14, 10); ps.setBoolean(15, false); ps.setString(16, "LEGACY-1");
            try (ResultSet rs = ps.executeQuery()) { rs.next(); issueId = rs.getLong(1); }
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_bug_file_table
                  (bug_id, user_id, title, description, filename, filesize, file_type, date_added, content)
                values (?,?,?,?,?,?,?,now(),?)
                """)) {
            ps.setLong(1, issueId); ps.setLong(2, userId); ps.setString(3, "legacy.bin");
            ps.setString(4, "legacy file"); ps.setString(5, "legacy.bin");
            ps.setLong(6, LEGACY_ATTACHMENT.length); ps.setString(7, "application/octet-stream");
            ps.setBytes(8, LEGACY_ATTACHMENT);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_agile_issue_event_table
                  (project_id, issue_id, event_type, issue_summary, event_time, created_at, source, source_id)
                values (?,?,?,?,now(),now(),?,?)
                """)) {
            ps.setLong(1, projectId); ps.setLong(2, issueId); ps.setString(3, "ISSUE_CREATED");
            ps.setString(4, LEGACY_SUMMARY); ps.setString(5, "legacy-seed"); ps.setLong(6, 1);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_custom_field_table (name, type) values (?, ?) returning id
                """)) {
            ps.setString(1, LEGACY_FIELD); ps.setInt(2, 1);
            long fieldId;
            try (ResultSet rs = ps.executeQuery()) { rs.next(); fieldId = rs.getLong(1); }
            try (PreparedStatement val = connection.prepareStatement(
                    "insert into mantis_custom_field_string_table (bug_id, field_id, value) values (?,?,?)")) {
                val.setLong(1, issueId); val.setLong(2, fieldId); val.setString(3, "legacy-value");
                val.executeUpdate();
            }
        }
        try (PreparedStatement ps = connection.prepareStatement(
                "insert into mantis_tag_table (name, description, user_id, date_created) values (?,?,?,now())")) {
            ps.setString(1, "Legacy Tag"); ps.setString(2, "legacy tag"); ps.setLong(3, userId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_news_table
                  (announcement, view_state, date_posted, last_modified, poster_id, project_id, headline, body)
                values (false, 10, now(), now(), ?, ?, ?, ?)
                """)) {
            ps.setLong(1, userId); ps.setLong(2, projectId); ps.setString(3, "Legacy News");
            ps.setString(4, "legacy news body");
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_filters_table (is_public, project_id, user_id, name, filter_string)
                values (false, ?, ?, ?, ?)
                """)) {
            ps.setLong(1, projectId); ps.setLong(2, userId); ps.setString(3, "Legacy Filter");
            ps.setString(4, "status=10");
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_user_api_token_table (enabled, date_created, user_id, token_hash, name)
                values (true, now(), ?, ?, ?)
                """)) {
            ps.setLong(1, userId); ps.setString(2, LEGACY_TOKEN_HASH); ps.setString(3, "legacy-token");
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_dashboard_table
                  (project_id, owner_id, name, visibility, view_access_level, is_default, created_at, updated_at)
                values (?,?,?,?,?,?,now(),now())
                """)) {
            ps.setLong(1, projectId); ps.setLong(2, userId); ps.setString(3, "Legacy Dashboard");
            ps.setString(4, "PRIVATE"); ps.setInt(5, 10); ps.setBoolean(6, false);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_import_job_table
                  (project_id, user_id, filename, mode, status, total_rows, new_count, updated_count, skipped_count,
                   failed_count, created_at)
                values (?,?,?,?,?,?,?,?,?,?,now())
                """)) {
            ps.setLong(1, projectId); ps.setLong(2, userId); ps.setString(3, "legacy-import.xlsx");
            ps.setString(4, "CREATE"); ps.setString(5, "COMPLETED");
            ps.setInt(6, 1); ps.setInt(7, 1); ps.setInt(8, 0); ps.setInt(9, 0); ps.setInt(10, 0);
            ps.executeUpdate();
        }
    }

    private static long insertLegacyUser(Connection connection, String username, int accessLevel) throws Exception {
        try (PreparedStatement ps = connection.prepareStatement("""
                insert into mantis_user_table (username, realname, email, password, access_level, enabled, protected, date_created)
                values (?,?,?,?,?,?,?,now()) returning id
                """)) {
            ps.setString(1, username);
            ps.setString(2, username + " realname");
            ps.setString(3, username + "@example.com");
            ps.setString(4, "{noop}legacy-password-hash");
            ps.setInt(5, accessLevel);
            ps.setBoolean(6, true);
            ps.setBoolean(7, false);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    private static String readResource(String path) throws Exception {
        try (InputStream in = PostgresUpgradeIT.class.getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Missing test resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
