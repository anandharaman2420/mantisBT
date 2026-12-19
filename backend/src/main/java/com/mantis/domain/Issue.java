package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/**
 * mantis_bug_table + mantis_bug_text_table merged into one entity
 * (description / steps_to_reproduce / additional_information live here).
 * Mantis stored "0" for "no handler"; here handler is simply NULL.
 */
@Entity @Table(name = "mantis_bug_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_bug_project_external_key", columnNames = {"project_id", "external_key"}),
        indexes = {
        @Index(name = "idx_bug_status", columnList = "status"),
        @Index(name = "idx_bug_project", columnList = "project_id"),
        @Index(name = "idx_bug_fixed_in_version", columnList = "fixed_in_version"),
        @Index(name = "idx_bug_issue_type", columnList = "issue_type"),
        @Index(name = "idx_bug_parent", columnList = "parent_issue_id"),
        @Index(name = "idx_bug_epic", columnList = "epic_id"),
        @Index(name = "idx_bug_external_key", columnList = "external_key"),
        @Index(name = "idx_bug_last_status_change", columnList = "last_status_change"),
        @Index(name = "idx_bug_resolved_date", columnList = "resolved_date")})
@Getter @Setter @NoArgsConstructor
public class Issue {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "project_id") private Project project;
    @ManyToOne(optional = false, fetch = FetchType.LAZY) @JoinColumn(name = "reporter_id") private User reporter;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "handler_id") private User handler;
    @Column(name = "duplicate_id") private Long duplicateId;
    private int priority = 30;
    private int severity = 50;
    private int reproducibility = 10;
    private int status = 10;
    private int resolution = 10;
    private int projection = 10;
    private int eta = 10;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "category_id") private Category category;
    @Column(name = "date_submitted") private Instant dateSubmitted = Instant.now();
    @Column(name = "last_updated") private Instant lastUpdated = Instant.now();
    @Column(length = 32) private String os = "";
    @Column(name = "os_build", length = 32) private String osBuild = "";
    @Column(length = 32) private String platform = "";
    @Column(length = 64) private String version = "";
    @Column(name = "fixed_in_version", length = 64) private String fixedInVersion = "";
    @Column(name = "target_version", length = 64) private String targetVersion = "";
    @Column(length = 32) private String build = "";
    @Column(name = "view_state") private int viewState = 10;
    @Column(nullable = false, length = 128) private String summary;
    private boolean sticky = false;
    @Column(nullable = false, columnDefinition = "text") private String description = "";
    @Column(name = "steps_to_reproduce", columnDefinition = "text") private String stepsToReproduce = "";
    @Column(name = "additional_information", columnDefinition = "text") private String additionalInformation = "";

    // ------------------------------------------------------------------ agile hierarchy (phase 7)
    /** Bug / Task / User Story / Epic / Subtask - legacy rows default to Bug. */
    @Column(name = "issue_type", nullable = false, columnDefinition = "integer default 10")
    private int issueType = Lookups.TYPE_BUG;
    /** Self-referencing parent (Epic <- Story <- Task/Bug <- Subtask). */
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "parent_issue_id") private Issue parentIssue;
    /** The Epic this issue belongs to (set directly for stories, derived for their children). */
    @Column(name = "epic_id") private Long epicId;
    @Column(name = "story_points") private Integer storyPoints;
    @Column(name = "acceptance_criteria", columnDefinition = "text") private String acceptanceCriteria;
    @Column(name = "start_date") private LocalDate startDate;
    @Column(name = "due_date") private LocalDate dueDate;
    /** Product backlog ordering position (lower = higher priority in backlog). */
    @Column(name = "backlog_rank") private Integer backlogRank;

    // ------------------------------------------------------------------ phase 11: stable key + audit columns
    /** Stable external key used by Excel import/export (null for issues never imported/exported). */
    @Column(name = "external_key", length = 128) private String externalKey;
    @Column(name = "last_status_change") private Instant lastStatusChange;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "last_status_change_by_id") private User lastStatusChangeBy;
    @Column(name = "assigned_date") private Instant assignedDate;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "assigned_by_id") private User assignedBy;
    @Column(name = "resolved_date") private Instant resolvedDate;
    @Column(name = "closed_date") private Instant closedDate;
    @Column(name = "reopened_date") private Instant reopenedDate;
    @Column(name = "fixed_date") private Instant fixedDate;
    @Column(name = "sprint_added_date") private Instant sprintAddedDate;
    @Column(name = "sprint_removed_date") private Instant sprintRemovedDate;
    @Column(name = "last_comment_date") private Instant lastCommentDate;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "last_updated_by_id") private User lastUpdatedBy;
    /** Internal marker so the one-time history backfill visits each issue exactly once. */
    @Column(name = "audit_backfilled", nullable = false, columnDefinition = "boolean default false")
    private boolean auditBackfilled = false;

    /** mantis_bug_tag_table */
    @ManyToMany
    @JoinTable(name = "mantis_bug_tag_table",
            joinColumns = @JoinColumn(name = "bug_id"), inverseJoinColumns = @JoinColumn(name = "tag_id"))
    private Set<Tag> tags = new HashSet<>();
}
