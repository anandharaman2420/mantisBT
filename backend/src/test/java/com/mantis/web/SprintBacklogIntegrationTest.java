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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Phase 8: Product Backlog, Sprint CRUD, lifecycle, planning, permissions, and history. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SprintBacklogIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:sprint-" + UUID.randomUUID()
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
    String reporterToken;
    String viewerToken;
    Long devId;

    Long scrumProjectId;
    Long otherScrumProjectId;
    Long basicProjectId;
    Long kanbanProjectId;

    @BeforeAll
    void setUp() throws Exception {
        User dev = user("sprint-dev", Lookups.DEVELOPER);
        devId = dev.getId();
        user("sprint-rep", Lookups.REPORTER);
        user("sprint-viewer", Lookups.VIEWER);

        adminToken = login("administrator", "root");
        devToken = login("sprint-dev", "secret1");
        reporterToken = login("sprint-rep", "secret1");
        viewerToken = login("sprint-viewer", "secret1");

        scrumProjectId = createProject("Scrum Alpha " + UUID.randomUUID(), Lookups.METHOD_SCRUM);
        otherScrumProjectId = createProject("Scrum Beta " + UUID.randomUUID(), Lookups.METHOD_SCRUM);
        basicProjectId = createProject("Basic Project " + UUID.randomUUID(), Lookups.METHOD_BASIC);
        kanbanProjectId = createProject("Kanban Project " + UUID.randomUUID(), Lookups.METHOD_KANBAN);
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

    private Long createProject(String name, int methodology) throws Exception {
        Map<String, Object> body = Map.of("name", name, "methodology", methodology);
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Long projectId = json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
        Project project = projects.findById(projectId).orElseThrow();
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("sprint-dev").orElseThrow(), Lookups.DEVELOPER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("sprint-rep").orElseThrow(), Lookups.REPORTER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("sprint-viewer").orElseThrow(), Lookups.VIEWER);
        return projectId;
    }

    private Long createAgileItem(String kind, Long projectId, String summary, Integer points,
                                 Integer priority, Long parentId, Long epicId, Long handlerId) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("summary", summary);
        m.put("description", "desc " + summary);
        if (points != null) m.put("storyPoints", points);
        if (priority != null) m.put("priority", priority);
        if (parentId != null) m.put("parentIssueId", parentId);
        if (epicId != null) m.put("epicId", epicId);
        if (handlerId != null) m.put("handlerId", handlerId);
        MvcResult r = mvc.perform(post("/api/agile/" + kind).header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private Long createBug(Long projectId, String summary, Integer priority) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("summary", summary);
        m.put("description", "bug " + summary);
        if (priority != null) m.put("priority", priority);
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private JsonNode createSprint(Long projectId, String name, String start, String end) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("goal", "Goal for " + name);
        if (start != null) m.put("startDate", start);
        if (end != null) m.put("endDate", end);
        MvcResult r = mvc.perform(post("/api/projects/" + projectId + "/sprints")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    @Test
    void basicAndKanbanProjectsAreRejected() throws Exception {
        assertThat(mvc.perform(get("/api/projects/" + basicProjectId + "/backlog")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get("/api/projects/" + kanbanProjectId + "/backlog")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get("/api/projects/" + basicProjectId + "/sprints")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(post("/api/projects/" + kanbanProjectId + "/sprints")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Blocked\"}"))
                .andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void backlogFilteringSortingAndReordering() throws Exception {
        Long pid = createProject("Scrum Backlog " + UUID.randomUUID(), Lookups.METHOD_SCRUM);
        Long epicId = createAgileItem("epics", pid, "Auth Epic", 13, 40, null, null, null);
        Long storyId = createAgileItem("stories", pid, "Login Story", 5, 50, epicId, epicId, devId);
        Long taskId = createAgileItem("tasks", pid, "JWT Task", 3, 30, storyId, epicId, null);
        Long bugId = createBug(pid, "Token Expiry Bug", 60);

        // Viewer can read backlog
        MvcResult allRes = mvc.perform(get("/api/projects/" + pid + "/backlog")
                .header("Authorization", "Bearer " + viewerToken)).andReturn();
        assertThat(allRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode all = json.readTree(allRes.getResponse().getContentAsString());
        assertThat(all).hasSize(4);

        // Filter by epic
        JsonNode byEpic = json.readTree(mvc.perform(get("/api/projects/" + pid + "/backlog?epicId=" + epicId)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(byEpic).hasSize(3); // epic + story + task

        // Filter by search & type
        JsonNode bySearch = json.readTree(mvc.perform(get("/api/projects/" + pid + "/backlog?q=JWT&issueType=" + Lookups.TYPE_TASK)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(bySearch).hasSize(1);
        assertThat(bySearch.get(0).get("id").asLong()).isEqualTo(taskId);

        // Sort by storyPoints desc
        JsonNode byPts = json.readTree(mvc.perform(get("/api/projects/" + pid + "/backlog?sortBy=storyPoints&dir=desc")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(byPts.get(0).get("id").asLong()).isEqualTo(epicId); // 13 pts

        // Reorder: reporter is forbidden (403)
        assertThat(mvc.perform(put("/api/projects/" + pid + "/backlog/reorder")
                .header("Authorization", "Bearer " + reporterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", List.of(bugId, taskId, storyId, epicId)))))
                .andReturn().getResponse().getStatus()).isEqualTo(403);

        // Developer can reorder
        MvcResult reordered = mvc.perform(put("/api/projects/" + pid + "/backlog/reorder")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", List.of(bugId, taskId, storyId, epicId)))))
                .andReturn();
        assertThat(reordered.getResponse().getStatus()).isEqualTo(200);
        JsonNode rankList = json.readTree(mvc.perform(get("/api/projects/" + pid + "/backlog?sortBy=rank")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(rankList.get(0).get("id").asLong()).isEqualTo(bugId);
        assertThat(rankList.get(1).get("id").asLong()).isEqualTo(taskId);
    }

    @Test
    void sprintCrudValidationAndOneActiveSprintRule() throws Exception {
        Long pid = createProject("Scrum Lifecycle " + UUID.randomUUID(), Lookups.METHOD_SCRUM);

        // Invalid date range rejected
        assertThat(mvc.perform(post("/api/projects/" + pid + "/sprints")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bad Dates\",\"startDate\":\"2026-05-10\",\"endDate\":\"2026-05-05\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);

        // Reporter cannot create sprint
        assertThat(mvc.perform(post("/api/projects/" + pid + "/sprints")
                .header("Authorization", "Bearer " + reporterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Blocked\",\"startDate\":\"2026-05-01\",\"endDate\":\"2026-05-14\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);

        // Create sprint without dates -> cannot start until dates set
        JsonNode noDates = createSprint(pid, "Sprint No Dates", null, null);
        long noDatesId = noDates.get("id").asLong();
        assertThat(mvc.perform(post("/api/sprints/" + noDatesId + "/start")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(400);

        // Update sprint with valid dates
        MvcResult upd = mvc.perform(put("/api/sprints/" + noDatesId)
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Sprint 1\",\"goal\":\"Ship MVP\",\"startDate\":\"2026-06-01\",\"endDate\":\"2026-06-15\"}"))
                .andReturn();
        assertThat(upd.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(upd.getResponse().getContentAsString()).get("name").asText()).isEqualTo("Sprint 1");

        // Start Sprint 1
        MvcResult started = mvc.perform(post("/api/sprints/" + noDatesId + "/start")
                .header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(started.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(started.getResponse().getContentAsString()).get("status").asText()).isEqualTo("ACTIVE");

        // Active sprint cannot be deleted
        assertThat(mvc.perform(delete("/api/sprints/" + noDatesId)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(409);

        // Second sprint cannot be started while Sprint 1 is active
        JsonNode sprint2 = createSprint(pid, "Sprint 2", "2026-06-16", "2026-06-30");
        long s2Id = sprint2.get("id").asLong();
        assertThat(mvc.perform(post("/api/sprints/" + s2Id + "/start")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(409);

        // Future Sprint 2 can be deleted
        assertThat(mvc.perform(delete("/api/sprints/" + s2Id)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(204);
    }

    @Test
    void sprintPlanningMembershipCrossProjectAndCompletionWorkflow() throws Exception {
        Long epicId = createAgileItem("epics", scrumProjectId, "Payments Epic", 21, 30, null, null, null);
        Long story1 = createAgileItem("stories", scrumProjectId, "Card Checkout", 8, 40, epicId, epicId, devId);
        Long story2 = createAgileItem("stories", scrumProjectId, "Refund Flow", 5, 30, epicId, epicId, null);
        Long otherIssue = createAgileItem("stories", otherScrumProjectId, "Other Project Story", 3, 30, null, null, null);

        JsonNode s1 = createSprint(scrumProjectId, "Sprint Alpha", "2026-07-01", "2026-07-14");
        JsonNode s2 = createSprint(scrumProjectId, "Sprint Beta", "2026-07-15", "2026-07-28");
        long s1Id = s1.get("id").asLong();
        long s2Id = s2.get("id").asLong();

        // Epic cannot be added to sprint
        assertThat(mvc.perform(post("/api/sprints/" + s1Id + "/issues")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", List.of(epicId)))))
                .andReturn().getResponse().getStatus()).isEqualTo(400);

        // Cross-project issue rejected
        assertThat(mvc.perform(post("/api/sprints/" + s1Id + "/issues")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", List.of(otherIssue)))))
                .andReturn().getResponse().getStatus()).isEqualTo(400);

        // Add story1 & story2 to Sprint Alpha
        MvcResult addRes = mvc.perform(post("/api/sprints/" + s1Id + "/issues")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueIds", List.of(story1, story2)))))
                .andReturn();
        assertThat(addRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode dash = json.readTree(addRes.getResponse().getContentAsString());
        assertThat(dash.get("totalItems").asInt()).isEqualTo(2);
        assertThat(dash.get("totalStoryPoints").asInt()).isEqualTo(13);
        assertThat(dash.get("unassignedItems").asInt()).isEqualTo(1);

        // Duplicate membership in same sprint prevented
        assertThat(mvc.perform(post("/api/sprints/" + s1Id + "/issues")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueId", story1))))
                .andReturn().getResponse().getStatus()).isEqualTo(409);

        // Start Sprint Alpha
        assertThat(mvc.perform(post("/api/sprints/" + s1Id + "/start")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        // Resolve story1
        mvc.perform(post("/api/issues/" + story1 + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80,\"resolution\":20}"))
                .andReturn();

        // Complete Sprint Alpha and move unfinished story2 to Sprint Beta
        MvcResult comp = mvc.perform(post("/api/sprints/" + s1Id + "/complete")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("unfinishedAction", "SPRINT", "targetSprintId", s2Id))))
                .andReturn();
        assertThat(comp.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(comp.getResponse().getContentAsString()).get("status").asText()).isEqualTo("COMPLETED");

        // Completed sprint cannot be started again or edited
        assertThat(mvc.perform(post("/api/sprints/" + s1Id + "/start")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(409);
        assertThat(mvc.perform(put("/api/sprints/" + s1Id)
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Renamed\"}"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);

        // Sprint Alpha preserves completed story1 and history
        JsonNode s1Dash = json.readTree(mvc.perform(get("/api/sprints/" + s1Id)
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(s1Dash.get("completedItems").asInt()).isEqualTo(1);
        assertThat(s1Dash.get("history").size()).isGreaterThanOrEqualTo(4);

        // Sprint Beta now has unfinished story2
        JsonNode s2Dash = json.readTree(mvc.perform(get("/api/sprints/" + s2Id)
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(s2Dash.get("totalItems").asInt()).isEqualTo(1);
        assertThat(s2Dash.get("items").get(0).get("id").asLong()).isEqualTo(story2);

        // Issue history for story2 records sprint changes
        JsonNode story2Hist = json.readTree(mvc.perform(get("/api/issues/" + story2 + "/history")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(story2Hist.toString()).contains("Sprint Alpha");
        assertThat(story2Hist.toString()).contains("Sprint Beta");

        // Remove story2 from Sprint Beta back to backlog
        assertThat(mvc.perform(delete("/api/sprints/" + s2Id + "/issues/" + story2)
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getStatus())
                .isEqualTo(204);
    }
}
