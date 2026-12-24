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
                "select count(*) from flyway_schema_history where success = true and version in ('1','2','3')",
                Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_schema = 'public' and table_name like 'mantis_%'",
                Integer.class)).isEqualTo(32);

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
        Long projectId = jdbc.queryForObject("""
                insert into mantis_project_table (name, description, enabled, status, view_state, methodology, inherit_parent)
                values (?,?,?,?,?,?,?) returning id
                """, Long.class, "PG Integration Project", "real postgres", true, 10, 10, 10, true);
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
                  (project_id, issue_id, event_type, issue_summary, event_time, created_at, source, source_id)
                values (?,?,?,?,now(),now(),?,?)
                """, projectId, issueId, "ISSUE_CREATED", "PostgreSQL issue", "pg-it", 1L);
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
        assertThat(jdbc.queryForObject("select count(*) from mantis_dashboard_widget_table where dashboard_id = ?",
                Integer.class, dashboardId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from mantis_import_job_table where project_id = ?",
                Integer.class, projectId)).isEqualTo(1);
    }

    @Test
    void uniqueConstraintsAndTransactionRollbackWorkOnPostgres() {
        jdbc.update("""
                insert into mantis_project_table (name, enabled, status, methodology)
                values ('Constraint Project', true, 10, 10)
                """);
        assertThatThrownBy(() -> jdbc.update("""
                insert into mantis_project_table (name, enabled, status, methodology)
                values ('Constraint Project', true, 10, 10)
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("delete from mantis_project_table where name = 'Constraint Project'");

        TransactionTemplate tx = new TransactionTemplate(txManager);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            jdbc.update("insert into mantis_project_table (name, enabled, status, methodology) values ('Rolled Back Project', true, 10, 10)");
            throw new IllegalStateException("force rollback");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(jdbc.queryForObject("select count(*) from mantis_project_table where name = 'Rolled Back Project'",
                Integer.class)).isZero();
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
