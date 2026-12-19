package com.mantis.domain;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** Phase 11: a reusable widget inside a dashboard. Configuration is validated JSON, never SQL. */
@Entity
@Table(name = "mantis_dashboard_widget_table",
        indexes = @Index(name = "idx_dashboard_widget_dashboard", columnList = "dashboard_id"))
@Getter @Setter @NoArgsConstructor
public class DashboardWidget {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "dashboard_id", nullable = false)
    private Dashboard dashboard;

    /** COUNT, CHART, TABLE, AGILE, TREND */
    @Column(name = "widget_type", nullable = false, length = 32)
    private String widgetType = "COUNT";

    @Column(nullable = false, length = 128)
    private String title;

    /** JSON query definition (validated allow-listed fields, no SQL) */
    @Column(name = "query_json", columnDefinition = "text")
    private String queryJson = "{}";

    /** KPI, BAR, HORIZONTAL_BAR, STACKED_BAR, PIE, DONUT, LINE, AREA, TABLE */
    @Column(name = "visualization", nullable = false, length = 32)
    private String visualization = "KPI";

    /** JSON display options (groupBy, metric, columns, sort, maxRows, dateRange ...) */
    @Column(name = "config_json", columnDefinition = "text")
    private String configJson = "{}";

    @Column(nullable = false)
    private int position = 0;

    @Column(nullable = false)
    private int width = 6;

    @Column(nullable = false)
    private int height = 2;

    @Column(name = "refresh_seconds")
    private Integer refreshSeconds;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
