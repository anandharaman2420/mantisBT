package com.mantis.repo;

import com.mantis.domain.Sprint;
import com.mantis.domain.SprintStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SprintRepository extends JpaRepository<Sprint, Long> {
    List<Sprint> findByProjectIdOrderByCreatedAtDescIdDesc(Long projectId);
    List<Sprint> findByProjectIdAndStatusOrderByCreatedAtDescIdDesc(Long projectId, SprintStatus status);
    Optional<Sprint> findFirstByProjectIdAndStatus(Long projectId, SprintStatus status);
    Optional<Sprint> findFirstByProjectIdAndNameIgnoreCaseOrderByIdAsc(Long projectId, String name);
    Optional<Sprint> findFirstByNameIgnoreCaseOrderByIdAsc(String name);
    boolean existsByProjectIdAndStatus(Long projectId, SprintStatus status);
    void deleteByProjectId(Long projectId);
}
