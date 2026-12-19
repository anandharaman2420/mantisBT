package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.IssueRepository;
import com.mantis.repo.SprintHistoryRepository;
import com.mantis.repo.SprintIssueRepository;
import com.mantis.repo.SprintRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * Phase 8: Sprint CRUD, lifecycle transitions (FUTURE -> ACTIVE -> COMPLETED),
 * sprint planning, dashboard metrics, and audit history.
 */
@Service
@Transactional
public class SprintService {
    private final SprintRepository sprints;
    private final SprintIssueRepository sprintIssues;
    private final SprintHistoryRepository sprintHistory;
    private final IssueRepository issues;
    private final IssueService issueService;
    private final BacklogService backlogService;
    private final HistoryService issueHistory;
    private final AgileEventService agileEvents;
    private final StatusCategoryService statusCategories;
    private final IssueAuditService audit;

    public SprintService(SprintRepository sprints, SprintIssueRepository sprintIssues,
                         SprintHistoryRepository sprintHistory, IssueRepository issues,
                         IssueService issueService, BacklogService backlogService,
                         HistoryService issueHistory, AgileEventService agileEvents,
                         StatusCategoryService statusCategories, IssueAuditService audit) {
        this.sprints = sprints;
        this.sprintIssues = sprintIssues;
        this.sprintHistory = sprintHistory;
        this.issues = issues;
        this.issueService = issueService;
        this.backlogService = backlogService;
        this.issueHistory = issueHistory;
        this.agileEvents = agileEvents;
        this.statusCategories = statusCategories;
        this.audit = audit;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    private static ResponseStatusException conflict(String m) {
        return new ResponseStatusException(HttpStatus.CONFLICT, m);
    }

    private Sprint sprintOrThrow(Long sprintId) {
        return sprints.findById(sprintId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found"));
    }

    private void validateDates(LocalDate startDate, LocalDate endDate, boolean required) {
        if (required && (startDate == null || endDate == null)) {
            throw bad("Start date and end date are required");
        }
        if (startDate != null && endDate != null && !endDate.isAfter(startDate)) {
            throw bad("End date must be after start date");
        }
    }

    private void recordSprintEvent(Sprint sprint, User user, String eventType, String details) {
        SprintHistory h = new SprintHistory();
        h.setSprint(sprint);
        h.setUser(user);
        h.setEventType(eventType);
        h.setDetails(details);
        sprintHistory.save(h);
        // Phase 10: mirror the lifecycle event into the reporting ledger.
        agileEvents.recordSprintHistory(sprint, user, eventType, details, null, null, h.getId());
    }

    // ------------------------------------------------------------------ list & view

    @Transactional(readOnly = true)
    public List<SprintSummaryView> listByProject(User me, Long projectId, SprintStatus status) {
        backlogService.requireScrumProject(me, projectId, Lookups.VIEWER);
        List<Sprint> list = status == null
                ? sprints.findByProjectIdOrderByCreatedAtDescIdDesc(projectId)
                : sprints.findByProjectIdAndStatusOrderByCreatedAtDescIdDesc(projectId, status);
        return list.stream().map(s -> toSummaryView(me, s)).toList();
    }

    @Transactional(readOnly = true)
    public SprintDashboardView getDashboard(User me, Long sprintId) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.VIEWER);

        List<Issue> visibleIssues = sprintIssues.findBySprintIdOrderByIdAsc(sprintId).stream()
                .map(SprintIssue::getIssue)
                .filter(i -> issueService.canSee(me, i))
                .toList();

        int totalItems = visibleIssues.size();
        int totalPoints = 0;
        int completedItems = 0;
        int completedPoints = 0;
        int unassignedItems = 0;

        Map<Integer, int[]> typeBuckets = new LinkedHashMap<>();
        Map<Integer, int[]> statusBuckets = new LinkedHashMap<>();
        Map<Long, AssigneeAcc> assigneeBuckets = new LinkedHashMap<>();

        for (Issue i : visibleIssues) {
            int pts = i.getStoryPoints() == null ? 0 : i.getStoryPoints();
            boolean done = statusCategories.isDone(i.getStatus());
            totalPoints += pts;
            if (done) {
                completedItems++;
                completedPoints += pts;
            }
            if (i.getHandler() == null) unassignedItems++;

            typeBuckets.computeIfAbsent(i.getIssueType(), k -> new int[2]);
            typeBuckets.get(i.getIssueType())[0]++;
            typeBuckets.get(i.getIssueType())[1] += pts;

            statusBuckets.computeIfAbsent(i.getStatus(), k -> new int[2]);
            statusBuckets.get(i.getStatus())[0]++;
            statusBuckets.get(i.getStatus())[1] += pts;

            Long uid = i.getHandler() == null ? null : i.getHandler().getId();
            String uname = i.getHandler() == null ? "Unassigned"
                    : (i.getHandler().getRealname() != null && !i.getHandler().getRealname().isBlank()
                    ? i.getHandler().getRealname() : i.getHandler().getUsername());
            AssigneeAcc acc = assigneeBuckets.computeIfAbsent(uid, k -> new AssigneeAcc(uid, uname));
            acc.totalCount++;
            acc.totalPoints += pts;
            if (done) {
                acc.completedCount++;
                acc.completedPoints += pts;
            }
        }

        List<SprintGroupCount> byType = typeBuckets.entrySet().stream()
                .map(e -> new SprintGroupCount(String.valueOf(e.getKey()),
                        IssueService.typeLabel(e.getKey()), e.getValue()[0], e.getValue()[1]))
                .toList();

        List<SprintGroupCount> byStatus = statusBuckets.entrySet().stream()
                .map(e -> new SprintGroupCount(String.valueOf(e.getKey()),
                        Lookups.label(Lookups.STATUS, e.getKey()), e.getValue()[0], e.getValue()[1]))
                .toList();

        List<SprintAssigneeGroup> byAssignee = assigneeBuckets.values().stream()
                .map(a -> new SprintAssigneeGroup(a.userId, a.name, a.totalCount, a.completedCount,
                        a.totalPoints, a.completedPoints))
                .toList();

        SprintSummaryView summary = new SprintSummaryView(
                s.getId(), s.getProject().getId(), s.getProject().getName(), s.getName(), s.getGoal(),
                s.getStartDate(), s.getEndDate(), s.getStatus().name(),
                totalItems, totalPoints, completedItems, completedPoints,
                Mapper.ref(s.getCreatedBy()), s.getCreatedAt(), s.getUpdatedAt(),
                s.getStartedAt(), s.getCompletedAt());

        List<BacklogItemView> itemViews = backlogService.toBacklogViews(visibleIssues);
        List<SprintHistoryView> historyViews = sprintHistory.findBySprintIdOrderByCreatedAtDescIdDesc(sprintId).stream()
                .map(h -> new SprintHistoryView(h.getId(), Mapper.ref(h.getUser()), h.getEventType(),
                        h.getDetails(), h.getCreatedAt()))
                .toList();

        return new SprintDashboardView(
                summary,
                totalItems,
                totalPoints,
                completedItems,
                completedPoints,
                totalItems - completedItems,
                totalPoints - completedPoints,
                unassignedItems,
                byType,
                byStatus,
                byAssignee,
                itemViews,
                historyViews
        );
    }

    // ------------------------------------------------------------------ CRUD

    public SprintSummaryView create(User me, Long projectId, SprintForm form) {
        Project p = backlogService.requireScrumProject(me, projectId, Lookups.DEVELOPER);
        validateDates(form.startDate(), form.endDate(), false);

        Sprint s = new Sprint();
        s.setProject(p);
        s.setName(form.name().trim());
        s.setGoal(form.goal() == null ? "" : form.goal().trim());
        s.setStartDate(form.startDate());
        s.setEndDate(form.endDate());
        s.setStatus(SprintStatus.FUTURE);
        s.setCreatedBy(me);
        Instant now = Instant.now();
        s.setCreatedAt(now);
        s.setUpdatedAt(now);
        sprints.save(s);

        recordSprintEvent(s, me, "CREATED", "Sprint '" + s.getName() + "' created");
        return toSummaryView(me, s);
    }

    public SprintSummaryView update(User me, Long sprintId, SprintForm form) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() == SprintStatus.COMPLETED) {
            throw bad("Completed sprints cannot be modified");
        }
        validateDates(form.startDate(), form.endDate(), s.getStatus() == SprintStatus.ACTIVE);

        s.setName(form.name().trim());
        s.setGoal(form.goal() == null ? "" : form.goal().trim());
        s.setStartDate(form.startDate());
        s.setEndDate(form.endDate());
        s.setUpdatedAt(Instant.now());
        sprints.save(s);

        recordSprintEvent(s, me, "UPDATED", "Sprint '" + s.getName() + "' updated");
        return toSummaryView(me, s);
    }

    public void delete(User me, Long sprintId) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() != SprintStatus.FUTURE) {
            throw conflict("Only future sprints can be deleted");
        }
        for (SprintIssue si : sprintIssues.findBySprintIdOrderByIdAsc(sprintId)) {
            issueHistory.log(me, si.getIssue(), "sprint", s.getName(), null);
        }
        sprintIssues.deleteBySprintId(sprintId);
        sprintHistory.deleteBySprintId(sprintId);
        sprints.delete(s);
    }

    // ------------------------------------------------------------------ lifecycle

    public SprintSummaryView start(User me, Long sprintId) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() != SprintStatus.FUTURE) {
            throw conflict("Only a future sprint can be started");
        }
        validateDates(s.getStartDate(), s.getEndDate(), true);
        if (sprints.existsByProjectIdAndStatus(s.getProject().getId(), SprintStatus.ACTIVE)) {
            throw conflict("Project already has an active sprint");
        }

        Instant now = Instant.now();
        s.setStatus(SprintStatus.ACTIVE);
        s.setStartedAt(now);
        s.setUpdatedAt(now);
        sprints.save(s);

        recordSprintEvent(s, me, "STARTED", "Sprint '" + s.getName() + "' started");
        return toSummaryView(me, s);
    }

    public SprintSummaryView complete(User me, Long sprintId, SprintCompleteForm form) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() != SprintStatus.ACTIVE) {
            throw conflict("Only an active sprint can be completed");
        }

        // Phase 10: mark the pre-cleanup scope so reports can reconstruct the sprint as it was
        // just before unfinished issues were moved to the backlog / next sprint.
        agileEvents.recordSprintMarker(s, me, AgileEventType.SPRINT_COMPLETION_STARTED);

        List<SprintIssue> memberships = sprintIssues.findBySprintIdOrderByIdAsc(sprintId);
        List<SprintIssue> unfinished = memberships.stream()
                .filter(si -> !statusCategories.isDone(si.getIssue().getStatus()))
                .toList();

        String action = form == null || form.unfinishedAction() == null || form.unfinishedAction().isBlank()
                ? "BACKLOG" : form.unfinishedAction().trim().toUpperCase(Locale.ROOT);

        if (!unfinished.isEmpty()) {
            if ("SPRINT".equals(action)) {
                if (form == null || form.targetSprintId() == null) {
                    throw bad("targetSprintId is required when moving unfinished items to another sprint");
                }
                if (form.targetSprintId().equals(sprintId)) {
                    throw bad("Target sprint must be different from the completing sprint");
                }
                Sprint target = sprintOrThrow(form.targetSprintId());
                if (!target.getProject().getId().equals(s.getProject().getId())) {
                    throw bad("Target sprint must belong to the same project");
                }
                if (target.getStatus() != SprintStatus.FUTURE) {
                    throw bad("Unfinished items can only be moved to a future sprint");
                }
                for (SprintIssue si : unfinished) {
                    Issue issue = si.getIssue();
                    sprintIssues.delete(si);
                    if (!sprintIssues.existsBySprintIdAndIssueId(target.getId(), issue.getId())) {
                        SprintIssue moved = new SprintIssue();
                        moved.setSprint(target);
                        moved.setIssue(issue);
                        moved.setAddedBy(me);
                        sprintIssues.save(moved);
                    }
                    issueHistory.log(me, issue, "sprint", s.getName(), target.getName());
                    recordSprintEvent(target, me, "ISSUE_MOVED",
                            "Issue #" + issue.getId() + " moved from '" + s.getName() + "'");
                }
            } else if ("BACKLOG".equals(action)) {
                for (SprintIssue si : unfinished) {
                    Issue issue = si.getIssue();
                    sprintIssues.delete(si);
                    issueHistory.log(me, issue, "sprint", s.getName(), null);
                }
            } else {
                throw bad("Invalid unfinishedAction: " + action);
            }
        }

        Instant now = Instant.now();
        s.setStatus(SprintStatus.COMPLETED);
        s.setCompletedAt(now);
        s.setUpdatedAt(now);
        sprints.save(s);

        int completedCount = memberships.size() - unfinished.size();
        String detail = "Sprint '" + s.getName() + "' completed (" + completedCount + " completed, "
                + unfinished.size() + " unfinished -> " + action.toLowerCase(Locale.ROOT) + ")";
        recordSprintEvent(s, me, "COMPLETED", detail);
        return toSummaryView(me, s);
    }

    // ------------------------------------------------------------------ membership / planning

    public SprintDashboardView addIssues(User me, Long sprintId, SprintIssuesForm form) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() == SprintStatus.COMPLETED) {
            throw conflict("Cannot add issues to a completed sprint");
        }

        List<Long> ids = new ArrayList<>();
        if (form != null && form.issueIds() != null) ids.addAll(form.issueIds());
        if (form != null && form.issueId() != null) ids.add(form.issueId());
        List<Long> uniqueIds = new ArrayList<>(new LinkedHashSet<>(ids));
        if (uniqueIds.isEmpty()) {
            throw bad("At least one issueId must be provided");
        }

        for (Long issueId : uniqueIds) {
            Issue issue = issueService.getVisible(me, issueId);
            if (!issue.getProject().getId().equals(s.getProject().getId())) {
                throw bad("Issue #" + issueId + " belongs to a different project");
            }
            if (issue.getIssueType() == Lookups.TYPE_EPIC) {
                throw bad("Epics cannot be added directly to a sprint. Add its stories or tasks instead.");
            }
            if (sprintIssues.existsBySprintIdAndIssueId(sprintId, issueId)) {
                throw conflict("Issue #" + issueId + " is already in this sprint");
            }

            Optional<SprintIssue> existingOpen = sprintIssues.findOpenMembershipByIssueId(issueId, SprintStatus.COMPLETED);
            String oldSprintName = null;
            if (existingOpen.isPresent()) {
                Sprint oldSprint = existingOpen.get().getSprint();
                oldSprintName = oldSprint.getName();
                sprintIssues.delete(existingOpen.get());
                sprintIssues.flush();
                recordSprintEvent(oldSprint, me, "ISSUE_MOVED",
                        "Issue #" + issueId + " moved to '" + s.getName() + "'");
            }

            SprintIssue si = new SprintIssue();
            si.setSprint(s);
            si.setIssue(issue);
            si.setAddedBy(me);
            sprintIssues.save(si);

            issueHistory.log(me, issue, "sprint", oldSprintName, s.getName());
            Instant sprintNow = Instant.now();
            if (oldSprintName != null) audit.applySprintRemoved(issue, sprintNow);
            audit.applySprintAdded(issue, sprintNow);
            issues.save(issue);
            recordSprintEvent(s, me, oldSprintName == null ? "ISSUE_ADDED" : "ISSUE_MOVED",
                    oldSprintName == null
                            ? "Issue #" + issueId + " added to sprint"
                            : "Issue #" + issueId + " moved from '" + oldSprintName + "'");
        }
        return getDashboard(me, sprintId);
    }

    public void removeIssue(User me, Long sprintId, Long issueId) {
        Sprint s = sprintOrThrow(sprintId);
        backlogService.requireScrumProject(me, s.getProject().getId(), Lookups.DEVELOPER);
        if (s.getStatus() == SprintStatus.COMPLETED) {
            throw conflict("Cannot remove issues from a completed sprint");
        }
        SprintIssue si = sprintIssues.findBySprintIdAndIssueId(sprintId, issueId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Issue is not in this sprint"));
        Issue issue = si.getIssue();
        sprintIssues.delete(si);
        issueHistory.log(me, issue, "sprint", s.getName(), null);
        audit.applySprintRemoved(issue, Instant.now());
        issues.save(issue);
        recordSprintEvent(s, me, "ISSUE_REMOVED", "Issue #" + issueId + " removed to backlog");
    }

    private SprintSummaryView toSummaryView(User me, Sprint s) {
        List<Issue> visible = sprintIssues.findBySprintIdOrderByIdAsc(s.getId()).stream()
                .map(SprintIssue::getIssue)
                .filter(i -> issueService.canSee(me, i))
                .toList();
        int totalPts = 0;
        int completedCount = 0;
        int completedPts = 0;
        for (Issue i : visible) {
            int pts = i.getStoryPoints() == null ? 0 : i.getStoryPoints();
            totalPts += pts;
            if (statusCategories.isDone(i.getStatus())) {
                completedCount++;
                completedPts += pts;
            }
        }
        return new SprintSummaryView(
                s.getId(), s.getProject().getId(), s.getProject().getName(), s.getName(), s.getGoal(),
                s.getStartDate(), s.getEndDate(), s.getStatus().name(),
                visible.size(), totalPts, completedCount, completedPts,
                Mapper.ref(s.getCreatedBy()), s.getCreatedAt(), s.getUpdatedAt(),
                s.getStartedAt(), s.getCompletedAt());
    }

    private static final class AssigneeAcc {
        final Long userId;
        final String name;
        int totalCount;
        int completedCount;
        int totalPoints;
        int completedPoints;

        AssigneeAcc(Long userId, String name) {
            this.userId = userId;
            this.name = name;
        }
    }
}
