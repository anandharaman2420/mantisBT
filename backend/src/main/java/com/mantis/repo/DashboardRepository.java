package com.mantis.repo;

import com.mantis.domain.Dashboard;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.Collection;

public interface DashboardRepository extends JpaRepository<Dashboard, Long> {
    @EntityGraph(attributePaths = {"project", "owner"})
    List<Dashboard> findByProjectIdOrderByNameAsc(Long projectId);

    @EntityGraph(attributePaths = {"project", "owner"})
    Optional<Dashboard> findByIdAndProjectId(Long id, Long projectId);

    @EntityGraph(attributePaths = {"project", "owner"})
    List<Dashboard> findByProjectIdAndDefaultDashboardTrue(Long projectId);

    @EntityGraph(attributePaths = {"project", "owner"})
    List<Dashboard> findByOwnerId(Long ownerId);

    void deleteByProjectId(Long projectId);
}
