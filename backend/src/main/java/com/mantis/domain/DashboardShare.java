package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;

/** Phase 11: role-based or user-specific dashboard sharing. */
@Entity
@Table(name = "mantis_dashboard_share_table",
        indexes = @Index(name = "idx_dashboard_share_dashboard", columnList = "dashboard_id"))
@Getter @Setter @NoArgsConstructor
public class DashboardShare {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "dashboard_id", nullable = false)
    private Dashboard dashboard;

    /** nullable: null = role-based share for everyone with at least accessLevel in the project */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(name = "access_level", nullable = false)
    private int accessLevel = Lookups.VIEWER;

    @Column(name = "can_edit", nullable = false, columnDefinition = "boolean default false")
    private boolean canEdit = false;
}
