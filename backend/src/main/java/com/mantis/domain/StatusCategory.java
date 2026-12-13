package com.mantis.domain;

/**
 * Workflow-independent status category used by Agile reports (Phase 10).
 *
 * <p>The mapping from a concrete Mantis status id to a category is configurable
 * ({@code app.reports.status-categories}) so that Phase 11 custom statuses can be
 * added without changing a single report query. Reports never compare a status id
 * to a hardcoded "resolved" threshold; they compare categories.</p>
 */
public enum StatusCategory {
    TO_DO("To do"),
    IN_PROGRESS("In progress"),
    DONE("Done");

    private final String label;

    StatusCategory(String label) { this.label = label; }

    public String label() { return label; }

    public boolean isDone() { return this == DONE; }

    public static StatusCategory parse(String value) {
        if (value == null) return TO_DO;
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (normalized) {
            case "IN_PROGRESS", "INPROGRESS", "ACTIVE", "DOING" -> IN_PROGRESS;
            case "DONE", "COMPLETE", "COMPLETED", "CLOSED" -> DONE;
            default -> TO_DO;
        };
    }
}
