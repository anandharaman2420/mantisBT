package com.mantis.test;

import com.mantis.domain.Project;
import com.mantis.domain.ProjectUser;
import com.mantis.domain.User;
import com.mantis.repo.ProjectUserRepository;

public final class ProjectAccessTestSupport {
    private ProjectAccessTestSupport() {}

    public static void grant(ProjectUserRepository memberships, Project project, User user, int accessLevel) {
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
}
