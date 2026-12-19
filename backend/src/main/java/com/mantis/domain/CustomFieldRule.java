package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;

/**
 * Phase 11: per-issue-type custom field configuration. issueType = 0 means "all issue types"
 * (fallback when no type-specific rule exists). Existing CustomField flags remain the global
 * default, so old values and forms keep working unchanged.
 */
@Entity
@Table(name = "mantis_custom_field_rule_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_cf_rule_field_type", columnNames = {"field_id", "issue_type"}),
        indexes = @Index(name = "idx_cf_rule_field", columnList = "field_id"))
@Getter @Setter @NoArgsConstructor
public class CustomFieldRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "field_id", nullable = false)
    private CustomField field;

    /** 0 = all issue types, otherwise Lookups.TYPE_* */
    @Column(name = "issue_type", nullable = false)
    private int issueType = 0;

    @Column(name = "required_flag", nullable = false, columnDefinition = "boolean default false")
    private boolean required = false;

    @Column(name = "visible_flag", nullable = false, columnDefinition = "boolean default true")
    private boolean visible = true;

    @Column(name = "editable_flag", nullable = false, columnDefinition = "boolean default true")
    private boolean editable = true;

    /** 0 = inherit field accessLevelRw; otherwise minimum project access level to edit */
    @Column(name = "edit_access_level", nullable = false)
    private int editAccessLevel = 0;

    @Column(name = "sequence", nullable = false)
    private int sequence = 0;

    @Column(name = "default_value", columnDefinition = "text")
    private String defaultValue;
}
