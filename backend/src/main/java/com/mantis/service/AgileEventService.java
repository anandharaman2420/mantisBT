package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.repo.AgileIssueEventRepository;
import com.mantis.repo.ProjectRepository;
import com.mantis.repo.SprintRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Writes the append-only reporting ledger. All methods are called from inside the
 * surrounding business transaction (HistoryService / SprintService / IssueService),
 * so a reporting event is committed exactly when the business change is committed.
 *
 * <p>Every persisted row carries {@code source + source_id}; the unique constraint on
 * that pair prevents duplicate events when a history row is processed twice.</p>
 */
@Service
public class AgileEventService {
    private final AgileIssueEventRepository events;
    private final SprintRepository sprints;
    private final StatusCategoryService categories;
    private final ProjectRepository projects;

    public AgileEventService(AgileIssueEventRepository events, SprintRepository sprints,
                             StatusCategoryService categories, ProjectRepository projects) {
        this.events = events;
        this.sprints = sprints;
        this.categories = categories;
        this.projects = projects;
    }

    // ------------------------------------------------------------------ issue history

    public void recordIssueHistory(User actor, Issue issue, String field, Object oldV, Object newV,
                                   int historyType, Long historyId) {
        if (historyId == null) return;

        String type;
        Long oldNumeric = null;
        Long newNumeric = null;
        String oldValue = oldV == null ? null : String.valueOf(oldV);
        String newValue = newV == null ? null : String.valueOf(newV);
        Long sprintId = null;
        Long relatedSprintId = null;

        if (historyType == Lookups.H_NEW_BUG) {
            type = AgileEventType.ISSUE_CREATED;
        } else if ("status".equals(field)) {
            Integer oldStatus = parseInt(oldValue);
            Integer newStatus = parseInt(newValue);
            if (newStatus == null) return;
            oldNumeric = oldStatus == null ? null : oldStatus.longValue();
            newNumeric = newStatus.longValue();
            StatusCategory oldCategory = categories.of(oldStatus);
            StatusCategory newCategory = categories.of(newStatus);
            type = newCategory.isDone() && !oldCategory.isDone() ? AgileEventType.ISSUE_COMPLETED
                    : oldCategory.isDone() && !newCategory.isDone() ? AgileEventType.ISSUE_REOPENED
                    : AgileEventType.STATUS_CHANGED;
        } else if ("story_points".equals(field)) {
            oldNumeric = parseLong(oldValue);
            newNumeric = parseLong(newValue);
            type = AgileEventType.STORY_POINTS_CHANGED;
        } else if ("handler_id".equals(field)) {
            oldNumeric = parseLong(oldValue);
            newNumeric = parseLong(newValue);
            type = AgileEventType.ASSIGNED;
        } else if ("sprint".equals(field)) {
            SprintRef oldSprint = resolveSprint(issue.getProject().getId(), oldValue);
            SprintRef newSprint = resolveSprint(issue.getProject().getId(), newValue);
            if (oldSprint == null && newSprint == null) return;
            if (oldSprint == null) type = AgileEventType.SPRINT_ADDED;
            else if (newSprint == null) type = AgileEventType.SPRINT_REMOVED;
            else type = AgileEventType.SPRINT_MOVED;
            sprintId = newSprint == null ? (oldSprint == null ? null : oldSprint.id())
                    : newSprint.id();
            relatedSprintId = newSprint != null && oldSprint != null ? oldSprint.id() : null;
        } else if ("epic_id".equals(field)) {
            oldNumeric = parseLong(oldValue);
            newNumeric = parseLong(newValue);
            type = AgileEventType.EPIC_CHANGED;
        } else if ("issue_type".equals(field)) {
            oldNumeric = parseLong(oldValue);
            newNumeric = parseLong(newValue);
            type = AgileEventType.ISSUE_TYPE_CHANGED;
        } else if ("target_version".equals(field)) {
            type = AgileEventType.RELEASE_CHANGED;
        } else if ("fixed_in_version".equals(field)) {
            type = AgileEventType.FIXED_VERSION_CHANGED;
        } else if ("project_id".equals(field)) {
            oldNumeric = parseLong(oldValue);
            newNumeric = parseLong(newValue);
            type = AgileEventType.PROJECT_MOVED;
        } else {
            return;
        }

        AgileIssueEvent e = snapshot(issue, actor, type);
        e.setSource("ISSUE_HISTORY");
        e.setSourceId(historyId);
        e.setOldValue(oldValue);
        e.setNewValue(newValue);
        e.setOldNumeric(oldNumeric);
        e.setNewNumeric(newNumeric);
        e.setSprintId(sprintId);
        e.setRelatedSprintId(relatedSprintId);
        e.setEventTime(Instant.now());

        // The generic snapshot above reflects the entity *before* the service writes the new value.
        // Apply the event's own "after" state explicitly.
        if (AgileEventType.STATUS_CHANGED.equals(type) || AgileEventType.ISSUE_COMPLETED.equals(type)
                || AgileEventType.ISSUE_REOPENED.equals(type)) {
            e.setStatusId(newNumeric == null ? issue.getStatus() : newNumeric.intValue());
        } else if (AgileEventType.STORY_POINTS_CHANGED.equals(type)) {
            e.setStoryPoints(newNumeric == null ? null : newNumeric.intValue());
        } else if (AgileEventType.ASSIGNED.equals(type)) {
            e.setAssigneeId(newNumeric);
        } else if (AgileEventType.EPIC_CHANGED.equals(type)) {
            e.setEpicId(newNumeric);
        } else if (AgileEventType.ISSUE_TYPE_CHANGED.equals(type)) {
            e.setIssueType(newNumeric == null ? issue.getIssueType() : newNumeric.intValue());
        } else if (AgileEventType.RELEASE_CHANGED.equals(type)) {
            e.setTargetVersion(normalizeVersion(newValue));
        } else if (AgileEventType.FIXED_VERSION_CHANGED.equals(type)) {
            e.setFixedVersion(normalizeVersion(newValue));
        } else if (AgileEventType.PROJECT_MOVED.equals(type) && newNumeric != null) {
            e.setProjectId(newNumeric);
            Organization targetOrg = projects.findById(newNumeric).map(Project::getOrganization).orElse(null);
            if (targetOrg != null) e.setOrganizationId(targetOrg.getId());
        }

        events.save(e);
    }

    // ------------------------------------------------------------------ sprint lifecycle

    public void recordSprintHistory(Sprint sprint, User actor, String eventType, String details,
                                    String oldValue, String newValue, Long historyId) {
        if (historyId == null) return;
        String type = switch (eventType == null ? "" : eventType.toUpperCase(Locale.ROOT)) {
            case "CREATED", AgileEventType.SPRINT_CREATED -> AgileEventType.SPRINT_CREATED;
            case "STARTED", AgileEventType.SPRINT_STARTED -> AgileEventType.SPRINT_STARTED;
            case "COMPLETION_STARTED", AgileEventType.SPRINT_COMPLETION_STARTED -> AgileEventType.SPRINT_COMPLETION_STARTED;
            case "COMPLETED", AgileEventType.SPRINT_COMPLETED -> AgileEventType.SPRINT_COMPLETED;
            case "CANCELLED", AgileEventType.SPRINT_CANCELLED -> AgileEventType.SPRINT_CANCELLED;
            case "DATES_CHANGED", AgileEventType.SPRINT_DATES_CHANGED -> AgileEventType.SPRINT_DATES_CHANGED;
            default -> AgileEventType.SPRINT_UPDATED;
        };
        AgileIssueEvent e = new AgileIssueEvent();
        e.setOrganizationId(sprint.getProject().getOrganization().getId());
        e.setProjectId(sprint.getProject().getId());
        e.setSprintId(sprint.getId());
        e.setEventType(type);
        e.setActorId(actor == null ? null : actor.getId());
        e.setEventTime(Instant.now());
        e.setSource("SPRINT_HISTORY");
        e.setSourceId(historyId);
        e.setDetails(details);
        e.setOldValue(oldValue);
        e.setNewValue(newValue);
        events.save(e);
    }

    // ------------------------------------------------------------------ deletion

    /** Internal scope marker (not shown in sprint history); used to pin the completion boundary. */
    public void recordSprintMarker(Sprint sprint, User actor, String type) {
        AgileIssueEvent e = new AgileIssueEvent();
        e.setOrganizationId(sprint.getProject().getOrganization().getId());
        e.setProjectId(sprint.getProject().getId());
        e.setSprintId(sprint.getId());
        e.setEventType(type);
        e.setActorId(actor == null ? null : actor.getId());
        e.setEventTime(Instant.now());
        e.setSource("SPRINT_MARKER");
        e.setSourceId(null);
        events.save(e);
    }

    public void recordIssueDeleted(User actor, Issue issue, Long activeSprintId) {
        if (events.existsBySourceAndSourceId("ISSUE_DELETE", issue.getId())) return;
        AgileIssueEvent e = snapshot(issue, actor, AgileEventType.ISSUE_DELETED);
        e.setSprintId(activeSprintId);
        e.setSource("ISSUE_DELETE");
        e.setSourceId(issue.getId());
        e.setEventTime(Instant.now());
        e.setDetails("Issue deleted; snapshot preserved for historical reports");
        events.save(e);
    }

    // ------------------------------------------------------------------ helpers

    private AgileIssueEvent snapshot(Issue issue, User actor, String type) {
        AgileIssueEvent e = new AgileIssueEvent();
        e.setOrganizationId(issue.getProject().getOrganization().getId());
        e.setProjectId(issue.getProject().getId());
        e.setIssueId(issue.getId());
        e.setEventType(type);
        e.setIssueSummary(issue.getSummary());
        e.setIssueType(issue.getIssueType());
        e.setStatusId(issue.getStatus());
        e.setStoryPoints(issue.getStoryPoints());
        e.setAssigneeId(issue.getHandler() == null ? null : issue.getHandler().getId());
        e.setReporterId(issue.getReporter() == null ? null : issue.getReporter().getId());
        e.setEpicId(issue.getEpicId());
        e.setTargetVersion(normalizeVersion(issue.getTargetVersion()));
        e.setFixedVersion(normalizeVersion(issue.getFixedInVersion()));
        e.setViewState(issue.getViewState());
        e.setActorId(actor == null ? null : actor.getId());
        e.setCreatedAt(Instant.now());
        return e;
    }

    private SprintRef resolveSprint(Long projectId, String name) {
        if (name == null || name.isBlank()) return null;
        return sprints.findFirstByProjectIdAndNameIgnoreCaseOrderByIdAsc(projectId, name)
                .map(s -> new SprintRef(s.getId(), s.getName()))
                .orElseGet(() -> sprints.findFirstByNameIgnoreCaseOrderByIdAsc(name)
                        .map(s -> new SprintRef(s.getId(), s.getName())).orElse(null));
    }

    private static String normalizeVersion(String v) {
        return v == null ? "" : v;
    }

    private static Integer parseInt(String v) {
        Long l = parseLong(v);
        return l == null ? null : l.intValue();
    }

    private static Long parseLong(String v) {
        if (v == null || v.isBlank()) return null;
        try {
            return Long.valueOf(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private record SprintRef(Long id, String name) {}
}
