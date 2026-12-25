package com.mantis.postgres;

import com.mantis.repo.AttachmentRepository;
import com.mantis.repo.IssueRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Real PostgreSQL verification of a fresh installation:
 * Flyway V1-V3 create the whole schema, Hibernate validates it (ddl-auto=validate),
 * JPA reads/writes real rows including bytea attachments and PG constraints are enforced.
 */
@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true",
        "app.security.login-throttle.enabled=false",
        "app.api.rate-limit.enabled=false",
        "app.seed.admin-password=it-admin-password",
        "app.seed.sample-data=false"
})
@AutoConfigureMockMvc
class PostgresIntegrationIT {
    private static final byte[] ATTACHMENT_BYTES = new byte[]{0, 1, 2, 3, -1, 127};

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = PostgresTestSupport.requiredJdbcUrl("PG_IT_URL");
        // Start every run from a completely empty database so fresh migration is always exercised.
        PostgresTestSupport.clean(url);
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", PostgresTestSupport::user);
        registry.add("spring.datasource.password", PostgresTestSupport::password);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired IssueRepository issues;
    @Autowired AttachmentRepository attachments;
    @Autowired PlatformTransactionManager txManager;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;

    @Test
    void freshDatabaseHasAllMigrationsTablesAndHealthEndpoint() throws Exception {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where success = true and version in ('1','2','3','4')",
                Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'public' and table_name like 'mantis_%'",
                Integer.class)).isEqualTo(34);

        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-Id"))
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth").exists());
        // Metrics are not public: authentication is required.
        mvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginAgainstPostgresIssuesJwtForProtectedActuatorAndApi() throws Exception {
        String token = login();
        mvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(get("/api/projects").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void jpaPersistsAttachmentBytesAgileDashboardAndImportJobRows() {
        Long userId = jdbc.queryForObject("select id from mantis_user_table where username = 'administrator'", Long.class);
        Long organizationId = defaultOrganizationId();
        Long projectId = jdbc.queryForObject("""
                insert into mantis_project_table (name, description, enabled, status, view_state, methodology,
                                                    inherit_parent, organization_id)
                values (?,?,?,?,?,?,?,?) returning id
                """, Long.class, "PG Integration Project", "real postgres", true, 10, 10, 10, true,
                organizationId);
        Long issueId = jdbc.queryForObject("""
                insert into mantis_bug_table
                  (project_id, reporter_id, description, summary, priority, severity, reproducibility, projection,
                   resolution, eta, sticky, status, issue_type, view_state, audit_backfilled)
                values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) returning id
                """, Long.class, projectId, userId, "description", "PostgreSQL issue", 30, 50, 10, 10, 10, 0, false, 10, 10, 10, false);
        Long attachmentId = jdbc.queryForObject("""
                insert into mantis_bug_file_table
                  (bug_id, user_id, title, description, filename, filesize, file_type, date_added, content)
                values (?,?,?,?,?,?,?,now(),?) returning id
                """, Long.class, issueId, userId, "proof.bin", "bytes", "proof.bin", ATTACHMENT_BYTES.length,
                "application/octet-stream", ATTACHMENT_BYTES);
        jdbc.update("""
                insert into mantis_agile_issue_event_table
                  (organization_id, project_id, issue_id, event_type, issue_summary, event_time, created_at, source, source_id)
                values (?,?,?,?,?,now(),now(),?,?)
                """, organizationId, projectId, issueId, "ISSUE_CREATED", "PostgreSQL issue", "pg-it", 1L);
        Long dashboardId = jdbc.queryForObject("""
                insert into mantis_dashboard_table
                  (project_id, owner_id, name, visibility, view_access_level, is_default, created_at, updated_at)
                values (?,?,?,?,?,?,now(),now()) returning id
                """, Long.class, projectId, userId, "PG Dashboard", "PRIVATE", 10, false);
        jdbc.update("""
                insert into mantis_dashboard_widget_table
                  (dashboard_id, widget_type, title, visualization, position, width, height, created_at, updated_at)
                values (?,?,?,?,?,?,?,now(),now())
                """, dashboardId, "CHART", "Open issues", "BAR", 0, 6, 2);
        jdbc.update("""
                insert into mantis_import_job_table
                  (project_id, user_id, filename, mode, status, total_rows, new_count, updated_count, skipped_count,
                   failed_count, created_at)
                values (?,?,?,?,?,?,?,?,?,?,now())
                """, projectId, userId, "import.xlsx", "CREATE", "COMPLETED", 1, 1, 0, 0, 0);

        var issue = issues.findById(issueId).orElseThrow();
        assertThat(issue.getSummary()).isEqualTo("PostgreSQL issue");
        assertThat(attachments.findByIssueId(issueId)).singleElement().satisfies(a -> {
            assertThat(a.getId()).isEqualTo(attachmentId);
            assertThat(a.getContent()).containsExactly(ATTACHMENT_BYTES);
            assertThat(a.getFilename()).isEqualTo("proof.bin");
        });
        assertThat(jdbc.queryForObject("select count(*) from mantis_agile_issue_event_table where issue_id = ?",
                Integer.class, issueId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select organization_id from mantis_agile_issue_event_table where issue_id = ?",
                Long.class, issueId)).isEqualTo(organizationId);
        assertThat(jdbc.queryForObject("select organization_id from mantis_project_table where id = ?",
                Long.class, projectId)).isEqualTo(organizationId);
        assertThat(jdbc.queryForObject("select count(*) from mantis_dashboard_widget_table where dashboard_id = ?",
                Integer.class, dashboardId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_import_job_table where project_id = ?",
                Integer.class, projectId)).isEqualTo(1);
    }

    @Test
    void uniqueConstraintsAndTransactionRollbackWorkOnPostgres() {
        Long organizationId = defaultOrganizationId();
        jdbc.update("""
                insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                values ('Constraint Project', true, 10, 10, ?)
                """, organizationId);
        assertThatThrownBy(() -> jdbc.update("""
                insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                values ('Constraint Project', true, 10, 10, ?)
                """, organizationId))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("delete from mantis_project_table where name = 'Constraint Project'");

        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            jdbc.update("""
                    insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                    values ('Rolled Back Project', true, 10, 10, ?)
                    """, organizationId);
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.queryForObject("select count(*) from mantis_project_table where name = 'Rolled Back Project'",
                Integer.class)).isZero();
    }

    @Test
    void defaultOrganizationAndSeededAdministratorAreExplicit() {
        Long organizationId = defaultOrganizationId();
        assertThat(jdbc.queryForObject(
                "select count(*) from mantis_organization_table where slug = 'default'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select platform_admin from mantis_user_table where username = 'administrator'", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("""
                select m.role
                from mantis_organization_member_table m
                join mantis_user_table u on u.id = m.user_id
                where m.organization_id = ? and u.username = 'administrator' and m.active = true
                """, String.class, organizationId)).isEqualTo("OWNER");
    }

    @Test
    void v4ConstraintsForeignKeysAndIndexesExist() {
        assertThat(jdbc.queryForObject("""
                select count(*) from pg_constraint
                where conname in (
                    'uk_organization_slug', 'uk_org_member_org_user', 'ck_org_member_role',
                    'uk_project_org_name', 'uk_tag_org_name', 'uk_custom_field_org_name',
                    'fk_project_organization', 'fk_tag_organization', 'fk_custom_field_organization',
                    'fk_news_organization', 'fk_saved_filter_organization', 'fk_api_token_organization',
                    'fk_org_member_organization', 'fk_org_member_user')
                """, Integer.class)).isEqualTo(14);
        assertThat(jdbc.queryForObject("""
                select count(*) from pg_indexes
                where schemaname = current_schema() and indexname in (
                    'idx_project_organization', 'idx_tag_organization', 'idx_custom_field_organization',
                    'idx_news_organization', 'idx_filter_organization', 'idx_api_token_organization',
                    'idx_agile_event_organization_time', 'idx_org_member_user', 'idx_org_member_org_role_active')
                """, Integer.class)).isEqualTo(9);
        assertThat(jdbc.queryForObject("""
                select count(*) from pg_indexes
                where schemaname = current_schema() and indexname in (
                    'ux_project_name_phase12', 'ux_tag_name_phase12', 'ux_custom_field_name_phase12')
                """, Integer.class)).isZero();
    }

    @Test
    void perOrganizationUniquenessReplacesGlobalNames() {
        Long defaultOrgId = defaultOrganizationId();
        Long otherOrgId = jdbc.queryForObject("""
                insert into mantis_organization_table (name, slug, enabled)
                values ('Other Org', ?, true) returning id
                """, Long.class, "other-" + UUID.randomUUID());
        String projectName = "Shared Project Name " + UUID.randomUUID();
        String tagName = "Shared Tag Name " + UUID.randomUUID();
        String fieldName = "Shared Field Name " + UUID.randomUUID();
        try {
            jdbc.update("""
                    insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                    values (?, true, 10, 10, ?)
                    """, projectName, defaultOrgId);
            assertThatThrownBy(() -> jdbc.update("""
                    insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                    values (?, true, 10, 10, ?)
                    """, projectName, defaultOrgId)).isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update("""
                    insert into mantis_project_table (name, enabled, status, methodology, organization_id)
                    values (?, true, 10, 10, ?)
                    """, projectName, otherOrgId);

            jdbc.update("insert into mantis_tag_table (name, organization_id) values (?, ?)", tagName, defaultOrgId);
            assertThatThrownBy(() -> jdbc.update(
                    "insert into mantis_tag_table (name, organization_id) values (?, ?)", tagName, defaultOrgId))
                    .isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update("insert into mantis_tag_table (name, organization_id) values (?, ?)", tagName, otherOrgId);

            jdbc.update("insert into mantis_custom_field_table (name, type, organization_id) values (?, 0, ?)",
                    fieldName, defaultOrgId);
            assertThatThrownBy(() -> jdbc.update(
                    "insert into mantis_custom_field_table (name, type, organization_id) values (?, 0, ?)",
                    fieldName, defaultOrgId)).isInstanceOf(DataIntegrityViolationException.class);
            jdbc.update("insert into mantis_custom_field_table (name, type, organization_id) values (?, 0, ?)",
                    fieldName, otherOrgId);
        } finally {
            jdbc.update("delete from mantis_project_table where name = ?", projectName);
            jdbc.update("delete from mantis_tag_table where name = ?", tagName);
            jdbc.update("delete from mantis_custom_field_table where name = ?", fieldName);
            jdbc.update("delete from mantis_organization_table where id = ?", otherOrgId);
        }
    }

    @Test
    void membershipRoleCheckAndLastOwnerGuardAreEnforced() {
        String suffix = UUID.randomUUID().toString();
        Long organizationId = jdbc.queryForObject("""
                insert into mantis_organization_table (name, slug, enabled)
                values (?, ?, true) returning id
                """, Long.class, "Guard Org", "guard-" + suffix);
        Long ownerId = insertTempUser("guard-owner-" + suffix);
        Long secondOwnerId = insertTempUser("guard-owner2-" + suffix);
        try {
            assertThatThrownBy(() -> jdbc.update("""
                    insert into mantis_organization_member_table (organization_id, user_id, role, active)
                    values (?, ?, 'SUPERUSER', true)
                    """, organizationId, ownerId)).isInstanceOf(DataIntegrityViolationException.class);

            Long membershipId = jdbc.queryForObject("""
                    insert into mantis_organization_member_table (organization_id, user_id, role, active)
                    values (?, ?, 'OWNER', true) returning id
                    """, Long.class, organizationId, ownerId);

            assertThatThrownBy(() -> jdbc.update(
                    "update mantis_organization_member_table set role = 'MEMBER' where id = ?", membershipId))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThatThrownBy(() -> jdbc.update(
                    "delete from mantis_organization_member_table where id = ?", membershipId))
                    .isInstanceOf(DataIntegrityViolationException.class);

            jdbc.update("""
                    insert into mantis_organization_member_table (organization_id, user_id, role, active)
                    values (?, ?, 'OWNER', true)
                    """, organizationId, secondOwnerId);

            // Demoting one of two owners is allowed; deleting the now-last active owner is not.
            jdbc.update("update mantis_organization_member_table set role = 'MEMBER' where id = ?", membershipId);
            assertThatThrownBy(() -> jdbc.update("""
                    delete from mantis_organization_member_table
                    where organization_id = ? and user_id = ? and role = 'OWNER'
                    """, organizationId, secondOwnerId))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE mantis_organization_member_table DISABLE TRIGGER trg_org_member_guard_last_owner");
            try {
                jdbc.update("delete from mantis_organization_member_table where organization_id = ?", organizationId);
                jdbc.update("delete from mantis_user_table where id in (?, ?)", ownerId, secondOwnerId);
                jdbc.update("delete from mantis_organization_table where id = ?", organizationId);
            } finally {
                jdbc.execute("ALTER TABLE mantis_organization_member_table ENABLE TRIGGER trg_org_member_guard_last_owner");
            }
        }
    }

    private Long defaultOrganizationId() {
        return jdbc.queryForObject(
                "select id from mantis_organization_table where slug = 'default'", Long.class);
    }

    private Long insertTempUser(String username) {
        return jdbc.queryForObject("""
                insert into mantis_user_table (username, email, password, enabled, access_level, platform_admin)
                values (?, ?, 'x', true, 25, false) returning id
                """, Long.class, username, username + "@example.com");
    }

    private String login() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"administrator\",\"password\":\"it-admin-password\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).get("token").asText();
    }
}
