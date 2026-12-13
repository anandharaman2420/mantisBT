package com.mantis.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reporting configuration (Phase 10).
 *
 * <pre>
 * app.reports.timezone=UTC
 * app.reports.status-categories:
 *   10: TO_DO
 *   20: IN_PROGRESS
 *   ...
 * </pre>
 *
 * The status mapping is intentionally data/config, not code: Phase 11 can add custom
 * workflow statuses and only needs to map each new status id to TO_DO / IN_PROGRESS / DONE.
 */
@Component
@ConfigurationProperties(prefix = "app.reports")
public class ReportProperties {

    /** Timezone used to turn sprint LocalDate boundaries into instants (IANA id). */
    private String timezone = "UTC";

    /** How far the history endpoint may look back when no explicit range is supplied. */
    private int defaultHistoryDays = 365;

    /** Hard upper bound for a single history query / epic progress range (days). */
    private int maxHistoryDays = 1825;

    /** Maximum number of days rendered in an epic progress series. */
    private int maxChartPoints = 60;

    /** status id -> category (TO_DO / IN_PROGRESS / DONE). Empty = built-in Mantis defaults. */
    private Map<Integer, String> statusCategories = new LinkedHashMap<>();

    public String getTimezone() { return timezone; }
    public void setTimezone(String timezone) { this.timezone = timezone; }

    public int getDefaultHistoryDays() { return defaultHistoryDays; }
    public void setDefaultHistoryDays(int defaultHistoryDays) { this.defaultHistoryDays = defaultHistoryDays; }

    public int getMaxHistoryDays() { return maxHistoryDays; }
    public void setMaxHistoryDays(int maxHistoryDays) { this.maxHistoryDays = maxHistoryDays; }

    public int getMaxChartPoints() { return maxChartPoints; }
    public void setMaxChartPoints(int maxChartPoints) { this.maxChartPoints = maxChartPoints; }

    public Map<Integer, String> getStatusCategories() { return statusCategories; }
    public void setStatusCategories(Map<Integer, String> statusCategories) {
        this.statusCategories = statusCategories == null ? new LinkedHashMap<>() : statusCategories;
    }
}
