package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.User;
import com.mantis.repo.UserRepository;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.OrganizationRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Excel templates, hierarchy import/preview/update, scoped exports and error reporting. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ImportExportIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:phase11-ie-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "PREMIUM");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired OrganizationRepository organizations;
    @Autowired OrganizationMemberRepository organizationMembers;
    @Autowired PasswordEncoder encoder;

    String adminToken, viewerToken, outsiderToken;
    Long viewerId;

    @BeforeAll
    void setUp() throws Exception {
        viewerId = user("ie-viewer", Lookups.VIEWER).getId();
        user("ie-outsider", Lookups.VIEWER);
        adminToken = login("administrator", "root");
        viewerToken = login("ie-viewer", "secret1");
        outsiderToken = login("ie-outsider", "secret1");
    }

    private User user(String username, int level) {
        return users.findByUsername(username).orElseGet(() -> {
            User u = new User();
            u.setUsername(username);
            u.setRealname(username);
            u.setEmail(username + "@example.com");
            u.setPassword(encoder.encode("secret1"));
            u.setAccessLevel(level);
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

    private Long createScrumProject() throws Exception {
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "name", "IE Scrum " + UUID.randomUUID(),
                        "methodology", Lookups.METHOD_SCRUM,
                        "viewState", Lookups.VS_PUBLIC)))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        long projectId = json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
        MvcResult membership = mvc.perform(put("/api/projects/" + projectId + "/members")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("userId", viewerId, "accessLevel", Lookups.VIEWER))))
                .andReturn();
        assertThat(membership.getResponse().getStatus()).isEqualTo(200);
        return projectId;
    }

    private Long createBasicProject() throws Exception {
        MvcResult r = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "name", "IE Basic " + UUID.randomUUID(),
                        "methodology", Lookups.METHOD_BASIC,
                        "viewState", Lookups.VS_PUBLIC)))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void basicTemplateDoesNotIncludeAgileSheets() throws Exception {
        Long pid = createBasicProject();
        MvcResult template = mvc.perform(get("/api/projects/" + pid + "/import/template?sample=true")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(template.getResponse().getStatus()).isEqualTo(200);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(template.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getSheet("Bugs")).isNotNull();
            assertThat(wb.getSheet("Bugs").getLastRowNum()).isEqualTo(1);
            assertThat(wb.getSheet("Project")).isNotNull();
            assertThat(wb.getSheet("Epics")).isNull();
            assertThat(wb.getSheet("Stories")).isNull();
            assertThat(wb.getSheet("Tasks")).isNull();
            assertThat(wb.getSheet("Subtasks")).isNull();
            assertThat(wb.getSheet("Sprints")).isNull();
        }
        MvcResult exported = mvc.perform(get("/api/projects/" + pid + "/export?scope=ALL")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(exported.getResponse().getStatus()).isEqualTo(200);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(exported.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getSheet("Bugs")).isNotNull();
            assertThat(wb.getSheet("Epics")).isNull();
            assertThat(wb.getSheet("Stories")).isNull();
            assertThat(wb.getSheet("Sprints")).isNull();
        }
        assertThat(mvc.perform(get("/api/projects/" + pid + "/export?scope=SPRINT")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/projects/" + pid + "/export?scope=EPIC")
                .header("Authorization", "Bearer " + adminToken)).andReturn().getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void basicProjectPreviewRejectsAgileWorkbookRows() throws Exception {
        Long pid = createBasicProject();
        Long agileProjectId = createScrumProject();
        MvcResult agileTemplate = mvc.perform(get("/api/projects/" + agileProjectId + "/export/template?sample=true")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(agileTemplate.getResponse().getStatus()).isEqualTo(200);
        MockMultipartFile file = new MockMultipartFile(
                "file", "agile-sample.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                agileTemplate.getResponse().getContentAsByteArray());
        MvcResult preview = mvc.perform(multipart("/api/projects/" + pid + "/import/preview")
                .file(file).param("mode", "CREATE_OR_UPDATE")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(preview.getResponse().getStatus()).as(preview.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode report = json.readTree(preview.getResponse().getContentAsString()).get("report");
        assertThat(report.get("valid").asInt()).isZero();
        assertThat(report.get("reject").asInt()).isGreaterThan(0);
    }

    @Test
    void templatesSampleImportExportRoundTripAndPermissions() throws Exception {
        Long pid = createScrumProject();

        // 1. Blank & sample templates contain the 12 supported sheets
        MvcResult blankRes = mvc.perform(get("/api/projects/" + pid + "/import/template?sample=false")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(blankRes.getResponse().getStatus()).isEqualTo(200);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(blankRes.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getSheet("Instructions")).isNotNull();
            assertThat(wb.getSheet("Epics")).isNotNull();
            assertThat(wb.getSheet("Stories")).isNotNull();
            assertThat(wb.getSheet("Tasks")).isNotNull();
            assertThat(wb.getSheet("Bugs")).isNotNull();
            assertThat(wb.getSheet("Subtasks")).isNotNull();
            assertThat(wb.getSheet("Sprints")).isNotNull();
            assertThat(wb.getSheet("Releases")).isNotNull();
            assertThat(wb.getSheet("CustomFields")).isNotNull();
            assertThat(wb.getSheet("IssueLinks")).isNotNull();
        }

        MvcResult sampleRes = mvc.perform(get("/api/projects/" + pid + "/export/template?sample=true")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(sampleRes.getResponse().getStatus()).isEqualTo(200);
        byte[] sampleBytes = sampleRes.getResponse().getContentAsByteArray();

        // 2. Preview sample workbook
        MockMultipartFile sampleFile = new MockMultipartFile(
                "file", "sample.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", sampleBytes);
        MvcResult previewRes = mvc.perform(multipart("/api/projects/" + pid + "/import/preview")
                .file(sampleFile).param("mode", "CREATE_OR_UPDATE")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(previewRes.getResponse().getStatus()).as(previewRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode previewJson = json.readTree(previewRes.getResponse().getContentAsString());
        assertThat(previewJson.get("report").get("valid").asInt()).isGreaterThan(0);

        // 3. Viewer cannot import
        MvcResult viewerForbidden = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(sampleFile).param("mode", "CREATE_OR_UPDATE")
                .header("Authorization", "Bearer " + viewerToken)).andReturn();
        assertThat(viewerForbidden.getResponse().getStatus()).isEqualTo(403);

        // 4. Execute sample workbook import with idempotency key
        String idemKey = "idem-" + UUID.randomUUID();
        MvcResult execRes = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(sampleFile).param("mode", "CREATE_OR_UPDATE").param("idempotencyKey", idemKey)
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(execRes.getResponse().getStatus()).as(execRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode execJson = json.readTree(execRes.getResponse().getContentAsString());
        assertThat(execJson.get("job").get("status").asText()).isIn("COMPLETED", "PARTIAL");
        assertThat(execJson.get("job").get("newCount").asInt()).isGreaterThanOrEqualTo(5);

        // Retry with same idempotencyKey does not create duplicate records
        MvcResult retryRes = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(sampleFile).param("mode", "CREATE_OR_UPDATE").param("idempotencyKey", idemKey)
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(retryRes.getResponse().getStatus()).isEqualTo(200);
        assertThat(json.readTree(retryRes.getResponse().getContentAsString()).get("job").get("id").asLong())
                .isEqualTo(execJson.get("job").get("id").asLong());

        // 5. Export entire project and verify re-import in UPDATE_EXISTING mode creates 0 new records
        MvcResult exportAllRes = mvc.perform(get("/api/projects/" + pid + "/export/excel?scope=ALL")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(exportAllRes.getResponse().getStatus()).isEqualTo(200);
        byte[] exportedBytes = exportAllRes.getResponse().getContentAsByteArray();

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(exportedBytes))) {
            Sheet usersSheet = wb.getSheet("Users_Assignments");
            assertThat(usersSheet).isNotNull();
            Row header = usersSheet.getRow(0);
            for (int c = 0; c < header.getLastCellNum(); c++) {
                String h = header.getCell(c).getStringCellValue().toLowerCase();
                assertThat(h).doesNotContain("password").doesNotContain("token").doesNotContain("secret");
            }
        }

        MockMultipartFile exportedFile = new MockMultipartFile(
                "file", "export.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", exportedBytes);
        MvcResult updateRes = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(exportedFile).param("mode", "UPDATE_EXISTING")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(updateRes.getResponse().getStatus()).as(updateRes.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(updateRes.getResponse().getContentAsString()).get("job").get("newCount").asInt())
                .isEqualTo(0);

        // 6. CREATE_NEW rejects already-imported external keys and produces downloadable error report
        MvcResult dupRes = mvc.perform(multipart("/api/projects/" + pid + "/import/execute")
                .file(sampleFile).param("mode", "CREATE_NEW")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(dupRes.getResponse().getStatus()).isEqualTo(200);
        long dupJobId = json.readTree(dupRes.getResponse().getContentAsString()).get("job").get("id").asLong();
        assertThat(json.readTree(dupRes.getResponse().getContentAsString()).get("report").get("reject").asInt())
                .isGreaterThan(0);

        MvcResult errReportRes = mvc.perform(get("/api/projects/" + pid + "/import/jobs/" + dupJobId + "/errors")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(errReportRes.getResponse().getStatus()).isEqualTo(200);
        try (Workbook errWb = new XSSFWorkbook(new ByteArrayInputStream(errReportRes.getResponse().getContentAsByteArray()))) {
            assertThat(errWb.getNumberOfSheets()).isGreaterThan(0);
        }

        // 7. Scoped BUGS export & outsider denied on private project
        MvcResult bugsExport = mvc.perform(get("/api/projects/" + pid + "/export/excel?scope=BUGS")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(bugsExport.getResponse().getStatus()).isEqualTo(200);

        MvcResult privProj = mvc.perform(post("/api/projects").header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "name", "IE Private " + UUID.randomUUID(),
                        "methodology", Lookups.METHOD_SCRUM,
                        "viewState", Lookups.VS_PRIVATE)))).andReturn();
        long privId = json.readTree(privProj.getResponse().getContentAsString()).get("id").asLong();
        MvcResult outsiderExport = mvc.perform(get("/api/projects/" + privId + "/export/excel?scope=ALL")
                .header("Authorization", "Bearer " + outsiderToken)).andReturn();
        assertThat(outsiderExport.getResponse().getStatus()).isIn(403, 404);
    }

    @Test
    void invalidParentAndBrokenWorkbookProduceValidationErrors() throws Exception {
        Long pid = createScrumProject();
        byte[] badBytes;
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet stories = wb.createSheet("Stories");
            Row h = stories.createRow(0);
            h.createCell(0).setCellValue("External Key");
            h.createCell(1).setCellValue("Parent Key");
            h.createCell(2).setCellValue("Summary");
            h.createCell(3).setCellValue("Description");
            Row r = stories.createRow(1);
            r.createCell(0).setCellValue("STORY-BAD-1");
            r.createCell(1).setCellValue("MISSING-EPIC-999");
            r.createCell(2).setCellValue("Orphan story");
            r.createCell(3).setCellValue("Orphan story description");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            badBytes = out.toByteArray();
        }
        MockMultipartFile badFile = new MockMultipartFile(
                "file", "bad.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", badBytes);
        MvcResult previewRes = mvc.perform(multipart("/api/projects/" + pid + "/import/preview")
                .file(badFile).param("mode", "CREATE_NEW")
                .header("Authorization", "Bearer " + adminToken)).andReturn();
        assertThat(previewRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode report = json.readTree(previewRes.getResponse().getContentAsString()).get("report");
        assertThat(report.get("reject").asInt()).isGreaterThan(0);
        assertThat(report.get("missingParents").size()).isGreaterThan(0);
    }
}
