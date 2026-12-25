package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Category;
import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.CategoryRepository;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.ProjectUserRepository;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Phase 7: Epic -> User Story -> Task/Bug/Subtask hierarchy, validation and permissions. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AgileHierarchyIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:agile-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired OrganizationRepository organizations;
    @Autowired ProjectUserRepository projectUsers;
    @Autowired com.mantis.repo.OrganizationMemberRepository organizationMembers;
    @Autowired CategoryRepository categories;
    @Autowired PasswordEncoder encoder;

    Long projectId;
    Long categoryId;
    String devToken;
    String reporterToken;
    String viewerToken;
    String adminToken;

    @BeforeAll
    void setUp() throws Exception {
        Project p = projects.findAllByOrderByName().stream()
                .filter(x -> "Sample Project".equals(x.getName())).findFirst().orElseThrow();
        projectId = p.getId();
        // Phase 7.2: Agile APIs require an Agile methodology. Other tests keep the Basic default.
        p.setMethodology(Lookups.METHOD_SCRUM);
        projects.save(p);
        Category c = categories.findByProjectIdOrderByName(projectId).stream()
                .filter(x -> "General".equals(x.getName())).findFirst().orElseThrow();
        categoryId = c.getId();

        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("agile-dev", 55), 55);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("agile-rep", 25), 25);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("agile-viewer", 10), 10);
        devToken = login("agile-dev");
        reporterToken = login("agile-rep");
        viewerToken = login("agile-viewer");
        adminToken = loginAdmin();
    }

    private User user(String name, int level) {
        return users.findByUsername(name).orElseGet(() -> {
            User u = new User();
            u.setUsername(name); u.setRealname(name); u.setEmail(name + "@example.com");
            u.setPassword(encoder.encode("secret1")); u.setAccessLevel(level);
            return users.save(u);
        });
    }

    private String login(String username) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"secret1\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private String loginAdmin() throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"administrator\",\"password\":\"root\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private Map<String, Object> body(String summary, Long parentId, Long epicId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("projectId", projectId);
        m.put("categoryId", categoryId);
        m.put("summary", summary);
        m.put("description", "description of " + summary);
        if (parentId != null) m.put("parentIssueId", parentId);
        if (epicId != null) m.put("epicId", epicId);
        return m;
    }

    private JsonNode create(String token, String kind, Map<String, Object> body) throws Exception {
        MvcResult r = mvc.perform(post("/api/agile/" + kind).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    private MvcResult createRaw(String token, String kind, Map<String, Object> body) throws Exception {
        return mvc.perform(post("/api/agile/" + kind).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private Long id(JsonNode node) { return node.get("id").asLong(); }

    // ================================================================== happy path

    @Test
    void createFullHierarchyAndReadItBack() throws Exception {
        JsonNode epic = create(devToken, "epics", body("Epic A", null, null));
        JsonNode story = create(devToken, "stories", body("Story A", id(epic), null));
        JsonNode task = create(devToken, "tasks", body("Task A", id(story), null));
        JsonNode subtask = create(devToken, "subtasks", body("Subtask A", id(task), null));

        // direct create of a bug is not exposed by /agile; use the normal issue endpoint
        MvcResult bugResult = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "projectId", projectId, "summary", "Legacy Bug", "description", "legacy bug",
                        "parentIssueId", id(story), "issueType", 10)))).andReturn();
        assertThat(bugResult.getResponse().getStatus()).isEqualTo(200);
        JsonNode plainBug = json.readTree(bugResult.getResponse().getContentAsString());

        assertThat(epic.get("issueType").asInt()).isEqualTo(40);
        assertThat(story.get("issueType").asInt()).isEqualTo(30);
        assertThat(story.get("parentIssueId").asLong()).isEqualTo(id(epic));
        assertThat(story.get("epicId").asLong()).isEqualTo(id(epic));
        assertThat(task.get("epicId").asLong()).isEqualTo(id(epic));
        assertThat(subtask.get("parentIssueId").asLong()).isEqualTo(id(task));
        assertThat(subtask.get("epicId").asLong()).isEqualTo(id(epic));
        assertThat(plainBug.get("epicId").asLong()).isEqualTo(id(epic));

        JsonNode tree = json.readTree(mvc.perform(get("/api/agile/epics/" + id(epic) + "/hierarchy")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(tree.get("issueType").asInt()).isEqualTo(40);
        assertThat(tree.get("children")).hasSize(1);
        JsonNode storyNode = tree.get("children").get(0);
        assertThat(storyNode.get("id").asLong()).isEqualTo(id(story));
        assertThat(storyNode.get("children").size()).isGreaterThanOrEqualTo(2);

        JsonNode children = json.readTree(mvc.perform(get("/api/agile/issues/" + id(story) + "/children")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(children.size()).isGreaterThanOrEqualTo(2);

        JsonNode parent = json.readTree(mvc.perform(get("/api/agile/issues/" + id(subtask) + "/parent")
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(parent.get("id").asLong()).isEqualTo(id(task));
        assertThat(parent.get("issueType").asInt()).isEqualTo(20);
    }

    @Test
    void filterByIssueType() throws Exception {
        create(devToken, "epics", body("Filter Epic", null, null));
        String result = mvc.perform(get("/api/issues").param("issueType", "40")
                        .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString();
        JsonNode page = json.readTree(result);
        assertThat(page.get("items").size()).isGreaterThanOrEqualTo(1);
        page.get("items").forEach(i -> assertThat(i.get("issueType").asInt()).isEqualTo(40));
    }

    @Test
    void storyPointsAndAcceptanceCriteriaCanBeUpdated() throws Exception {
        JsonNode story = create(devToken, "stories", body("Points Story", null, null));
        Long storyId = id(story);

        MvcResult points = mvc.perform(patch("/api/agile/issues/" + storyId + "/story-points")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"storyPoints\":8}")).andReturn();
        assertThat(points.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(points.getResponse().getContentAsString()).get("storyPoints").asInt()).isEqualTo(8);

        MvcResult criteria = mvc.perform(patch("/api/agile/issues/" + storyId + "/acceptance-criteria")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"acceptanceCriteria\":\"Given/When/Then\"}")).andReturn();
        assertThat(criteria.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(criteria.getResponse().getContentAsString())
                .get("acceptanceCriteria").asText()).isEqualTo("Given/When/Then");
    }

    @Test
    void legacyIssuesDefaultToBug() throws Exception {
        MvcResult r = mvc.perform(post("/api/issues").header("Authorization", "Bearer " + devToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("projectId", projectId,
                        "summary", "Legacy default", "description", "no issueType")))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(r.getResponse().getContentAsString()).get("issueType").asInt()).isEqualTo(10);
    }

    // ================================================================== validation

    @Test
    void invalidParentTypeIsRejected() throws Exception {
        JsonNode story1 = create(devToken, "stories", body("Parent type story", null, null));
        JsonNode story2 = create(devToken, "stories", body("Child type story", null, null));
        MvcResult r = mvc.perform(put("/api/agile/issues/" + id(story2) + "/hierarchy")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"issueType\":30,\"parentIssueId\":" + id(story1) + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void issueCannotBeItsOwnParent() throws Exception {
        JsonNode story = create(devToken, "stories", body("Self parent", null, null));
        MvcResult r = mvc.perform(put("/api/agile/issues/" + id(story) + "/hierarchy")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"issueType\":30,\"parentIssueId\":" + id(story) + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("own parent");
    }

    @Test
    void subtaskRequiresAParent() throws Exception {
        MvcResult r = createRaw(devToken, "subtasks", body("No parent subtask", null, null));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void epicCannotHaveAParent() throws Exception {
        JsonNode epic = create(devToken, "epics", body("Parent epic", null, null));
        MvcResult r = mvc.perform(put("/api/agile/issues/" + id(epic) + "/hierarchy")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"issueType\":40,\"parentIssueId\":" + id(epic) + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void parentMustBelongToTheSameProject() throws Exception {
        Project other = new Project();
        other.setOrganization(organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow());
        other.setName("Agile Other " + UUID.randomUUID());
        other.setMethodology(Lookups.METHOD_SCRUM);
        projects.save(other);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, other,
                users.findByUsername("agile-dev").orElseThrow(), Lookups.DEVELOPER);
        JsonNode otherEpic = json.readTree(mvc.perform(post("/api/agile/epics")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("projectId", other.getId(),
                        "summary", "Other epic", "description", "other")))).andReturn().getResponse().getContentAsString());
        Long otherEpicId = otherEpic.get("id").asLong();

        MvcResult r = createRaw(devToken, "stories", body("Wrong project story", otherEpicId, null));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    // ================================================================== custom fields

    @Test
    void agileIssueCustomFieldsFollowIssueTypeRulesOnCreateAndUpdate() throws Exception {
        // Use an isolated project so the required Epic field cannot affect other tests sharing Sample Project.
        Project cfProject = new Project();
        cfProject.setOrganization(organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow());
        cfProject.setName("Agile CF " + UUID.randomUUID().toString().substring(0, 8));
        cfProject.setMethodology(Lookups.METHOD_SCRUM);
        cfProject.setViewState(Lookups.VS_PUBLIC);
        projects.save(cfProject);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, cfProject,
                users.findByUsername("agile-dev").orElseThrow(), Lookups.DEVELOPER);
        long cfProjectId = cfProject.getId();

        String epicFieldName = "Epic Owner-" + UUID.randomUUID().toString().substring(0, 8);
        long epicFieldId = createField(epicFieldName, cfProjectId);
        String bugFieldName = "Bug Only-" + UUID.randomUUID().toString().substring(0, 8);
        long bugFieldId = createField(bugFieldName, cfProjectId);

        MvcResult epicRules = mvc.perform(put("/api/custom-fields/" + epicFieldId + "/rules")
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(List.of(Map.of(
                        "issueType", Lookups.TYPE_EPIC, "required", true, "visible", true,
                        "editable", true, "editAccessLevel", Lookups.REPORTER, "sequence", 1)))))
                .andReturn();
        assertThat(epicRules.getResponse().getStatus()).isEqualTo(200);
        MvcResult bugRules = mvc.perform(put("/api/custom-fields/" + bugFieldId + "/rules")
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(List.of(Map.of(
                        "issueType", Lookups.TYPE_BUG, "required", false, "visible", true,
                        "editable", true, "editAccessLevel", Lookups.REPORTER, "sequence", 1)))))
                .andReturn();
        assertThat(bugRules.getResponse().getStatus()).isEqualTo(200);

        // The form endpoint returns only the Epic-specific field for Epic, never the Bug-only field.
        JsonNode epicFields = json.readTree(mvc.perform(get("/api/projects/" + cfProjectId + "/custom-fields")
                .param("issueType", String.valueOf(Lookups.TYPE_EPIC))
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(epicFields.toString()).contains(epicFieldName, "\"required\":true");
        assertThat(epicFields.toString()).doesNotContain(bugFieldName);
        JsonNode bugFields = json.readTree(mvc.perform(get("/api/projects/" + cfProjectId + "/custom-fields")
                .param("issueType", String.valueOf(Lookups.TYPE_BUG))
                .header("Authorization", "Bearer " + devToken)).andReturn().getResponse().getContentAsString());
        assertThat(bugFields.toString()).contains(bugFieldName);
        assertThat(bugFields.toString()).doesNotContain(epicFieldName);

        // Missing required Epic custom field is rejected by the existing custom-field service.
        Map<String, Object> missing = new LinkedHashMap<>();
        missing.put("projectId", cfProjectId);
        missing.put("summary", "Epic missing custom field");
        missing.put("description", "description of epic missing custom field");
        MvcResult rejected = createRaw(devToken, "epics", missing);
        assertThat(rejected.getResponse().getStatus()).isEqualTo(400);
        assertThat(rejected.getResponse().getContentAsString()).contains("required");

        Map<String, Object> supplied = new LinkedHashMap<>();
        supplied.put("projectId", cfProjectId);
        supplied.put("summary", "Epic with custom fields");
        supplied.put("description", "description of epic with custom fields");
        Map<String, Object> values = new LinkedHashMap<>();
        values.put(String.valueOf(epicFieldId), "platform-team");
        values.put(String.valueOf(bugFieldId), "must-not-leak");
        supplied.put("customFields", values);
        MvcResult createdRes = createRaw(devToken, "epics", supplied);
        assertThat(createdRes.getResponse().getStatus())
                .as(createdRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode epic = json.readTree(createdRes.getResponse().getContentAsString());
        assertThat(epic.get("customFields").toString())
                .contains(epicFieldName, "platform-team")
                .doesNotContain(bugFieldName, "must-not-leak");

        // Updating through the existing issue endpoint applies the same customFields payload.
        Map<String, Object> update = Map.of("customFields", Map.of(String.valueOf(epicFieldId), "updated-team"));
        MvcResult updatedRes = mvc.perform(put("/api/issues/" + id(epic))
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(update))).andReturn();
        assertThat(updatedRes.getResponse().getStatus())
                .as(updatedRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode updated = json.readTree(updatedRes.getResponse().getContentAsString());
        assertThat(updated.get("customFields").toString())
                .contains(epicFieldName, "updated-team")
                .doesNotContain(bugFieldName);
    }

    private long createField(String name, long project) throws Exception {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("name", name);
        form.put("description", "Agile custom field");
        form.put("type", 0);
        form.put("accessLevelR", 10);
        form.put("accessLevelRw", 25);
        form.put("displayReport", true);
        form.put("displayUpdate", true);
        form.put("filterBy", false);
        form.put("projectIds", List.of(project));
        MvcResult r = mvc.perform(post("/api/custom-fields")
                .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(form))).andReturn();
        assertThat(r.getResponse().getStatus())
                .as(r.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    // ================================================================== permissions

    @Test
    void viewerCannotCreateAgileIssues() throws Exception {
        MvcResult r = createRaw(viewerToken, "epics", body("Viewer epic", null, null));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void reporterCannotUpdateAnAgileIssue() throws Exception {
        JsonNode epic = create(devToken, "epics", body("Protected epic", null, null));
        MvcResult r = mvc.perform(put("/api/agile/issues/" + id(epic) + "/hierarchy")
                .header("Authorization", "Bearer " + reporterToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"issueType\":40}")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void anonymousCannotReadHierarchy() throws Exception {
        JsonNode epic = create(devToken, "epics", body("Anonymous epic", null, null));
        MvcResult r = mvc.perform(get("/api/agile/epics/" + id(epic) + "/hierarchy")).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
    }
}
