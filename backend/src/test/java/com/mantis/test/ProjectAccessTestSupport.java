package com.mantis.test;

import com.mantis.domain.Project;
import com.mantis.domain.ProjectUser;
import com.mantis.domain.OrganizationMember;
import com.mantis.domain.OrganizationRole;
import com.mantis.domain.User;
import com.mantis.repo.OrganizationMemberRepository;
import com.mantis.repo.ProjectUserRepository;

public final class ProjectAccessTestSupport {
    private ProjectAccessTestSupport() {}

    public static void grant(OrganizationMemberRepository organizationMembers, ProjectUserRepository memberships,
                             Project project, User user, int accessLevel) {
        member(organizationMembers, project.getOrganization(), user);
        ProjectUser membership = memberships.findByProjectIdAndUserId(project.getId(), user.getId())
                .orElseGet(() -> {
                    ProjectUser created = new ProjectUser();
                    created.setProject(project);
                    created.setUser(user);
                    return created;
                });
        membership.setAccessLevel(accessLevel);
        memberships.save(membership);
    }

    public static void member(OrganizationMemberRepository memberships, com.mantis.domain.Organization organization,
                              User user) {
        memberships.findByOrganizationIdAndUserId(organization.getId(), user.getId()).orElseGet(() -> {
            OrganizationMember membership = new OrganizationMember();
            membership.setOrganization(organization);
            membership.setUser(user);
            membership.setRole(OrganizationRole.MEMBER);
            return memberships.save(membership);
        });
    }
}
