package com.mantis.repo;

import com.mantis.domain.ProjectConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface ProjectConfigurationRepository extends JpaRepository<ProjectConfiguration, Long> {
    Optional<ProjectConfiguration> findByProjectId(Long projectId);
    void deleteByProjectId(Long projectId);
}
