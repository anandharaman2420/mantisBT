package com.mantis.repo;

import com.mantis.domain.SprintIssue;
import com.mantis.domain.SprintStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SprintIssueRepository extends JpaRepository<SprintIssue, Long> {
    @EntityGraph(attributePaths = {"issue", "issue.project", "issue.reporter", "issue.handler", "issue.category"})
    List<SprintIssue> findBySprintIdOrderByIdAsc(Long sprintId);

    Optional<SprintIssue> findBySprintIdAndIssueId(Long sprintId, Long issueId);

    @EntityGraph(attributePaths = {"sprint", "issue", "issue.project", "issue.reporter", "issue.handler", "issue.category"})
    List<SprintIssue> findByIssueId(Long issueId);

    boolean existsBySprintIdAndIssueId(Long sprintId, Long issueId);

    @EntityGraph(attributePaths = {"sprint"})
    @Query("select si from SprintIssue si where si.issue.id in :issueIds and si.sprint.status <> :completed")
    List<SprintIssue> findOpenMembershipsByIssueIds(@Param("issueIds") Collection<Long> issueIds,
                                                    @Param("completed") SprintStatus completed);

    @EntityGraph(attributePaths = {"sprint"})
    @Query("select si from SprintIssue si where si.issue.id = :issueId and si.sprint.status <> :completed")
    Optional<SprintIssue> findOpenMembershipByIssueId(@Param("issueId") Long issueId,
                                                      @Param("completed") SprintStatus completed);

    @Modifying
    @Query("delete from SprintIssue si where si.issue.id = :issueId")
    void deleteByIssueId(@Param("issueId") Long issueId);

    @Modifying
    @Query("delete from SprintIssue si where si.sprint.id = :sprintId")
    void deleteBySprintId(@Param("sprintId") Long sprintId);

    @Modifying
    @Query("delete from SprintIssue si where si.sprint.project.id = :projectId")
    void deleteByProjectId(@Param("projectId") Long projectId);
}
