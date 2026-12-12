package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;

/** mantis_kanban_wip_table - optional per-status WIP limit for Kanban boards (Phase 9). */
@Entity
@Table(name = "mantis_kanban_wip_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_kanban_wip_project_status", columnNames = {"project_id", "status"}),
        indexes = @Index(name = "idx_kanban_wip_project", columnList = "project_id"))
@Getter @Setter @NoArgsConstructor
public class KanbanWipLimit {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @Column(nullable = false)
    private int status;

    @Column(name = "wip_limit")
    private Integer wipLimit;
}
