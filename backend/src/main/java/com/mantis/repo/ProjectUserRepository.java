package com.mantis.repo;

import com.mantis.domain.ProjectUser;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.Collection;

public interface ProjectUserRepository extends JpaRepository<ProjectUser, Long> {
    Optional<ProjectUser> findByProjectIdAndUserId(Long projectId, Long userId);
    List<ProjectUser> findByProjectId(Long projectId);
    List<ProjectUser> findByUserId(Long userId);
    @EntityGraph(attributePaths = "project")
    List<ProjectUser> findAllByUserIdIn(Collection<Long> userIds);
    void deleteByProjectId(Long projectId);
}
