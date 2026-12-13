package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.repo.AgileIssueEventRepository;
import com.mantis.repo.HistoryRepository;
import com.mantis.repo.IssueRepository;
import com.mantis.repo.SprintIssueRepository;
import com.mantis.repo.SprintRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Reconstructs the historical state of an issue from the Phase 10 reporting ledger.
 *
 * <p>Reports must never read the <em>current</em> status, assignee, story points or sprint
 * membership and pretend that was the state last week. This service builds a small, immutable
 * timeline per issue and answers "what was the state at instant t".</p>
 *
 * <p>Two sources are supported:</p>
 * <ol>
 *   <li>{@link AgileIssueEvent} - the append-only ledger written from Phase 10 onwards.</li>
 *   <li>{@link IssueHistory} - the legacy audit trail, used for data created before Phase 10.
 *       It has no full snapshots, so the current state is rewound by applying every recorded
 *       change in reverse and then replayed forward.</li>
 * </ol>
 */
@Service
@Transactional(readOnly = true)
public class AgileTimelineService {
    private final AgileIssueEventRepository events;
    private final HistoryRepository legacyHistory;
    private final IssueRepository issues;
    private final SprintIssueRepository sprintIssues;
    private final SprintRepository sprints;

    public AgileTimelineService(AgileIssueEventRepository events, HistoryRepository legacyHistory,
                                IssueRepository issues, SprintIssueRepository sprintIssues,
                                SprintRepository sprints) {
        this.events = events;
        this.legacyHistory = legacyHistory;
        this.issues = issues;
        this.sprintIssues = sprintIssues;
        this.sprints = sprints;
    }

    /** State of an issue at one instant. All values are "after the event at {@code time}". */
    public record Snapshot(Instant time, Integer status, Integer storyPoints, Long assigneeId,
                           Long sprintId, Long epicId, Integer issueType, Long projectId,
                           String targetVersion, boolean deleted) {}

    public static final class Timeline {
        private final Long issueId;
        private final String summary;
        private final Long reporterId;
        private final Instant createdAt;
        private final List<Snapshot> snapshots;

        Timeline(Long issueId, String summary, Long reporterId, Instant createdAt, List<Snapshot> snapshots) {
            this.issueId = issueId;
            this.summary = summary == null ? "" : summary;
            this.reporterId = reporterId;
            this.createdAt = createdAt;
            this.snapshots = List.copyOf(snapshots);
        }

        public Long issueId() { return issueId; }
        public String summary() { return summary; }
        public Long reporterId() { return reporterId; }
        public Instant createdAt() { return createdAt; }
        public List<Snapshot> snapshots() { return snapshots; }

        /** Last known state at or before {@code instant}; the earliest state when before the first event. */
        public Snapshot at(Instant instant) {
            if (snapshots.isEmpty()) {
                return new Snapshot(instant, null, null, null, null, null, null, null, null, true);
            }
            Snapshot chosen = snapshots.get(0);
            for (Snapshot s : snapshots) {
                if (s.time().isAfter(instant)) break;
                chosen = s;
            }
            return chosen;
        }

        public boolean inSprint(Long sprintId, Instant instant) {
            return sprintId != null && sprintId.equals(at(instant).sprintId());
        }
    }

    /** Loads timelines for the supplied issue ids (deleted issues are included when the ledger knows them). */
    public Map<Long, Timeline> load(Collection<Long> issueIds) {
        Set<Long> ids = new LinkedHashSet<>();
        if (issueIds != null) {
            for (Long id : issueIds) if (id != null) ids.add(id);
        }
        if (ids.isEmpty()) return Map.of();

        Map<Long, Issue> current = new LinkedHashMap<>();
        for (Issue issue : issues.findAllById(ids)) current.put(issue.getId(), issue);

        Map<Long, List<AgileIssueEvent>> ledger = new LinkedHashMap<>();
        for (AgileIssueEvent e : events.findByIssueIdInOrderByEventTimeAscIdAsc(ids)) {
            if (e.getIssueId() != null) ledger.computeIfAbsent(e.getIssueId(), k -> new ArrayList<>()).add(e);
        }

        Map<Long, List<IssueHistory>> legacy = new LinkedHashMap<>();
        for (IssueHistory h : legacyHistory.findByIssueIdInAndDateModifiedLessThanEqualOrderByDateModifiedAscIdAsc(
                ids, Instant.now())) {
            if (h.getIssue() != null && h.getIssue().getId() != null) {
                legacy.computeIfAbsent(h.getIssue().getId(), k -> new ArrayList<>()).add(h);
            }
        }

        Map<Long, Long> openSprint = new LinkedHashMap<>();
        for (SprintIssue si : sprintIssues.findOpenMembershipsByIssueIds(ids, SprintStatus.COMPLETED)) {
            if (si.getIssue() != null && si.getSprint() != null) {
                openSprint.putIfAbsent(si.getIssue().getId(), si.getSprint().getId());
            }
        }

        Map<Long, Timeline> out = new LinkedHashMap<>();
        for (Long id : ids) {
            Issue issue = current.get(id);
            List<AgileIssueEvent> evs = ledger.get(id);
            Timeline timeline;
            if (evs != null && !evs.isEmpty()) {
                timeline = fromLedger(id, issue, openSprint.get(id), evs);
            } else if (issue != null) {
                timeline = fromLegacy(issue, openSprint.get(id), legacy.getOrDefault(id, List.of()));
            } else {
                timeline = null;   // deleted before the ledger existed: nothing reliable to report
            }
            if (timeline != null) out.put(id, timeline);
        }
        return out;
    }

    public Map<Long, Timeline> loadProject(Long projectId) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (Issue i : issues.findByProjectId(projectId)) ids.add(i.getId());
        ids.addAll(events.findDistinctIssueIdsByProjectId(projectId));
        return load(ids);
    }

    // ------------------------------------------------------------------ ledger

    private Timeline fromLedger(Long issueId, Issue issue, Long openSprintId, List<AgileIssueEvent> evs) {
        List<Change> changes = new ArrayList<>();
        for (AgileIssueEvent e : evs) {
            Change c = ledgerChange(e);
            if (c != null) changes.add(c);
        }
        changes.sort(Comparator.comparing(Change::time).thenComparingLong(Change::order));

        AgileIssueEvent last = evs.get(evs.size() - 1);
        State reference;
        Instant referenceTime;
        if (issue != null) {
            reference = stateFromIssue(issue, openSprintId);
            referenceTime = Instant.now();
        } else {
            reference = stateFromEvent(last);
            referenceTime = last.getEventTime();
        }

        State initial = reference.copy();
        int firstIndex = 0;
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change c = changes.get(i);
            if (c.reset()) {
                initial = State.empty();
                firstIndex = i;
                break;
            }
            initial.applyOld(c);
        }

        Instant start = changes.isEmpty()
                ? (issue != null ? issue.getDateSubmitted() : referenceTime)
                : (firstIndex > 0 || changes.get(0).reset()
                    ? changes.get(0).time().minusNanos(1)
                    : minTime(issue == null ? null : issue.getDateSubmitted(), changes.get(0).time()));

        List<Snapshot> snapshots = new ArrayList<>();
        State state = initial;
        snapshots.add(snapshot(start, state));
        State cursor = initial.copy();
        for (Change c : changes) {
            cursor = c.reset() ? c.after().copy() : cursor.applyNew(c);
            snapshots.add(snapshot(c.time(), cursor));
        }

        String summary = issue != null ? issue.getSummary()
                : last.getIssueSummary() == null ? "" : last.getIssueSummary();
        Long reporter = issue != null && issue.getReporter() != null ? issue.getReporter().getId() : last.getReporterId();
        Instant created = issue != null ? issue.getDateSubmitted() : changes.isEmpty() ? last.getEventTime() : start;
        return new Timeline(issueId, summary, reporter, created, snapshots);
    }

    private Change ledgerChange(AgileIssueEvent e) {
        String type = e.getEventType();
        if (AgileEventType.ISSUE_CREATED.equals(type)) {
            return new Change(e.getEventTime(), e.getId() == null ? 0 : e.getId(), "created",
                    null, null, true, stateFromEvent(e));
        }
        if (AgileEventType.ISSUE_DELETED.equals(type)) {
            return new Change(e.getEventTime(), e.getId() == null ? 0 : e.getId(), "deleted",
                    false, true, false, null);
        }
        if (AgileEventType.STATUS_CHANGED.equals(type) || AgileEventType.ISSUE_COMPLETED.equals(type)
                || AgileEventType.ISSUE_REOPENED.equals(type)) {
            return change(e, "status", intOf(e.getOldNumeric()), e.getStatusId());
        }
        if (AgileEventType.ASSIGNED.equals(type)) {
            return change(e, "assignee", e.getOldNumeric(), e.getAssigneeId());
        }
        if (AgileEventType.STORY_POINTS_CHANGED.equals(type)) {
            return change(e, "storyPoints", intOf(e.getOldNumeric()), e.getStoryPoints());
        }
        if (AgileEventType.EPIC_CHANGED.equals(type)) {
            return change(e, "epic", e.getOldNumeric(), e.getEpicId());
        }
        if (AgileEventType.ISSUE_TYPE_CHANGED.equals(type)) {
            return change(e, "issueType", intOf(e.getOldNumeric()), e.getIssueType());
        }
        if (AgileEventType.RELEASE_CHANGED.equals(type)) {
            return change(e, "targetVersion", blankToNull(e.getOldValue()), blankToNull(e.getNewValue()));
        }
        if (AgileEventType.PROJECT_MOVED.equals(type)) {
            return change(e, "project", e.getOldNumeric(), e.getNewNumeric());
        }
        if (AgileEventType.SPRINT_ADDED.equals(type)) {
            return change(e, "sprint", null, e.getSprintId());
        }
        if (AgileEventType.SPRINT_REMOVED.equals(type)) {
            return change(e, "sprint", e.getSprintId(), null);
        }
        if (AgileEventType.SPRINT_MOVED.equals(type)) {
            return change(e, "sprint", e.getRelatedSprintId(), e.getSprintId());
        }
        return null;
    }

    private static Change change(AgileIssueEvent e, String field, Object oldV, Object newV) {
        return new Change(e.getEventTime(), e.getId() == null ? 0 : e.getId(), field, oldV, newV, false, null);
    }

    // ------------------------------------------------------------------ legacy audit trail

    private Timeline fromLegacy(Issue issue, Long openSprintId, List<IssueHistory> rows) {
        State reference = stateFromIssue(issue, openSprintId);
        List<Change> changes = new ArrayList<>();
        for (IssueHistory h : rows) {
            if (h.getType() == Lookups.H_NEW_BUG) continue;    // no values; the current state is the reference
            Change c = legacyChange(issue.getProject().getId(), h);
            if (c != null) changes.add(c);
        }
        changes.sort(Comparator.comparing(Change::time).thenComparingLong(Change::order));

        State initial = reference.copy();
        for (int i = changes.size() - 1; i >= 0; i--) initial.applyOld(changes.get(i));

        List<Snapshot> snapshots = new ArrayList<>();
        Instant start = changes.isEmpty() ? issue.getDateSubmitted()
                : minTime(issue.getDateSubmitted(), changes.get(0).time());
        snapshots.add(snapshot(start, initial));
        State cursor = initial.copy();
        for (Change c : changes) {
            cursor = cursor.applyNew(c);
            snapshots.add(snapshot(c.time(), cursor));
        }
        return new Timeline(issue.getId(), issue.getSummary(),
                issue.getReporter() == null ? null : issue.getReporter().getId(),
                issue.getDateSubmitted(), snapshots);
    }

    private Change legacyChange(Long projectId, IssueHistory h) {
        String field = h.getFieldName();
        if (field == null) return null;
        Instant time = h.getDateModified();
        long order = h.getId() == null ? 0 : h.getId();
        String oldRaw = h.getOldValue();
        String newRaw = h.getNewValue();
        return switch (field) {
            case "status" -> new Change(time, order, "status", intOf(parseLong(oldRaw)), intOf(parseLong(newRaw)), false, null);
            case "handler_id" -> new Change(time, order, "assignee", parseLong(oldRaw), parseLong(newRaw), false, null);
            case "story_points" -> new Change(time, order, "storyPoints", intOf(parseLong(oldRaw)), intOf(parseLong(newRaw)), false, null);
            case "epic_id" -> new Change(time, order, "epic", parseLong(oldRaw), parseLong(newRaw), false, null);
            case "issue_type" -> new Change(time, order, "issueType", intOf(parseLong(oldRaw)), intOf(parseLong(newRaw)), false, null);
            case "project_id" -> new Change(time, order, "project", parseLong(oldRaw), parseLong(newRaw), false, null);
            case "target_version" -> new Change(time, order, "targetVersion", blankToNull(oldRaw), blankToNull(newRaw), false, null);
            case "sprint" -> {
                Long oldSprint = resolveSprint(projectId, oldRaw);
                Long newSprint = resolveSprint(projectId, newRaw);
                // A name we cannot resolve must not be interpreted as "removed from sprint".
                if ((oldRaw != null && !oldRaw.isBlank() && oldSprint == null)
                        || (newRaw != null && !newRaw.isBlank() && newSprint == null)) yield null;
                yield new Change(time, order, "sprint", oldSprint, newSprint, false, null);
            }
            default -> null;
        };
    }

    private Long resolveSprint(Long projectId, String name) {
        if (name == null || name.isBlank()) return null;
        return sprints.findFirstByProjectIdAndNameIgnoreCaseOrderByIdAsc(projectId, name.trim())
                .map(Sprint::getId)
                .orElseGet(() -> sprints.findFirstByNameIgnoreCaseOrderByIdAsc(name.trim())
                        .map(Sprint::getId).orElse(null));
    }

    // ------------------------------------------------------------------ state helpers

    private static State stateFromIssue(Issue issue, Long openSprintId) {
        return new State(issue.getStatus(), issue.getStoryPoints(),
                issue.getHandler() == null ? null : issue.getHandler().getId(),
                openSprintId, issue.getEpicId(), issue.getIssueType(),
                issue.getProject() == null ? null : issue.getProject().getId(),
                blankToNull(issue.getTargetVersion()), false);
    }

    private static State stateFromEvent(AgileIssueEvent e) {
        return new State(e.getStatusId(), e.getStoryPoints(), e.getAssigneeId(), e.getSprintId(),
                e.getEpicId(), e.getIssueType(), e.getProjectId(), blankToNull(e.getTargetVersion()), false);
    }

    private static Snapshot snapshot(Instant time, State state) {
        return new Snapshot(time, state.status, state.storyPoints, state.assigneeId, state.sprintId,
                state.epicId, state.issueType, state.projectId, state.targetVersion, state.deleted);
    }

    private static Instant minTime(Instant a, Instant b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }

    private static Integer intOf(Long value) { return value == null ? null : value.intValue(); }

    private static Long parseLong(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Change(Instant time, long order, String field, Object oldV, Object newV,
                          boolean reset, State after) {}

    private static final class State {
        Integer status;
        Integer storyPoints;
        Long assigneeId;
        Long sprintId;
        Long epicId;
        Integer issueType;
        Long projectId;
        String targetVersion;
        boolean deleted;

        State(Integer status, Integer storyPoints, Long assigneeId, Long sprintId, Long epicId,
              Integer issueType, Long projectId, String targetVersion, boolean deleted) {
            this.status = status;
            this.storyPoints = storyPoints;
            this.assigneeId = assigneeId;
            this.sprintId = sprintId;
            this.epicId = epicId;
            this.issueType = issueType;
            this.projectId = projectId;
            this.targetVersion = targetVersion;
            this.deleted = deleted;
        }

        static State empty() { return new State(null, null, null, null, null, null, null, null, false); }

        State copy() {
            return new State(status, storyPoints, assigneeId, sprintId, epicId, issueType, projectId,
                    targetVersion, deleted);
        }

        State applyOld(Change c) { return apply(c.field(), c.oldV()); }

        State applyNew(Change c) { return apply(c.field(), c.newV()); }

        private State apply(String field, Object value) {
            switch (field) {
                case "status" -> status = intOf(asLong(value));
                case "storyPoints" -> storyPoints = intOf(asLong(value));
                case "assignee" -> assigneeId = asLong(value);
                case "sprint" -> sprintId = asLong(value);
                case "epic" -> epicId = asLong(value);
                case "issueType" -> issueType = intOf(asLong(value));
                case "project" -> projectId = asLong(value);
                case "targetVersion" -> targetVersion = value == null ? null : String.valueOf(value);
                case "deleted" -> {
                    deleted = Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
                    if (deleted) sprintId = null;
                }
                default -> { }
            }
            return this;
        }

        private static Long asLong(Object value) {
            if (value == null) return null;
            if (value instanceof Number n) return n.longValue();
            String s = String.valueOf(value);
            if (s.isBlank()) return null;
            try {
                return Long.valueOf(s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }
}
