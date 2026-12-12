package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** mantis_sprint_issue_table - links an existing Issue to a Sprint without duplicating issue rows. */
@Entity
@Table(name = "mantis_sprint_issue_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_sprint_issue", columnNames = {"sprint_id", "issue_id"}),
        indexes = {
                @Index(name = "idx_sprint_issue_sprint", columnList = "sprint_id"),
                @Index(name = "idx_sprint_issue_issue", columnList = "issue_id")
        })
@Getter @Setter @NoArgsConstructor
public class SprintIssue {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "sprint_id", nullable = false)
    private Sprint sprint;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "issue_id", nullable = false)
    private Issue issue;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "added_by")
    private User addedBy;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt = Instant.now();
}
