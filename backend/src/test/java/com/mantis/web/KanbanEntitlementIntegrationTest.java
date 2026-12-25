package com.mantis.web;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Verifies ADVANCED edition rejects Kanban Board (PREMIUM feature) while allowing Scrum Board. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class KanbanEntitlementIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",
                () -> "jdbc:h2:mem:kanban-entitlement-" + UUID.randomUUID()
                        + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
        registry.add("app.subscription.edition", () -> "ADVANCED");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectRepository projects;
    @Autowired OrganizationRepository organizations;

    @Test
    void advancedEditionRejectsKanbanBoardButAllowsScrumBoard() throws Exception {
        Organization org = organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        Project kanban = new Project();
        kanban.setOrganization(org);
        kanban.setName("Legacy Kanban " + UUID.randomUUID());
        kanban.setMethodology(Lookups.METHOD_KANBAN);
        projects.save(kanban);

        Project scrum = new Project();
        scrum.setOrganization(org);
        scrum.setName("Allowed Scrum " + UUID.randomUUID());
        scrum.setMethodology(Lookups.METHOD_SCRUM);
        projects.save(scrum);

        JsonNode login = json.readTree(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"administrator\",\"password\":\"root\"}"))
                .andReturn().getResponse().getContentAsString());
        String token = login.get("token").asText();

        assertThat(mvc.perform(get("/api/projects/" + kanban.getId() + "/kanban-board")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus())
                .isEqualTo(403);

        assertThat(mvc.perform(get("/api/projects/" + scrum.getId() + "/scrum-board")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus())
                .isEqualTo(200);
    }
}
