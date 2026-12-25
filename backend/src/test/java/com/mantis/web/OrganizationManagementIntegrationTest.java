package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.repo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrganizationManagementIntegrationTest {
    private static final String DATABASE = "org-management-" + UUID.randomUUID();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:" + DATABASE
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired OrganizationRepository organizations;
    @Autowired OrganizationMemberRepository memberships;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired ProjectUserRepository projectUsers;
    @Autowired IssueRepository issues;
    @Autowired PasswordEncoder passwords;

    private Organization orgA;
    private Organization orgB;
    private User owner;
    private User admin;
    private User member;
    private User platformAdmin;
    private String ownerToken;
    private String adminToken;
    private String memberToken;
    private String platformToken;

    @BeforeEach
    void setUp() throws Exception {
        String suffix = UUID.randomUUID().toString();
        orgA = organization("Org A " + suffix, "org-a-" + suffix);
        orgB = organization("Org B " + suffix, "org-b-" + suffix);
        owner = user("org-owner-" + suffix, false);
        admin = user("org-admin-" + suffix, false);
        member = user("org-member-" + suffix, false);
        platformAdmin = user("platform-admin-" + suffix, true);
        membership(orgA, owner, OrganizationRole.OWNER, true);
        membership(orgA, admin, OrganizationRole.ADMIN, true);
        membership(orgA, member, OrganizationRole.MEMBER, true);
        membership(orgB, member, OrganizationRole.MEMBER, true);
        ownerToken = login(owner);
        adminToken = login(admin);
        String memberLogin = login(member);
        MvcResult memberSwitch = mvc.perform(post("/api/auth/switch-organization")
                        .header("Authorization", "Bearer " + memberLogin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"organizationId\":" + orgA.getId() + "}"))
                .andExpect(status().isOk()).andReturn();
        memberToken = json.readTree(memberSwitch.getResponse().getContentAsString()).path("token").asText();
        platformToken = login(platformAdmin);
    }

    @Test
    void organizationListDetailsCreateAndUpdateRequireMembershipAndReturnTenantContext() throws Exception {
        mvc.perform(get("/api/organizations").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/organizations/" + orgA.getId()).header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/organizations/" + orgB.getId()).header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/organizations/" + orgB.getId() + "/members")
                        .header("Authorization", "Bearer " + ownerToken)).andExpect(status().isNotFound());

        MvcResult created = mvc.perform(post("/api/organizations")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"New Tenant\",\"slug\":\"new-tenant\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode response = json.readTree(created.getResponse().getContentAsString());
        assertThat(response.path("role").asText()).isEqualTo("OWNER");
        assertThat(response.path("organization").path("slug").asText()).isEqualTo("new-tenant");
        String createdToken = response.path("token").asText();
        Long createdId = response.path("organization").path("id").asLong();
        mvc.perform(get("/api/organizations/" + createdId).header("Authorization", "Bearer " + createdToken))
                .andExpect(status().isOk());
        mvc.perform(post("/api/organizations").header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/organizations").header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Duplicate slug\",\"slug\":\"new-tenant\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/organizations/" + orgA.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Renamed Org\"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/organizations/" + orgA.getId())
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Unauthorized\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/organizations/" + orgA.getId() + "/members")
                        .header("Authorization", "Bearer " + memberToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + member.getId() + ",\"role\":\"MEMBER\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void membershipManagementEnforcesRoleHierarchyDuplicateRulesAndLastOwnerGuard() throws Exception {
        mvc.perform(get("/api/organizations/" + orgA.getId() + "/members")
                        .header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        mvc.perform(post("/api/organizations/" + orgA.getId() + "/members")
                        .header("Authorization", "Bearer " + adminToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + owner.getId() + ",\"role\":\"OWNER\"}"))
                .andExpect(status().isForbidden());

        MvcResult added = mvc.perform(post("/api/organizations/" + orgA.getId() + "/members")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + member.getId() + ",\"role\":\"MEMBER\"}"))
                .andExpect(status().isConflict()).andReturn(); // already an active member
        assertThat(added.getResponse().getStatus()).isEqualTo(409);

        User fresh = user("fresh-member-" + UUID.randomUUID(), false);
        MvcResult freshAdded = mvc.perform(post("/api/organizations/" + orgA.getId() + "/members")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + fresh.getId() + ",\"role\":\"MEMBER\"}"))
                .andExpect(status().isCreated()).andReturn();
        long memberId = json.readTree(freshAdded.getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(put("/api/organizations/" + orgA.getId() + "/members/" + memberId + "/role")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/organizations/" + orgA.getId() + "/members/" + memberId + "/active")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk());
        mvc.perform(patch("/api/organizations/" + orgA.getId() + "/members/" + memberId + "/active")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":true}"))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/organizations/" + orgA.getId() + "/members/" + memberId)
                        .header("Authorization", "Bearer " + ownerToken)).andExpect(status().isNoContent());

        long ownerMembershipId = memberships.findByOrganizationIdAndUserId(orgA.getId(), owner.getId())
                .orElseThrow().getId();
        mvc.perform(delete("/api/organizations/" + orgA.getId() + "/members/" + ownerMembershipId)
                        .header("Authorization", "Bearer " + ownerToken)).andExpect(status().isConflict());
        mvc.perform(patch("/api/organizations/" + orgA.getId() + "/members/" + ownerMembershipId + "/active")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/organizations/" + orgA.getId() + "/members/" + ownerMembershipId + "/role")
                        .header("Authorization", "Bearer " + ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"MEMBER\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void platformAdminCanManageOrganizationMetadataWithoutTenantProjectAccess() throws Exception {
        mvc.perform(get("/api/platform/organizations").header("Authorization", "Bearer " + platformToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/platform/organizations").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());
        MvcResult apiTokenResponse = mvc.perform(post("/api/tokens")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"platform tenant token\"}"))
                .andExpect(status().isCreated()).andReturn();
        String apiToken = json.readTree(apiTokenResponse.getResponse().getContentAsString()).path("token").asText();
        mvc.perform(patch("/api/platform/organizations/" + orgA.getId() + "/enabled")
                        .header("Authorization", "Bearer " + platformToken).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk());
        Project project = project(orgA, "Platform boundary " + UUID.randomUUID());
        mvc.perform(get("/api/projects/" + project.getId()).header("Authorization", "Bearer " + platformToken))
                .andExpect(status().isForbidden());
        membership(orgA, platformAdmin, OrganizationRole.MEMBER, true);
        mvc.perform(get("/api/platform/organizations").header("Authorization", "Bearer " + apiToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void soapRequiresExplicitOrganizationForMultiOrgAndRejectsForeignProject() throws Exception {
        Project projectA = project(orgA, "SOAP A " + UUID.randomUUID());
        Project projectB = project(orgB, "SOAP B " + UUID.randomUUID());
        memberships.findByOrganizationIdAndUserId(orgA.getId(), member.getId()).orElseThrow();
        memberships.findByOrganizationIdAndUserId(orgB.getId(), member.getId()).orElseThrow();
        projectMember(projectA, member, Lookups.REPORTER);
        projectMember(projectB, member, Lookups.REPORTER);
        String request = soapRequest("mc_projects_get_user_accessible", member);

        mvc.perform(post("/api/soap").contentType(MediaType.TEXT_XML).content(request))
                .andExpect(status().isInternalServerError());
        mvc.perform(post("/api/soap").header("X-Organization-Id", "not-a-number")
                        .contentType(MediaType.TEXT_XML).content(request))
                .andExpect(status().isInternalServerError());
        MvcResult selected = mvc.perform(post("/api/soap").header("X-Organization-Id", orgB.getId().toString())
                        .contentType(MediaType.TEXT_XML).content(request))
                .andExpect(status().isOk()).andReturn();
        assertThat(selected.getResponse().getContentAsString()).contains(projectB.getName())
                .doesNotContain(projectA.getName());
        String issueRequest = soapRequest("mc_project_get_issues", member)
                .replace("</password>", "</password><project_id>" + projectA.getId() + "</project_id>");
        MvcResult foreign = mvc.perform(post("/api/soap").header("X-Organization-Id", orgB.getId().toString())
                        .contentType(MediaType.TEXT_XML).content(issueRequest))
                .andExpect(status().isInternalServerError()).andReturn();
        assertThat(foreign.getResponse().getContentAsString()).contains("Project not found");
        Issue foreignIssue = new Issue();
        foreignIssue.setProject(projectA); foreignIssue.setReporter(member); foreignIssue.setSummary("SOAP foreign issue");
        foreignIssue = issues.saveAndFlush(foreignIssue);
        String foreignIssueRequest = soapRequest("mc_issue_get", member)
                .replace("</password>", "</password><issue_id>" + foreignIssue.getId() + "</issue_id>");
        mvc.perform(post("/api/soap").header("X-Organization-Id", orgB.getId().toString())
                        .contentType(MediaType.TEXT_XML).content(foreignIssueRequest))
                .andExpect(status().isInternalServerError());

        User singleOrgUser = user("soap-single-" + UUID.randomUUID(), false);
        membership(orgB, singleOrgUser, OrganizationRole.MEMBER, true);
        projectMember(projectB, singleOrgUser, Lookups.REPORTER);
        MvcResult legacyFallback = mvc.perform(post("/api/soap").contentType(MediaType.TEXT_XML)
                        .content(soapRequest("mc_projects_get_user_accessible", singleOrgUser)))
                .andExpect(status().isOk()).andReturn();
        assertThat(legacyFallback.getResponse().getContentAsString()).contains(projectB.getName());
    }

    private Organization organization(String name, String slug) {
        Organization organization = new Organization();
        organization.setName(name); organization.setSlug(slug);
        return organizations.saveAndFlush(organization);
    }

    private User user(String username, boolean platform) {
        User user = new User();
        user.setUsername(username); user.setRealname(username); user.setEmail(username + "@example.com");
        user.setPassword(passwords.encode("secret1")); user.setAccessLevel(Lookups.REPORTER);
        user.setPlatformAdmin(platform);
        return users.saveAndFlush(user);
    }

    private OrganizationMember membership(Organization organization, User user, OrganizationRole role, boolean active) {
        OrganizationMember membership = new OrganizationMember();
        membership.setOrganization(organization); membership.setUser(user); membership.setRole(role);
        membership.setActive(active);
        return memberships.saveAndFlush(membership);
    }

    private Project project(Organization organization, String name) {
        Project project = new Project(); project.setOrganization(organization); project.setName(name);
        return projects.saveAndFlush(project);
    }

    private void projectMember(Project project, User user, int level) {
        ProjectUser membership = new ProjectUser(); membership.setProject(project); membership.setUser(user);
        membership.setAccessLevel(level); projectUsers.saveAndFlush(membership);
    }

    private String login(User user) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("token").asText();
    }

    private static String soapRequest(String operation, User user) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " xmlns:ns=\"http://futureware.biz/mantisconnect\"><soapenv:Body><ns:" + operation + ">"
                + "<username>" + user.getUsername() + "</username><password>secret1</password>"
                + "</ns:" + operation + "></soapenv:Body></soapenv:Envelope>";
    }
}
