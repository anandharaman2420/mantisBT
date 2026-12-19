package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** Phase 11: custom dashboard owned by a user and isolated to a project. */
@Entity
@Table(name = "mantis_dashboard_table",
        indexes = {
                @Index(name = "idx_dashboard_project", columnList = "project_id"),
                @Index(name = "idx_dashboard_owner", columnList = "owner_id")
        })
@Getter @Setter @NoArgsConstructor
public class Dashboard {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(columnDefinition = "text")
    private String description = "";

    /** PRIVATE or PROJECT */
    @Column(nullable = false, length = 16)
    private String visibility = "PRIVATE";

    /** minimum project role allowed to view a PROJECT dashboard (Lookups access level) */
    @Column(name = "view_access_level", nullable = false)
    private int viewAccessLevel = Lookups.VIEWER;

    @Column(name = "is_default", nullable = false, columnDefinition = "boolean default false")
    private boolean defaultDashboard = false;

    /** JSON grid layout (widget id -> x/y/width/height) */
    @Column(name = "layout_json", columnDefinition = "text")
    private String layoutJson = "[]";

    @Column(name = "template_key", length = 64)
    private String templateKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;
}
