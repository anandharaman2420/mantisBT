package com.mantis.repo;

import com.mantis.domain.Project;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProjectRepository extends JpaRepository<Project, Long> {
    boolean existsByName(String name);
    boolean existsByOrganizationIdAndName(Long organizationId, String name);
    boolean existsByParentId(Long parentId);
    boolean existsByParentIdAndOrganizationId(Long parentId, Long organizationId);
    List<Project> findAllByOrderByName();
    List<Project> findByOrganizationIdOrderByName(Long organizationId);
}
