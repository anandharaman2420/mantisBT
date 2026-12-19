package com.mantis.repo;

import com.mantis.domain.Issue;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface IssueRepository extends JpaRepository<Issue, Long>, JpaSpecificationExecutor<Issue> {

    /** avoids N+1 selects when listing */
    @Override
    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    Page<Issue> findAll(Specification<Issue> spec, Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findAll(Specification<Issue> spec, org.springframework.data.domain.Sort sort);

    @Query("select i.status, count(i) from Issue i where i.project.id in :ids group by i.status")
    List<Object[]> countByStatus(@Param("ids") Collection<Long> ids);

    @Query("select i.priority, count(i) from Issue i where i.project.id in :ids and i.status < 80 group by i.priority")
    List<Object[]> countOpenByPriority(@Param("ids") Collection<Long> ids);

    @Query("select i.severity, count(i) from Issue i where i.project.id in :ids and i.status < 80 group by i.severity")
    List<Object[]> countOpenBySeverity(@Param("ids") Collection<Long> ids);

    @Query("select count(i) from Issue i where i.project.id in :ids and i.status < 80 and i.handler is null")
    long countUnassigned(@Param("ids") Collection<Long> ids);

    long countByProjectId(Long projectId);
    long countByCategoryId(Long categoryId);

    // ------------------------------------------------------------------ agile hierarchy

    @Override
    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findAllById(Iterable<Long> ids);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByProjectId(Long projectId);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByProjectIdAndTargetVersionIgnoreCase(Long projectId, String targetVersion);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByParentIssueIdOrderByIdAsc(Long parentIssueId);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByEpicIdOrderByIdAsc(Long epicId);

    long countByParentIssueId(Long parentIssueId);

    boolean existsByParentIssueId(Long parentIssueId);

    // ------------------------------------------------------------------ phase 11: import keys + audit

    Optional<Issue> findByProjectIdAndExternalKey(Long projectId, String externalKey);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByProjectIdAndExternalKeyIn(Long projectId, Collection<String> externalKeys);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    Page<Issue> findByAuditBackfilledFalse(Pageable pageable);

    @EntityGraph(attributePaths = {"project", "reporter", "handler", "category"})
    List<Issue> findByProjectIdOrderByIdAsc(Long projectId);

    @Query("select i from Issue i where i.project.id = :projectId and i.id > :afterId order by i.id asc")
    List<Issue> findPageByProjectId(@Param("projectId") Long projectId, @Param("afterId") Long afterId, Pageable pageable);
}
