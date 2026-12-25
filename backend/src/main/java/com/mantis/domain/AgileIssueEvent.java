package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * Append-only reporting ledger for Agile reports (Phase 10).
 *
 * <p>This is deliberately not a replacement for {@link IssueHistory} / {@link SprintHistory}:
 * those remain the user-facing audit trail. This table stores a denormalised, immutable
 * snapshot of every reporting-relevant change so that charts can be reconstructed even
 * after an issue or sprint has been changed or deleted.</p>
 *
 * <p>Issue/sprint/user ids are plain columns (no FK) on purpose: a deleted issue must not
 * delete the evidence that it existed and contributed work. Project reports are always
 * scoped by {@code project_id}; unknown ids simply never match a live project.</p>
 */
@Entity
@Table(name = "mantis_agile_issue_event_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_agile_event_source",
                columnNames = {"source", "source_id"}),
        indexes = {
                @Index(name = "idx_agile_event_project_time", columnList = "project_id, event_time"),
                @Index(name = "idx_agile_event_project_type", columnList = "project_id, event_type"),
                @Index(name = "idx_agile_event_sprint_time", columnList = "sprint_id, event_time"),
                @Index(name = "idx_agile_event_issue_time", columnList = "issue_id, event_time"),
                @Index(name = "idx_agile_event_assignee", columnList = "assignee_id"),
                @Index(name = "idx_agile_event_epic", columnList = "epic_id"),
                @Index(name = "idx_agile_event_target_version", columnList = "project_id, target_version"),
                @Index(name = "idx_agile_event_organization_time", columnList = "organization_id, event_time")
        })
@Getter @Setter @NoArgsConstructor
public class AgileIssueEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Tenant scope of the ledger row. Plain column (no FK) so the append-only evidence survives
     * project/organization cleanup just like the existing plain project/issue/sprint ids.
     */
    @Column(name = "organization_id", nullable = false)
    private Long organizationId;

    @Column(name = "project_id", nullable = false)
    private Long projectId;

    @Column(name = "issue_id")
    private Long issueId;

    /** The sprint affected by a membership event (for a move: the destination sprint). */
    @Column(name = "sprint_id")
    private Long sprintId;

    /** For SPRINT_MOVED: the previous sprint. */
    @Column(name = "related_sprint_id")
    private Long relatedSprintId;

    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;

    @Column(name = "issue_summary", columnDefinition = "text")
    private String issueSummary;

    @Column(name = "issue_type")
    private Integer issueType;

    /** Status id after the event. */
    @Column(name = "status_id")
    private Integer statusId;

    /** Story points after the event; null = no estimate. */
    @Column(name = "story_points")
    private Integer storyPoints;

    /** Assignee after the event; null = unassigned. */
    @Column(name = "assignee_id")
    private Long assigneeId;

    @Column(name = "reporter_id")
    private Long reporterId;

    @Column(name = "epic_id")
    private Long epicId;

    @Column(name = "target_version", length = 64)
    private String targetVersion;

    @Column(name = "fixed_version", length = 64)
    private String fixedVersion;

    @Column(name = "view_state")
    private Integer viewState;

    @Column(name = "old_value", columnDefinition = "text")
    private String oldValue;

    @Column(name = "new_value", columnDefinition = "text")
    private String newValue;

    @Column(name = "old_numeric")
    private Long oldNumeric;

    @Column(name = "new_numeric")
    private Long newNumeric;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "event_time", nullable = false)
    private Instant eventTime = Instant.now();

    /** ISSUE_HISTORY / SPRINT_HISTORY / ISSUE_DELETE / BACKFILL. Used with source_id for idempotency. */
    @Column(length = 32)
    private String source;

    @Column(name = "source_id")
    private Long sourceId;

    @Column(columnDefinition = "text")
    private String details;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /** True for in-memory events derived from legacy IssueHistory rows (not persisted). */
    @Transient
    private boolean legacy;
}
