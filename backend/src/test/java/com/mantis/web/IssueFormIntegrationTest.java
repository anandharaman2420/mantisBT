package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Category;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import org.springframework.mock.web.MockMultipartFile;

/**
 * Create/edit issue form: the validation rules the Angular form mirrors, plus edit-mode regressions.
 * The backend stays the authoritative layer, so these are the contract tests for the refactored form.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IssueFormIntegrationTest {

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:issue-form-" + UUID.randomUUID()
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
    Long otherCategoryId;
    Long reporterId;
    Long developerId;
    String repToken, devToken, updaterToken;

    @BeforeAll
    void setUp() throws Exception {
        Project p = projects.findAllByOrderByName().stream()
                .filter(x -> "Sample Project".equals(x.getName())).findFirst().orElseThrow();
        projectId = p.getId();
        categoryId = categories.findByProjectIdOrderByName(projectId).stream()
                .filter(c -> "General".equals(c.getName())).findFirst().orElseThrow().getId();

        Organization org = organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        Project other = new Project();
        other.setOrganization(org);
        other.setName("Other Project " + UUID.randomUUID());
        other.setDescription("second project for category validation");
        projects.save(other);
        Category otherCat = new Category();
        otherCat.setProject(other);
        otherCat.setName("General");
        categories.save(otherCat);
        otherCategoryId = otherCat.getId();

        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("form-rep", 25), 25);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("form-dev", 55), 55);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("form-updater", 40), 40);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, p, user("form-manager", 70), 70);
        reporterId = users.findByUsername("form-rep").orElseThrow().getId();
        developerId = users.findByUsername("form-dev").orElseThrow().getId();

        repToken = login("form-rep");
        devToken = login("form-dev");
        updaterToken = login("form-updater");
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
                        .content("{\"username\":\"" + username + "\",\"password\":\"secret1\"}"))
                .andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private MvcResult createRaw(String token, String body) throws Exception {
        return mvc.perform(post("/api/issues").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private JsonNode create(String token, String summary) throws Exception {
        MvcResult r = createRaw(token, json.writeValueAsString(Map.of(
                "projectId", projectId, "categoryId", categoryId,
                "summary", summary, "description", "description for " + summary)));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString());
    }

    private MvcResult update(String token, Long id, String body) throws Exception {
        return mvc.perform(put("/api/issues/" + id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    // ================================================================== create

    @Test
    void createWithValidData() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "categoryId", categoryId,
                "summary", "Valid summary", "description", "Valid description",
                "priority", 30, "severity", 50, "reproducibility", 10, "viewState", 10,
                "tags", List.of("backend", "urgent"))));

        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode created = json.readTree(r.getResponse().getContentAsString());
        assertThat(created.get("id").asLong()).isPositive();
        assertThat(created.get("summary").asText()).isEqualTo("Valid summary");
        assertThat(created.get("projectId").asLong()).isEqualTo(projectId);
        assertThat(created.get("categoryId").asLong()).isEqualTo(categoryId);

        List<String> tags = new ArrayList<>();
        created.get("tags").forEach(n -> tags.add(n.asText()));
        assertThat(tags).contains("backend", "urgent");
    }

    @Test
    void basicProjectsRejectAgileWorkItemTypes() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "issueType", 40,
                "summary", "Basic project epic", "description", "Should not be accepted")));

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("Basic projects only support Bug issues");
    }

    @Test
    void createRequiresProject() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "summary", "no project", "description", "details")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void createRequiresSummary() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "summary", "   ", "description", "details")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void createRequiresDescription() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "summary", "no description")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void createRejectsUnknownProject() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", 999999L, "summary", "x", "description", "y")));
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void createRejectsCategoryFromAnotherProject() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "categoryId", otherCategoryId,
                "summary", "bad category", "description", "y")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void createRejectsHandlerWhoCannotHandleIssues() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "handlerId", reporterId,
                "summary", "bad handler", "description", "y")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void createRejectsInvalidEnumValue() throws Exception {
        MvcResult r = createRaw(devToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "priority", 9999,
                "summary", "bad enum", "description", "y")));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void reporterCannotAssignOnCreate() throws Exception {
        MvcResult r = createRaw(repToken, json.writeValueAsString(Map.of(
                "projectId", projectId, "handlerId", developerId,
                "summary", "reporter assign", "description", "y")));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    // ================================================================== edit

    @Test
    void editUpdatesOnlyTheSubmittedField() throws Exception {
        JsonNode created = create(devToken, "Edit me");
        Long id = created.get("id").asLong();

        MvcResult r = update(devToken, id, json.writeValueAsString(Map.of("summary", "Updated summary")));

        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode updated = json.readTree(r.getResponse().getContentAsString());
        assertThat(updated.get("summary").asText()).isEqualTo("Updated summary");
        assertThat(updated.get("description").asText()).isEqualTo("description for Edit me");
    }

    @Test
    void reporterCannotUpdate() throws Exception {
        JsonNode created = create(devToken, "Reporter edit");
        MvcResult r = update(repToken, created.get("id").asLong(), json.writeValueAsString(Map.of("summary", "x")));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void updaterCannotTouchDeveloperFields() throws Exception {
        JsonNode created = create(devToken, "Dev field");
        MvcResult r = update(updaterToken, created.get("id").asLong(),
                json.writeValueAsString(Map.of("fixedInVersion", "1.0")));
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void editCanAssignAndClearTheHandler() throws Exception {
        JsonNode created = create(devToken, "Handler clear");
        Long id = created.get("id").asLong();

        MvcResult assigned = update(devToken, id, json.writeValueAsString(Map.of("handlerId", developerId)));
        assertThat(assigned.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(assigned).get("handler").isNull()).isFalse();

        MvcResult cleared = update(devToken, id, "{\"clearHandler\":true}");
        assertThat(cleared.getResponse().getStatus()).isEqualTo(200);
        assertThat(body(cleared).get("handler").isNull()).isTrue();
    }

    @Test
    void editUnknownIssueIsNotFound() throws Exception {
        MvcResult r = update(devToken, 999999L, json.writeValueAsString(Map.of("summary", "x")));
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
    }

    // ================================================================== attachments integration

    @Test
    void attachmentUploadWorkflowOnCreatedIssue() throws Exception {
        JsonNode created = create(repToken, "Issue with Attachment");
        Long id = created.get("id").asLong();

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "test-screenshot.png",
                "image/png",
                "fake image content bytes".getBytes()
        );

        MvcResult r = mvc.perform(multipart("/api/issues/" + id + "/attachments")
                .file(file)
                .header("Authorization", "Bearer " + repToken))
                .andReturn();

        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        JsonNode att = json.readTree(r.getResponse().getContentAsString());
        assertThat(att.get("filename").asText()).isEqualTo("test-screenshot.png");
        Long attId = att.get("id").asLong();

        // Download attachment check
        MvcResult dl = mvc.perform(get("/api/attachments/" + attId)
                .header("Authorization", "Bearer " + repToken))
                .andReturn();
        assertThat(dl.getResponse().getStatus()).isEqualTo(200);
        assertThat(dl.getResponse().getContentAsByteArray()).isEqualTo("fake image content bytes".getBytes());

        // Verify attachment list on issue
        MvcResult list = mvc.perform(get("/api/issues/" + id + "/attachments")
                .header("Authorization", "Bearer " + repToken))
                .andReturn();
        assertThat(list.getResponse().getStatus()).isEqualTo(200);
        JsonNode listNode = json.readTree(list.getResponse().getContentAsString());
        assertThat(listNode.isArray()).isTrue();
        assertThat(listNode.size()).isEqualTo(1);
        assertThat(listNode.get(0).get("id").asLong()).isEqualTo(attId);
    }

    @Test
    void attachmentOwnershipControlsDeletionAndHistoryIdentifiesActor() throws Exception {
        String managerToken = login("form-manager");
        JsonNode created = create(repToken, "Attachment ownership permissions");
        Long id = created.get("id").asLong();
        MockMultipartFile reporterFile = new MockMultipartFile("file", "reporter-evidence.png", "image/png", new byte[]{1, 2});
        MvcResult uploaded = mvc.perform(multipart("/api/issues/" + id + "/attachments").file(reporterFile)
                .header("Authorization", "Bearer " + repToken)).andReturn();
        assertThat(uploaded.getResponse().getStatus()).isEqualTo(200);
        Long attachmentId = json.readTree(uploaded.getResponse().getContentAsString()).get("id").asLong();

        MvcResult resolved = mvc.perform(post("/api/issues/" + id + "/status")
                .header("Authorization", "Bearer " + devToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":80,\"resolution\":20}")).andReturn();
        assertThat(resolved.getResponse().getStatus()).isEqualTo(200);

        MvcResult devUpload = mvc.perform(multipart("/api/issues/" + id + "/attachments")
                .file(new MockMultipartFile("file", "fixing-log.txt", "text/plain", "fixed".getBytes()))
                .header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(devUpload.getResponse().getStatus()).isEqualTo(200);
        Long developerAttachmentId = json.readTree(devUpload.getResponse().getContentAsString()).get("id").asLong();
        MvcResult textDownload = mvc.perform(get("/api/attachments/" + developerAttachmentId)
                .header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(textDownload.getResponse().getStatus()).isEqualTo(200);
        assertThat(textDownload.getResponse().getContentAsString()).isEqualTo("fixed");

        MvcResult denied = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/attachments/" + attachmentId).header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);

        MvcResult ownDelete = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/attachments/" + developerAttachmentId).header("Authorization", "Bearer " + devToken)).andReturn();
        assertThat(ownDelete.getResponse().getStatus()).isEqualTo(200);

        MvcResult override = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/attachments/" + attachmentId).header("Authorization", "Bearer " + managerToken)).andReturn();
        assertThat(override.getResponse().getStatus()).isEqualTo(200);

        JsonNode history = json.readTree(mvc.perform(get("/api/issues/" + id + "/history")
                .header("Authorization", "Bearer " + repToken)).andReturn().getResponse().getContentAsString());
        assertThat(history.toString()).contains("reporter-evidence.png", "fixing-log.txt", "form-rep", "form-dev", "form-manager");
        assertThat(history.toString()).contains("\"type\":9", "\"type\":10");
    }

    @Test
    void attachmentUploadRejectsEmptyFile() throws Exception {
        JsonNode created = create(repToken, "Issue empty attachment");
        Long id = created.get("id").asLong();

        MockMultipartFile emptyFile = new MockMultipartFile(
                "file", "empty.txt", "text/plain", new byte[0]);

        MvcResult r = mvc.perform(multipart("/api/issues/" + id + "/attachments")
                .file(emptyFile)
                .header("Authorization", "Bearer " + repToken))
                .andReturn();

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void attachmentUploadRejectsOversizedFile() throws Exception {
        JsonNode created = create(repToken, "Issue oversized attachment");
        Long id = created.get("id").asLong();

        // 5MB + 1 byte
        byte[] oversizedBytes = new byte[5 * 1024 * 1024 + 1];
        MockMultipartFile hugeFile = new MockMultipartFile(
                "file", "huge.bin", "application/octet-stream", oversizedBytes);

        MvcResult r = mvc.perform(multipart("/api/issues/" + id + "/attachments")
                .file(hugeFile)
                .header("Authorization", "Bearer " + repToken))
                .andReturn();

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void attachmentUploadRejectsUnauthorizedOrUnknownIssue() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "test.txt", "text/plain", "hello".getBytes());

        // Unauthenticated
        MvcResult unauth = mvc.perform(multipart("/api/issues/1/attachments")
                .file(file))
                .andReturn();
        assertThat(unauth.getResponse().getStatus()).isEqualTo(401);

        // Unknown issue
        MvcResult unknown = mvc.perform(multipart("/api/issues/999999/attachments")
                .file(file)
                .header("Authorization", "Bearer " + devToken))
                .andReturn();
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
    }
}
