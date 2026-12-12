package com.mantis.repo;

import com.mantis.domain.KanbanWipLimit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface KanbanWipLimitRepository extends JpaRepository<KanbanWipLimit, Long> {
    List<KanbanWipLimit> findByProjectId(Long projectId);

    @Modifying
    @Query("delete from KanbanWipLimit w where w.project.id = :projectId")
    void deleteByProjectId(@Param("projectId") Long projectId);
}
