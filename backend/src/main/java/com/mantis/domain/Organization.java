package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * mantis_organization_table - tenant / organization boundary (Phase 13).
 *
 * <p>Every tenant-owned root row references an organization. The deterministic legacy/default
 * organization has slug {@code default}; it is created by Flyway V4 on upgraded databases and
 * by {@code DataSeeder} on a fresh application database.</p>
 */
@Entity
@Table(name = "mantis_organization_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_organization_slug", columnNames = {"slug"}))
@Getter @Setter @NoArgsConstructor
public class Organization {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String name;

    /** Stable configuration identifier, e.g. {@code default}. */
    @Column(nullable = false, length = 64)
    private String slug;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean enabled = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
