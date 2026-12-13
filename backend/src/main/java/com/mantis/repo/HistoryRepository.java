package com.mantis.repo;

import com.mantis.domain.IssueHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface HistoryRepository extends JpaRepository<IssueHistory, Long> {
    List<IssueHistory> findByIssueIdOrderByDateModifiedAscIdAsc(Long issueId);

    List<IssueHistory> findByIssueIdInAndDateModifiedLessThanEqualOrderByDateModifiedAscIdAsc(
            Collection<Long> issueIds, Instant upTo);

    List<IssueHistory> findByIssueProjectIdAndDateModifiedBetweenOrderByDateModifiedAscIdAsc(
            Long projectId, Instant from, Instant to);

    /** Issues that historically referenced a sprint by name (legacy history, before the reporting ledger). */
    @Query("select distinct h.issue.id from IssueHistory h where h.issue.project.id = :projectId "
            + "and h.fieldName = 'sprint' and (lower(h.oldValue) = lower(:name) or lower(h.newValue) = lower(:name))")
    List<Long> findIssueIdsBySprintName(@Param("projectId") Long projectId, @Param("name") String name);

    void deleteByIssueId(Long issueId);
}
