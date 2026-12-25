package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
import com.mantis.repo.OrganizationRepository;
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

/** Phase 9: Scrum Board, Kanban Board, WIP limits, workflow transitions, permissions and history. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BoardIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:board-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "PREMIUM");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectRepository projects;
    @Autowired ProjectUserRepository projectUsers;
    @Autowired com.mantis.repo.OrganizationMemberRepository organizationMembers;
    @Autowired OrganizationRepository organizations;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    String adminToken;
    String managerToken;
    String devToken;
    String reporterToken;
    String viewerToken;
    String outsiderToken;
    Long devId;

    Long basicProjectId;
    Long scrumProjectId;
    Long kanbanProjectId;
    Long privateKanbanProjectId;

    @BeforeAll
    void setUp() throws Exception {
        User dev = user("board-dev", Lookups.DEVELOPER);
        devId = dev.getId();
        user("board-mgr", Lookups.MANAGER);
        user("board-rep", Lookups.REPORTER);
        user("board-viewer", Lookups.VIEWER);
        user("board-outsider", Lookups.VIEWER);

        adminToken = login("administrator", "root");
        managerToken = login("board-mgr", "secret1");
        devToken = login("board-dev", "secret1");
        reporterToken = login("board-rep", "secret1");
        viewerToken = login("board-viewer", "secret1");
        outsiderToken = login("board-outsider", "secret1");

        basicProjectId = createProject("Board Basic " + UUID.randomUUID(), Lookups.METHOD_BASIC, Lookups.VS_PUBLIC);
        scrumProjectId = createProject("Board Scrum " + UUID.randomUUID(), Lookups.METHOD_SCRUM, Lookups.VS_PUBLIC);
        kanbanProjectId = createProject("Board Kanban " + UUID.randomUUID(), Lookups.METHOD_KANBAN, Lookups.VS_PUBLIC);
        privateKanbanProjectId = createProject("Board Private Kanban " + UUID.randomUUID(), Lookups.METHOD_KANBAN, Lookups.VS_PRIVATE);
    }

    private User user(String name, int level) {
        return users.findByUsername(name).orElseGet(() -> {
            User u = new User();
            u.setUsername(name); u.setRealname(name); u.setEmail(name + "@example.com");
            u.setPassword(encoder.encode("secret1")); u.setAccessLevel(level);
            User saved = users.save(u);
            com.mantis.test.ProjectAccessTestSupport.member(organizationMembers,
                    organizations.findBySlug(com.mantis.service.OrganizationService.DEFAULT_SLUG).orElseThrow(), saved);
            return saved;
        });
    }

    private String login(String username, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private Long createProject(String name, int methodology, int viewState) throws Exception {
        Map<String, Object> body = Map.of("name", name, "methodology", methodology, "viewState", viewState);
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Long projectId = json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
        if (viewState == Lookups.VS_PUBLIC) {
            grantTeam(projectId);
        }
        return projectId;
    }

    private void grantTeam(Long projectId) {
        Project project = projects.findById(projectId).orElseThrow();
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("board-mgr").orElseThrow(), Lookups.MANAGER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("board-dev").orElseThrow(), Lookups.DEVELOPER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("board-rep").orElseThrow(), Lookups.REPORTER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("board-viewer").orElseThrow(), Lookups.VIEWER);
    }

    private Long createIssue(Long projectId, String summary, Integer issueType, Long handlerId) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("summary", summary);
        m.put("description", "desc " + summary);
        if (issueType != null) m.put("issueType", issueType);
        if (handlerId != null) m.put("handlerId", handlerId);
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void methodologyAccessAndPrivateProjectVisibility() throws Exception {
        // Scrum Board rejects Basic and Kanban
        assertThat(mvc.perform(get("/api/projects/" + basicProjectId + "/scrum-board")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get("/api/projects/" + kanbanProjectId + "/scrum-board")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);

        // Kanban Board rejects Basic and Scrum
        assertThat(mvc.perform(get("/api/projects/" + basicProjectId + "/kanban-board")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get("/api/projects/" + scrumProjectId + "/kanban-board")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);

        // Non-member cannot see private Kanban project (404)
        assertThat(mvc.perform(get("/api/projects/" + privateKanbanProjectId + "/kanban-board")
                .header("Authorization", "Bearer " + outsiderToken)).andReturn().getResponse().getStatus())
                .isEqualTo(404);
    }

    @Test
    void scrumBoardUsesActiveSprintAndRespectsWorkflowAndHistory() throws Exception {
        Long pid = createProject("Scrum Board Run " + UUID.randomUUID(), Lookups.METHOD_SCRUM, Lookups.VS_PUBLIC);
        Long backlogOnly = createIssue(pid, "Backlog Story", Lookups.TYPE_USER_STORY, null);
        Long sprintStory = createIssue(pid, "Sprint Story", Lookups.TYPE_USER_STORY, devId);

        // No active sprint yet -> activeSprint is null and items empty
        JsonNode emptyBoard = json.readTree(mvc.perform(get("/api/projects/" + pid + "/scrum-board")
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(emptyBoard.get("activeSprint").isNull()).isTrue();
        assertThat(emptyBoard.get("items")).isEmpty();

        // Create and start Sprint 1 with sprintStory only
        JsonNode sprint = json.readTree(mvc.perform(post("/api/projects/" + pid + "/sprints")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Sprint 1\",\"startDate\":\"2026-08-01\",\"endDate\":\"2026-08-14\"}"))
                .andReturn().getResponse().getContentAsString());
        long sprintId = sprint.get("id").asLong();

        mvc.perform(post("/api/sprints/" + sprintId + "/issues")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("issueId", sprintStory))));

        mvc.perform(post("/api/sprints/" + sprintId + "/start")
                .header("Authorization", "Bearer " + devToken));

        // Scrum Board shows only active sprint's items (not backlogOnly)
        JsonNode board = json.readTree(mvc.perform(get("/api/projects/" + pid + "/scrum-board")
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(board.get("activeSprint").get("id").asLong()).isEqualTo(sprintId);
        assertThat(board.get("items")).hasSize(1);
        assertThat(board.get("items").get(0).get("id").asLong()).isEqualTo(sprintStory);
        assertThat(backlogOnly).isNotEqualTo(sprintStory);

        // Reporter cannot update status (403)
        assertThat(mvc.perform(post("/api/issues/" + sprintStory + "/status")
                .header("Authorization", "Bearer " + reporterToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80}"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);

        // Invalid status ID rejected (400)
        assertThat(mvc.perform(post("/api/issues/" + sprintStory + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":999}"))
                .andReturn().getResponse().getStatus()).isEqualTo(400);

        // Developer resolves sprintStory -> succeeds & logs history
        MvcResult resolved = mvc.perform(post("/api/issues/" + sprintStory + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80}")).andReturn();
        assertThat(resolved.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(resolved.getResponse().getContentAsString()).get("status").asInt()).isEqualTo(80);

        // Developer cannot edit/move an already-resolved issue (403), Manager can reopen
        assertThat(mvc.perform(post("/api/issues/" + sprintStory + "/status")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":50}"))
                .andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(post("/api/issues/" + sprintStory + "/status")
                .header("Authorization", "Bearer " + managerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":50}"))
                .andReturn().getResponse().getStatus()).isEqualTo(200);

        // History preserves status changes
        JsonNode hist = json.readTree(mvc.perform(get("/api/issues/" + sprintStory + "/history")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(hist.toString()).contains("\"status\"");
    }

    @Test
    void kanbanBoardWorksWithoutSprintsAndSupportsWipLimits() throws Exception {
        Long pid = createProject("Kanban Flow " + UUID.randomUUID(), Lookups.METHOD_KANBAN, Lookups.VS_PUBLIC);
        Long bug1 = createIssue(pid, "UI Glitch", Lookups.TYPE_BUG, null);
        Long task1 = createIssue(pid, "API Caching", Lookups.TYPE_TASK, devId);

        // Kanban board works immediately without any sprint records
        JsonNode board = json.readTree(mvc.perform(get("/api/projects/" + pid + "/kanban-board")
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(board.get("items")).hasSize(2);
        assertThat(board.get("columns").size()).isEqualTo(Lookups.STATUS.size());

        // Filter by query
        JsonNode filtered = json.readTree(mvc.perform(get("/api/projects/" + pid + "/kanban-board?q=Glitch")
                .header("Authorization", "Bearer " + viewerToken)).andReturn().getResponse().getContentAsString());
        assertThat(filtered.get("items")).hasSize(1);
        assertThat(filtered.get("items").get(0).get("id").asLong()).isEqualTo(bug1);

        // Developer cannot configure WIP limits (403); Manager can (200)
        Map<String, Object> wipPayload = Map.of("limits", List.of(
                Map.of("status", Lookups.NEW, "wipLimit", 1),
                Map.of("status", Lookups.ASSIGNED, "wipLimit", 2)
        ));
        assertThat(mvc.perform(put("/api/projects/" + pid + "/kanban-board/wip-limits")
                .header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(wipPayload)))
                .andReturn().getResponse().getStatus()).isEqualTo(403);

        MvcResult wipRes = mvc.perform(put("/api/projects/" + pid + "/kanban-board/wip-limits")
                .header("Authorization", "Bearer " + managerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(wipPayload)))
                .andReturn();
        assertThat(wipRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode cols = json.readTree(wipRes.getResponse().getContentAsString()).get("columns");
        boolean foundNewLimit = false;
        for (JsonNode c : cols) {
            if (c.get("status").asInt() == Lookups.NEW) {
                assertThat(c.get("wipLimit").asInt()).isEqualTo(1);
                foundNewLimit = true;
            }
        }
        assertThat(foundNewLimit).isTrue();
        assertThat(task1).isNotNull();
    }
}
