package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.CategoryRepository;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.UserRepository;
import com.mantis.service.OrganizationService;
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
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Phase 7.2: project methodology, edition entitlements and backward compatibility. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProjectMethodologyIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:methodology-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "ADVANCED");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired OrganizationRepository organizations;
    @Autowired OrganizationMemberRepository organizationMembers;
    @Autowired CategoryRepository categories;
    @Autowired PasswordEncoder encoder;

    String adminToken;
    String reporterToken;
    Long reporterId;

    @BeforeAll
    void setUp() throws Exception {
        User reporter = users.findByUsername("methodology-reporter").orElseGet(() -> {
            User u = new User();
            u.setUsername("methodology-reporter");
            u.setRealname("Methodology Reporter");
            u.setEmail("methodology-reporter@example.com");
            u.setPassword(encoder.encode("secret1"));
            u.setAccessLevel(Lookups.REPORTER);
            return users.save(u);
        });
        com.mantis.test.ProjectAccessTestSupport.member(organizationMembers,
                organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow(), reporter);
        reporterId = reporter.getId();
        assertThat(reporter.getId()).isNotNull();
        adminToken = login("administrator", "root");
        reporterToken = login("methodology-reporter", "secret1");
    }

    private String login(String username, String password) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private JsonNode createProject(String name) throws Exception {
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    private MvcResult updateMethodology(String token, long projectId, String name, int methodology) throws Exception {
        return mvc.perform(put("/api/projects/" + projectId).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"methodology\":" + methodology + "}")).andReturn();
    }

    private JsonNode createIssue(long projectId, String summary) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("projectId", projectId);
        body.put("summary", summary);
        body.put("description", "kept through methodology changes");
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ================================================================== methodology

    @Test
    void newProjectsDefaultToBasic() throws Exception {
        JsonNode created = createProject("Methodology Default " + UUID.randomUUID());
        assertThat(created.get("methodology").asInt()).isEqualTo(Lookups.METHOD_BASIC);

        JsonNode fetched = json.readTree(mvc.perform(get("/api/projects/" + created.get("id").asLong())
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getContentAsString());
        assertThat(fetched.get("methodology").asInt()).isEqualTo(Lookups.METHOD_BASIC);
    }

    @Test
    void advancedEditionAllowsScrumButRejectsKanban() throws Exception {
        JsonNode project = createProject("Methodology Scrum " + UUID.randomUUID());
        long id = project.get("id").asLong();
        String name = project.get("name").asText();

        MvcResult scrum = updateMethodology(adminToken, id, name, Lookups.METHOD_SCRUM);
        assertThat(scrum.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(scrum.getResponse().getContentAsString()).get("methodology").asInt())
                .isEqualTo(Lookups.METHOD_SCRUM);

        MvcResult kanban = updateMethodology(adminToken, id, name, Lookups.METHOD_KANBAN);
        assertThat(kanban.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void downgradeToBasicKeepsIssuesAndDisablesAgileApis() throws Exception {
        JsonNode project = createProject("Methodology Preserve " + UUID.randomUUID());
        long id = project.get("id").asLong();
        String name = project.get("name").asText();
        assertThat(updateMethodology(adminToken, id, name, Lookups.METHOD_SCRUM).getResponse().getStatus())
                .isEqualTo(200);

        JsonNode issue = createIssue(id, "Issue that must survive the methodology change");
        long issueId = issue.get("id").asLong();
        assertThat(mvc.perform(get("/api/agile/epics?projectId=" + id)
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);

        MvcResult basic = updateMethodology(adminToken, id, name, Lookups.METHOD_BASIC);
        assertThat(basic.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(basic.getResponse().getContentAsString()).get("methodology").asInt())
                .isEqualTo(Lookups.METHOD_BASIC);

        assertThat(mvc.perform(get("/api/issues/" + issueId)
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        assertThat(mvc.perform(get("/api/agile/epics?projectId=" + id)
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void existingMethodologyCanBeKeptWhenEditionNoLongerOffersIt() throws Exception {
        Project legacy = new Project();
        legacy.setOrganization(organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow());
        legacy.setName("Legacy Kanban " + UUID.randomUUID());
        legacy.setMethodology(Lookups.METHOD_KANBAN);
        projects.save(legacy);

        MvcResult result = updateMethodology(adminToken, legacy.getId(), legacy.getName(), Lookups.METHOD_KANBAN);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);

        // The project can move to an entitled methodology ...
        assertThat(updateMethodology(adminToken, legacy.getId(), legacy.getName(), Lookups.METHOD_SCRUM)
                .getResponse().getStatus()).isEqualTo(200);
        // ... but cannot move back to one the edition no longer offers.
        assertThat(updateMethodology(adminToken, legacy.getId(), legacy.getName(), Lookups.METHOD_KANBAN)
                .getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void invalidMethodologyIsRejected() throws Exception {
        JsonNode project = createProject("Methodology Invalid " + UUID.randomUUID());
        MvcResult r = updateMethodology(adminToken, project.get("id").asLong(), project.get("name").asText(), 999);
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void reporterCannotChangeMethodology() throws Exception {
        JsonNode project = createProject("Methodology Permission " + UUID.randomUUID());
        MvcResult member = mvc.perform(put("/api/projects/" + project.get("id").asLong() + "/members")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", reporterId, "accessLevel", Lookups.REPORTER))))
                .andReturn();
        assertThat(member.getResponse().getStatus()).isEqualTo(200);
        MvcResult r = updateMethodology(reporterToken, project.get("id").asLong(), project.get("name").asText(),
                Lookups.METHOD_SCRUM);
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void publicProjectsRequireExplicitMembership() throws Exception {
        JsonNode unassignedProject = createProject("Membership unassigned " + UUID.randomUUID());
        assertThat(mvc.perform(get("/api/projects/" + unassignedProject.get("id").asLong())
                .header("Authorization", "Bearer " + reporterToken)).andReturn().getResponse().getStatus())
                .isEqualTo(404);
        MvcResult membership = mvc.perform(put("/api/projects/" + unassignedProject.get("id").asLong() + "/members")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", reporterId, "accessLevel", Lookups.REPORTER))))
                .andReturn();
        assertThat(membership.getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(get("/api/projects/" + unassignedProject.get("id").asLong())
                .header("Authorization", "Bearer " + reporterToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
    }

    @Test
    void newUsersReceiveOnlySelectedProjectRoles() throws Exception {
        JsonNode assignedProject = createProject("Membership assignment " + UUID.randomUUID());
        JsonNode secondProject = createProject("Membership assignment 2 " + UUID.randomUUID());
        JsonNode unassignedProject = createProject("Membership unassigned " + UUID.randomUUID());
        String username = "project-user-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> createUser = new LinkedHashMap<>();
        createUser.put("username", username);
        createUser.put("email", username + "@example.com");
        createUser.put("password", "secret1");
        createUser.put("accessLevel", Lookups.REPORTER);
        createUser.put("enabled", true);
        createUser.put("projectAssignments", java.util.List.of(
                Map.of("projectId", assignedProject.get("id").asLong(), "accessLevel", Lookups.REPORTER),
                Map.of("projectId", secondProject.get("id").asLong(), "accessLevel", Lookups.DEVELOPER)));
        MvcResult created = mvc.perform(post("/api/users").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(createUser))).andReturn();
        assertThat(created.getResponse().getStatus()).as(created.getResponse().getContentAsString()).isEqualTo(200);

        JsonNode adminUsers = json.readTree(mvc.perform(get("/api/users")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getContentAsString());
        JsonNode listedUser = java.util.stream.StreamSupport.stream(adminUsers.spliterator(), false)
                .filter(row -> username.equals(row.path("username").asText())).findFirst().orElseThrow();
        JsonNode listedAssignments = listedUser.path("projectAssignments");
        assertThat(listedAssignments.findValuesAsText("projectName"))
                .containsExactlyInAnyOrder(assignedProject.get("name").asText(), secondProject.get("name").asText());
        assertThat(listedAssignments.findValues("accessLevel").stream().map(JsonNode::asInt).toList())
                .containsExactlyInAnyOrder(Lookups.REPORTER, Lookups.DEVELOPER);

        String token = login(username, "secret1");
        JsonNode visibleProjects = json.readTree(mvc.perform(get("/api/projects")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString());
        assertThat(visibleProjects).hasSize(2);
        assertThat(java.util.stream.StreamSupport.stream(visibleProjects.spliterator(), false)
                .map(p -> p.get("id").asLong()).toList())
                .containsExactlyInAnyOrder(assignedProject.get("id").asLong(), secondProject.get("id").asLong());
    }

    @Test
    void userCreationRejectsGlobalAdministratorAsAProjectRole() throws Exception {
        JsonNode project = createProject("Invalid assignment " + UUID.randomUUID());
        String username = "invalid-assignment-" + UUID.randomUUID().toString().substring(0, 8);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("username", username);
        body.put("email", username + "@example.com");
        body.put("password", "secret1");
        body.put("accessLevel", Lookups.REPORTER);
        body.put("projectAssignments", java.util.List.of(Map.of(
                "projectId", project.get("id").asLong(), "accessLevel", Lookups.ADMINISTRATOR)));
        MvcResult result = mvc.perform(post("/api/users").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(users.findByUsername(username)).isEmpty();
    }

    @Test
    void projectMembershipIsInheritedOnlyWhenConfiguredOnTheChild() throws Exception {
        JsonNode parent = createProject("Inherited membership parent " + UUID.randomUUID());
        MvcResult membership = mvc.perform(put("/api/projects/" + parent.get("id").asLong() + "/members")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", reporterId, "accessLevel", Lookups.REPORTER))))
                .andReturn();
        assertThat(membership.getResponse().getStatus()).isEqualTo(200);

        JsonNode inheritedChild = createChildProject(parent.get("id").asLong(), true);
        JsonNode isolatedChild = createChildProject(parent.get("id").asLong(), false);
        assertThat(mvc.perform(get("/api/projects/" + inheritedChild.get("id").asLong())
                .header("Authorization", "Bearer " + reporterToken)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
        assertThat(mvc.perform(get("/api/projects/" + isolatedChild.get("id").asLong())
                .header("Authorization", "Bearer " + reporterToken)).andReturn().getResponse().getStatus())
                .isEqualTo(404);
    }

    private JsonNode createChildProject(long parentId, boolean inheritParent) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", "Child project " + UUID.randomUUID());
        body.put("parentId", parentId);
        body.put("inheritParent", inheritParent);
        MvcResult result = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    // ================================================================== entitlements exposed to the client

    @Test
    void configAndMetaExposeEditionAndMethodologies() throws Exception {
        JsonNode config = json.readTree(mvc.perform(get("/api/config")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getContentAsString());
        assertThat(config.get("edition").asText()).isEqualTo("ADVANCED");
        assertThat(config.get("features").toString()).contains("SCRUM_BACKLOG").doesNotContain("KANBAN_BOARD");
        assertThat(config.get("methodologies").toString()).isEqualTo("[10,20]");

        JsonNode meta = json.readTree(mvc.perform(get("/api/meta")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getContentAsString());
        assertThat(meta.get("methodology").get("10").asText()).isEqualTo("basic");
        assertThat(meta.get("methodology").get("20").asText()).isEqualTo("scrum");
        assertThat(meta.get("methodology").get("30").asText()).isEqualTo("kanban");
    }
}
