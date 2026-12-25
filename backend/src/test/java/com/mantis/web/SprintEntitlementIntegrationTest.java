package com.mantis.web;

import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.Project;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.service.OrganizationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Verifies BASIC edition blocks Scrum Backlog and Sprint endpoints even on a Scrum project. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SprintEntitlementIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:sprint-entitlement-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "BASIC");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectRepository projects;
    @Autowired OrganizationRepository organizations;

    @Test
    void basicEditionRejectsBacklogAndSprints() throws Exception {
        Organization org = organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        Project p = new Project();
        p.setOrganization(org);
        p.setName("Legacy Scrum " + UUID.randomUUID());
        p.setMethodology(Lookups.METHOD_SCRUM);
        projects.save(p);

        MvcResult login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"administrator\",\"password\":\"root\"}")).andReturn();
        String token = json.readTree(login.getResponse().getContentAsString()).get("token").asText();

        assertThat(mvc.perform(get("/api/projects/" + p.getId() + "/backlog")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
        assertThat(mvc.perform(get("/api/projects/" + p.getId() + "/sprints")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus())
                .isEqualTo(403);
    }
}
