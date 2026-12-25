package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Issue;
import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.IssueRepository;
import com.mantis.repo.KanbanWipLimitRepository;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
import com.mantis.repo.UserRepository;
import com.mantis.service.IssueAuditService;
import com.mantis.service.OrganizationService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Project configuration, board columns, bug aging, audit, custom-field rules and filters. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProjectFeaturesIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:phase11-config-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "PREMIUM");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired OrganizationRepository organizations;
    @Autowired ProjectUserRepository projectUsers;
    @Autowired com.mantis.repo.OrganizationMemberRepository organizationMembers;
    @Autowired PasswordEncoder encoder;
    @Autowired IssueRepository issues;
    @Autowired KanbanWipLimitRepository wipLimits;
    @Autowired IssueAuditService auditService;

    String adminToken, managerToken, devToken, reporterToken, viewerToken, outsiderToken;
    Long managerId, devId, reporterId, viewerId, outsiderId;

    @BeforeAll
    void setUp() throws Exception {
        managerId = user("p11-mgr", "p11-mgr", Lookups.MANAGER).getId();
        devId = user("p11-dev", "p11-dev", Lookups.DEVELOPER).getId();
        reporterId = user("p11-rep", "p11-rep", Lookups.REPORTER).getId();
        viewerId = user("p11-viewer", "p11-viewer", Lookups.VIEWER).getId();
        outsiderId = user("p11-outsider", "p11-out", Lookups.VIEWER).getId();
        adminToken = login("administrator", "root");
        managerToken = login("p11-mgr", "secret1");
        devToken = login("p11-dev", "secret1");
        reporterToken = login("p11-rep", "secret1");
        viewerToken = login("p11-viewer", "secret1");
        outsiderToken = login("p11-outsider", "secret1");
    }

    private User user(String username, String realname, int level) {
        return users.findByUsername(username).orElseGet(() -> {
            User u = new User();
            u.setUsername(username); u.setRealname(realname);
            u.setEmail(username + "@example.com");
            u.setPassword(encoder.encode("secret1")); u.setAccessLevel(level);
            return users.save(u);
        });
    }

    private String login(String username, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private Long createProject(String name, int methodology, int viewState) throws Exception {
        Map<String, Object> body = Map.of("name", name + " " + UUID.randomUUID(),
                "methodology", methodology, "viewState", viewState);
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private Long publicProject(int methodology) throws Exception {
        Long projectId = createProject("P11 Public", methodology, Lookups.VS_PUBLIC);
        Project project = projects.findById(projectId).orElseThrow();
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("p11-mgr").orElseThrow(), Lookups.MANAGER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("p11-dev").orElseThrow(), Lookups.DEVELOPER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("p11-rep").orElseThrow(), Lookups.REPORTER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("p11-viewer").orElseThrow(), Lookups.VIEWER);
        return projectId;
    }

    private Long createIssue(String token, Long pid, String summary, Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("projectId", pid);
        body.put("summary", summary);
        body.put("description", "description " + summary);
        if (extra != null) body.putAll(extra);
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private MvcResult getJson(String token, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token)).andReturn();
    }

    private MvcResult putJson(String token, String url, Object body) throws Exception {
        return mvc.perform(put(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private MvcResult postJson(String token, String url, Object body) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private JsonNode tree(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ================================================================ project configuration

    @Test
    void projectConfigurationDefaultsUpdateValidationHistoryAndIsolation() throws Exception {
        Long pid = publicProject(Lookups.METHOD_BASIC);
        Long other = publicProject(Lookups.METHOD_BASIC);

        // viewer may read config and section; defaults are generated without a stored row
        MvcResult viewRes = getJson(viewerToken, "/api/projects/" + pid + "/config");
        assertThat(viewRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode view = tree(viewRes);
        assertThat(view.get("bugAging").get("warningDays").asInt()).isEqualTo(8);
        assertThat(view.get("bugAging").get("highDays").asInt()).isEqualTo(15);
        assertThat(view.get("bugAging").get("criticalDays").asInt()).isEqualTo(31);
        assertThat(view.get("bugAging").get("reference").asText()).isEqualTo("CREATED");
        assertThat(view.get("filter").get("allowPublicSharing").asBoolean()).isTrue();
        assertThat(view.get("importExport").get("exportAuditColumns").asBoolean()).isTrue();
        assertThat(view.get("dashboardDefaults").get("maxWidgets").asInt()).isEqualTo(30);
        assertThat(view.get("audit").get("columns").toString()).contains("created", "resolvedDate", "lastCommentDate");

        JsonNode filter = tree(getJson(managerToken, "/api/projects/" + pid + "/config/filter"));
        assertThat(filter.get("maxSavedFiltersPerUser").asInt()).isEqualTo(100);

        // developer cannot update or read history; viewer cannot update
        assertThat(putJson(devToken, "/api/projects/" + pid + "/config/filter",
                Map.of("allowPublicSharing", false)).getResponse().getStatus()).isEqualTo(403);
        assertThat(getJson(devToken, "/api/projects/" + pid + "/config/history").getResponse().getStatus()).isEqualTo(403);
        assertThat(putJson(viewerToken, "/api/projects/" + pid + "/config/filter",
                Map.of("allowPublicSharing", false)).getResponse().getStatus()).isEqualTo(403);

        // manager updates bug aging and filter sections
        Map<String, Object> aging = new LinkedHashMap<>();
        aging.put("warningDays", 5); aging.put("highDays", 10); aging.put("criticalDays", 20);
        aging.put("reference", "DUE_DATE");
        aging.put("issueTypes", List.of(10, 20)); aging.put("priorities", List.of(40, 50, 60));
        aging.put("statusCategories", List.of("TO_DO", "IN_PROGRESS")); aging.put("includeReopened", false);
        MvcResult updated = putJson(managerToken, "/api/projects/" + pid + "/config/bugAging", aging);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(updated).get("reference").asText()).isEqualTo("DUE_DATE");

        MvcResult filterUpdated = putJson(managerToken, "/api/projects/" + pid + "/config/filter",
                Map.of("maxSavedFiltersPerUser", 25, "allowPublicSharing", false,
                        "defaultResultColumns", List.of("id", "summary")));
        assertThat(filterUpdated.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(filterUpdated).get("maxSavedFiltersPerUser").asInt()).isEqualTo(25);

        // updates are visible and isolated to the project
        JsonNode after = tree(getJson(viewerToken, "/api/projects/" + pid + "/config"));
        assertThat(after.get("bugAging").get("warningDays").asInt()).isEqualTo(5);
        assertThat(after.get("bugAging").get("reference").asText()).isEqualTo("DUE_DATE");
        assertThat(after.get("filter").get("allowPublicSharing").asBoolean()).isFalse();
        assertThat(after.get("updatedBy").get("username").asText()).isEqualTo("p11-mgr");
        assertThat(after.get("updatedAt").isNull()).isFalse();
        JsonNode otherConfig = tree(getJson(viewerToken, "/api/projects/" + other + "/config"));
        assertThat(otherConfig.get("bugAging").get("warningDays").asInt()).isEqualTo(8);
        assertThat(otherConfig.get("filter").get("allowPublicSharing").asBoolean()).isTrue();

        // history is manager-only and records old/new values and author
        JsonNode history = tree(getJson(managerToken, "/api/projects/" + pid + "/config/history"));
        assertThat(history.size()).isGreaterThanOrEqualTo(2);
        assertThat(history.toString()).contains("bugAging", "filter", "p11-mgr");

        // validation + unknown section
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/config/bugAging",
                Map.of("warningDays", 20, "highDays", 10, "criticalDays", 30)).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/config/bugAging",
                Map.of("warningDays", 1, "highDays", 2, "criticalDays", 3, "reference", "MAGIC"))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/config/audit",
                Map.of("columns", List.of("created", "notARealColumn"))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/config/dashboardDefaults",
                Map.of("maxWidgets", 0)).getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson(managerToken, "/api/projects/" + pid + "/config/notASection")
                .getResponse().getStatus()).isEqualTo(404);

        // audit columns subset accepted
        MvcResult auditCfg = putJson(managerToken, "/api/projects/" + pid + "/config/audit",
                Map.of("columns", List.of("created", "resolvedDate", "created")));
        assertThat(auditCfg.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(auditCfg).get("columns").toString()).isEqualTo("[\"created\",\"resolvedDate\"]");
    }

    // ================================================================ board configuration

    @Test
    void boardColumnsCrudValidationPersonalAndLegacyWipSync() throws Exception {
        Long basic = publicProject(Lookups.METHOD_BASIC);
        assertThat(getJson(viewerToken, "/api/projects/" + basic + "/board-config")
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(putJson(managerToken, "/api/projects/" + basic + "/board-config",
                Map.of("boardType", "KANBAN", "columns", List.of(col("Backlog", 0, List.of(10), 5,
                        false, Map.of(), List.of())))).getResponse().getStatus()).isEqualTo(403);

        Long pid = publicProject(Lookups.METHOD_KANBAN);
        Long other = publicProject(Lookups.METHOD_KANBAN);

        // default fallback when nothing configured: one column per status
        JsonNode defaults = tree(getJson(viewerToken, "/api/projects/" + pid + "/board-config"));
        assertThat(defaults.get("boardType").asText()).isEqualTo("KANBAN");
        assertThat(defaults.get("columns")).hasSize(Lookups.STATUS.size());

        List<Map<String, Object>> columns = List.of(
                col("Backlog", 0, List.of(10, 30, 40), 5, false, Map.of("priority", List.of(50)),
                        List.of("priority", "assignee", "storyPoints")),
                col("Doing", 1, List.of(20, 50), 3, false, Map.of(), List.of("assignee")),
                col("Done", 2, List.of(80, 90), null, true, Map.of(), List.of("resolvedDate")));

        // developer cannot update; manager can
        assertThat(putJson(devToken, "/api/projects/" + pid + "/board-config",
                Map.of("boardType", "KANBAN", "columns", columns)).getResponse().getStatus()).isEqualTo(403);
        MvcResult updated = putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("boardType", "KANBAN", "columns", columns));
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        JsonNode cfg = tree(updated);
        assertThat(cfg.get("columns")).hasSize(3);
        assertThat(cfg.get("columns").get(0).get("name").asText()).isEqualTo("Backlog");
        assertThat(cfg.get("columns").get(0).get("statusIds").toString()).isEqualTo("[10,30,40]");
        assertThat(cfg.get("columns").get(0).get("wipLimit").asInt()).isEqualTo(5);
        assertThat(cfg.get("columns").get(0).get("filter").get("priority").toString()).isEqualTo("[50]");
        assertThat(cfg.get("columns").get(0).get("cardFields").toString()).contains("priority");
        assertThat(cfg.get("columns").get(2).get("hidden").asBoolean()).isTrue();

        // reorder / rename persists and project isolation holds
        List<Map<String, Object>> reordered = new ArrayList<>();
        reordered.add(col("Doing Now", 0, List.of(20, 50), 2, false, Map.of(), List.of("assignee")));
        reordered.add(col("Backlog", 1, List.of(10, 30, 40), 7, false, Map.of(), List.of("priority")));
        reordered.add(col("Done", 2, List.of(80, 90), null, true, Map.of(), List.of()));
        MvcResult reorderRes = putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("boardType", "KANBAN", "columns", reordered));
        assertThat(reorderRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode reorderedView = tree(getJson(viewerToken, "/api/projects/" + pid + "/board-config"));
        assertThat(reorderedView.get("columns").get(0).get("name").asText()).isEqualTo("Doing Now");
        assertThat(reorderedView.get("columns").get(1).get("wipLimit").asInt()).isEqualTo(7);
        // status ids are unchanged Mantis ids
        assertThat(reorderedView.get("columns").get(0).get("statusIds").toString()).isEqualTo("[20,50]");
        assertThat(tree(getJson(viewerToken, "/api/projects/" + other + "/board-config"))
                .get("columns")).hasSize(Lookups.STATUS.size());

        // legacy Kanban WIP limits stay in sync for project-wide Kanban columns
        var legacy = wipLimits.findByProjectId(pid);
        assertThat(legacy).extracting("status", "wipLimit")
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(10, 7), org.assertj.core.groups.Tuple.tuple(30, 7),
                        org.assertj.core.groups.Tuple.tuple(40, 7), org.assertj.core.groups.Tuple.tuple(20, 2),
                        org.assertj.core.groups.Tuple.tuple(50, 2));

        // the actual Kanban board uses configured columns and still shows all issues; hidden Done is omitted
        Long issueId = createIssue(devToken, pid, "Board item", Map.of("issueType", Lookups.TYPE_BUG));
        JsonNode board = tree(getJson(viewerToken, "/api/projects/" + pid + "/kanban-board"));
        List<String> boardCols = new ArrayList<>();
        board.get("columns").forEach(c -> boardCols.add(c.get("name").asText()));
        assertThat(boardCols).containsExactly("Doing Now", "Backlog");
        assertThat(board.get("items").toString()).contains("Board item");
        assertThat(issueId).isNotNull();

        // personal columns are stored separately from project-wide columns
        MvcResult personal = putJson(managerToken, "/api/projects/" + pid + "/board-config?personal=true",
                Map.of("boardType", "KANBAN", "columns", List.of(col("My Focus", 0, List.of(10), 1, false,
                        Map.of(), List.of("summary")))));
        assertThat(personal.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(personal).get("columns")).hasSize(1);
        assertThat(tree(getJson(managerToken, "/api/projects/" + pid + "/board-config?personal=true"))
                .get("columns").get(0).get("name").asText()).isEqualTo("My Focus");
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/board-config"))
                .get("columns")).hasSize(3);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/board-config?personal=true"))
                .get("columns")).isEmpty();
        // board execution ignores personal overrides and uses project-wide columns
        JsonNode boardAfterPersonal = tree(getJson(viewerToken, "/api/projects/" + pid + "/kanban-board"));
        assertThat(boardAfterPersonal.get("columns").toString()).doesNotContain("My Focus");

        // validation failures leave configuration untouched
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("boardType", "KANBAN", "columns", List.of())).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("boardType", "BAD", "columns", columns)).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("columns", List.of(col("A", 0, List.of(10), 1, false, Map.of(), List.of()),
                        col("B", 1, List.of(10), 1, false, Map.of(), List.of())))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("columns", List.of(col("A", 0, List.of(10), 0, false, Map.of(), List.of()))
                )).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("columns", List.of(col("A", 0, List.of(10), 1, false, Map.of(), List.of()),
                        col("A", 1, List.of(20), 1, false, Map.of(), List.of())))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/board-config",
                Map.of("columns", List.of(col("A", 0, List.of(999), 1, false, Map.of(), List.of()))
                )).getResponse().getStatus()).isEqualTo(400);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/board-config"))
                .get("columns").get(0).get("name").asText()).isEqualTo("Doing Now");

        // SCRUM board config is separate by board type
        Long scrum = publicProject(Lookups.METHOD_SCRUM);
        MvcResult scrumCfg = putJson(managerToken, "/api/projects/" + scrum + "/board-config",
                Map.of("columns", List.of(col("Sprint Backlog", 0, List.of(10, 40), null, false, Map.of(), List.of()),
                        col("Sprint Done", 1, List.of(80, 90), null, false, Map.of(), List.of()))));
        assertThat(scrumCfg.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(scrumCfg).get("boardType").asText()).isEqualTo("SCRUM");
        assertThat(wipLimits.findByProjectId(scrum)).isEmpty();
    }

    private Map<String, Object> col(String name, int position, List<Integer> statusIds, Integer wip,
                                    boolean hidden, Map<String, Object> filter, List<String> cardFields) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", null); c.put("name", name); c.put("position", position); c.put("statusIds", statusIds);
        c.put("statusCategory", null); c.put("wipLimit", wip); c.put("hidden", hidden);
        c.put("filter", filter); c.put("cardFields", cardFields);
        return c;
    }

    // ================================================================ bug aging

    @Test
    void bugAgingUsesConfiguredThresholdsReferencesAndRealIssueFields() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        Long dueBug = createIssue(devToken, pid, "Overdue bug",
                Map.of("issueType", Lookups.TYPE_BUG, "priority", 50,
                        "dueDate", LocalDate.now(ZoneOffset.UTC).minusDays(20).toString()));
        Long normalBug = createIssue(devToken, pid, "Fresh bug",
                Map.of("issueType", Lookups.TYPE_BUG, "priority", 50,
                        "dueDate", LocalDate.now(ZoneOffset.UTC).plusDays(10).toString()));
        Long task = createIssue(devToken, pid, "Task ignored by aging",
                Map.of("issueType", Lookups.TYPE_TASK, "priority", 60,
                        "dueDate", LocalDate.now(ZoneOffset.UTC).minusDays(40).toString()));

        // default config is CREATED based; force an old submission on dueBug to test old reference
        Issue old = issues.findById(dueBug).orElseThrow();
        old.setDateSubmitted(Instant.now().minusSeconds(40L * 86400));
        issues.save(old);

        JsonNode defaultReport = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?size=200"));
        assertThat(defaultReport.get("config").get("reference").asText()).isEqualTo("CREATED");
        JsonNode defaultItems = defaultReport.get("items");
        boolean foundCritical = false;
        for (JsonNode it : defaultItems) {
            if (it.get("issueId").asLong() == dueBug) {
                assertThat(it.get("level").asText()).isEqualTo("CRITICAL");
                assertThat(it.get("ageDays").asInt()).isGreaterThanOrEqualTo(31);
                foundCritical = true;
            }
        }
        assertThat(foundCritical).isTrue();

        // update to DUE_DATE: 20 days overdue is HIGH (>=15, <31); fresh due date is NORMAL; task filtered out
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("warningDays", 8); cfg.put("highDays", 15); cfg.put("criticalDays", 31);
        cfg.put("reference", "DUE_DATE"); cfg.put("issueTypes", List.of(10));
        cfg.put("priorities", List.of(40, 50, 60));
        cfg.put("statusCategories", List.of("TO_DO", "IN_PROGRESS")); cfg.put("includeReopened", true);
        MvcResult updated = putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", cfg);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        JsonNode stored = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/config"));
        assertThat(stored.get("reference").asText()).isEqualTo("DUE_DATE");

        JsonNode dueReport = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?size=200"));
        assertThat(dueReport.get("total").asInt()).isEqualTo(2);
        assertThat(dueReport.get("byLevel").get("HIGH").asLong()).isEqualTo(1);
        assertThat(dueReport.get("byLevel").get("NORMAL").asLong()).isEqualTo(1);
        boolean foundHigh = false, foundNormal = false, foundTask = false;
        for (JsonNode it : dueReport.get("items")) {
            long id = it.get("issueId").asLong();
            if (id == dueBug) {
                assertThat(it.get("level").asText()).isEqualTo("HIGH");
                assertThat(it.get("ageDays").asInt()).isGreaterThanOrEqualTo(20);
                assertThat(it.get("dueDate").asText()).isEqualTo(LocalDate.now(ZoneOffset.UTC).minusDays(20).toString());
                foundHigh = true;
            }
            if (id == normalBug) {
                assertThat(it.get("level").asText()).isEqualTo("NORMAL");
                foundNormal = true;
            }
            if (id == task) foundTask = true;
        }
        assertThat(foundHigh && foundNormal).isTrue();
        assertThat(foundTask).isFalse();

        // level filter + validation
        JsonNode highOnly = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?level=HIGH"));
        assertThat(highOnly.get("total").asInt()).isEqualTo(1);
        assertThat(highOnly.get("items").get(0).get("issueId").asLong()).isEqualTo(dueBug);
        assertThat(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?level=NOPE")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?issueType=999")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?assignee=abc")
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/projects/" + pid + "/bug-aging/config", cfg)
                .getResponse().getStatus()).isEqualTo(403);

        // includeReopened=false excludes unresolved reopened issues from the report
        // resolve then manager reopen (resolution=REOPENED) with ACTIVE status
        MvcResult resolve = postJson(managerToken, "/api/issues/" + dueBug + "/status",
                Map.of("status", Lookups.RESOLVED, "resolution", Lookups.RES_FIXED));
        assertThat(resolve.getResponse().getStatus()).isEqualTo(200);
        MvcResult reopen = postJson(managerToken, "/api/issues/" + dueBug + "/status",
                Map.of("status", Lookups.ASSIGNED, "resolution", Lookups.RES_REOPENED));
        assertThat(reopen.getResponse().getStatus()).isEqualTo(200);
        cfg.put("includeReopened", false);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", cfg)
                .getResponse().getStatus()).isEqualTo(200);
        JsonNode noReopen = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?size=200"));
        boolean containsReopened = false;
        for (JsonNode it : noReopen.get("items")) if (it.get("issueId").asLong() == dueBug) containsReopened = true;
        assertThat(containsReopened).isFalse();
        assertThat(noReopen.get("total").asInt()).isEqualTo(1);
    }

    @Test
    void issueAgingMatchesReportRulesProjectConfigAndVisibility() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        Long otherPid = publicProject(Lookups.METHOD_SCRUM);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("warningDays", 8); cfg.put("highDays", 15); cfg.put("criticalDays", 31);
        cfg.put("reference", "DUE_DATE"); cfg.put("issueTypes", List.of(Lookups.TYPE_BUG));
        cfg.put("priorities", List.of(40, 50, 60));
        cfg.put("statusCategories", List.of("TO_DO", "IN_PROGRESS"));
        cfg.put("includeReopened", true);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", cfg)
                .getResponse().getStatus()).isEqualTo(200);

        Map<String, Object> otherCfg = new LinkedHashMap<>(cfg);
        otherCfg.put("warningDays", 2); otherCfg.put("highDays", 5); otherCfg.put("criticalDays", 10);
        assertThat(putJson(managerToken, "/api/projects/" + otherPid + "/bug-aging/config", otherCfg)
                .getResponse().getStatus()).isEqualTo(200);

        Long normal = createIssue(devToken, pid, "Aging normal", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(7).toString()));
        Long warning = createIssue(devToken, pid, "Aging warning boundary", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(8).toString()));
        Long high = createIssue(devToken, pid, "Aging high boundary", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(15).toString()));
        Long critical = createIssue(devToken, pid, "Aging critical boundary", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(31).toString()));
        Long sameDateInProject = createIssue(devToken, pid, "Aging same date other thresholds", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(6).toString()));
        Long otherProjectIssue = createIssue(devToken, otherPid, "Aging other project thresholds", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(6).toString()));
        Long task = createIssue(devToken, pid, "Aging task ineligible", Map.of(
                "issueType", Lookups.TYPE_TASK, "priority", 60,
                "dueDate", today.minusDays(40).toString()));
        Long lowPriority = createIssue(devToken, pid, "Aging low priority ineligible", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 10,
                "dueDate", today.minusDays(40).toString()));

        JsonNode report = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?size=200"));
        Map<Long, JsonNode> reportItems = new LinkedHashMap<>();
        for (JsonNode item : report.get("items")) reportItems.put(item.get("issueId").asLong(), item);

        Map<Long, String> expectedLevels = new LinkedHashMap<>();
        expectedLevels.put(normal, "NORMAL");
        expectedLevels.put(warning, "WARNING");
        expectedLevels.put(high, "HIGH");
        expectedLevels.put(critical, "CRITICAL");
        expectedLevels.put(sameDateInProject, "NORMAL");
        for (Map.Entry<Long, String> e : expectedLevels.entrySet()) {
            MvcResult res = getJson(viewerToken, "/api/issues/" + e.getKey() + "/aging");
            assertThat(res.getResponse().getStatus()).isEqualTo(200);
            JsonNode aging = tree(res);
            assertThat(aging.get("eligible").asBoolean()).isTrue();
            assertThat(aging.get("level").asText()).isEqualTo(e.getValue());
            assertThat(aging.get("ageDays").asInt()).isEqualTo(
                    switch (e.getValue()) {
                        case "NORMAL" -> e.getKey().equals(sameDateInProject) ? 6 : 7;
                        case "WARNING" -> 8;
                        case "HIGH" -> 15;
                        default -> 31;
                    });
            assertThat(aging.get("config").get("warningDays").asInt()).isEqualTo(8);
            assertThat(aging.get("config").get("reference").asText()).isEqualTo("DUE_DATE");
            JsonNode reportItem = reportItems.get(e.getKey());
            assertThat(reportItem).as("report includes " + e.getKey()).isNotNull();
            assertThat(aging.get("level").asText()).isEqualTo(reportItem.get("level").asText());
            assertThat(aging.get("ageDays").asInt()).isEqualTo(reportItem.get("ageDays").asInt());
            assertThat(aging.get("referenceDate").asText()).isEqualTo(reportItem.get("referenceDate").asText());
        }

        // ineligible issues have an explicit non-tracked response, matching the report exclusion
        for (Long id : List.of(task, lowPriority)) {
            JsonNode aging = tree(getJson(viewerToken, "/api/issues/" + id + "/aging"));
            assertThat(aging.get("eligible").asBoolean()).isFalse();
            assertThat(aging.get("level").isNull()).isTrue();
            assertThat(aging.get("ageDays").isNull()).isTrue();
            assertThat(aging.get("referenceDate").isNull()).isTrue();
            assertThat(reportItems.containsKey(id)).isFalse();
        }

        // thresholds come from the issue's own project, not another project's configuration
        JsonNode otherAging = tree(getJson(devToken, "/api/issues/" + otherProjectIssue + "/aging"));
        assertThat(otherAging.get("eligible").asBoolean()).isTrue();
        assertThat(otherAging.get("level").asText()).isEqualTo("HIGH");
        assertThat(otherAging.get("ageDays").asInt()).isEqualTo(6);
        assertThat(otherAging.get("config").get("warningDays").asInt()).isEqualTo(2);
        assertThat(otherAging.get("config").get("highDays").asInt()).isEqualTo(5);

        // membership visibility: outsiders get the same hiding 404 as normal issue reads
        assertThat(getJson(outsiderToken, "/api/issues/" + warning + "/aging")
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(get("/api/issues/" + warning + "/aging")).andReturn()
                .getResponse().getStatus()).isEqualTo(401);

        // inherited child-project membership can read aging; issue comes from the child project config
        Organization org = organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        Project child = new Project();
        child.setOrganization(org);
        child.setName("Aging Child " + UUID.randomUUID());
        child.setMethodology(Lookups.METHOD_SCRUM);
        child.setViewState(Lookups.VS_PUBLIC);
        child.setParent(projects.findById(pid).orElseThrow());
        child.setInheritParent(true);
        projects.save(child);
        Long childIssue = createIssue(devToken, child.getId(), "Aging child inherited membership", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50,
                "dueDate", today.minusDays(6).toString()));
        JsonNode childAging = tree(getJson(devToken, "/api/issues/" + childIssue + "/aging"));
        assertThat(childAging.get("eligible").asBoolean()).isTrue();
        assertThat(childAging.get("level").asText()).isEqualTo("NORMAL");

        // reopen exclusion follows the project's includeReopened setting
        assertThat(postJson(managerToken, "/api/issues/" + warning + "/status",
                Map.of("status", Lookups.RESOLVED, "resolution", Lookups.RES_FIXED))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(postJson(managerToken, "/api/issues/" + warning + "/status",
                Map.of("status", Lookups.ASSIGNED, "resolution", Lookups.RES_REOPENED))
                .getResponse().getStatus()).isEqualTo(200);
        cfg.put("includeReopened", false);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", cfg)
                .getResponse().getStatus()).isEqualTo(200);
        JsonNode reopenedAging = tree(getJson(viewerToken, "/api/issues/" + warning + "/aging"));
        assertThat(reopenedAging.get("eligible").asBoolean()).isFalse();
        JsonNode noReopenReport = tree(getJson(viewerToken, "/api/projects/" + pid + "/bug-aging/report?size=200"));
        for (JsonNode item : noReopenReport.get("items"))
            assertThat(item.get("issueId").asLong()).isNotEqualTo(warning);

        // reference-date fallback: missing lastStatusChange falls back to dateSubmitted
        Long fallback = createIssue(devToken, pid, "Aging fallback reference", Map.of(
                "issueType", Lookups.TYPE_BUG, "priority", 50));
        Issue fallbackRow = issues.findById(fallback).orElseThrow();
        Instant submitted = Instant.now().minusSeconds(40L * 86400);
        fallbackRow.setDateSubmitted(submitted);
        fallbackRow.setLastStatusChange(null);
        issues.save(fallbackRow);
        cfg.put("reference", "LAST_STATUS_CHANGE");
        cfg.put("includeReopened", true);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", cfg)
                .getResponse().getStatus()).isEqualTo(200);
        JsonNode fallbackAging = tree(getJson(viewerToken, "/api/issues/" + fallback + "/aging"));
        assertThat(fallbackAging.get("eligible").asBoolean()).isTrue();
        assertThat(fallbackAging.get("level").asText()).isEqualTo("CRITICAL");
        assertThat(fallbackAging.get("ageDays").asInt()).isGreaterThanOrEqualTo(39);
        Instant persistedReference = Instant.parse(fallbackAging.get("referenceDate").asText());
        assertThat(Math.abs(java.time.Duration.between(submitted, persistedReference).toMillis()))
                .isLessThanOrEqualTo(1);
    }

    // ================================================================ audit columns

    @Test
    void auditColumnsReflectRealEventsAndAreBackfilledOnlyFromHistory() throws Exception {
        Long pid = publicProject(Lookups.METHOD_BASIC);
        Long id = createIssue(devToken, pid, "Audited issue",
                Map.of("issueType", Lookups.TYPE_BUG, "handlerId", devId,
                        "dueDate", LocalDate.now(ZoneOffset.UTC).plusDays(3).toString()));

        JsonNode createdAudit = tree(getJson(devToken, "/api/issues/" + id + "/audit"));
        assertThat(createdAudit.get("issueId").asLong()).isEqualTo(id);
        assertThat(createdAudit.get("timestamps").get("created").isNull()).isFalse();
        assertThat(createdAudit.get("timestamps").get("assignedDate").isNull()).isFalse();
        assertThat(createdAudit.get("timestamps").get("lastStatusChange").isNull()).isFalse();
        assertThat(createdAudit.get("timestamps").get("dueDate").asText()).startsWith(LocalDate.now(ZoneOffset.UTC).plusDays(3).toString());
        assertThat(createdAudit.get("timestamps").has("resolvedDate")).isFalse();
        assertThat(createdAudit.get("timestamps").has("closedDate")).isFalse();
        assertThat(createdAudit.get("timestamps").has("reopenedDate")).isFalse();
        assertThat(createdAudit.get("timestamps").has("fixedDate")).isFalse();
        assertThat(createdAudit.get("users").get("createdBy").asText()).isEqualTo("p11-dev");
        assertThat(createdAudit.get("users").get("assignedBy").asText()).isEqualTo("p11-dev");
        assertThat(createdAudit.get("users").get("lastStatusChangeBy").asText()).isEqualTo("p11-dev");

        // no fabricated due timestamp when due date is absent
        Long noDue = createIssue(devToken, pid, "Without due date",
                Map.of("issueType", Lookups.TYPE_BUG));
        JsonNode noDueAudit = tree(getJson(devToken, "/api/issues/" + noDue + "/audit"));
        assertThat(noDueAudit.get("timestamps").has("dueDate")).isFalse();

        // comment records the real timestamp
        MvcResult note = postJson(devToken, "/api/issues/" + id + "/notes", Map.of("text", "Investigated"));
        assertThat(note.getResponse().getStatus()).isEqualTo(200);
        Issue afterNote = issues.findById(id).orElseThrow();
        assertThat(afterNote.getLastCommentDate()).isNotNull();
        assertThat(afterNote.getLastCommentDate()).isAfterOrEqualTo(afterNote.getDateSubmitted());

        // resolve with FIXED sets lastStatusChange/resolved/fixed and records the actor
        MvcResult resolved = postJson(managerToken, "/api/issues/" + id + "/status",
                Map.of("status", Lookups.RESOLVED, "resolution", Lookups.RES_FIXED));
        assertThat(resolved.getResponse().getStatus()).isEqualTo(200);
        JsonNode resolvedAudit = tree(getJson(devToken, "/api/issues/" + id + "/audit"));
        assertThat(resolvedAudit.get("timestamps").has("resolvedDate")).isTrue();
        assertThat(resolvedAudit.get("timestamps").has("fixedDate")).isTrue();
        assertThat(resolvedAudit.get("users").get("lastStatusChangeBy").asText()).isEqualTo("p11-mgr");
        assertThat(resolvedAudit.get("timestamps").has("closedDate")).isFalse();

        // reopen records reopenedDate; closedDate still absent until actually closed
        MvcResult reopened = postJson(managerToken, "/api/issues/" + id + "/status",
                Map.of("status", Lookups.ASSIGNED, "resolution", Lookups.RES_REOPENED));
        assertThat(reopened.getResponse().getStatus()).isEqualTo(200);
        JsonNode reopenAudit = tree(getJson(devToken, "/api/issues/" + id + "/audit"));
        assertThat(reopenAudit.get("timestamps").has("reopenedDate")).isTrue();
        assertThat(reopenAudit.get("timestamps").has("closedDate")).isFalse();

        // close records closedDate; compare stored audit timestamp with persisted issue value
        MvcResult closed = postJson(managerToken, "/api/issues/" + id + "/status",
                Map.of("status", Lookups.CLOSED, "resolution", Lookups.RES_FIXED));
        assertThat(closed.getResponse().getStatus()).isEqualTo(200);
        Issue persisted = issues.findById(id).orElseThrow();
        JsonNode closedAudit = tree(getJson(devToken, "/api/issues/" + id + "/audit"));
        assertThat(closedAudit.get("timestamps").has("closedDate")).isTrue();
        assertThat(Instant.parse(closedAudit.get("timestamps").get("closedDate").asText()))
                .isEqualTo(persisted.getClosedDate());

        // real-history backfill: strip audit columns, mark unbackfilled, then backfill from history
        Issue strip = issues.findById(id).orElseThrow();
        strip.setLastStatusChange(null); strip.setLastStatusChangeBy(null);
        strip.setResolvedDate(null); strip.setFixedDate(null); strip.setClosedDate(null);
        strip.setReopenedDate(null); strip.setLastCommentDate(null); strip.setAssignedDate(null);
        strip.setAssignedBy(null); strip.setLastUpdatedBy(null); strip.setAuditBackfilled(false);
        issues.save(strip);
        int processed = auditService.backfillBatch(50);
        assertThat(processed).isGreaterThanOrEqualTo(1);
        Issue restored = issues.findById(id).orElseThrow();
        assertThat(restored.isAuditBackfilled()).isTrue();
        assertThat(restored.getLastStatusChange()).isNotNull();
        assertThat(restored.getResolvedDate()).isNotNull();
        assertThat(restored.getClosedDate()).isNotNull();
        assertThat(restored.getLastCommentDate()).isNotNull();
        JsonNode restoredAudit = tree(getJson(devToken, "/api/issues/" + id + "/audit"));
        assertThat(restoredAudit.get("timestamps").has("resolvedDate")).isTrue();
        assertThat(restoredAudit.get("timestamps").has("closedDate")).isTrue();
    }

    // ================================================================ custom field rules

    @Test
    void customFieldRulesApplyPerIssueTypeAndExposeProjectConfiguration() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        String name = "Env-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> fieldForm = new LinkedHashMap<>();
        fieldForm.put("name", name); fieldForm.put("description", "Target environment");
        fieldForm.put("type", 0); fieldForm.put("accessLevelR", 10); fieldForm.put("accessLevelRw", 25);
        fieldForm.put("displayReport", true); fieldForm.put("displayUpdate", true); fieldForm.put("filterBy", true);
        fieldForm.put("projectIds", List.of(pid));
        MvcResult created = postJson(adminToken, "/api/custom-fields", fieldForm);
        assertThat(created.getResponse().getStatus()).isEqualTo(200);
        JsonNode field = tree(created);
        long fieldId = field.get("id").asLong();
        assertThat(field.get("description").asText()).isEqualTo("Target environment");
        assertThat(field.get("projectIds").toString()).contains(String.valueOf(pid));

        // rules: required for Bug, hidden for Task, optional default for Story
        List<Map<String, Object>> rules = List.of(
                Map.of("issueType", Lookups.TYPE_BUG, "required", true, "visible", true, "editable", true,
                        "editAccessLevel", Lookups.REPORTER, "sequence", 1),
                Map.of("issueType", Lookups.TYPE_TASK, "required", false, "visible", false, "editable", false,
                        "editAccessLevel", 0, "sequence", 2),
                Map.of("issueType", Lookups.TYPE_USER_STORY, "required", false, "visible", true, "editable", true,
                        "editAccessLevel", 0, "sequence", 0, "defaultValue", "staging"));
        assertThat(putJson(devToken, "/api/custom-fields/" + fieldId + "/rules", rules)
                .getResponse().getStatus()).isEqualTo(403);
        MvcResult savedRules = putJson(adminToken, "/api/custom-fields/" + fieldId + "/rules", rules);
        assertThat(savedRules.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(savedRules)).hasSize(3);
        JsonNode listed = tree(getJson(devToken, "/api/custom-fields/" + fieldId + "/rules"));
        assertThat(listed).hasSize(3);
        assertThat(listed.toString()).contains("\"required\":true", "\"visible\":false");
        assertThat(getJson(reporterToken, "/api/custom-fields/" + fieldId + "/rules").getResponse().getStatus())
                .isEqualTo(403);

        // report form fields differ by issue type
        JsonNode bugFields = tree(getJson(devToken, "/api/projects/" + pid + "/custom-fields?issueType=10"));
        assertThat(bugFields.toString()).contains(name, "\"required\":true");
        JsonNode taskFields = tree(getJson(devToken, "/api/projects/" + pid + "/custom-fields?issueType=20"));
        assertThat(taskFields.toString()).doesNotContain(name);
        JsonNode storyFields = tree(getJson(devToken, "/api/projects/" + pid + "/custom-fields?issueType=30"));
        assertThat(storyFields.toString()).contains(name, "\"value\":\"staging\"");
        // rules exist for other types but none for Epic (and no "all" fallback): the field must not appear
        JsonNode epicFields = tree(getJson(devToken, "/api/projects/" + pid + "/custom-fields?issueType=40"));
        assertThat(epicFields.toString()).doesNotContain(name);

        // required rule enforced on create and update; hidden rule not written
        MvcResult missing = postJson(devToken, "/api/issues", Map.of("projectId", pid, "summary", "No env",
                "description", "desc", "issueType", Lookups.TYPE_BUG));
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(missing.getResponse().getContentAsString()).contains("required");
        Long bug = createIssue(devToken, pid, "With env", Map.of("issueType", Lookups.TYPE_BUG,
                "customFields", Map.of(String.valueOf(fieldId), "prod")));
        JsonNode bugView = tree(getJson(devToken, "/api/issues/" + bug));
        assertThat(bugView.get("customFields").toString()).contains(name, "prod");

        Long task = createIssue(devToken, pid, "Task hidden field", Map.of("issueType", Lookups.TYPE_TASK,
                "customFields", Map.of(String.valueOf(fieldId), "ignored")));
        JsonNode taskView = tree(getJson(devToken, "/api/issues/" + task));
        assertThat(taskView.get("customFields").toString()).doesNotContain(name);

        Long story = createIssue(devToken, pid, "Story default field", Map.of("issueType", Lookups.TYPE_USER_STORY));
        JsonNode storyView = tree(getJson(devToken, "/api/issues/" + story));
        assertThat(storyView.get("customFields").toString()).contains(name, "staging");

        Long epic = createIssue(devToken, pid, "Epic without rule match", Map.of("issueType", Lookups.TYPE_EPIC));
        JsonNode epicView = tree(getJson(devToken, "/api/issues/" + epic));
        assertThat(epicView.get("customFields").toString()).doesNotContain(name);

        // project custom-field configuration is manager-only and includes definitions + rules
        assertThat(getJson(viewerToken, "/api/projects/" + pid + "/custom-field-config")
                .getResponse().getStatus()).isEqualTo(403);
        JsonNode cfg = tree(getJson(managerToken, "/api/projects/" + pid + "/custom-field-config"));
        assertThat(cfg.toString()).contains(name, "Target environment", "rules");
        assertThat(cfg.get(0).get("rules").toString()).contains("\"issueType\":10");

        // delete a rule by id
        long ruleId = listed.get(0).get("id").asLong();
        assertThat(mvc.perform(delete("/api/custom-fields/" + fieldId + "/rules/" + ruleId)
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        assertThat(tree(getJson(devToken, "/api/custom-fields/" + fieldId + "/rules"))).hasSize(2);

        // rule validation
        assertThat(putJson(adminToken, "/api/custom-fields/" + fieldId + "/rules",
                List.of(Map.of("issueType", 999))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(adminToken, "/api/custom-fields/" + fieldId + "/rules",
                List.of(Map.of("issueType", 10), Map.of("issueType", 10))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(adminToken, "/api/custom-fields/" + fieldId + "/rules",
                List.of(Map.of("issueType", 10, "editAccessLevel", 1))).getResponse().getStatus()).isEqualTo(400);
    }

    // ================================================================ saved + advanced filters

    @Test
    void savedFilterSharingAndAdvancedQueryEngine() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        Long other = publicProject(Lookups.METHOD_BASIC);

        // custom field for filter matching
        String cfName = "Tier-" + UUID.randomUUID().toString().substring(0, 8);
        MvcResult cfRes = postJson(adminToken, "/api/custom-fields", Map.of(
                "name", cfName, "type", 0, "accessLevelR", 10, "accessLevelRw", 25,
                "displayReport", true, "displayUpdate", true, "filterBy", true, "projectIds", List.of(pid)));
        assertThat(cfRes.getResponse().getStatus()).isEqualTo(200);
        long cfId = tree(cfRes).get("id").asLong();

        LocalDate dueOld = LocalDate.now(ZoneOffset.UTC).minusDays(20);
        Long bug1 = createIssue(devToken, pid, "Crash login", Map.of("issueType", Lookups.TYPE_BUG,
                "priority", 50, "severity", 70,
                "tags", List.of("urgent", "login"), "customFields", Map.of(String.valueOf(cfId), "prod"),
                "dueDate", dueOld.toString(), "handlerId", devId));
        Long bug2 = createIssue(devToken, pid, "Minor cosmetic", Map.of("issueType", Lookups.TYPE_BUG,
                "priority", 10, "severity", 30, "tags", List.of("cosmetic"),
                "customFields", Map.of(String.valueOf(cfId), "dev")));
        Long task = createIssue(devToken, pid, "Build pipeline", Map.of("issueType", Lookups.TYPE_TASK,
                "priority", 50, "tags", List.of("urgent")));
        Long otherIssue = createIssue(devToken, other, "Other project crash", Map.of("priority", 50));

        // basic criteria: tags/labels + custom field + project scoping
        Map<String, Object> criteria = new LinkedHashMap<>();
        criteria.put("projectId", pid);
        criteria.put("priority", 50);
        criteria.put("labels", List.of("urgent"));
        criteria.put("customFields", Map.of(cfName, "prod"));
        criteria.put("sortBy", "id"); criteria.put("dir", "asc");
        MvcResult exec = postJson(viewerToken, "/api/filters/execute", criteria);
        assertThat(exec.getResponse().getStatus()).as(exec.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode page = tree(exec);
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(bug1);

        // q search, issueTypes and status categories
        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("q", "cosmetic");
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(bug2);

        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("issueTypes", List.of(Lookups.TYPE_TASK));
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(task);

        // aging with DUE_DATE reference matches only the old due date
        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("ageMinDays", 10);
        criteria.put("ageReference", "DUE_DATE");
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(bug1);

        // assignee filter 0 => unassigned
        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("handlerId", 0);
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        assertThat(page.get("total").asLong()).isEqualTo(2);

        // visual query conditions (AND/OR) + customfield condition
        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("conditions", List.of(
                Map.of("field", "issueType", "operator", "=", "value", "10"),
                Map.of("field", "priority", "operator", "=", "value", "10", "join", "OR")));
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        // bug1 matches (type bug OR priority 10) ; bug2 matches priority; task matches type? task is 20 no, priority 50 no => 2
        assertThat(page.get("total").asLong()).isEqualTo(2);
        assertThat(page.get("items").toString()).contains("Crash login", "Minor cosmetic");

        criteria.clear();
        criteria.put("projectId", pid);
        criteria.put("conditions", List.of(
                Map.of("field", "customfield:" + cfName, "operator", "=", "value", "prod")));
        page = tree(postJson(viewerToken, "/api/filters/execute", criteria));
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(bug1);

        // invalid criteria are rejected with 400
        assertThat(postJson(viewerToken, "/api/filters/execute",
                Map.of("projectId", pid, "sortBy", "summary desc; drop table")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/filters/execute",
                Map.of("projectId", pid, "status", List.of(999))).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/filters/execute",
                Map.of("projectId", pid, "conditions", List.of(Map.of("field", "rawSql", "operator", "=", "value", "x"))))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/filters/execute",
                Map.of("projectId", pid, "customFields", Map.of("No Such Field", "x"))).getResponse().getStatus())
                .isEqualTo(400);

        // private saved filter: owner only
        Map<String, Object> saveForm = new LinkedHashMap<>();
        saveForm.put("name", "My urgent prod bugs");
        saveForm.put("projectId", pid);
        saveForm.put("isPublic", false);
        saveForm.put("criteria", Map.of("projectId", pid, "priority", 50, "labels", List.of("urgent")));
        MvcResult saved = postJson(devToken, "/api/filters", saveForm);
        assertThat(saved.getResponse().getStatus()).isEqualTo(200);
        JsonNode savedView = tree(saved);
        long privateId = savedView.get("id").asLong();
        assertThat(savedView.get("projectId").asLong()).isEqualTo(pid);
        assertThat(savedView.get("isPublic").asBoolean()).isFalse();
        assertThat(savedView.get("editable").asBoolean()).isTrue();
        JsonNode viewerList = tree(getJson(viewerToken, "/api/filters?projectId=" + pid));
        assertThat(viewerList.toString()).doesNotContain("My urgent prod bugs");

        // public project filter requires project and is visible to project viewers only
        saveForm.put("name", "Shared urgent filter");
        saveForm.put("isPublic", true);
        saveForm.put("criteria", Map.of("priority", 50)); // project comes from filter projectId
        MvcResult shared = postJson(devToken, "/api/filters", saveForm);
        assertThat(shared.getResponse().getStatus()).isEqualTo(200);
        JsonNode sharedView = tree(shared);
        long publicId = sharedView.get("id").asLong();
        assertThat(sharedView.get("projectId").asLong()).isEqualTo(pid);
        assertThat(sharedView.get("isPublic").asBoolean()).isTrue();
        // criteria may omit projectId; the saved filter project scopes it
        assertThat(sharedView.get("criteria").get("projectId").isNull()).isTrue();

        JsonNode viewerShared = tree(getJson(viewerToken, "/api/filters?projectId=" + pid));
        assertThat(viewerShared.toString()).contains("Shared urgent filter");
        JsonNode sharedEntry = null;
        for (JsonNode f : viewerShared) if (f.get("id").asLong() == publicId) sharedEntry = f;
        assertThat(sharedEntry).isNotNull();
        assertThat(sharedEntry.get("editable").asBoolean()).isFalse();
        assertThat(sharedEntry.get("shared").asBoolean()).isTrue();
        assertThat(sharedEntry.get("projectName").isNull()).isFalse();

        // not listed for another project; private project filter not visible to outsider
        JsonNode otherList = tree(getJson(viewerToken, "/api/filters?projectId=" + other));
        assertThat(otherList.toString()).doesNotContain("Shared urgent filter");
        // non-owner cannot update/delete shared filter
        assertThat(putJson(viewerToken, "/api/filters/" + publicId,
                Map.of("name", "Hijack", "projectId", pid, "isPublic", true, "criteria", Map.of()))
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(mvc.perform(delete("/api/filters/" + publicId)
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getStatus())
                .isEqualTo(404);

        // public flag without a project is forced false (legacy unscoped behavior)
        Map<String, Object> noProject = new LinkedHashMap<>();
        noProject.put("name", "Unscoped"); noProject.put("isPublic", true);
        noProject.put("criteria", Map.of("q", "crash"));
        MvcResult unscoped = postJson(devToken, "/api/filters", noProject);
        assertThat(unscoped.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(unscoped).get("isPublic").asBoolean()).isFalse();
        assertThat(tree(unscoped).get("projectId").isNull()).isTrue();

        // project config can disable public sharing
        Map<String, Object> filterCfg = new LinkedHashMap<>();
        filterCfg.put("maxSavedFiltersPerUser", 100); filterCfg.put("allowPublicSharing", false);
        filterCfg.put("defaultResultColumns", List.of("id", "summary"));
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/config/filter", filterCfg)
                .getResponse().getStatus()).isEqualTo(200);
        saveForm.put("name", "Disabled public");
        assertThat(postJson(devToken, "/api/filters", saveForm).getResponse().getStatus()).isEqualTo(400);

        // private project: outsider cannot list or execute its shared filter
        Long privatePid = createProject("P11 Private", Lookups.METHOD_BASIC, Lookups.VS_PRIVATE);
        assertThat(mvc.perform(put("/api/projects/" + privatePid + "/members")
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", devId, "accessLevel", Lookups.DEVELOPER))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(postJson(devToken, "/api/filters", Map.of("name", "Private shared", "projectId", privatePid,
                "isPublic", true, "criteria", Map.of("projectId", privatePid))).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(tree(getJson(viewerToken, "/api/filters?projectId=" + privatePid)).toString())
                .doesNotContain("Private shared");
        assertThat(postJson(viewerToken, "/api/filters/execute", Map.of("projectId", privatePid))
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(otherIssue).isNotNull();
    }

    @Test
    void importExecutionRejectsWorkbookChangedAfterPreview() throws Exception {
        Long pid = publicProject(Lookups.METHOD_BASIC);
        MvcResult template = getJson(managerToken, "/api/projects/" + pid + "/import/template?sample=true");
        assertThat(template.getResponse().getStatus()).isEqualTo(200);
        byte[] previewed = template.getResponse().getContentAsByteArray();
        MockMultipartFile previewFile = new MockMultipartFile("file", "sample.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", previewed);
        MvcResult preview = mvc.perform(multipart("/api/projects/" + pid + "/import/preview")
                .file(previewFile).param("mode", "CREATE_OR_UPDATE")
                .header("Authorization", "Bearer " + managerToken)).andReturn();
        assertThat(preview.getResponse().getStatus()).isEqualTo(200);
        long jobId = json.readTree(preview.getResponse().getContentAsString()).path("job").path("id").asLong();
        assertThat(jobId).isPositive();

        byte[] changed = Arrays.copyOf(previewed, previewed.length + 1);
        changed[changed.length - 1] = 0;
        MockMultipartFile changedFile = new MockMultipartFile("file", "sample.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", changed);
        MvcResult execute = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(changedFile).param("mode", "CREATE_OR_UPDATE").param("jobId", String.valueOf(jobId))
                .header("Authorization", "Bearer " + managerToken)).andReturn();
        assertThat(execute.getResponse().getStatus()).isEqualTo(409);
        assertThat(execute.getResponse().getContentAsString()).contains("differs from the validated preview");
    }
}
