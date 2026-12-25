package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;

/** mantis_project_table */
@Entity
@Table(name = "mantis_project_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_project_org_name",
                columnNames = {"organization_id", "name"}),
        indexes = @Index(name = "idx_project_organization", columnList = "organization_id"))
@Getter @Setter @NoArgsConstructor
public class Project {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** Project names are unique inside one organization, not globally. */
    @Column(nullable = false, length = 128) private String name;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_project_organization"))
    private Organization organization;
    /** 10 development, 30 release, 50 stable, 70 obsolete */
    private int status = 10;
    private boolean enabled = true;
    /** 10 public, 50 private */
    @Column(name = "view_state") private int viewState = 10;
    @Column(columnDefinition = "text") private String description = "";
    /** sub-project support: NULL = top level project */
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "parent_id") private Project parent;
    /** inherit categories, versions, custom fields and access levels from the parent (DDL default keeps old rows valid) */
    @Column(name = "inherit_parent", columnDefinition = "boolean default true") private boolean inheritParent = true;
    /** 10 basic, 20 scrum, 30 kanban (DDL default keeps existing projects on Basic) */
    @Column(nullable = false, columnDefinition = "integer default 10") private int methodology = Lookups.METHOD_BASIC;
}
