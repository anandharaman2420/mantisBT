package com.mantis.repo;

import com.mantis.domain.ImportJob;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ImportJobRepository extends JpaRepository<ImportJob, Long> {
    @EntityGraph(attributePaths = {"project", "user"})
    List<ImportJob> findByProjectIdOrderByCreatedAtDescIdDesc(Long projectId);

    @EntityGraph(attributePaths = {"project", "user"})
    Optional<ImportJob> findByIdAndProjectId(Long id, Long projectId);

    @EntityGraph(attributePaths = {"project", "user"})
    Optional<ImportJob> findFirstByUserIdAndIdempotencyKeyOrderByIdDesc(Long userId, String idempotencyKey);
}
