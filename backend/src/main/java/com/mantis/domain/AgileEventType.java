package com.mantis.domain;

/** Event types of the append-only Agile reporting ledger (Phase 10). */
public final class AgileEventType {
    private AgileEventType() {}

    // issue lifecycle / state
    public static final String ISSUE_CREATED = "ISSUE_CREATED";
    public static final String ISSUE_DELETED = "ISSUE_DELETED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
    public static final String ISSUE_COMPLETED = "ISSUE_COMPLETED";
    public static final String ISSUE_REOPENED = "ISSUE_REOPENED";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String STORY_POINTS_CHANGED = "STORY_POINTS_CHANGED";
    public static final String ISSUE_TYPE_CHANGED = "ISSUE_TYPE_CHANGED";
    public static final String EPIC_CHANGED = "EPIC_CHANGED";
    public static final String RELEASE_CHANGED = "RELEASE_CHANGED";
    public static final String FIXED_VERSION_CHANGED = "FIXED_VERSION_CHANGED";
    public static final String PROJECT_MOVED = "PROJECT_MOVED";

    // sprint membership
    public static final String SPRINT_ADDED = "SPRINT_ADDED";
    public static final String SPRINT_REMOVED = "SPRINT_REMOVED";
    public static final String SPRINT_MOVED = "SPRINT_MOVED";

    // sprint lifecycle
    public static final String SPRINT_CREATED = "SPRINT_CREATED";
    public static final String SPRINT_UPDATED = "SPRINT_UPDATED";
    public static final String SPRINT_DATES_CHANGED = "SPRINT_DATES_CHANGED";
    public static final String SPRINT_STARTED = "SPRINT_STARTED";
    /** Marker written before the completion workflow moves unfinished issues, so reports can use the
     *  pre-cleanup scope as the sprint boundary. */
    public static final String SPRINT_COMPLETION_STARTED = "SPRINT_COMPLETION_STARTED";
    public static final String SPRINT_COMPLETED = "SPRINT_COMPLETED";
    public static final String SPRINT_CANCELLED = "SPRINT_CANCELLED";

    public static boolean isSprintMembership(String type) {
        return SPRINT_ADDED.equals(type) || SPRINT_REMOVED.equals(type) || SPRINT_MOVED.equals(type);
    }

    public static boolean isSprintLifecycle(String type) {
        return SPRINT_CREATED.equals(type) || SPRINT_UPDATED.equals(type) || SPRINT_DATES_CHANGED.equals(type)
                || SPRINT_STARTED.equals(type) || SPRINT_COMPLETED.equals(type) || SPRINT_CANCELLED.equals(type);
    }
}
