package com.mantis.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.SavedFilter;
import com.mantis.domain.User;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.SavedFilterRepository;
import com.mantis.repo.UserRepository;
import com.mantis.service.OrganizationService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SavedFilterIntegrationTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:saved-filter-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=VALUE");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired SavedFilterRepository filters;
    @Autowired OrganizationRepository organizations;
    @Autowired OrganizationMemberRepository organizationMembers;
    @Autowired PasswordEncoder encoder;

    String firstToken;
    String secondToken;

    @BeforeAll
    void setUp() throws Exception {
        user("filter-owner", 55);
        user("filter-other", 90);
        firstToken = login("filter-owner");
        secondToken = login("filter-other");
    }

    @BeforeEach
    void clearFilters() {
        filters.deleteAll();
    }

    private User user(String name, int accessLevel) {
        User user = new User();
        user.setUsername(name);
        user.setRealname(name);
        user.setEmail(name + "@example.com");
        user.setPassword(encoder.encode("secret1"));
        user.setAccessLevel(accessLevel);
        User saved = users.save(user);
        com.mantis.test.ProjectAccessTestSupport.member(organizationMembers,
                organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow(), saved);
        return saved;
    }

    private String login(String name) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + name + "\",\"password\":\"secret1\"}"))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private MvcResult create(String token, String name, String criteria) throws Exception {
        return mvc.perform(post("/api/filters").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"userId\":999999,\"isPublic\":true,\"criteria\":" + criteria + "}"))
                .andReturn();
    }

    @Test
    void createsAndListsOnlyPrivateFiltersOwnedByCurrentUser() throws Exception {
        String criteria = "{\"q\":\"crash\",\"status\":[10,80],\"priority\":50,\"severity\":80," +
                "\"tag\":\"urgent\",\"reporterId\":7,\"categoryId\":8,\"handlerId\":0,\"hideClosed\":false}";
        MvcResult created = create(firstToken, "My Open Bugs", criteria);
        assertThat(created.getResponse().getStatus()).isEqualTo(200);
        JsonNode view = json.readTree(created.getResponse().getContentAsString());
        assertThat(view.get("isPublic").asBoolean()).isFalse();
        assertThat(view.get("user").get("username").asText()).isEqualTo("filter-owner");
        assertThat(view.get("criteria").get("q").asText()).isEqualTo("crash");
        assertThat(view.get("criteria").get("status").toString()).isEqualTo("[10,80]");
        assertThat(view.get("criteria").get("handlerId").asLong()).isZero();

        JsonNode ownerList = json.readTree(mvc.perform(get("/api/filters").header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode otherList = json.readTree(mvc.perform(get("/api/filters").header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(ownerList).hasSize(1);
        assertThat(otherList).isEmpty();
    }

    @Test
    void ownerCanUpdateAndDeleteFilter() throws Exception {
        JsonNode created = json.readTree(create(firstToken, "Before", "{}").getResponse().getContentAsString());
        long id = created.get("id").asLong();
        mvc.perform(put("/api/filters/" + id).header("Authorization", "Bearer " + firstToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"After\",\"criteria\":{\"tag\":\"triage\"}}"))
                .andExpect(status().isOk());
        JsonNode updated = json.readTree(mvc.perform(get("/api/filters").header("Authorization", "Bearer " + firstToken))
                .andReturn().getResponse().getContentAsString()).get(0);
        assertThat(updated.get("name").asText()).isEqualTo("After");
        assertThat(updated.get("criteria").get("tag").asText()).isEqualTo("triage");
        mvc.perform(delete("/api/filters/" + id).header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk());
        assertThat(filters.existsById(id)).isFalse();
    }

    @Test
    void anotherUserCannotReadOrMutateFilterById() throws Exception {
        JsonNode created = json.readTree(create(firstToken, "Private", "{}").getResponse().getContentAsString());
        long id = created.get("id").asLong();
        mvc.perform(put("/api/filters/" + id).header("Authorization", "Bearer " + secondToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Stolen\",\"criteria\":{}}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/filters/" + id).header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isNotFound());
        assertThat(filters.existsById(id)).isTrue();
    }

    @Test
    void legacyPublicFilterRemainsVisibleOnlyToItsCreator() throws Exception {
        SavedFilter legacy = new SavedFilter();
        legacy.setOrganization(organizations.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow());
        legacy.setUser(users.findByUsername("filter-owner").orElseThrow());
        legacy.setName("Legacy shared");
        legacy.setPublic(true);
        legacy.setFilterString("{}");
        filters.save(legacy);

        JsonNode ownerList = json.readTree(mvc.perform(get("/api/filters").header("Authorization", "Bearer " + firstToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode adminList = json.readTree(mvc.perform(get("/api/filters").header("Authorization", "Bearer " + secondToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(ownerList).hasSize(1);
        assertThat(ownerList.get(0).get("isPublic").asBoolean()).isFalse();
        assertThat(adminList).isEmpty();
    }

    @Test
    void rejectsInvalidFilterNameAndCriteria() throws Exception {
        assertThat(create(firstToken, "  ", "{}").getResponse().getStatus()).isEqualTo(400);
        assertThat(create(firstToken, "Missing criteria", "null").getResponse().getStatus()).isEqualTo(400);
        assertThat(create(firstToken, "Bad status", "{\"status\":[999]}").getResponse().getStatus()).isEqualTo(400);
        assertThat(create(firstToken, "Bad sort", "{\"sortBy\":\"name desc; drop table issues\"}")
                .getResponse().getStatus()).isEqualTo(400);
    }
}
