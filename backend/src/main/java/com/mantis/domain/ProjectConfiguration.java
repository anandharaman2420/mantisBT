package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * Phase 11: project-level configuration. Every section is a validated JSON document stored in its
 * own column so one section can evolve independently without touching existing project settings.
 * Missing row / empty section = safe defaults (the configuration service never returns null).
 */
@Entity
@Table(name = "mantis_project_config_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_project_config_project", columnNames = "project_id"))
@Getter @Setter @NoArgsConstructor
public class ProjectConfiguration {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(name = "board_config", columnDefinition = "text", nullable = false) private String boardConfig = "{}";
    @Column(name = "filter_config", columnDefinition = "text", nullable = false) private String filterConfig = "{}";
    @Column(name = "custom_field_config", columnDefinition = "text", nullable = false) private String customFieldConfig = "{}";
    @Column(name = "bug_aging_config", columnDefinition = "text", nullable = false) private String bugAgingConfig = "{}";
    @Column(name = "audit_config", columnDefinition = "text", nullable = false) private String auditConfig = "{}";
    @Column(name = "dashboard_defaults", columnDefinition = "text", nullable = false) private String dashboardDefaults = "{}";
    @Column(name = "import_export_config", columnDefinition = "text", nullable = false) private String importExportConfig = "{}";
    @Column(name = "status_category_config", columnDefinition = "text", nullable = false) private String statusCategoryConfig = "{}";
    @Column(name = "report_visibility_config", columnDefinition = "text", nullable = false) private String reportVisibilityConfig = "{}";

    @Column(name = "updated_at", nullable = false) private Instant updatedAt = Instant.now();
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "updated_by") private User updatedBy;
}
