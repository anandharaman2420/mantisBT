package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/**
 * mantis_organization_member_table - membership of a global user account in one organization.
 *
 * <p>The same user may belong to multiple organizations with different roles. Organization
 * roles are scoped to the membership row and do not replace global user identity or the
 * existing per-project access level. The last active OWNER of an organization must not be
 * removed, deactivated, moved or demoted (guarded by a PostgreSQL trigger in Flyway V4 and
 * by the future membership service).</p>
 */
@Entity
@Table(name = "mantis_organization_member_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_org_member_org_user",
                columnNames = {"organization_id", "user_id"}),
        indexes = {
                @Index(name = "idx_org_member_user", columnList = "user_id"),
                @Index(name = "idx_org_member_org_role_active", columnList = "organization_id, role, active")
        })
@Getter @Setter @NoArgsConstructor
public class OrganizationMember {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_org_member_organization"))
    private Organization organization;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_org_member_user"))
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private OrganizationRole role = OrganizationRole.MEMBER;

    @Column(nullable = false, columnDefinition = "boolean default true")
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}
