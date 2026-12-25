package com.mantis.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.repo.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrganizationAuthenticationIntegrationTest {
    private static final String DATABASE = "tenant-security-" + UUID.randomUUID();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:" + DATABASE + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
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
    @Value("${app.jwt.secret}") String jwtSecret;

    private Organization orgA;
    private Organization orgB;
    private User user;
    private Project projectA;
    private Project projectB;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString();
        orgA = organization("Tenant A " + suffix, "tenant-a-" + suffix);
        orgB = organization("Tenant B " + suffix, "tenant-b-" + suffix);
        user = user("tenant-user-" + suffix, false);
        membership(orgA, user, OrganizationRole.MEMBER, true);
        projectA = project(orgA, "Project A " + suffix);
        projectB = project(orgB, "Project B " + suffix);
        projectMember(projectA, user, Lookups.REPORTER);
        projectMember(projectB, user, Lookups.REPORTER);
    }

    @Test
    void multiOrganizationLoginRequiresExplicitSwitchAndSwitchIssuesValidatedTenantContext() throws Exception {
        OrganizationMember memberB = membership(orgB, user, OrganizationRole.ADMIN, true);
        String loginToken = login(user);

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + loginToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeOrganization").doesNotExist())
                .andExpect(jsonPath("$.organizations.length()").value(2));
        mvc.perform(get("/api/projects/" + projectA.getId()).header("Authorization", "Bearer " + loginToken))
                .andExpect(status().isForbidden());

        MvcResult switched = switchOrganization(loginToken, orgB.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organization.id").value(orgB.getId()))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();
        String tenantToken = json.readTree(switched.getResponse().getContentAsString()).get("token").asText();

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tenantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeOrganization.id").value(orgB.getId()))
                .andExpect(jsonPath("$.activeOrganization.role").value("ADMIN"));
        projectUsers.findByProjectIdAndUserId(projectB.getId(), user.getId()).ifPresent(projectUsers::delete);
        projectUsers.flush();
        mvc.perform(get("/api/projects/" + projectB.getId()).header("Authorization", "Bearer " + tenantToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myAccess").value(Lookups.ADMINISTRATOR));
        mvc.perform(get("/api/projects/" + projectA.getId())
                        .header("Authorization", "Bearer " + tenantToken)
                        .header("X-Organization-Id", orgA.getId().toString()))
                .andExpect(status().isNotFound());

        assertThat(memberB.isActive()).isTrue();
    }

    @Test
    void organizationOwnerHasProjectAuthorityWithoutProjectGrantButNotAcrossOrganizations() throws Exception {
        User owner = user("tenant-owner-" + UUID.randomUUID(), false);
        membership(orgA, owner, OrganizationRole.OWNER, true);
        Project ownerProject = project(orgA, "Owner Project " + UUID.randomUUID());
        String token = login(owner);

        mvc.perform(get("/api/projects/" + ownerProject.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.myAccess").value(Lookups.ADMINISTRATOR));
        mvc.perform(get("/api/projects/" + projectB.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void switchingRejectsMissingInactiveAndNonexistentMembershipTargets() throws Exception {
        String token = login(user);
        Organization noMembership = organization("No member " + UUID.randomUUID(), "no-member-" + UUID.randomUUID());
        Organization inactive = organization("Inactive " + UUID.randomUUID(), "inactive-" + UUID.randomUUID());
        inactive.setEnabled(false);
        organizations.saveAndFlush(inactive);
        membership(inactive, user, OrganizationRole.MEMBER, true);
        OrganizationMember revoked = membership(orgB, user, OrganizationRole.MEMBER, true);
        revoked.setActive(false);
        memberships.saveAndFlush(revoked);

        switchOrganization(token, noMembership.getId()).andExpect(status().isNotFound());
        switchOrganization(token, inactive.getId()).andExpect(status().isNotFound());
        switchOrganization(token, orgB.getId()).andExpect(status().isNotFound());
        switchOrganization(token, Long.MAX_VALUE).andExpect(status().isNotFound());
    }

    @Test
    void forgedOrganizationClaimCannotAuthenticateAndForgedHeaderCannotChangeTenant() throws Exception {
        String tokenA = switchOrganization(login(user), orgA.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String validToken = json.readTree(tokenA).get("token").asText();
        String forgedToken = tokenWithOrganization(user.getUsername(), orgB.getId(), Instant.now().plusSeconds(600));

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + forgedToken))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/projects/" + projectB.getId())
                        .header("Authorization", "Bearer " + validToken)
                        .header("X-Organization-Id", orgB.getId().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void revokedMembershipInvalidatesPreviouslyIssuedTenantToken() throws Exception {
        OrganizationMember membershipB = membership(orgB, user, OrganizationRole.MEMBER, true);
        String response = switchOrganization(login(user), orgB.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = json.readTree(response).get("token").asText();

        membershipB.setActive(false);
        memberships.saveAndFlush(membershipB);

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredJwtCannotEstablishAuthenticatedTenantContext() throws Exception {
        String expired = tokenWithOrganization(user.getUsername(), orgA.getId(), Instant.now().minusSeconds(1));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disabledUsersCannotLogin() throws Exception {
        user.setEnabled(false);
        users.saveAndFlush(user);
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + user.getUsername() + "\",\"password\":\"secret1\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void projectAndIssueFromAnotherOrganizationAreHidden() throws Exception {
        String response = switchOrganization(login(user), orgA.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String token = json.readTree(response).get("token").asText();
        Issue foreignIssue = new Issue();
        foreignIssue.setProject(projectB);
        foreignIssue.setReporter(user);
        foreignIssue.setSummary("Foreign tenant issue");
        foreignIssue = issues.saveAndFlush(foreignIssue);

        mvc.perform(get("/api/projects/" + projectB.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/issues/" + foreignIssue.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    @Test
    void apiTokenIsScopedToItsOrganizationForAuthenticationListingAndRevocation() throws Exception {
        membership(orgB, user, OrganizationRole.MEMBER, true);
        String tenantAToken = switchOrganization(login(user), orgA.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String jwtA = json.readTree(tenantAToken).get("token").asText();
        MvcResult created = mvc.perform(post("/api/tokens").header("Authorization", "Bearer " + jwtA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"tenant A token\"}"))
                .andExpect(status().isCreated()).andReturn();
        String apiToken = json.readTree(created.getResponse().getContentAsString()).get("token").asText();
        long tokenId = json.readTree(created.getResponse().getContentAsString()).get("details").get("id").asLong();

        mvc.perform(get("/api/projects/" + projectA.getId()).header("Authorization", "Bearer " + apiToken))
                .andExpect(status().isOk());
        mvc.perform(get("/api/projects/" + projectB.getId()).header("Authorization", "Bearer " + apiToken))
                .andExpect(status().isNotFound());

        String jwtB = json.readTree(switchOrganization(jwtA, orgB.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();
        mvc.perform(get("/api/tokens").header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post("/api/tokens").header("Authorization", "Bearer " + apiToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"nested token\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/tokens/" + tokenId)
                        .header("Authorization", "Bearer " + jwtB))
                .andExpect(status().isNotFound());
    }

    @Test
    void platformAdminWithoutOrganizationMembershipHasNoTenantProjectAccess() throws Exception {
        User platformAdmin = user("platform-only-" + UUID.randomUUID(), true);
        String token = login(platformAdmin);
        mvc.perform(get("/api/projects/" + projectA.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void inheritedProjectRolesCannotCrossOrganizationBoundaries() throws Exception {
        membership(orgB, user, OrganizationRole.MEMBER, true);
        projectUsers.findByProjectIdAndUserId(projectB.getId(), user.getId()).ifPresent(projectUsers::delete);
        projectUsers.flush();
        assertThat(projectUsers.findByProjectIdAndUserId(projectB.getId(), user.getId())).isEmpty();
        projectB.setParent(projectA);
        projectB.setInheritParent(true);
        projects.saveAndFlush(projectB);
        String token = json.readTree(switchOrganization(login(user), orgB.getId())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("token").asText();

        mvc.perform(get("/api/projects/" + projectB.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
    }

    private Organization organization(String name, String slug) {
        Organization organization = new Organization();
        organization.setName(name);
        organization.setSlug(slug);
        organization.setEnabled(true);
        return organizations.saveAndFlush(organization);
    }

    private User user(String username, boolean platformAdmin) {
        User created = new User();
        created.setUsername(username);
        created.setRealname(username);
        created.setEmail(username + "@example.com");
        created.setPassword(passwords.encode("secret1"));
        created.setAccessLevel(Lookups.REPORTER);
        created.setPlatformAdmin(platformAdmin);
        return users.saveAndFlush(created);
    }

    private OrganizationMember membership(Organization organization, User member, OrganizationRole role, boolean active) {
        OrganizationMember created = new OrganizationMember();
        created.setOrganization(organization);
        created.setUser(member);
        created.setRole(role);
        created.setActive(active);
        return memberships.saveAndFlush(created);
    }

    private Project project(Organization organization, String name) {
        Project created = new Project();
        created.setOrganization(organization);
        created.setName(name);
        return projects.saveAndFlush(created);
    }

    private void projectMember(Project project, User member, int level) {
        ProjectUser grant = new ProjectUser();
        grant.setProject(project);
        grant.setUser(member);
        grant.setAccessLevel(level);
        projectUsers.saveAndFlush(grant);
    }

    private String login(User account) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + account.getUsername() + "\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private org.springframework.test.web.servlet.ResultActions switchOrganization(String token, Long organizationId)
            throws Exception {
        return mvc.perform(post("/api/auth/switch-organization")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"organizationId\":" + organizationId + "}"));
    }

    private String tokenWithOrganization(String username, Long organizationId, Instant expiresAt) {
        Instant now = Instant.now();
        return Jwts.builder().subject(username).claim("organizationId", organizationId)
                .issuedAt(Date.from(now.minusSeconds(30))).expiration(Date.from(expiresAt))
                .signWith(Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8))).compact();
    }
}
