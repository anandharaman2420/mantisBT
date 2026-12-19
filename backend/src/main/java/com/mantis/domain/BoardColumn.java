package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;

/**
 * Phase 11: configurable board column. A column maps one or more workflow status ids (or a
 * status category) to a visual column; WIP limit, filters and card fields are stored per column.
 * Existing status ids are never changed - a column only groups them.
 */
@Entity
@Table(name = "mantis_board_column_table",
        indexes = {
                @Index(name = "idx_board_column_project", columnList = "project_id"),
                @Index(name = "idx_board_column_project_board", columnList = "project_id, board_type, position")
        })
@Getter @Setter @NoArgsConstructor
public class BoardColumn {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    /** SCRUM or KANBAN */
    @Column(name = "board_type", nullable = false, length = 16)
    private String boardType = "KANBAN";

    /** nullable: personal board view owned by this user */
    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, length = 64)
    private String name;

    @Column(nullable = false)
    private int position = 0;

    /** comma separated Mantis status ids handled by this column (e.g. "10,20,30") */
    @Column(name = "status_ids", length = 255)
    private String statusIds = "";

    /** optional status category (TO_DO / IN_PROGRESS / DONE) when the column maps a category */
    @Column(name = "status_category", length = 32)
    private String statusCategory;

    @Column(name = "wip_limit")
    private Integer wipLimit;

    @Column(nullable = false, columnDefinition = "boolean default false")
    private boolean hidden = false;

    /** optional JSON filter applied to issues shown in the column */
    @Column(name = "filter_json", columnDefinition = "text")
    private String filterJson = "{}";

    /** JSON list of card fields shown on issue cards */
    @Column(name = "card_fields", columnDefinition = "text")
    private String cardFields = "[]";
}
