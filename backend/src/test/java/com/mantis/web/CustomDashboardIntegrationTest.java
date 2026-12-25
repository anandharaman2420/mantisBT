package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import com.mantis.domain.Project;
import com.mantis.domain.User;
import com.mantis.repo.DashboardRepository;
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

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Custom dashboards, widgets, sharing/layout, templates and query preview. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CustomDashboardIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:phase11-dash-" + UUID.randomUUID()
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
    @Autowired DashboardRepository dashboards;
    @Autowired PasswordEncoder encoder;

    String adminToken, managerToken, devToken, reporterToken, viewerToken, outsiderToken;
    Long managerId, devId, reporterId, viewerId, outsiderId;

    @BeforeAll
    void setUp() throws Exception {
        managerId = user("d-mgr", Lookups.MANAGER).getId();
        devId = user("d-dev", Lookups.DEVELOPER).getId();
        reporterId = user("d-rep", Lookups.REPORTER).getId();
        viewerId = user("d-view", Lookups.VIEWER).getId();
        outsiderId = user("d-out", Lookups.VIEWER).getId();
        adminToken = login("administrator", "root");
        managerToken = login("d-mgr", "secret1");
        devToken = login("d-dev", "secret1");
        reporterToken = login("d-rep", "secret1");
        viewerToken = login("d-view", "secret1");
        outsiderToken = login("d-out", "secret1");
    }

    private User user(String username, int level) {
        return users.findByUsername(username).orElseGet(() -> {
            User u = new User();
            u.setUsername(username); u.setRealname(username);
            u.setEmail(username + "@example.com");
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
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private Long createProject(String token, String name, int methodology, int viewState) throws Exception {
        Map<String, Object> body = Map.of("name", name + " " + UUID.randomUUID(),
                "methodology", methodology, "viewState", viewState);
        MvcResult r = postJson(token, "/api/projects", body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return tree(r).get("id").asLong();
    }

    private Long publicProject(int methodology) throws Exception {
        Long projectId = createProject(adminToken, "D11 Public", methodology, Lookups.VS_PUBLIC);
        Project project = projects.findById(projectId).orElseThrow();
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("d-mgr").orElseThrow(), Lookups.MANAGER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("d-dev").orElseThrow(), Lookups.DEVELOPER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("d-rep").orElseThrow(), Lookups.REPORTER);
        com.mantis.test.ProjectAccessTestSupport.grant(organizationMembers, projectUsers, project,
                users.findByUsername("d-view").orElseThrow(), Lookups.VIEWER);
        return projectId;
    }

    private Long createIssue(String token, Long pid, String summary, Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("projectId", pid);
        body.put("summary", summary);
        body.put("description", "description " + summary);
        if (extra != null) body.putAll(extra);
        MvcResult r = postJson(token, "/api/issues", body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return tree(r).get("id").asLong();
    }

    private MvcResult getJson(String token, String url) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + token)).andReturn();
    }

    private MvcResult postJson(String token, String url, Object body) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "{}" : json.writeValueAsString(body))).andReturn();
    }

    private MvcResult putJson(String token, String url, Object body) throws Exception {
        return mvc.perform(put(url).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "{}" : json.writeValueAsString(body))).andReturn();
    }

    private MvcResult deleteReq(String token, String url) throws Exception {
        return mvc.perform(delete(url).header("Authorization", "Bearer " + token)).andReturn();
    }

    private JsonNode tree(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private JsonNode createDashboard(String token, Long pid, Object form) throws Exception {
        MvcResult r = postJson(token, "/api/projects/" + pid + "/dashboards", form);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return tree(r);
    }

    private Map<String, Object> dashboardForm(String name, String visibility, Integer viewAccess,
                                              Boolean isDefault, String templateKey) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        if (visibility != null) m.put("visibility", visibility);
        if (viewAccess != null) m.put("viewAccessLevel", viewAccess);
        if (isDefault != null) m.put("isDefault", isDefault);
        if (templateKey != null) m.put("templateKey", templateKey);
        return m;
    }

    @Test
    void dashboardShareRejectsForeignOrganizationMemberWhileAllowingSameOrganizationMember() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        JsonNode created = createDashboard(devToken, pid,
                dashboardForm("Tenant share check " + UUID.randomUUID(), "PRIVATE", null, null, null));
        Long dashboardId = created.get("id").asLong();

        MvcResult sameOrg = putJson(devToken, "/api/dashboards/" + dashboardId + "/shares",
                Map.of("shares", List.of(Map.of("userId", viewerId, "accessLevel", Lookups.VIEWER))));
        assertThat(sameOrg.getResponse().getStatus()).as(sameOrg.getResponse().getContentAsString()).isEqualTo(200);

        String suffix = UUID.randomUUID().toString();
        Organization foreign = new Organization();
        foreign.setName("Foreign share org " + suffix);
        foreign.setSlug("foreign-share-" + suffix);
        foreign = organizations.saveAndFlush(foreign);
        User foreignUser = new User();
        foreignUser.setUsername("foreign-share-user-" + suffix);
        foreignUser.setRealname("Foreign Share User");
        foreignUser.setEmail("foreign-share-" + suffix + "@example.com");
        foreignUser.setPassword(encoder.encode("secret1"));
        foreignUser.setAccessLevel(Lookups.VIEWER);
        foreignUser = users.saveAndFlush(foreignUser);
        OrganizationMember membership = new OrganizationMember();
        membership.setOrganization(foreign);
        membership.setUser(foreignUser);
        membership.setRole(OrganizationRole.MEMBER);
        organizationMembers.saveAndFlush(membership);

        MvcResult crossOrg = putJson(devToken, "/api/dashboards/" + dashboardId + "/shares",
                Map.of("shares", List.of(Map.of("userId", foreignUser.getId(), "accessLevel", Lookups.VIEWER))));
        assertThat(crossOrg.getResponse().getStatus()).as(crossOrg.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(dashboards.findById(dashboardId).orElseThrow()).isNotNull();
    }

    private Map<String, Object> widgetForm(String type, String title, Object query, String visualization,
                                           Object config, Integer position, Integer width, Integer height,
                                           Integer refreshSeconds) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("widgetType", type);
        m.put("title", title);
        if (query != null) m.put("query", query);
        if (visualization != null) m.put("visualization", visualization);
        if (config != null) m.put("config", config);
        if (position != null) m.put("position", position);
        if (width != null) m.put("width", width);
        if (height != null) m.put("height", height);
        if (refreshSeconds != null) m.put("refreshSeconds", refreshSeconds);
        return m;
    }

    private JsonNode createWidget(String token, Long dashboardId, Object form) throws Exception {
        MvcResult r = postJson(token, "/api/dashboards/" + dashboardId + "/widgets", form);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return tree(r);
    }

    // ================================================================ templates, CRUD, defaults, duplicate

    @Test
    void basicProjectsCannotUseAgileCustomDashboards() throws Exception {
        Long basic = publicProject(Lookups.METHOD_BASIC);
        assertThat(getJson(viewerToken, "/api/projects/" + basic + "/dashboards")
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(postJson(viewerToken, "/api/projects/" + basic + "/dashboards",
                dashboardForm("Basic dashboard", "PRIVATE", null, null, null))
                .getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void templatesCatalogCrudDefaultsDuplicateAndValidation() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        Long other = publicProject(Lookups.METHOD_SCRUM);

        // templates
        MvcResult tRes = getJson(viewerToken, "/api/projects/" + pid + "/dashboard-templates");
        assertThat(tRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode templates = tree(tRes);
        assertThat(templates.size()).isEqualTo(4);
        List<String> keys = new ArrayList<>();
        templates.forEach(t -> keys.add(t.get("key").asText()));
        assertThat(keys).containsExactly("delivery-overview", "bug-triage", "sprint-health", "project-status");
        templates.forEach(t -> assertThat(t.get("widgets").size()).isGreaterThanOrEqualTo(3));

        // catalog
        JsonNode catalog = tree(getJson(viewerToken, "/api/widgets/catalog"));
        assertThat(catalog.size()).isEqualTo(12);
        List<String> catalogKeys = new ArrayList<>();
        catalog.forEach(c -> catalogKeys.add(c.get("key").asText()));
        assertThat(catalogKeys).contains("open-by-status", "bug-aging", "created-trend", "kpi-total",
                "issue-table", "sprint-issues", "epic-issues");
        for (JsonNode item : catalog) {
            assertThat(item.get("widgetType").asText()).isNotBlank();
            assertThat(item.get("visualization").asText()).isNotBlank();
            assertThat(item.get("defaultConfig").isObject()).isTrue();
        }

        // viewer can create a private dashboard and owns it; cannot publish to the whole project
        JsonNode vd = createDashboard(viewerToken, pid, dashboardForm("Viewer private", "PRIVATE", null, null, null));
        long viewerDash = vd.get("id").asLong();
        assertThat(vd.get("projectId").asLong()).isEqualTo(pid);
        assertThat(vd.get("owner").get("username").asText()).isEqualTo("d-view");
        assertThat(vd.get("visibility").asText()).isEqualTo("PRIVATE");
        assertThat(vd.get("viewAccessLevel").asInt()).isEqualTo(Lookups.VIEWER);
        assertThat(vd.get("isDefault").asBoolean()).isFalse();
        assertThat(vd.get("layoutJson").asText()).isEqualTo("[]");
        assertThat(vd.get("canEdit").asBoolean()).isTrue();
        assertThat(vd.get("canDelete").asBoolean()).isTrue();
        assertThat(vd.get("widgetCount").asInt()).isZero();
        assertThat(vd.get("shares").size()).isZero();
        assertThat(vd.get("createdAt").isNull()).isFalse();
        assertThat(vd.get("updatedAt").isNull()).isFalse();
        assertThat(putJson(viewerToken, "/api/dashboards/" + viewerDash,
                dashboardForm("Nope", "PROJECT", null, null, null)).getResponse().getStatus()).isEqualTo(403);

        // manager publishes a dashboard with a minimum view level (reporter): viewer cannot see it, reporter can
        JsonNode published = createDashboard(managerToken, pid,
                dashboardForm("Published", "PROJECT", Lookups.REPORTER, false, null));
        long publishedId = published.get("id").asLong();
        assertThat(getJson(viewerToken, "/api/dashboards/" + publishedId).getResponse().getStatus()).isEqualTo(404);
        JsonNode reporterView = tree(getJson(reporterToken, "/api/dashboards/" + publishedId));
        assertThat(reporterView.get("visibility").asText()).isEqualTo("PROJECT");
        assertThat(reporterView.get("viewAccessLevel").asInt()).isEqualTo(Lookups.REPORTER);
        assertThat(reporterView.get("canEdit").asBoolean()).isFalse();
        assertThat(putJson(reporterToken, "/api/dashboards/" + publishedId,
                dashboardForm("Hijack", null, null, null, null)).getResponse().getStatus()).isEqualTo(403);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/dashboards")).toString())
                .doesNotContain("Published");
        assertThat(tree(getJson(reporterToken, "/api/projects/" + pid + "/dashboards")).toString())
                .contains("Published");

        // template application creates widgets, validates the template key and injects the project
        Map<String, Object> templateForm = dashboardForm("Delivery", "PRIVATE", null, true, "delivery-overview");
        templateForm.put("description", "From template");
        JsonNode tmplDash = createDashboard(devToken, pid, templateForm);
        long tmplId = tmplDash.get("id").asLong();
        assertThat(tmplDash.get("templateKey").asText()).isEqualTo("delivery-overview");
        assertThat(tmplDash.get("widgetCount").asInt()).isEqualTo(4);
        assertThat(tmplDash.get("isDefault").asBoolean()).isTrue();
        JsonNode tmplWidgets = tree(getJson(devToken, "/api/dashboards/" + tmplId + "/widgets"));
        assertThat(tmplWidgets.size()).isEqualTo(4);
        assertThat(tmplWidgets.get(0).get("widgetType").asText()).isEqualTo("KPI");
        assertThat(tmplWidgets.get(0).get("query").get("projectId").asLong()).isEqualTo(pid);
        assertThat(tmplWidgets.get(0).get("refreshSeconds").asInt()).isEqualTo(300);
        for (int i = 0; i < 4; i++) assertThat(tmplWidgets.get(i).get("position").asInt()).isEqualTo(i);
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards",
                dashboardForm("Bad template", null, null, null, "no-such-template")).getResponse().getStatus())
                .isEqualTo(400);
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards",
                dashboardForm("   ", null, null, null, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards",
                dashboardForm("Bad visibility", "PUBLIC", null, null, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards",
                dashboardForm("Bad view level", null, 1, null, null)).getResponse().getStatus()).isEqualTo(400);
        Map<String, Object> badLayout = dashboardForm("Bad layout", null, null, null, null);
        badLayout.put("layoutJson", "{not an array");
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards", badLayout)
                .getResponse().getStatus()).isEqualTo(400);
        Map<String, Object> objectLayout = dashboardForm("Object layout", null, null, null, null);
        objectLayout.put("layoutJson", "{\"a\":1}");
        assertThat(postJson(devToken, "/api/projects/" + pid + "/dashboards", objectLayout)
                .getResponse().getStatus()).isEqualTo(400);

        // update + project visibility with view level
        Map<String, Object> upd = new LinkedHashMap<>();
        upd.put("name", "Delivery Renamed");
        upd.put("description", "Updated description");
        upd.put("visibility", "PROJECT");
        upd.put("viewAccessLevel", Lookups.REPORTER);
        MvcResult updRes = putJson(devToken, "/api/dashboards/" + tmplId, upd);
        assertThat(updRes.getResponse().getStatus()).as(updRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode updated = tree(updRes);
        assertThat(updated.get("name").asText()).isEqualTo("Delivery Renamed");
        assertThat(updated.get("description").asText()).isEqualTo("Updated description");
        assertThat(updated.get("visibility").asText()).isEqualTo("PROJECT");
        assertThat(updated.get("viewAccessLevel").asInt()).isEqualTo(Lookups.REPORTER);
        assertThat(getJson(viewerToken, "/api/dashboards/" + tmplId).getResponse().getStatus()).isEqualTo(404);
        assertThat(tree(getJson(reporterToken, "/api/dashboards/" + tmplId)).get("canEdit").asBoolean()).isFalse();

        // default dashboard semantics: setting a new default clears the previous one (create and update)
        JsonNode d1 = createDashboard(managerToken, pid, dashboardForm("Default A", "PRIVATE", null, false, null));
        JsonNode d2 = createDashboard(managerToken, pid, dashboardForm("Default B", "PRIVATE", null, true, null));
        assertThat(d2.get("isDefault").asBoolean()).isTrue();
        assertThat(tree(getJson(managerToken, "/api/dashboards/" + d1.get("id").asLong()))
                .get("isDefault").asBoolean()).isFalse();
        JsonNode d3 = createDashboard(managerToken, pid, dashboardForm("Default C", "PRIVATE", null, true, null));
        assertThat(d3.get("isDefault").asBoolean()).isTrue();
        assertThat(tree(getJson(managerToken, "/api/dashboards/" + d2.get("id").asLong()))
                .get("isDefault").asBoolean()).isFalse();
        MvcResult setDefault = putJson(managerToken, "/api/dashboards/" + d1.get("id").asLong() + "/default", Map.of());
        assertThat(setDefault.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(setDefault).get("isDefault").asBoolean()).isTrue();
        assertThat(tree(getJson(managerToken, "/api/dashboards/" + d3.get("id").asLong()))
                .get("isDefault").asBoolean()).isFalse();
        MvcResult unset = putJson(managerToken, "/api/dashboards/" + d1.get("id").asLong() + "/default",
                Map.of("isDefault", false));
        assertThat(tree(unset).get("isDefault").asBoolean()).isFalse();
        MvcResult updDefault = putJson(managerToken, "/api/dashboards/" + d2.get("id").asLong(),
                dashboardForm(null, null, null, true, null));
        assertThat(updDefault.getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(updDefault).get("isDefault").asBoolean()).isTrue();
        assertThat(tree(getJson(managerToken, "/api/dashboards/" + d1.get("id").asLong()))
                .get("isDefault").asBoolean()).isFalse();

        // duplicate copies layout + widgets; projectId can target another accessible project
        JsonNode dup = tree(postJson(devToken, "/api/dashboards/" + tmplId + "/duplicate", null));
        assertThat(dup.get("name").asText()).startsWith("Copy of Delivery Renamed");
        assertThat(dup.get("projectId").asLong()).isEqualTo(pid);
        assertThat(dup.get("owner").get("username").asText()).isEqualTo("d-dev");
        assertThat(dup.get("visibility").asText()).isEqualTo("PRIVATE");
        assertThat(dup.get("isDefault").asBoolean()).isFalse();
        assertThat(dup.get("widgetCount").asInt()).isEqualTo(4);
        JsonNode dupWidgets = tree(getJson(devToken, "/api/dashboards/" + dup.get("id").asLong() + "/widgets"));
        assertThat(dupWidgets.size()).isEqualTo(4);
        for (int i = 0; i < 4; i++) {
            assertThat(dupWidgets.get(i).get("id").asLong()).isNotEqualTo(tmplWidgets.get(i).get("id").asLong());
            assertThat(dupWidgets.get(i).get("title").asText()).isEqualTo(tmplWidgets.get(i).get("title").asText());
        }
        JsonNode dupOther = tree(postJson(managerToken, "/api/dashboards/" + tmplId + "/duplicate?projectId=" + other, null));
        assertThat(dupOther.get("projectId").asLong()).isEqualTo(other);
        assertThat(dupOther.get("widgetCount").asInt()).isEqualTo(4);

        // delete permissions: manager can edit but only owner/admin can delete
        assertThat(deleteReq(managerToken, "/api/dashboards/" + tmplId).getResponse().getStatus()).isEqualTo(403);
        assertThat(deleteReq(devToken, "/api/dashboards/" + dup.get("id").asLong()).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(getJson(devToken, "/api/dashboards/" + dup.get("id").asLong()).getResponse().getStatus())
                .isEqualTo(404);
        assertThat(deleteReq(devToken, "/api/dashboards/" + tmplId).getResponse().getStatus()).isEqualTo(200);
        assertThat(getJson(devToken, "/api/dashboards/" + tmplId).getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(devToken, "/api/dashboards/" + tmplId + "/widgets").getResponse().getStatus())
                .isEqualTo(404);

        // unknown dashboard id
        assertThat(getJson(devToken, "/api/dashboards/9999999").getResponse().getStatus()).isEqualTo(404);
        assertThat(deleteReq(devToken, "/api/dashboards/9999999").getResponse().getStatus()).isEqualTo(404);
        assertThat(duplicateOfUnknown(devToken)).isTrue();
    }

    private boolean duplicateOfUnknown(String token) throws Exception {
        return postJson(token, "/api/dashboards/9999999/duplicate", null).getResponse().getStatus() == 404;
    }

    // ================================================================ sharing, layout, isolation, widget limits

    @Test
    void sharingLayoutIsolationAndWidgetLimits() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);

        JsonNode dash = createDashboard(devToken, pid, dashboardForm("Shared dashboard", "PRIVATE", null, null, null));
        long id = dash.get("id").asLong();
        JsonNode w1 = createWidget(devToken, id, widgetForm("KPI", "Total", Map.of(), "KPI",
                Map.of("metric", "count"), 0, 6, 2, 60));
        assertThat(w1.get("refreshSeconds").asInt()).isEqualTo(60);
        assertThat(w1.get("position").asInt()).isZero();
        assertThat(w1.get("width").asInt()).isEqualTo(6);
        assertThat(w1.get("height").asInt()).isEqualTo(2);
        JsonNode w2 = createWidget(devToken, id, widgetForm("CHART", "By status", Map.of(), "BAR",
                Map.of("groupBy", "status", "metric", "count"), 1, 6, 4, null));
        assertThat(w2.get("refreshSeconds").asInt()).isEqualTo(300);

        // private dashboard is invisible to viewer until shared
        assertThat(getJson(viewerToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(viewerToken, "/api/dashboards/" + id + "/widgets").getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(viewerToken, "/api/widgets/" + w1.get("id").asLong() + "/data")
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/dashboards")).toString())
                .doesNotContain("Shared dashboard");

        // share with viewer (read-only) + role share for reporters; validation
        Map<String, Object> sharesBody = Map.of("shares", List.of(
                Map.of("userId", viewerId, "accessLevel", Lookups.VIEWER, "canEdit", false),
                Map.of("accessLevel", Lookups.REPORTER, "canEdit", false)));
        MvcResult shareRes = putJson(devToken, "/api/dashboards/" + id + "/shares", sharesBody);
        assertThat(shareRes.getResponse().getStatus()).as(shareRes.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode shares = tree(shareRes).get("shares");
        assertThat(shares.size()).isEqualTo(2);
        assertThat(shares.toString()).contains("d-view", "canEdit\":false");

        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of(
                Map.of("userId", viewerId, "accessLevel", 5)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of(
                Map.of("userId", viewerId, "accessLevel", 10),
                Map.of("userId", viewerId, "accessLevel", 10)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of(
                Map.of("accessLevel", 10), Map.of("accessLevel", 10)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of(
                Map.of("userId", 9999999L, "accessLevel", 10)))).getResponse().getStatus()).isEqualTo(400);

        // viewer can view dashboard/widgets/data, cannot edit, layout, share or delete
        JsonNode viewerGet = tree(getJson(viewerToken, "/api/dashboards/" + id));
        assertThat(viewerGet.get("canEdit").asBoolean()).isFalse();
        assertThat(viewerGet.get("canDelete").asBoolean()).isFalse();
        assertThat(viewerGet.get("shares").size()).isZero();
        assertThat(getJson(viewerToken, "/api/dashboards/" + id + "/widgets").getResponse().getStatus())
                .isEqualTo(200);
        assertThat(getJson(viewerToken, "/api/widgets/" + w1.get("id").asLong() + "/data")
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/dashboards")).toString())
                .contains("Shared dashboard");
        assertThat(putJson(viewerToken, "/api/dashboards/" + id,
                dashboardForm("Nope", null, null, null, null)).getResponse().getStatus()).isEqualTo(403);
        assertThat(putJson(viewerToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of()))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(postJson(viewerToken, "/api/dashboards/" + id + "/widgets",
                widgetForm("KPI", "Nope", Map.of(), "KPI", Map.of(), 2, 4, 2, null))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(deleteReq(viewerToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(403);
        // reporter role share (viewer level) matches reporter
        assertThat(getJson(reporterToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(200);
        // outsider (public project, level 10) is below the reporter role share
        assertThat(getJson(outsiderToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(404);

        // layout update: reorder/resize, validation, cross-dashboard widget rejected
        Map<String, Object> layout = Map.of("items", List.of(
                Map.of("widgetId", w1.get("id").asLong(), "position", 5, "width", 12, "height", 4),
                Map.of("widgetId", w2.get("id").asLong(), "position", 2, "width", 8, "height", 3)));
        MvcResult layoutRes = putJson(devToken, "/api/dashboards/" + id + "/layout", layout);
        assertThat(layoutRes.getResponse().getStatus()).as(layoutRes.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(tree(layoutRes).get("layoutJson").asText()).contains(
                String.valueOf(w1.get("id").asLong()), "position");
        JsonNode widgetsAfter = tree(getJson(devToken, "/api/dashboards/" + id + "/widgets"));
        assertThat(widgetsAfter.get(0).get("position").asInt()).isEqualTo(2);
        assertThat(widgetsAfter.get(0).get("width").asInt()).isEqualTo(8);
        assertThat(widgetsAfter.get(0).get("height").asInt()).isEqualTo(3);
        assertThat(widgetsAfter.get(1).get("position").asInt()).isEqualTo(5);
        assertThat(widgetsAfter.get(1).get("width").asInt()).isEqualTo(12);
        assertThat(widgetsAfter.get(1).get("height").asInt()).isEqualTo(4);

        assertThat(putJson(devToken, "/api/dashboards/" + id + "/layout", Map.of("items", List.of(
                Map.of("widgetId", w1.get("id").asLong(), "width", 13)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/layout", Map.of("items", List.of(
                Map.of("widgetId", w1.get("id").asLong(), "height", 0)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/layout", Map.of("items", List.of(
                Map.of("position", 1)))).getResponse().getStatus()).isEqualTo(400);
        assertThat(putJson(viewerToken, "/api/dashboards/" + id + "/layout", layout)
                .getResponse().getStatus()).isEqualTo(403);

        // other dashboard widget cannot be placed on this layout
        JsonNode otherDash = createDashboard(devToken, pid, dashboardForm("Other dash", "PRIVATE", null, null, null));
        JsonNode otherW = createWidget(devToken, otherDash.get("id").asLong(),
                widgetForm("KPI", "Other widget", Map.of(), "KPI", Map.of(), 0, 4, 2, null));
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/layout", Map.of("items", List.of(
                Map.of("widgetId", otherW.get("id").asLong(), "position", 0)))).getResponse().getStatus())
                .isEqualTo(400);

        // edit share: viewer may edit when canEdit=true
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares",
                Map.of("shares", List.of(Map.of("userId", viewerId, "accessLevel", 10, "canEdit", true))))
                .getResponse().getStatus()).isEqualTo(200);
        JsonNode viewerEdit = tree(getJson(viewerToken, "/api/dashboards/" + id));
        assertThat(viewerEdit.get("canEdit").asBoolean()).isTrue();
        assertThat(viewerEdit.get("canDelete").asBoolean()).isFalse();
        assertThat(putJson(viewerToken, "/api/dashboards/" + id, dashboardForm("Shared dashboard", null, null, null, null))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(deleteReq(viewerToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(403);

        // clearing shares hides the dashboard again
        assertThat(putJson(devToken, "/api/dashboards/" + id + "/shares", Map.of("shares", List.of()))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(getJson(viewerToken, "/api/dashboards/" + id).getResponse().getStatus()).isEqualTo(404);
        assertThat(tree(getJson(viewerToken, "/api/projects/" + pid + "/dashboards")).toString())
                .doesNotContain("Shared dashboard");

        // private project isolation: non-members cannot list/get/create dashboards or read widget data
        Long priv = createProject(adminToken, "D11 Private", Lookups.METHOD_SCRUM, Lookups.VS_PRIVATE);
        assertThat(putJson(adminToken, "/api/projects/" + priv + "/members",
                Map.of("userId", devId, "accessLevel", Lookups.DEVELOPER)).getResponse().getStatus()).isEqualTo(200);
        JsonNode privDash = createDashboard(devToken, priv, dashboardForm("Private project dash", "PRIVATE", null, null, null));
        long privId = privDash.get("id").asLong();
        JsonNode privW = createWidget(devToken, privId, widgetForm("KPI", "Priv total", Map.of(), "KPI",
                Map.of("metric", "count"), 0, 4, 2, null));
        assertThat(getJson(devToken, "/api/projects/" + priv + "/dashboards").getResponse().getStatus()).isEqualTo(200);
        assertThat(getJson(adminToken, "/api/dashboards/" + privId).getResponse().getStatus()).isEqualTo(200);
        assertThat(getJson(viewerToken, "/api/projects/" + priv + "/dashboards").getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(managerToken, "/api/projects/" + priv + "/dashboards").getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(viewerToken, "/api/dashboards/" + privId).getResponse().getStatus()).isEqualTo(404);
        assertThat(getJson(viewerToken, "/api/widgets/" + privW.get("id").asLong() + "/data")
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(postJson(viewerToken, "/api/projects/" + priv + "/dashboards",
                dashboardForm("Intruder", "PRIVATE", null, null, null)).getResponse().getStatus()).isEqualTo(404);
        assertThat(postJson(viewerToken, "/api/projects/" + priv + "/query/preview", Map.of())
                .getResponse().getStatus()).isEqualTo(404);

        // widget limits + refresh default come from project configuration
        Long limited = publicProject(Lookups.METHOD_SCRUM);
        assertThat(putJson(managerToken, "/api/projects/" + limited + "/config/dashboardDefaults",
                Map.of("maxWidgets", 1, "defaultRefreshSeconds", 123))
                .getResponse().getStatus()).isEqualTo(200);
        JsonNode limitedDash = createDashboard(devToken, limited,
                dashboardForm("Limited", "PRIVATE", null, null, null));
        JsonNode lw = createWidget(devToken, limitedDash.get("id").asLong(),
                widgetForm("KPI", "First", Map.of(), "KPI", Map.of("metric", "count"), 0, 4, 2, null));
        assertThat(lw.get("refreshSeconds").asInt()).isEqualTo(123);
        MvcResult tooMany = postJson(devToken, "/api/dashboards/" + limitedDash.get("id").asLong() + "/widgets",
                widgetForm("KPI", "Second", Map.of(), "KPI", Map.of("metric", "count"), 1, 4, 2, null));
        assertThat(tooMany.getResponse().getStatus()).isEqualTo(400);
        assertThat(tooMany.getResponse().getContentAsString()).contains("maximum number of widgets");
    }

    // ================================================================ widgets, aggregation, preview

    @Test
    void widgetsAggregateVisibleIssuesValidateQueriesAndSupportPreview() throws Exception {
        Long pid = publicProject(Lookups.METHOD_SCRUM);
        Long other = publicProject(Lookups.METHOD_SCRUM);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        Long i1 = createIssue(devToken, pid, "Urgent crash", Map.of("issueType", Lookups.TYPE_BUG,
                "priority", 50, "severity", 70, "storyPoints", 5, "handlerId", devId,
                "dueDate", today.minusDays(20).toString(), "tags", List.of("alpha")));
        Long i2 = createIssue(devToken, pid, "Urgent glitch", Map.of("issueType", Lookups.TYPE_BUG,
                "priority", 50, "severity", 70, "storyPoints", 3,
                "dueDate", today.plusDays(10).toString()));
        Long i3 = createIssue(devToken, pid, "Minor task", Map.of("issueType", Lookups.TYPE_TASK,
                "priority", 10, "severity", 30, "storyPoints", 2, "handlerId", devId));
        Long i4 = createIssue(devToken, pid, "Resolved bug", Map.of("issueType", Lookups.TYPE_BUG,
                "priority", 10, "severity", 30, "storyPoints", 8));
        MvcResult resolved = postJson(managerToken, "/api/issues/" + i4 + "/status",
                Map.of("status", Lookups.RESOLVED, "resolution", Lookups.RES_FIXED));
        assertThat(resolved.getResponse().getStatus()).as(resolved.getResponse().getContentAsString()).isEqualTo(200);
        Long otherIssue = createIssue(devToken, other, "Other project urgent", Map.of("priority", 50, "storyPoints", 100));

        // DUE_DATE based aging configuration
        Map<String, Object> agingCfg = new LinkedHashMap<>();
        agingCfg.put("warningDays", 8); agingCfg.put("highDays", 15); agingCfg.put("criticalDays", 31);
        agingCfg.put("reference", "DUE_DATE"); agingCfg.put("issueTypes", List.of(10));
        agingCfg.put("priorities", List.of(50, 60)); agingCfg.put("statusCategories", List.of("TO_DO", "IN_PROGRESS"));
        agingCfg.put("includeReopened", true);
        assertThat(putJson(managerToken, "/api/projects/" + pid + "/bug-aging/config", agingCfg)
                .getResponse().getStatus()).isEqualTo(200);

        JsonNode dash = createDashboard(devToken, pid,
                dashboardForm("Project delivery", "PROJECT", Lookups.VIEWER, null, null));
        long dashId = dash.get("id").asLong();
        long wKpi = createWidget(devToken, dashId, widgetForm("KPI", "Total visible", Map.of(), "KPI",
                Map.of("metric", "count"), 0, 4, 2, null)).get("id").asLong();
        long wStatus = createWidget(devToken, dashId, widgetForm("CHART", "By status", Map.of(), "BAR",
                Map.of("groupBy", "status", "metric", "count", "maxRows", 20), 1, 6, 4, null)).get("id").asLong();
        long wPriority = createWidget(devToken, dashId, widgetForm("CHART", "Story points by priority",
                Map.of("issueTypes", List.of(10)), "STACKED_BAR",
                Map.of("groupBy", "priority", "metric", "storyPoints", "maxRows", 20), 2, 6, 4, null)).get("id").asLong();
        long wTable = createWidget(devToken, dashId, widgetForm("TABLE", "Bug table",
                Map.of("issueTypes", List.of(10)), "TABLE",
                Map.of("sortBy", "id", "sortDir", "asc", "size", 2,
                        "columns", List.of("id", "summary", "status")), 3, 12, 6, null)).get("id").asLong();
        long wTrend = createWidget(devToken, dashId, widgetForm("TREND", "Created trend", Map.of(), "LINE",
                Map.of("groupBy", "createdDay", "metric", "count", "dateRange", "30d"), 4, 12, 6, null)).get("id").asLong();
        long wAging = createWidget(devToken, dashId, widgetForm("CHART", "Bug aging",
                Map.of("issueTypes", List.of(10)), "BAR",
                Map.of("groupBy", "agingLevel", "metric", "count"), 5, 6, 4, null)).get("id").asLong();
        assertThat(tree(getJson(devToken, "/api/dashboards/" + dashId)).get("widgetCount").asInt()).isEqualTo(6);

        // KPI: database count of visible issues in this project only
        JsonNode kpi = tree(getJson(devToken, "/api/widgets/" + wKpi + "/data"));
        assertThat(kpi.get("widgetType").asText()).isEqualTo("KPI");
        assertThat(kpi.get("visualization").asText()).isEqualTo("KPI");
        assertThat(kpi.get("total").asLong()).isEqualTo(4);
        assertThat(kpi.get("value").asDouble()).isEqualTo(4.0);
        assertThat(kpi.get("warning").isNull()).isTrue();

        // grouped by status: NEW 1, ASSIGNED 2, RESOLVED 1
        JsonNode status = tree(getJson(devToken, "/api/dashboards/" + dashId + "/widgets/" + wStatus + "/data"));
        assertThat(status.get("total").asLong()).isEqualTo(4);
        assertThat(status.get("visualization").asText()).isEqualTo("BAR");
        Map<String, Long> statusCounts = new LinkedHashMap<>();
        Map<String, String> statusLabels = new LinkedHashMap<>();
        for (JsonNode g : status.get("groups")) {
            statusCounts.put(g.get("key").asText(), g.get("count").asLong());
            statusLabels.put(g.get("key").asText(), g.get("label").asText());
        }
        assertThat(statusCounts).containsEntry("10", 1L).containsEntry("50", 2L).containsEntry("80", 1L);
        assertThat(statusLabels).containsEntry("10", "new").containsEntry("50", "assigned")
                .containsEntry("80", "resolved");
        assertThat(statusCounts.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(4);

        // grouped by priority with story-point sum metric (bugs only)
        JsonNode priority = tree(getJson(devToken, "/api/widgets/" + wPriority + "/data"));
        assertThat(priority.get("total").asLong()).isEqualTo(3);
        Map<String, JsonNode> prioGroups = new LinkedHashMap<>();
        for (JsonNode g : priority.get("groups")) prioGroups.put(g.get("key").asText(), g);
        assertThat(prioGroups).containsKeys("50", "10");
        assertThat(prioGroups.get("50").get("count").asLong()).isEqualTo(2);
        assertThat(prioGroups.get("50").get("sum").asDouble()).isEqualTo(8.0);
        assertThat(prioGroups.get("10").get("count").asLong()).isEqualTo(1);
        assertThat(prioGroups.get("10").get("sum").asDouble()).isEqualTo(8.0);
        assertThat(prioGroups.get("50").get("label").asText()).isEqualTo("urgent");

        // table widget pagination/column allow-list/sorting
        JsonNode table = tree(getJson(devToken, "/api/widgets/" + wTable + "/data"));
        assertThat(table.get("widgetType").asText()).isEqualTo("TABLE");
        assertThat(table.get("total").asLong()).isEqualTo(3);
        assertThat(table.get("rows").size()).isEqualTo(2);
        assertThat(table.get("columns").toString()).isEqualTo("[\"id\",\"summary\",\"status\"]");
        assertThat(table.get("rows").get(0).get("id").asLong()).isEqualTo(i1);
        assertThat(table.get("rows").get(1).get("id").asLong()).isEqualTo(i2);
        JsonNode tablePage2 = tree(postJson(devToken, "/api/widgets/" + wTable + "/data",
                Map.of("page", 1, "size", 1, "sortBy", "id", "sortDir", "asc")));
        assertThat(tablePage2.get("rows").size()).isEqualTo(1);
        assertThat(tablePage2.get("rows").get(0).get("id").asLong()).isEqualTo(i2);
        assertThat(tablePage2.get("columns").toString()).contains("summary");

        // trend series is grouped in the database and fills empty buckets
        JsonNode trend = tree(getJson(devToken, "/api/widgets/" + wTrend + "/data"));
        assertThat(trend.get("visualization").asText()).isEqualTo("TREND");
        assertThat(trend.get("total").asLong()).isEqualTo(4);
        assertThat(trend.get("series").size()).isEqualTo(30);
        JsonNode todayPoint = trend.get("series").get(trend.get("series").size() - 1);
        assertThat(todayPoint.get("bucket").asText()).isEqualTo(today.toString());
        assertThat(todayPoint.get("created").asLong()).isEqualTo(4);
        assertThat(todayPoint.get("count").asLong()).isEqualTo(4);
        assertThat(todayPoint.get("resolved").asLong()).isEqualTo(1);

        // aging widget uses configured DUE_DATE thresholds: overdue bug HIGH, due later / no due NORMAL
        JsonNode aging = tree(getJson(devToken, "/api/widgets/" + wAging + "/data"));
        assertThat(aging.get("total").asLong()).isEqualTo(3);
        Map<String, Long> agingCounts = new LinkedHashMap<>();
        List<String> agingOrder = new ArrayList<>();
        for (JsonNode g : aging.get("groups")) {
            agingCounts.put(g.get("key").asText(), g.get("count").asLong());
            agingOrder.add(g.get("key").asText());
        }
        assertThat(agingCounts).containsEntry("HIGH", 1L).containsEntry("NORMAL", 2L);
        assertThat(agingOrder).containsExactly("NORMAL", "HIGH");

        // POST data override: narrower query + metric override
        MvcResult overrideRes = postJson(devToken, "/api/widgets/" + wKpi + "/data",
                Map.of("query", Map.of("issueTypes", List.of(10)), "metric", "storyPoints"));
        assertThat(overrideRes.getResponse().getStatus()).isEqualTo(200);
        JsonNode override = tree(overrideRes);
        assertThat(override.get("total").asLong()).isEqualTo(3);
        assertThat(override.get("value").asDouble()).isEqualTo(16.0);
        MvcResult overrideCount = postJson(devToken, "/api/widgets/" + wKpi + "/data",
                Map.of("query", Map.of("priority", 50)));
        assertThat(tree(overrideCount).get("value").asDouble()).isEqualTo(2.0);
        // wrong dashboard id for a widget
        assertThat(getJson(devToken, "/api/dashboards/9999999/widgets/" + wKpi + "/data")
                .getResponse().getStatus()).isEqualTo(404);

        // query preview uses the same filter engine and project scope
        Map<String, Object> previewReq = new LinkedHashMap<>();
        previewReq.put("criteria", Map.of("priority", 50));
        previewReq.put("groupBy", "status");
        previewReq.put("metric", "count");
        previewReq.put("size", 10);
        MvcResult previewRes = postJson(viewerToken, "/api/projects/" + pid + "/query/preview", previewReq);
        assertThat(previewRes.getResponse().getStatus()).as(previewRes.getResponse().getContentAsString())
                .isEqualTo(200);
        JsonNode preview = tree(previewRes);
        assertThat(preview.get("count").asLong()).isEqualTo(2);
        assertThat(preview.get("sample").size()).isEqualTo(2);
        assertThat(preview.get("groups").size()).isEqualTo(2);
        assertThat(preview.toString()).doesNotContain("Other project urgent");
        assertThat(preview.get("warning").isNull()).isTrue();
        assertThat(postJson(viewerToken, "/api/projects/" + pid + "/query/preview",
                Map.of("groupBy", "status", "metric", "count")).getResponse().getStatus()).isEqualTo(200);
        assertThat(postJson(viewerToken, "/api/projects/" + pid + "/query/preview",
                Map.of("groupBy", "rawSql; drop table")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/projects/" + pid + "/query/preview",
                Map.of("groupBy", "status", "metric", "sum(password)")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/projects/" + pid + "/query/preview",
                Map.of("dateRange", "bogus-range")).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(viewerToken, "/api/projects/" + pid + "/query/preview",
                Map.of("dateRange", "99999d")).getResponse().getStatus()).isEqualTo(400);

        // dashboard/widget configuration validation (no raw SQL, no cross-project query)
        long checkW = wKpi;
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "SQL", Map.of("rawSql", "select * from mantis_user_table"), "KPI",
                        Map.of(), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Cross project", Map.of("projectId", other), "KPI",
                        Map.of(), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad status", Map.of("status", List.of(999)), "KPI",
                        Map.of(), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad group", Map.of(), "KPI",
                        Map.of("groupBy", "password"), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad metric", Map.of(), "KPI",
                        Map.of("metric", "avg(password)"), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad column", Map.of(), "TABLE",
                        Map.of("columns", List.of("password")), 6, 4, 2, null)).getResponse().getStatus())
                .isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad maxRows", Map.of(), "TABLE",
                        Map.of("maxRows", 0), 6, 4, 2, null)).getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("BOGUS", "Bad type", Map.of(), "KPI", Map.of(), 6, 4, 2, null))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad width", Map.of(), "KPI", Map.of(), 6, 13, 2, null))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad height", Map.of(), "KPI", Map.of(), 6, 4, 0, null))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "Bad refresh", Map.of(), "KPI", Map.of(), 6, 4, 2, 90000))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", " ", Map.of(), "KPI", Map.of(), 6, 4, 2, null))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/widgets/" + checkW + "/data", Map.of("metric", "badMetric"))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/widgets/" + checkW + "/data", Map.of("groupBy", "badGroup"))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postJson(devToken, "/api/widgets/" + checkW + "/data", Map.of("visualization", "SQL"))
                .getResponse().getStatus()).isEqualTo(400);

        // update widget + verify persistence, then delete
        MvcResult updWidget = putJson(devToken, "/api/widgets/" + wTable, widgetForm("CHART", "Renamed table",
                Map.of("issueTypes", List.of(10)), "PIE", Map.of("groupBy", "priority", "metric", "count"),
                7, 8, 3, 45));
        assertThat(updWidget.getResponse().getStatus()).as(updWidget.getResponse().getContentAsString())
                .isEqualTo(200);
        JsonNode uw = tree(updWidget);
        assertThat(uw.get("title").asText()).isEqualTo("Renamed table");
        assertThat(uw.get("widgetType").asText()).isEqualTo("CHART");
        assertThat(uw.get("visualization").asText()).isEqualTo("PIE");
        assertThat(uw.get("position").asInt()).isEqualTo(7);
        assertThat(uw.get("width").asInt()).isEqualTo(8);
        assertThat(uw.get("height").asInt()).isEqualTo(3);
        assertThat(uw.get("refreshSeconds").asInt()).isEqualTo(45);
        assertThat(deleteReq(devToken, "/api/widgets/" + wTable).getResponse().getStatus()).isEqualTo(200);
        assertThat(getJson(devToken, "/api/widgets/" + wTable + "/data").getResponse().getStatus()).isEqualTo(404);
        assertThat(tree(getJson(devToken, "/api/dashboards/" + dashId)).get("widgetCount").asInt()).isEqualTo(5);
        assertThat(deleteReq(devToken, "/api/widgets/9999999").getResponse().getStatus()).isEqualTo(404);

        // widget queries reuse issue visibility: private issues are counted only for users who can see them
        Long privateIssue = createIssue(devToken, pid, "Private issue", Map.of("viewState", Lookups.VS_PRIVATE));
        assertThat(privateIssue).isNotEqualTo(otherIssue);
        JsonNode devKpi = tree(getJson(devToken, "/api/widgets/" + wKpi + "/data"));
        JsonNode viewerKpi = tree(getJson(viewerToken, "/api/widgets/" + wKpi + "/data"));
        assertThat(devKpi.get("total").asLong()).isEqualTo(5);
        assertThat(devKpi.get("value").asDouble()).isEqualTo(5.0);
        assertThat(viewerKpi.get("total").asLong()).isEqualTo(4);
        assertThat(viewerKpi.get("value").asDouble()).isEqualTo(4.0);

        // viewer can access data of the project-wide dashboard but cannot create/modify widgets
        assertThat(postJson(viewerToken, "/api/dashboards/" + dashId + "/widgets",
                widgetForm("KPI", "No edit", Map.of(), "KPI", Map.of(), 9, 4, 2, null))
                .getResponse().getStatus()).isEqualTo(403);
        assertThat(putJson(viewerToken, "/api/widgets/" + wKpi, widgetForm("KPI", "No edit", Map.of(), "KPI",
                Map.of(), 0, 4, 2, null)).getResponse().getStatus()).isEqualTo(403);
        assertThat(deleteReq(viewerToken, "/api/widgets/" + wKpi).getResponse().getStatus()).isEqualTo(403);
        assertThat(i3).isNotEqualTo(i1);
    }
}
