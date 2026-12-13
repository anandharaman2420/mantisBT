package com.mantis.repo;

import com.mantis.domain.AgileIssueEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/**
 * Queries for the append-only Agile reporting ledger. Every query is scoped by project or by a
 * small set of issue ids so a dashboard request never scans the full installation history.
 */
public interface AgileIssueEventRepository extends JpaRepository<AgileIssueEvent, Long>,
        JpaSpecificationExecutor<AgileIssueEvent> {

    List<AgileIssueEvent> findByProjectIdAndIssueIdInAndEventTimeLessThanEqualOrderByEventTimeAscIdAsc(
            Long projectId, Collection<Long> issueIds, Instant upTo);

    List<AgileIssueEvent> findByIssueIdInOrderByEventTimeAscIdAsc(Collection<Long> issueIds);

    List<AgileIssueEvent> findByIssueIdInAndEventTimeLessThanEqualOrderByEventTimeAscIdAsc(
            Collection<Long> issueIds, Instant upTo);

    List<AgileIssueEvent> findByProjectIdAndEventTimeBetweenOrderByEventTimeAscIdAsc(
            Long projectId, Instant from, Instant to);

    List<AgileIssueEvent> findBySprintIdOrderByEventTimeAscIdAsc(Long sprintId);

    boolean existsBySourceAndSourceId(String source, Long sourceId);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null "
            + "and (e.sprintId = :sprintId or e.relatedSprintId = :sprintId)")
    List<Long> findIssueIdsBySprintId(@Param("sprintId") Long sprintId);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null and e.epicId = :epicId")
    List<Long> findIssueIdsByEpicId(@Param("epicId") Long epicId);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null and e.projectId = :projectId")
    List<Long> findDistinctIssueIdsByProjectId(@Param("projectId") Long projectId);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null "
            + "and e.projectId = :projectId and e.issueType = :type")
    List<Long> findIssueIdsByProjectIdAndType(@Param("projectId") Long projectId, @Param("type") Integer type);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null "
            + "and e.projectId = :projectId and lower(e.targetVersion) = lower(:version)")
    List<Long> findIssueIdsByTargetVersion(@Param("projectId") Long projectId,
                                           @Param("version") String version);

    @Query("select distinct e.issueId from AgileIssueEvent e where e.issueId is not null "
            + "and e.projectId = :projectId and e.eventTime >= :from "
            + "and (e.assigneeId is not null or e.eventType = 'ASSIGNED')")
    List<Long> findAssignedIssueIdsSince(@Param("projectId") Long projectId, @Param("from") Instant from);

    @Query("select min(e.eventTime) from AgileIssueEvent e where e.projectId = :projectId")
    Instant firstEventTime(@Param("projectId") Long projectId);

    @Override
    Page<AgileIssueEvent> findAll(Specification<AgileIssueEvent> spec, Pageable pageable);
}
