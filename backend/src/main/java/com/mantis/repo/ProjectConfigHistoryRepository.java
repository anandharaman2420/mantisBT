package com.mantis.repo;

import com.mantis.domain.ProjectConfigHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProjectConfigHistoryRepository extends JpaRepository<ProjectConfigHistory, Long> {
    List<ProjectConfigHistory> findByProjectIdOrderByChangedAtDescIdDesc(Long projectId, Pageable pageable);
    void deleteByProjectId(Long projectId);
}
