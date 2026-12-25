package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
import com.mantis.repo.UserRepository;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Phase 10: Agile reports must be historical (closed sprints keep their old status, points and
 * scope), project-scoped, and available to viewers. This test also proves that a change made
 * after a sprint closes - and even deleting the issue - does not alter the closed sprint report.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AgileReportIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:reports-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "PREMIUM");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectRepository projects;
    @Autowired ProjectUserRepository projectUsers;
    @Autowired com.mantis.repo.OrganizationMemberRepository organizationMembers;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    String adminToken;
    String devToken;
    String viewerToken;
    Long devId;
    Long viewerId;

    @BeforeAll
    void setUp() throws Exception {
        User dev = user("report-dev", Lookups.DEVELOPER);
        devId = dev.getId();
        viewerId = user("report-viewer", Lookups.VIEWER).getId();

        adminToken = login("administrator", "root");
        devToken = login("report-dev", "secret1");
        viewerToken = login("report-viewer", "secret1");
    }

    private User user(String name, int level) {
        return users.findByUsername(name).orElseGet(() -> {
            User u = new User();
            u.setUsername(name); u.setRealname(name); u.setEmail(name + "@example.com");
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

    private Long createProject(String name, int methodology, Integer viewState) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("methodology", methodology);
        if (viewState != null) body.put("viewState", viewState);
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Long projectId = json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
        if (viewState == null || viewState != Lookups.VS_PRIVATE) {
            Project project = projects.findById(projectId).orElseThrow();
            com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                    users.findById(devId).orElseThrow(), Lookups.DEVELOPER);
            com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                    users.findById(viewerId).orElseThrow(), Lookups.VIEWER);
        }
        return projectId;
    }

    private Long createEpic(Long projectId, String summary) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("summary", summary);
        m.put("description", "epic");
        MvcResult r = mvc.perform(post("/api/agile/epics").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private Long createStory(Long projectId, String summary, int points, Integer priority,
                             Long epicId, Long handlerId, String targetVersion) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("summary", summary);
        m.put("description", "story " + summary);
        m.put("issueType", Lookups.TYPE_USER_STORY);
        m.put("storyPoints", points);
        if (priority != null) m.put("priority", priority);
        if (epicId != null) m.put("epicId", epicId);
        if (handlerId != null) m.put("handlerId", handlerId);
        if (targetVersion != null) m.put("targetVersion", targetVersion);
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private Long createSprint(Long projectId, String token, String name, String start, String end) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("goal", "Goal for " + name);
        if (start != null) m.put("startDate", start);
        if (end != null) m.put("endDate", end);
        MvcResult r = mvc.perform(post("/api/projects/" + projectId + "/sprints")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private void addIssues(Long sprintId, String token, List<Long> ids) throws Exception {
        MvcResult r = mvc.perform(post("/api/sprints/" + sprintId + "/issues")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", ids)))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
    }

    private void startSprint(Long sprintId, String token) throws Exception {
        assertThat(mvc.perform(post("/api/sprints/" + sprintId + "/start")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    private void completeSprint(Long sprintId, String token) throws Exception {
        MvcResult r = mvc.perform(post("/api/sprints/" + sprintId + "/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"unfinishedAction\":\"BACKLOG\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
    }

    private JsonNode getJson(String path, String token) throws Exception {
        MvcResult r = mvc.perform(get(path).header("Authorization", "Bearer " + token)).andReturn();
        assertThat(r.getResponse().getStatus()).as(path).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    @Test
    void sprintsKeepTheirHistoricalScopeAndStatusAfterCompletionAndDeletion() throws Exception {
        Long pid = createProject("Reports " + UUID.randomUUID(), Lookups.METHOD_SCRUM, null);
        Long epic = createEpic(pid, "Payments Epic");
        Long story1 = createStory(pid, "Card Checkout", 8, 40, epic, devId, "v1");
        Long story2 = createStory(pid, "Refund Flow", 5, 30, epic, null, "v1");
        Long other = createStory(pid, "Untouched Story", 3, 20, null, null, null);

        LocalDate today = LocalDate.now();
        Long sprint = createSprint(pid, devToken, "Sprint A",
                today.minusDays(7).toString(), today.plusDays(7).toString());
        addIssues(sprint, devToken, List.of(story1, story2));
        startSprint(sprint, devToken);

        // Resolve story1 inside the sprint.
        assertThat(mvc.perform(post("/api/issues/" + story1 + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80,\"resolution\":20}")).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        // Create a version and check release progress while the sprint is still fresh.
        assertThat(mvc.perform(post("/api/projects/" + pid + "/versions")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":\"v1\"}")).andReturn().getResponse().getStatus()).isEqualTo(200);

        completeSprint(sprint, devToken);

        // ---- sprint report reflects the pre-completion scope (2 committed, 1 done, 1 unfinished)
        JsonNode report = getJson("/api/projects/" + pid + "/reports/sprints/" + sprint, viewerToken);
        assertThat(report.get("committedItems").asInt()).isEqualTo(2);
        assertThat(report.get("committedStoryPoints").asInt()).isEqualTo(13);
        assertThat(report.get("completedItems").asInt()).isEqualTo(1);
        assertThat(report.get("completedStoryPoints").asInt()).isEqualTo(8);
        assertThat(report.get("notCompletedItems").asInt()).isEqualTo(1);
        assertThat(report.get("notCompletedStoryPoints").asInt()).isEqualTo(5);
        assertThat(report.get("historicalOnly").asBoolean()).isFalse();
        assertThat(report.get("completedIssues").get(0).get("issueId").asLong()).isEqualTo(story1);
        assertThat(report.get("notCompletedIssues").get(0).get("issueId").asLong()).isEqualTo(story2);

        // ---- burndown: last point is the sprint boundary, not today's issue table
        JsonNode burndown = getJson("/api/projects/" + pid + "/reports/burndown?sprintId=" + sprint, viewerToken);
        assertThat(burndown.get("sprintId").asLong()).isEqualTo(sprint);
        assertThat(burndown.get("totalItems").asInt()).isEqualTo(2);
        assertThat(burndown.get("totalStoryPoints").asInt()).isEqualTo(13);
        JsonNode lastPoint = burndown.get("points").get(burndown.get("points").size() - 1);
        assertThat(lastPoint.get("remainingItems").asInt()).isEqualTo(1);
        assertThat(lastPoint.get("remainingStoryPoints").asInt()).isEqualTo(5);
        assertThat(lastPoint.get("completedStoryPoints").asInt()).isEqualTo(8);

        // ---- velocity for the completed sprint
        JsonNode velocity = getJson("/api/projects/" + pid + "/reports/velocity?count=5", viewerToken);
        assertThat(velocity.get("sprintCount").asInt()).isEqualTo(1);
        assertThat(velocity.get("sprints").get(0).get("committedStoryPoints").asInt()).isEqualTo(13);
        assertThat(velocity.get("sprints").get(0).get("completedStoryPoints").asInt()).isEqualTo(8);

        // ---- report-owned sprint list (used by the selectors) is project scoped
        JsonNode reportSprints = getJson("/api/projects/" + pid + "/reports/sprints", viewerToken);
        assertThat(reportSprints).hasSize(1);
        assertThat(reportSprints.get(0).get("id").asLong()).isEqualTo(sprint);

        // ---- epic progress
        JsonNode epics = getJson("/api/projects/" + pid + "/reports/epics", viewerToken);
        JsonNode epicNode = null;
        for (JsonNode n : epics) if (n.get("epicId").asLong() == epic) epicNode = n;
        assertThat(epicNode).isNotNull();
        assertThat(epicNode.get("totalIssues").asInt()).isEqualTo(2);
        assertThat(epicNode.get("completedIssues").asInt()).isEqualTo(1);
        assertThat(epicNode.get("totalStoryPoints").asInt()).isEqualTo(13);
        assertThat(epicNode.get("completedStoryPoints").asInt()).isEqualTo(8);

        // ---- release progress
        JsonNode releases = getJson("/api/projects/" + pid + "/reports/releases", viewerToken);
        assertThat(releases).hasSize(1);
        assertThat(releases.get(0).get("version").asText()).isEqualTo("v1");
        assertThat(releases.get(0).get("totalIssues").asInt()).isEqualTo(2);
        assertThat(releases.get(0).get("completedIssues").asInt()).isEqualTo(1);
        assertThat(releases.get(0).get("completedStoryPoints").asInt()).isEqualTo(8);

        // ---- developer workload
        JsonNode workload = getJson("/api/projects/" + pid + "/reports/workload", viewerToken);
        JsonNode devRow = null;
        for (JsonNode n : workload.get("rows")) if (n.get("userId").asLong() == devId) devRow = n;
        assertThat(devRow).isNotNull();
        assertThat(devRow.get("assignedItems").asInt()).isEqualTo(1);
        assertThat(devRow.get("doneItems").asInt()).isEqualTo(1);
        assertThat(devRow.get("storyPoints").asInt()).isEqualTo(8);

        // ---- comparison
        JsonNode comparison = getJson("/api/projects/" + pid + "/reports/sprint-comparison", viewerToken);
        assertThat(comparison.get("sprints")).hasSize(1);
        assertThat(comparison.get("sprints").get(0).get("committedStoryPoints").asInt()).isEqualTo(13);
        assertThat(comparison.get("sprints").get(0).get("notCompletedItems").asInt()).isEqualTo(1);

        // ---- history has real ledger events (created + sprint + completion)
        JsonNode history = getJson("/api/projects/" + pid + "/reports/history", viewerToken);
        assertThat(history.get("eventCount").asInt()).isGreaterThan(0);
        assertThat(history.get("historicalOnly").asBoolean()).isFalse();

        // ---- status category mapping is configurable/data driven
        JsonNode categories = getJson("/api/projects/" + pid + "/reports/status-categories", viewerToken);
        boolean resolvedIsDone = false;
        for (JsonNode n : categories) {
            if (n.get("status").asInt() == Lookups.RESOLVED) {
                resolvedIsDone = "DONE".equals(n.get("category").asText());
            }
        }
        assertThat(resolvedIsDone).isTrue();

        // ---- mutate story2 long after the sprint closed: closed reports must not change
        assertThat(mvc.perform(put("/api/issues/" + story2)
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"storyPoints\":100}")).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(post("/api/issues/" + story2 + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80,\"resolution\":20}")).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        JsonNode reportAfter = getJson("/api/projects/" + pid + "/reports/sprints/" + sprint, viewerToken);
        assertThat(reportAfter.get("completedStoryPoints").asInt()).isEqualTo(8);
        assertThat(reportAfter.get("notCompletedItems").asInt()).isEqualTo(1);
        assertThat(reportAfter.get("notCompletedStoryPoints").asInt()).isEqualTo(5);

        JsonNode burndownAfter = getJson("/api/projects/" + pid + "/reports/burndown?sprintId=" + sprint, viewerToken);
        JsonNode lastAfter = burndownAfter.get("points").get(burndownAfter.get("points").size() - 1);
        assertThat(lastAfter.get("remainingStoryPoints").asInt()).isEqualTo(5);

        // ---- deleting the issue must not erase the closed sprint evidence either
        assertThat(mvc.perform(delete("/api/issues/" + story2)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        JsonNode reportAfterDelete = getJson("/api/projects/" + pid + "/reports/sprints/" + sprint, viewerToken);
        assertThat(reportAfterDelete.get("notCompletedItems").asInt()).isEqualTo(1);
        assertThat(reportAfterDelete.get("notCompletedStoryPoints").asInt()).isEqualTo(5);
        JsonNode burndownAfterDelete = getJson("/api/projects/" + pid + "/reports/burndown?sprintId=" + sprint, viewerToken);
        JsonNode lastAfterDelete = burndownAfterDelete.get("points")
                .get(burndownAfterDelete.get("points").size() - 1);
        assertThat(lastAfterDelete.get("remainingItems").asInt()).isEqualTo(1);

        // untouched story is still backlog and never entered the sprint
        assertThat(getJson("/api/projects/" + pid + "/reports/sprints/" + sprint, viewerToken)
                .get("committedItems").asInt()).isEqualTo(2);
        assertThat(other).isPositive();
    }

    @Test
    void reportsAreProjectScopedAndViewersCanReadThem() throws Exception {
        Long publicProject = createProject("Reports Public " + UUID.randomUUID(), Lookups.METHOD_SCRUM, null);
        Long otherProject = createProject("Reports Other " + UUID.randomUUID(), Lookups.METHOD_SCRUM, null);
        Long privateProject = createProject("Reports Private " + UUID.randomUUID(), Lookups.METHOD_SCRUM, Lookups.VS_PRIVATE);

        Long publicSprint = createSprint(publicProject, devToken, "Public Sprint",
                LocalDate.now().minusDays(2).toString(), LocalDate.now().plusDays(5).toString());
        Long otherSprint = createSprint(otherProject, adminToken, "Other Sprint",
                LocalDate.now().minusDays(2).toString(), LocalDate.now().plusDays(5).toString());
        Long privateSprint = createSprint(privateProject, adminToken, "Private Sprint",
                LocalDate.now().minusDays(2).toString(), LocalDate.now().plusDays(5).toString());

        // Viewer can read reports of a public project.
        assertThat(getJson("/api/projects/" + publicProject + "/reports/overview", viewerToken)).isNotNull();
        assertThat(getJson("/api/projects/" + publicProject + "/reports/burndown?sprintId=" + publicSprint, viewerToken))
                .isNotNull();

        // The report-owned sprint list only contains sprints of the requested project.
        JsonNode publicSprints = getJson("/api/projects/" + publicProject + "/reports/sprints", viewerToken);
        assertThat(publicSprints).hasSize(1);
        assertThat(publicSprints.get(0).get("id").asLong()).isEqualTo(publicSprint);

        // A sprint id from another project is never accepted under this project.
        MvcResult cross = mvc.perform(get("/api/projects/" + publicProject + "/reports/sprints/" + otherSprint)
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(cross.getResponse().getStatus()).isEqualTo(404);

        MvcResult crossComparison = mvc.perform(get("/api/projects/" + publicProject + "/reports/sprint-comparison?sprintIds=" + otherSprint)
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(crossComparison.getResponse().getStatus()).isEqualTo(404);

        // Private project: a global developer who is not a member gets 404 (not 403, no id probing).
        MvcResult privateAsDev = mvc.perform(get("/api/projects/" + privateProject + "/reports/sprints/" + privateSprint)
                .header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(privateAsDev.getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson("/api/projects/" + privateProject + "/reports/burndown?sprintId=" + privateSprint, adminToken))
                .isNotNull();

        // Invalid range is rejected instead of silently clamping.
        MvcResult badRange = mvc.perform(get("/api/projects/" + publicProject + "/reports/workload?from=2026-12-31&to=2026-01-01")
                .header("Authorization", "Bearer " + viewerToken)).andReturn();
        assertThat(badRange.getResponse().getStatus()).isEqualTo(400);
    }
}
