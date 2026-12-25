package com.mantis.repo;

import com.mantis.domain.SavedFilter;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SavedFilterRepository extends JpaRepository<SavedFilter, Long> {
    @EntityGraph(attributePaths = {"user", "project"})
    List<SavedFilter> findByUserIdOrderByNameAsc(Long userId);
    List<SavedFilter> findByUserIdAndOrganizationIdOrderByNameAsc(Long userId, Long organizationId);

    @EntityGraph(attributePaths = {"user", "project"})
    Optional<SavedFilter> findByIdAndUserId(Long id, Long userId);
    Optional<SavedFilter> findByIdAndUserIdAndOrganizationId(Long id, Long userId, Long organizationId);

    @EntityGraph(attributePaths = {"user", "project"})
    List<SavedFilter> findByProjectIdAndIsPublicTrueOrderByNameAsc(Long projectId);

    @EntityGraph(attributePaths = {"user", "project"})
    List<SavedFilter> findByIdAndIsPublicTrue(Long id);

    void deleteByProjectId(Long projectId);
    void deleteByUserId(Long userId);
}
