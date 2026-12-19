package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.IssueAuditView;
import com.mantis.repo.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Phase 11 issue audit columns. Values are persisted when the real event happens and can be
 * backfilled from the existing issue history (never invented): a missing timestamp stays null
 * until there is an actual history record. Resolved and closed are tracked separately and a
 * reopening records its own timestamp.
 */
@Service
public class IssueAuditService {
    private final IssueRepository issues;
    private final HistoryRepository history;
    private final UserRepository users;
    private final NoteRepository notes;

    public IssueAuditService(IssueRepository issues, HistoryRepository history,
                             UserRepository users, NoteRepository notes) {
        this.issues = issues; this.history = history; this.users = users; this.notes = notes;
    }

    // ------------------------------------------------------------------ live event capture

    public void applyCreated(Issue i, User by, Instant at) {
        i.setLastUpdatedBy(by);
        i.setLastStatusChange(at);
        i.setLastStatusChangeBy(by);
        if (i.getHandler() != null) {
            i.setAssignedDate(at);
            i.setAssignedBy(by);
        }
        if (i.getStatus() >= Lookups.RESOLVED) i.setResolvedDate(at);
        if (i.getStatus() == Lookups.CLOSED) i.setClosedDate(at);
    }

    public void applyUpdated(Issue i, User by, Instant at) {
        i.setLastUpdatedBy(by);
    }

    public void applyAssignment(Issue i, User by, Instant at) {
        if (i.getHandler() != null) {
            i.setAssignedDate(at);
            i.setAssignedBy(by);
        }
    }

    public void applyStatusChange(Issue i, User by, int oldStatus, int newStatus, Instant at) {
        i.setLastStatusChange(at);
        i.setLastStatusChangeBy(by);
        if (newStatus != oldStatus) {
            if (newStatus >= Lookups.RESOLVED && oldStatus < Lookups.RESOLVED) i.setResolvedDate(at);
            if (newStatus == Lookups.CLOSED && oldStatus != Lookups.CLOSED) i.setClosedDate(at);
            if (oldStatus >= Lookups.RESOLVED && newStatus < Lookups.RESOLVED) i.setReopenedDate(at);
        }
    }

    public void applyResolution(Issue i, int newResolution, Instant at) {
        if (newResolution == Lookups.RES_FIXED) i.setFixedDate(at);
    }

    public void applySprintAdded(Issue i, Instant at) {
        i.setSprintAddedDate(at);
    }

    public void applySprintRemoved(Issue i, Instant at) {
        i.setSprintRemovedDate(at);
    }

    public void applyComment(Issue i, Instant at) {
        i.setLastCommentDate(at);
    }

    // ------------------------------------------------------------------ read side

    @Transactional(readOnly = true)
    public IssueAuditView view(Issue i) {
        Map<String, Instant> ts = new LinkedHashMap<>();
        Map<String, String> who = new LinkedHashMap<>();
        put(ts, "created", i.getDateSubmitted());
        put(ts, "lastUpdated", i.getLastUpdated());
        put(ts, "lastStatusChange", i.getLastStatusChange());
        put(ts, "assignedDate", i.getAssignedDate());
        put(ts, "resolvedDate", i.getResolvedDate());
        put(ts, "fixedDate", i.getFixedDate());
        put(ts, "closedDate", i.getClosedDate());
        put(ts, "reopenedDate", i.getReopenedDate());
        put(ts, "sprintAddedDate", i.getSprintAddedDate());
        put(ts, "sprintRemovedDate", i.getSprintRemovedDate());
        put(ts, "lastCommentDate", i.getLastCommentDate());
        if (i.getDueDate() != null) ts.put("dueDate", i.getDueDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant());
        put(who, "createdBy", i.getReporter() == null ? null : i.getReporter().getUsername());
        put(who, "lastUpdatedBy", i.getLastUpdatedBy() == null ? null : i.getLastUpdatedBy().getUsername());
        put(who, "lastStatusChangeBy", i.getLastStatusChangeBy() == null ? null : i.getLastStatusChangeBy().getUsername());
        put(who, "assignedBy", i.getAssignedBy() == null ? null : i.getAssignedBy().getUsername());
        return new IssueAuditView(i.getId(), ts, who);
    }

    private static void put(Map<String, Instant> m, String k, Instant v) { if (v != null) m.put(k, v); }
    private static void put(Map<String, String> m, String k, String v) { if (v != null) m.put(k, v); }

    // ------------------------------------------------------------------ history backfill

    /**
     * Rebuilds audit columns from the existing history of issues that have no audit columns yet.
     * Only real recorded events are used. Returns the number of issues processed.
     */
    @Transactional
    public int backfillBatch(int batchSize) {
        Page<Issue> page = issues.findByAuditBackfilledFalse(PageRequest.of(0, Math.max(1, Math.min(batchSize, 500))));
        if (page.isEmpty()) return 0;
        for (Issue i : page.getContent()) {
            List<IssueHistory> rows = history.findByIssueIdOrderByDateModifiedAscIdAsc(i.getId());
            boolean touched = false;
            for (IssueHistory h : rows) {
                Instant when = h.getDateModified();
                if (when == null) continue;
                String field = h.getFieldName() == null ? "" : h.getFieldName();
                if ("status".equals(field)) {
                    int oldS = intOr(h.getOldValue(), -1);
                    int newS = intOr(h.getNewValue(), -1);
                    if (newS >= 0) {
                        i.setLastStatusChange(when);
                        if (h.getUser() != null) i.setLastStatusChangeBy(h.getUser());
                        if (newS >= Lookups.RESOLVED && (oldS < Lookups.RESOLVED || oldS < 0)) i.setResolvedDate(when);
                        if (newS == Lookups.CLOSED) i.setClosedDate(when);
                        if (oldS >= Lookups.RESOLVED && newS < Lookups.RESOLVED) i.setReopenedDate(when);
                        touched = true;
                    }
                } else if ("handler_id".equals(field)) {
                    long newH = longOr(h.getNewValue(), -1);
                    if (newH > 0) {
                        i.setAssignedDate(when);
                        if (h.getUser() != null) i.setAssignedBy(h.getUser());
                        touched = true;
                    }
                } else if ("resolution".equals(field)) {
                    if (intOr(h.getNewValue(), -1) == Lookups.RES_FIXED) {
                        i.setFixedDate(when); touched = true;
                    }
                } else if ("sprint".equals(field)) {
                    if (h.getNewValue() != null && !h.getNewValue().isBlank()) { i.setSprintAddedDate(when); touched = true; }
                    if (h.getOldValue() != null && !h.getOldValue().isBlank()) { i.setSprintRemovedDate(when); touched = true; }
                }
                if (h.getType() == Lookups.H_NOTE_ADDED) { i.setLastCommentDate(when); touched = true; }
                if (h.getUser() != null) { i.setLastUpdatedBy(h.getUser()); touched = true; }
            }
            i.setAuditBackfilled(true);
            issues.save(i);
        }
        return page.getNumberOfElements();
    }

    private static int intOr(String s, int fallback) {
        try { return Integer.parseInt(s); } catch (Exception e) { return fallback; }
    }

    private static long longOr(String s, long fallback) {
        try { return Long.parseLong(s); } catch (Exception e) { return fallback; }
    }
}
