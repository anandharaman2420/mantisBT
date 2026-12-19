package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** Phase 11: tracked Excel import job (validation preview, execution result, retry guard). */
@Entity
@Table(name = "mantis_import_job_table",
        indexes = {
                @Index(name = "idx_import_job_project", columnList = "project_id"),
                @Index(name = "idx_import_job_user", columnList = "user_id")
        })
@Getter @Setter @NoArgsConstructor
public class ImportJob {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(length = 255)
    private String filename;

    /** CREATE_NEW, UPDATE_EXISTING, CREATE_OR_UPDATE */
    @Column(nullable = false, length = 32)
    private String mode = "CREATE_OR_UPDATE";

    /** VALIDATED, RUNNING, COMPLETED, PARTIAL, FAILED */
    @Column(nullable = false, length = 24)
    private String status = "VALIDATED";

    @Column(name = "total_rows")
    private int totalRows = 0;

    @Column(name = "new_count")
    private int newCount = 0;

    @Column(name = "updated_count")
    private int updatedCount = 0;

    @Column(name = "skipped_count")
    private int skippedCount = 0;

    @Column(name = "failed_count")
    private int failedCount = 0;

    /** full JSON validation / execution report (row errors, created/updated keys) */
    @Column(name = "report_json", columnDefinition = "text")
    private String reportJson;

    @Column(name = "file_checksum", length = 64)
    private String fileChecksum;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;
}
