package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** mantis_tag_table */
@Entity
@Table(name = "mantis_tag_table",
        uniqueConstraints = @UniqueConstraint(name = "uk_tag_org_name",
                columnNames = {"organization_id", "name"}),
        indexes = @Index(name = "idx_tag_organization", columnList = "organization_id"))
@Getter @Setter @NoArgsConstructor
public class Tag {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 100) private String name;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false,
            foreignKey = @ForeignKey(name = "fk_tag_organization"))
    private Organization organization;
    @Column(columnDefinition = "text") private String description = "";
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "user_id") private User creator;
    @Column(name = "date_created") private Instant dateCreated = Instant.now();
}
