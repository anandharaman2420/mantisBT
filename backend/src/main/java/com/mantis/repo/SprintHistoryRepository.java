package com.mantis.repo;

import com.mantis.domain.SprintHistory;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface SprintHistoryRepository extends JpaRepository<SprintHistory, Long> {
    @EntityGraph(attributePaths = {"user"})
    List<SprintHistory> findBySprintIdOrderByCreatedAtDescIdDesc(Long sprintId);

    @Modifying
    @Query("delete from SprintHistory sh where sh.sprint.id = :sprintId")
    void deleteBySprintId(@Param("sprintId") Long sprintId);

    @Modifying
    @Query("delete from SprintHistory sh where sh.sprint.project.id = :projectId")
    void deleteByProjectId(@Param("projectId") Long projectId);
}
