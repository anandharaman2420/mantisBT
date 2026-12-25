package com.mantis.service;

import com.mantis.domain.CustomField;
import com.mantis.domain.Lookups;
import com.mantis.domain.Organization;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import com.mantis.domain.Project;
import com.mantis.domain.Tag;
import com.mantis.domain.User;
import com.mantis.repo.CustomFieldRepository;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.OrganizationRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.TagRepository;
import com.mantis.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phase 13 Step 2 organization domain foundation (H2/Hibernate; real PostgreSQL checks live in postgres ITs). */
@SpringBootTest
@ActiveProfiles("test")
class OrganizationDomainIntegrationTest {
    @Autowired OrganizationService organizations;
    @Autowired OrganizationRepository orgs;
    @Autowired OrganizationMemberRepository members;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired TagRepository tags;
    @Autowired CustomFieldRepository fields;

    @Test
    @Transactional
    void seededAdministratorHasExplicitPlatformAdminAndOwnerMembership() {
        Organization defaultOrg = orgs.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        assertThat(defaultOrg.isEnabled()).isTrue();
        User admin = users.findByUsername("administrator").orElseThrow();
        assertThat(admin.isPlatformAdmin()).isTrue();
        assertThat(admin.getAccessLevel()).isEqualTo(Lookups.ADMINISTRATOR);
        OrganizationMember membership = members
                .findByOrganizationIdAndUserId(defaultOrg.getId(), admin.getId()).orElseThrow();
        assertThat(membership.getRole()).isEqualTo(OrganizationRole.OWNER);
        assertThat(membership.isActive()).isTrue();
        assertThat(projects.findAll()).allSatisfy(p ->
                assertThat(p.getOrganization().getId()).isEqualTo(defaultOrg.getId()));
    }

    @Test
    void sameRootNameIsAllowedInAnotherOrganizationButNotInTheSameOne() {
        Organization defaultOrg = orgs.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        String suffix = UUID.randomUUID().toString();
        Organization otherOrg = new Organization();
        otherOrg.setName("Domain Test Org " + suffix);
        otherOrg.setSlug("domain-test-" + suffix);
        otherOrg.setEnabled(true);
        otherOrg = orgs.save(otherOrg);

        String projectName = "Org Scoped Project " + suffix;
        String tagName = "Org Scoped Tag " + suffix;
        String fieldName = "Org Scoped Field " + suffix;
        Project defaultProject = null, otherProject = null;
        Tag defaultTag = null, otherTag = null;
        CustomField defaultField = null, otherField = null;
        try {
            defaultProject = new Project();
            defaultProject.setOrganization(defaultOrg);
            defaultProject.setName(projectName);
            defaultProject = projects.saveAndFlush(defaultProject);
            otherProject = new Project();
            otherProject.setOrganization(otherOrg);
            otherProject.setName(projectName);
            otherProject = projects.saveAndFlush(otherProject);
            assertThat(projects.existsByOrganizationIdAndName(defaultOrg.getId(), projectName)).isTrue();
            assertThat(projects.existsByOrganizationIdAndName(otherOrg.getId(), projectName)).isTrue();
            Project duplicateProject = new Project();
            duplicateProject.setOrganization(defaultOrg);
            duplicateProject.setName(projectName);
            assertThatThrownBy(() -> projects.saveAndFlush(duplicateProject))
                    .isInstanceOf(DataIntegrityViolationException.class);

            defaultTag = new Tag();
            defaultTag.setOrganization(defaultOrg);
            defaultTag.setName(tagName);
            defaultTag = tags.saveAndFlush(defaultTag);
            otherTag = new Tag();
            otherTag.setOrganization(otherOrg);
            otherTag.setName(tagName);
            otherTag = tags.saveAndFlush(otherTag);
            assertThat(tags.existsByNameIgnoreCaseAndOrganizationId(tagName, defaultOrg.getId())).isTrue();
            assertThat(tags.existsByNameIgnoreCaseAndOrganizationId(tagName, otherOrg.getId())).isTrue();
            assertThat(tags.existsByNameIgnoreCaseAndOrganizationId("absent-" + suffix, otherOrg.getId())).isFalse();
            Tag duplicateTag = new Tag();
            duplicateTag.setOrganization(defaultOrg);
            duplicateTag.setName(tagName);
            assertThatThrownBy(() -> tags.saveAndFlush(duplicateTag))
                    .isInstanceOf(DataIntegrityViolationException.class);

            defaultField = new CustomField();
            defaultField.setOrganization(defaultOrg);
            defaultField.setName(fieldName);
            defaultField.setType(CustomField.STRING);
            defaultField = fields.saveAndFlush(defaultField);
            otherField = new CustomField();
            otherField.setOrganization(otherOrg);
            otherField.setName(fieldName);
            otherField.setType(CustomField.STRING);
            otherField = fields.saveAndFlush(otherField);
            assertThat(fields.existsByNameIgnoreCaseAndOrganizationId(fieldName, defaultOrg.getId())).isTrue();
            assertThat(fields.existsByNameIgnoreCaseAndOrganizationId(fieldName, otherOrg.getId())).isTrue();
            CustomField duplicateField = new CustomField();
            duplicateField.setOrganization(defaultOrg);
            duplicateField.setName(fieldName);
            duplicateField.setType(CustomField.STRING);
            assertThatThrownBy(() -> fields.saveAndFlush(duplicateField))
                    .isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            if (defaultProject != null) projects.deleteById(defaultProject.getId());
            if (otherProject != null) projects.deleteById(otherProject.getId());
            if (defaultTag != null) tags.deleteById(defaultTag.getId());
            if (otherTag != null) tags.deleteById(otherTag.getId());
            if (defaultField != null) fields.deleteById(defaultField.getId());
            if (otherField != null) fields.deleteById(otherField.getId());
            orgs.deleteById(otherOrg.getId());
        }
    }

    @Test
    void resolutionUsesSingleActiveMembershipElseDefaultOrganization() {
        Organization defaultOrg = orgs.findBySlug(OrganizationService.DEFAULT_SLUG).orElseThrow();
        String suffix = UUID.randomUUID().toString();
        Organization otherOrg = new Organization();
        otherOrg.setName("Resolution Org " + suffix);
        otherOrg.setSlug("resolution-" + suffix);
        otherOrg.setEnabled(true);
        otherOrg = orgs.save(otherOrg);

        User user = new User();
        user.setUsername("org-user-" + suffix);
        user.setRealname("Org User");
        user.setEmail("org-user-" + suffix + "@example.com");
        user.setPassword("x");
        user.setEnabled(true);
        user.setAccessLevel(Lookups.ADMINISTRATOR);
        user.setPlatformAdmin(false);
        user = users.save(user);
        assertThat(user.isPlatformAdmin()).isFalse();

        OrganizationMember otherMembership = null, defaultMembership = null;
        try {
            // Legacy high access_level alone is neither platform admin nor an organization membership.
            assertThat(organizations.organizationForUser(user).getId()).isEqualTo(defaultOrg.getId());

            otherMembership = new OrganizationMember();
            otherMembership.setOrganization(otherOrg);
            otherMembership.setUser(user);
            otherMembership.setRole(OrganizationRole.MEMBER);
            otherMembership.setActive(true);
            otherMembership = members.saveAndFlush(otherMembership);
            assertThat(organizations.organizationForUser(user).getId()).isEqualTo(otherOrg.getId());

            defaultMembership = new OrganizationMember();
            defaultMembership.setOrganization(defaultOrg);
            defaultMembership.setUser(user);
            defaultMembership.setRole(OrganizationRole.MEMBER);
            defaultMembership.setActive(true);
            defaultMembership = members.saveAndFlush(defaultMembership);
            assertThat(organizations.organizationForUser(user).getId()).isEqualTo(defaultOrg.getId());
        } finally {
            if (defaultMembership != null) members.deleteById(defaultMembership.getId());
            if (otherMembership != null) members.deleteById(otherMembership.getId());
            users.deleteById(user.getId());
            orgs.deleteById(otherOrg.getId());
        }
    }
}
