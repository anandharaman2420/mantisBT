package com.mantis.service;

import com.mantis.config.ReportProperties;
import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 10 Agile reports. Every figure is derived from the reporting timeline
 * ({@link AgileTimelineService}), never from the current issue row, so a closed sprint
 * keeps reporting the status, assignee and story points it had while it was running.
 *
 * <p>All entry points validate that the caller may at least view the project. Sprints and
 * versions are always checked against that project, so a report can never be built for a
 * different project by passing its id.</p>
 */
@Service
@Transactional(readOnly = true)
public class AgileReportService {
    private final AccessService access;
    private final SprintRepository sprints;
    private final SprintIssueRepository sprintIssues;
    private final IssueRepository issues;
    private final VersionRepository versions;
    private final UserRepository users;
    private final AgileIssueEventRepository events;
    private final HistoryRepository history;
    private final AgileTimelineService timeline;
    private final StatusCategoryService categories;
    private final ReportProperties properties;

    public AgileReportService(AccessService access, SprintRepository sprints, SprintIssueRepository sprintIssues,
                              IssueRepository issues, VersionRepository versions, UserRepository users,
                              AgileIssueEventRepository events, HistoryRepository history,
                              AgileTimelineService timeline, StatusCategoryService categories,
                              ReportProperties properties) {
        this.access = access;
        this.sprints = sprints;
        this.sprintIssues = sprintIssues;
        this.issues = issues;
        this.versions = versions;
        this.users = users;
        this.events = events;
        this.history = history;
        this.timeline = timeline;
        this.categories = categories;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ settings

    public List<StatusCategoryEntry> statusCategories() {
        return categories.mapping().entrySet().stream()
                .map(e -> new StatusCategoryEntry(e.getKey(), Lookups.label(Lookups.STATUS, e.getKey()), e.getValue()))
                .toList();
    }

    // ------------------------------------------------------------------ burndown

    public SprintBurndownView burndown(User me, Long projectId, Long sprintId) {
        Project project = requireProject(me, projectId);
        Sprint sprint = resolveSprint(project, sprintId);
        if (sprint == null) {
            return new SprintBurndownView(null, null, null, null, null, 0, 0, false,
                    List.of(), List.of("No sprint has been created for this project yet."));
        }
        SprintScope scope = scope(sprint);
        Set<Long> everIds = sprintIssueIds(sprint);
        Map<Long, AgileTimelineService.Timeline> timelines = timeline.load(everIds);

        List<String> warnings = new ArrayList<>();
        if (sprint.getStartDate() == null || sprint.getEndDate() == null) {
            warnings.add("Sprint dates are incomplete; the chart uses the sprint creation date.");
        }
        if (scope.historicalOnly()) {
            warnings.add("This sprint predates the reporting ledger; figures are reconstructed from the legacy audit trail.");
        }
        if (timelines.size() < everIds.size()) {
            warnings.add((everIds.size() - timelines.size())
                    + " deleted issue(s) had no usable history and are not included.");
        }

        List<BurndownPointView> points = new ArrayList<>();
        LocalDate day = scope.startDate();
        LocalDate last = scope.lastDate();
        while (day != null && last != null && !day.isAfter(last) && points.size() < properties.getMaxHistoryDays()) {
            Instant asOf = clampEndOfDay(day, scope.boundary());
            int scopeItems = 0, scopePoints = 0, completedItems = 0, completedPoints = 0;
            for (Long id : everIds) {
                AgileTimelineService.Timeline t = timelines.get(id);
                if (t == null) continue;
                AgileTimelineService.Snapshot s = t.at(asOf);
                if (s.deleted() || !sprint.getId().equals(s.sprintId())) continue;
                int pts = points(s);
                scopeItems++;
                scopePoints += pts;
                if (categories.isDone(s.status())) {
                    completedItems++;
                    completedPoints += pts;
                }
            }
            points.add(new BurndownPointView(day, scopeItems - completedItems, scopePoints - completedPoints,
                    completedItems, completedPoints, scopeItems, scopePoints));
            day = day.plusDays(1);
        }

        int totalItems = 0, totalPoints = 0;
        for (Long id : everIds) {
            AgileTimelineService.Timeline t = timelines.get(id);
            if (t == null) continue;
            AgileTimelineService.Snapshot s = t.at(scope.boundary());
            if (s.deleted() || !sprint.getId().equals(s.sprintId())) continue;
            totalItems++;
            totalPoints += points(s);
        }

        return new SprintBurndownView(sprint.getId(), sprint.getName(), sprint.getStatus().name(),
                sprint.getStartDate(), sprint.getEndDate(), totalItems, totalPoints,
                scope.historicalOnly(), points, warnings);
    }

    // ------------------------------------------------------------------ velocity

    public VelocityView velocity(User me, Long projectId, Integer count) {
        Project project = requireProject(me, projectId);
        int limit = count == null ? 6 : Math.max(1, Math.min(24, count));
        List<Sprint> completed = sprints
                .findByProjectIdAndStatusOrderByCreatedAtDescIdDesc(projectId, SprintStatus.COMPLETED).stream()
                .sorted(Comparator.comparing((Sprint s) -> s.getCompletedAt() == null ? Instant.EPOCH : s.getCompletedAt())
                        .thenComparing(Sprint::getId))
                .toList();
        List<Sprint> selected = completed.size() <= limit ? completed
                : completed.subList(completed.size() - limit, completed.size());

        List<VelocitySprintView> rows = new ArrayList<>();
        for (Sprint sprint : selected) {
            SprintMetrics m = metrics(sprint);
            rows.add(new VelocitySprintView(sprint.getId(), sprint.getName(), sprint.getStartDate(),
                    sprint.getEndDate(), sprint.getCompletedAt(), m.committedItems, m.committedPoints,
                    m.completedItems, m.completedPoints, m.addedItems, m.addedPoints,
                    m.removedItems, m.removedPoints));
        }
        double avgCommitted = rows.isEmpty() ? 0 : rows.stream().mapToInt(VelocitySprintView::committedStoryPoints).average().orElse(0);
        double avgCompleted = rows.isEmpty() ? 0 : rows.stream().mapToInt(VelocitySprintView::completedStoryPoints).average().orElse(0);
        return new VelocityView(project.getId(), project.getName(), "story_points", round(avgCommitted),
                round(avgCompleted), rows.size(), rows);
    }

    // ------------------------------------------------------------------ sprint report

    /** Sprint list for the report selectors; project-scoped and independent of Scrum entitlement. */
    public List<SprintSummaryView> sprintList(User me, Long projectId) {
        requireProject(me, projectId);
        return sprints.findByProjectIdOrderByCreatedAtDescIdDesc(projectId).stream()
                .map(this::summaryView)
                .toList();
    }

    public SprintReportView sprintReport(User me, Long projectId, Long sprintId) {        Project project = requireProject(me, projectId);
        Sprint sprint = resolveSprint(project, sprintId);
        if (sprint == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found");
        }
        SprintScope scope = scope(sprint);
        Set<Long> everIds = sprintIssueIds(sprint);
        Map<Long, AgileTimelineService.Timeline> timelines = timeline.load(everIds);
        Map<Long, String> names = userNames(timelines.values().stream()
                .map(t -> t.at(scope.boundary()).assigneeId()).filter(Objects::nonNull).collect(Collectors.toSet()));

        List<ReportIssueView> committed = new ArrayList<>();
        List<ReportIssueView> completed = new ArrayList<>();
        List<ReportIssueView> notCompleted = new ArrayList<>();
        List<ReportIssueView> added = new ArrayList<>();
        List<ReportIssueView> removed = new ArrayList<>();
        int committedPoints = 0, completedPoints = 0, notCompletedPoints = 0;

        List<Long> sorted = new ArrayList<>(everIds);
        Collections.sort(sorted);
        for (Long id : sorted) {
            AgileTimelineService.Timeline t = timelines.get(id);
            if (t == null) continue;
            AgileTimelineService.Snapshot atStart = t.at(scope.start());
            AgileTimelineService.Snapshot atEnd = t.at(scope.boundary());
            boolean startScope = !atStart.deleted() && sprint.getId().equals(atStart.sprintId());
            boolean endScope = !atEnd.deleted() && sprint.getId().equals(atEnd.sprintId());
            if (startScope) {
                committed.add(view(t, atStart, names));
                committedPoints += points(atStart);
            }
            if (endScope) {
                if (categories.isDone(atEnd.status())) {
                    completed.add(view(t, atEnd, names));
                    completedPoints += points(atEnd);
                } else {
                    notCompleted.add(view(t, atEnd, names));
                    notCompletedPoints += points(atEnd);
                }
                if (!startScope) added.add(view(t, atEnd, names));
            }
            if (startScope && !endScope) removed.add(view(t, atStart, names));
        }

        boolean historicalOnly = events.findBySprintIdOrderByEventTimeAscIdAsc(sprint.getId()).isEmpty();
        return new SprintReportView(sprint.getId(), sprint.getName(), sprint.getStatus().name(),
                sprint.getStartDate(), sprint.getEndDate(), committed.size(), committedPoints,
                completed.size(), completedPoints, notCompleted.size(), notCompletedPoints,
                completed, notCompleted, added, removed, committed, historicalOnly);
    }

    // ------------------------------------------------------------------ epics

    public List<EpicProgressView> epics(User me, Long projectId) {
        requireProject(me, projectId);
        LinkedHashSet<Long> epicIds = new LinkedHashSet<>();
        for (Issue issue : issues.findByProjectId(projectId)) {
            if (issue.getIssueType() == Lookups.TYPE_EPIC) epicIds.add(issue.getId());
        }
        epicIds.addAll(events.findIssueIdsByProjectIdAndType(projectId, Lookups.TYPE_EPIC));
        if (epicIds.isEmpty()) return List.of();

        Map<Long, AgileTimelineService.Timeline> epicTimelines = timeline.load(epicIds);
        Map<Long, Issue> current = issues.findAllById(epicIds).stream()
                .collect(Collectors.toMap(Issue::getId, i -> i, (a, b) -> a));
        Instant now = Instant.now();

        List<EpicProgressView> out = new ArrayList<>();
        for (Long epicId : epicIds) {
            LinkedHashSet<Long> children = new LinkedHashSet<>();
            for (Issue child : issues.findByEpicIdOrderByIdAsc(epicId)) children.add(child.getId());
            children.addAll(events.findIssueIdsByEpicId(epicId));
            Map<Long, AgileTimelineService.Timeline> childTimelines = timeline.load(children);

            int totalItems = 0, completedItems = 0, totalPoints = 0, completedPoints = 0;
            for (Long childId : children) {
                if (childId.equals(epicId)) continue;
                AgileTimelineService.Timeline child = childTimelines.get(childId);
                if (child == null) continue;
                AgileTimelineService.Snapshot s = child.at(now);
                if (s.deleted() || !epicId.equals(s.epicId())) continue;
                int pts = points(s);
                totalItems++;
                totalPoints += pts;
                if (categories.isDone(s.status())) {
                    completedItems++;
                    completedPoints += pts;
                }
            }

            Issue epic = current.get(epicId);
            AgileTimelineService.Timeline et = epicTimelines.get(epicId);
            AgileTimelineService.Snapshot es = et == null ? null : et.at(now);
            if (es != null && es.deleted()) continue;
            int status = es != null && es.status() != null ? es.status() : (epic != null ? epic.getStatus() : 0);
            String summary = epic != null ? epic.getSummary() : (et == null ? "" : et.summary());
            out.add(new EpicProgressView(epicId, summary, status, Lookups.label(Lookups.STATUS, status),
                    totalItems, completedItems, totalPoints, completedPoints,
                    percent(completedPoints, totalPoints, completedItems, totalItems),
                    epic == null ? null : epic.getStartDate(), epic == null ? null : epic.getDueDate()));
        }
        out.sort(Comparator.comparing(EpicProgressView::percentComplete).reversed()
                .thenComparing(EpicProgressView::epicId));
        return out;
    }

    // ------------------------------------------------------------------ releases

    public List<ReleaseProgressView> releases(User me, Long projectId) {
        requireProject(me, projectId);
        List<ProjectVersion> projectVersions = versions.findByProjectIdOrderByDateOrderDesc(projectId);
        if (projectVersions.isEmpty()) return List.of();

        Map<Long, AgileTimelineService.Timeline> timelines = timeline.loadProject(projectId);
        Instant now = Instant.now();
        List<ReleaseProgressView> out = new ArrayList<>();
        for (ProjectVersion version : projectVersions) {
            LinkedHashSet<Long> ids = new LinkedHashSet<>(events.findIssueIdsByTargetVersion(projectId, version.getVersion()));
            for (Issue issue : issues.findByProjectIdAndTargetVersionIgnoreCase(projectId, version.getVersion())) {
                ids.add(issue.getId());
            }
            int totalItems = 0, completedItems = 0, totalPoints = 0, completedPoints = 0;
            for (Long id : ids) {
                AgileTimelineService.Timeline t = timelines.get(id);
                if (t == null) continue;
                AgileTimelineService.Snapshot s = t.at(now);
                if (s.deleted() || !projectId.equals(s.projectId())) continue;
                if (s.targetVersion() == null || !s.targetVersion().equalsIgnoreCase(version.getVersion())) continue;
                int pts = points(s);
                totalItems++;
                totalPoints += pts;
                if (categories.isDone(s.status())) {
                    completedItems++;
                    completedPoints += pts;
                }
            }
            out.add(new ReleaseProgressView(version.getVersion(), version.isReleased(), version.isObsolete(),
                    totalItems, completedItems, totalPoints, completedPoints,
                    percent(completedPoints, totalPoints, completedItems, totalItems)));
        }
        return out;
    }

    // ------------------------------------------------------------------ developer workload

    public DeveloperWorkloadView workload(User me, Long projectId, LocalDate from, LocalDate to) {
        requireProject(me, projectId);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        if (ChronoUnit.DAYS.between(start, end) > properties.getMaxHistoryDays()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Date range must not exceed " + properties.getMaxHistoryDays() + " days");
        }

        Map<Long, AgileTimelineService.Timeline> timelines = timeline.loadProject(projectId);
        Instant now = Instant.now();
        Map<Long, WorkloadAcc> acc = new LinkedHashMap<>();
        for (AgileTimelineService.Timeline t : timelines.values()) {
            AgileTimelineService.Snapshot s = t.at(now);
            if (s.deleted() || s.assigneeId() == null || !projectId.equals(s.projectId())) continue;
            WorkloadAcc a = acc.computeIfAbsent(s.assigneeId(), WorkloadAcc::new);
            int pts = points(s);
            a.assignedItems++;
            a.storyPoints += pts;
            if (categories.isDone(s.status())) {
                a.doneItems++;
                a.doneStoryPoints += pts;
            } else {
                a.openItems++;
                if (categories.of(s.status()) == StatusCategory.IN_PROGRESS) a.inProgressItems++;
            }
        }

        // Completion / reopening counts for the selected range come from the append-only events.
        Instant fromInstant = startOfDay(start);
        Instant toInstant = endOfDay(end);
        for (AgileIssueEvent e : events.findByProjectIdAndEventTimeBetweenOrderByEventTimeAscIdAsc(
                projectId, fromInstant, toInstant)) {
            if (e.getAssigneeId() == null) continue;
            if (AgileEventType.ISSUE_COMPLETED.equals(e.getEventType())) {
                acc.computeIfAbsent(e.getAssigneeId(), WorkloadAcc::new).completedInRange++;
            } else if (AgileEventType.ISSUE_REOPENED.equals(e.getEventType())) {
                acc.computeIfAbsent(e.getAssigneeId(), WorkloadAcc::new).reopenedInRange++;
            }
        }

        Map<Long, String> names = userNames(acc.keySet());
        List<WorkloadRow> rows = acc.values().stream()
                .map(a -> new WorkloadRow(a.userId, names.getOrDefault(a.userId, "User #" + a.userId),
                        a.assignedItems, a.openItems, a.inProgressItems, a.doneItems, a.storyPoints,
                        a.doneStoryPoints, a.completedInRange, a.reopenedInRange))
                .sorted(Comparator.comparingInt(WorkloadRow::openItems).reversed()
                        .thenComparing(WorkloadRow::name))
                .toList();
        return new DeveloperWorkloadView(projectId, start, end, rows);
    }

    // ------------------------------------------------------------------ sprint comparison

    public SprintComparisonView comparison(User me, Long projectId, List<Long> sprintIds) {
        requireProject(me, projectId);
        List<Sprint> selected;
        if (sprintIds == null || sprintIds.isEmpty()) {
            selected = sprints.findByProjectIdOrderByCreatedAtDescIdDesc(projectId).stream()
                    .filter(s -> s.getStatus() == SprintStatus.COMPLETED)
                    .sorted(Comparator.comparing((Sprint s) -> s.getCompletedAt() == null ? Instant.EPOCH : s.getCompletedAt()))
                    .toList();
            if (selected.size() > 6) selected = selected.subList(selected.size() - 6, selected.size());
        } else {
            selected = new ArrayList<>();
            for (Long id : new LinkedHashSet<>(sprintIds)) {
                Sprint s = sprints.findById(id)
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found: #" + id));
                if (!s.getProject().getId().equals(projectId)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found");
                }
                selected.add(s);
            }
            selected.sort(Comparator.comparing((Sprint s) -> s.getStartDate() == null ? LocalDate.MIN : s.getStartDate())
                    .thenComparing(Sprint::getId));
        }

        List<SprintComparisonRow> rows = new ArrayList<>();
        for (Sprint sprint : selected) {
            SprintMetrics m = metrics(sprint);
            rows.add(new SprintComparisonRow(sprint.getId(), sprint.getName(), sprint.getStartDate(),
                    sprint.getEndDate(), m.committedItems, m.committedPoints, m.completedItems,
                    m.completedPoints, m.addedItems, m.removedItems, m.notCompletedItems,
                    m.notCompletedPoints));
        }
        return new SprintComparisonView(projectId, rows);
    }

    // ------------------------------------------------------------------ historical activity

    public AgileHistoryView history(User me, Long projectId, LocalDate from, LocalDate to) {
        requireProject(me, projectId);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(29) : from;
        if (end.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        }
        if (ChronoUnit.DAYS.between(start, end) > properties.getMaxHistoryDays()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Date range must not exceed " + properties.getMaxHistoryDays() + " days");
        }

        Map<LocalDate, int[]> buckets = new LinkedHashMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) buckets.put(d, new int[6]);

        List<AgileIssueEvent> ledger = events.findByProjectIdAndEventTimeBetweenOrderByEventTimeAscIdAsc(
                projectId, startOfDay(start), endOfDay(end));
        boolean historicalOnly = ledger.isEmpty();
        int count = 0;

        Set<Long> ledgerHistoryIds = new HashSet<>();
        for (AgileIssueEvent e : ledger) {
            if ("ISSUE_HISTORY".equals(e.getSource()) && e.getSourceId() != null) {
                ledgerHistoryIds.add(e.getSourceId());
            }
            int[] b = buckets.get(e.getEventTime().atZone(zone()).toLocalDate());
            if (b == null) continue;
            count++;
            switch (e.getEventType()) {
                case AgileEventType.ISSUE_CREATED -> b[0]++;
                case AgileEventType.ISSUE_COMPLETED -> b[1]++;
                case AgileEventType.ISSUE_REOPENED -> b[2]++;
                case AgileEventType.STATUS_CHANGED -> b[3]++;
                case AgileEventType.STORY_POINTS_CHANGED -> b[4]++;
                case AgileEventType.SPRINT_ADDED, AgileEventType.SPRINT_REMOVED, AgileEventType.SPRINT_MOVED -> b[5]++;
                default -> { }
            }
        }

        // Data written before Phase 10 only exists in the legacy audit trail. Merge those rows,
        // skipping the ones the ledger already mirrored (source=ISSUE_HISTORY, source_id=history id)
        // so a report covering the transition period neither loses nor double-counts activity.
        for (IssueHistory h : history.findByIssueProjectIdAndDateModifiedBetweenOrderByDateModifiedAscIdAsc(
                projectId, startOfDay(start), endOfDay(end))) {
            if (h.getId() != null && ledgerHistoryIds.contains(h.getId())) continue;
            int[] b = buckets.get(h.getDateModified().atZone(zone()).toLocalDate());
            if (b == null) continue;
            count++;
            if (h.getType() == Lookups.H_NEW_BUG) {
                b[0]++;
            } else if ("status".equals(h.getFieldName())) {
                Integer oldStatus = parseInt(h.getOldValue());
                Integer newStatus = parseInt(h.getNewValue());
                if (newStatus != null && categories.isDone(newStatus)
                        && (oldStatus == null || !categories.isDone(oldStatus))) b[1]++;
                else if (oldStatus != null && categories.isDone(oldStatus)
                        && (newStatus == null || !categories.isDone(newStatus))) b[2]++;
                else b[3]++;
            } else if ("story_points".equals(h.getFieldName())) {
                b[4]++;
            } else if ("sprint".equals(h.getFieldName())) {
                b[5]++;
            }
        }

        List<HistoryDayPoint> days = buckets.entrySet().stream()
                .map(e -> new HistoryDayPoint(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2],
                        e.getValue()[3], e.getValue()[4], e.getValue()[5]))
                .toList();
        return new AgileHistoryView(projectId, start, end, count, historicalOnly, days);
    }

    // ------------------------------------------------------------------ overview

    public ReportsOverviewView overview(User me, Long projectId) {
        Project project = requireProject(me, projectId);
        List<SprintSummaryView> recent = sprints.findByProjectIdOrderByCreatedAtDescIdDesc(projectId).stream()
                .limit(5).map(this::summaryView).toList();

        Sprint target = resolveSprint(project, null);
        SprintBurndownView burndown = target == null ? burndown(me, projectId, null) : burndown(me, projectId, target.getId());
        LocalDate today = LocalDate.now();
        return new ReportsOverviewView(projectId, project.getName(), statusCategories(), recent, burndown,
                velocity(me, projectId, 6), epics(me, projectId), releases(me, projectId),
                workload(me, projectId, today.minusDays(29), today), history(me, projectId, today.minusDays(29), today));
    }

    // ------------------------------------------------------------------ metrics helpers

    private record SprintMetrics(int committedItems, int committedPoints, int completedItems, int completedPoints,
                                 int notCompletedItems, int notCompletedPoints,
                                 int addedItems, int addedPoints, int removedItems, int removedPoints) {}

    private SprintMetrics metrics(Sprint sprint) {
        SprintScope scope = scope(sprint);
        Set<Long> everIds = sprintIssueIds(sprint);
        Map<Long, AgileTimelineService.Timeline> timelines = timeline.load(everIds);

        int committedItems = 0, committedPoints = 0, completedItems = 0, completedPoints = 0;
        int notCompletedItems = 0, notCompletedPoints = 0, addedItems = 0, addedPoints = 0;
        int removedItems = 0, removedPoints = 0;

        for (Long id : everIds) {
            AgileTimelineService.Timeline t = timelines.get(id);
            if (t == null) continue;
            AgileTimelineService.Snapshot atStart = t.at(scope.start());
            AgileTimelineService.Snapshot atEnd = t.at(scope.boundary());
            boolean startScope = !atStart.deleted() && sprint.getId().equals(atStart.sprintId());
            boolean endScope = !atEnd.deleted() && sprint.getId().equals(atEnd.sprintId());
            if (startScope) {
                committedItems++;
                committedPoints += points(atStart);
            }
            if (endScope) {
                int pts = points(atEnd);
                if (categories.isDone(atEnd.status())) {
                    completedItems++;
                    completedPoints += pts;
                } else {
                    notCompletedItems++;
                    notCompletedPoints += pts;
                }
                if (!startScope) {
                    addedItems++;
                    addedPoints += pts;
                }
            }
            if (startScope && !endScope) {
                removedItems++;
                removedPoints += points(atStart);
            }
        }
        return new SprintMetrics(committedItems, committedPoints, completedItems, completedPoints,
                notCompletedItems, notCompletedPoints, addedItems, addedPoints, removedItems, removedPoints);
    }

    private SprintSummaryView summaryView(Sprint sprint) {
        List<Issue> members = sprintIssues.findBySprintIdOrderByIdAsc(sprint.getId()).stream()
                .map(SprintIssue::getIssue).toList();
        int totalPoints = 0, completedItems = 0, completedPoints = 0;
        for (Issue i : members) {
            int pts = i.getStoryPoints() == null ? 0 : i.getStoryPoints();
            totalPoints += pts;
            if (categories.isDone(i.getStatus())) {
                completedItems++;
                completedPoints += pts;
            }
        }
        return new SprintSummaryView(sprint.getId(), sprint.getProject().getId(), sprint.getProject().getName(),
                sprint.getName(), sprint.getGoal(), sprint.getStartDate(), sprint.getEndDate(),
                sprint.getStatus().name(), members.size(), totalPoints, completedItems, completedPoints,
                Mapper.ref(sprint.getCreatedBy()), sprint.getCreatedAt(), sprint.getUpdatedAt(),
                sprint.getStartedAt(), sprint.getCompletedAt());
    }

    private record SprintScope(LocalDate startDate, LocalDate lastDate, Instant start, Instant boundary,
                               boolean historicalOnly) {}

    private SprintScope scope(Sprint sprint) {
        LocalDate startDate = sprint.getStartDate();
        if (startDate == null) startDate = toDate(sprint.getCreatedAt());
        LocalDate endDate = sprint.getEndDate();
        if (endDate == null) endDate = sprint.getCompletedAt() == null ? LocalDate.now() : toDate(sprint.getCompletedAt());

        Instant start = sprint.getStartedAt() != null ? sprint.getStartedAt()
                : (sprint.getStartDate() != null ? startOfDay(startDate) : startOfDay(startDate));
        Instant boundary = endOfDay(endDate);
        if (sprint.getStatus() == SprintStatus.COMPLETED) {
            Instant completion = completionEventTime(sprint.getId());
            if (completion != null) {
                boundary = completion.minusNanos(1);
            } else if (sprint.getCompletedAt() != null) {
                boundary = sprint.getCompletedAt();
            }
        }
        if (boundary.isBefore(start)) boundary = start;
        LocalDate lastDate = toDate(boundary);
        if (lastDate.isAfter(endDate)) lastDate = endDate;
        boolean historicalOnly = events.findBySprintIdOrderByEventTimeAscIdAsc(sprint.getId()).isEmpty();
        return new SprintScope(startDate, lastDate, start, boundary, historicalOnly);
    }

    private Instant completionEventTime(Long sprintId) {
        Instant completed = null;
        for (AgileIssueEvent e : events.findBySprintIdOrderByEventTimeAscIdAsc(sprintId)) {
            if (AgileEventType.SPRINT_COMPLETION_STARTED.equals(e.getEventType())) {
                return e.getEventTime();      // exact pre-cleanup boundary
            }
            if (completed == null && AgileEventType.SPRINT_COMPLETED.equals(e.getEventType())) {
                completed = e.getEventTime();
            }
        }
        return completed;
    }

    private Set<Long> sprintIssueIds(Sprint sprint) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        for (SprintIssue si : sprintIssues.findBySprintIdOrderByIdAsc(sprint.getId())) {
            if (si.getIssue() != null) ids.add(si.getIssue().getId());
        }
        ids.addAll(events.findIssueIdsBySprintId(sprint.getId()));
        if (sprint.getName() != null) {
            ids.addAll(history.findIssueIdsBySprintName(sprint.getProject().getId(), sprint.getName()));
        }
        return ids;
    }

    private ReportIssueView view(AgileTimelineService.Timeline t, AgileTimelineService.Snapshot s,
                                 Map<Long, String> names) {
        int type = s.issueType() == null ? Lookups.TYPE_BUG : s.issueType();
        int status = s.status() == null ? Lookups.NEW : s.status();
        return new ReportIssueView(t.issueId(), t.summary(), type, IssueService.typeLabel(type),
                status, Lookups.label(Lookups.STATUS, status), s.storyPoints(),
                s.assigneeId() == null ? "Unassigned" : names.getOrDefault(s.assigneeId(), "User #" + s.assigneeId()),
                categories.isDone(status));
    }

    private Map<Long, String> userNames(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        Map<Long, String> out = new LinkedHashMap<>();
        for (User u : users.findAllById(ids)) {
            String name = u.getRealname() == null || u.getRealname().isBlank() ? u.getUsername() : u.getRealname();
            out.put(u.getId(), name);
        }
        return out;
    }

    public Project requireProject(User me, Long projectId) {
        Project project = access.projectOrThrow(projectId);
        access.require(me, project, Lookups.VIEWER);
        return project;
    }

    private Sprint resolveSprint(Project project, Long sprintId) {
        if (sprintId != null) {
            Sprint sprint = sprints.findById(sprintId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found"));
            if (!sprint.getProject().getId().equals(project.getId())) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sprint not found");
            }
            return sprint;
        }
        Sprint active = sprints.findFirstByProjectIdAndStatus(project.getId(), SprintStatus.ACTIVE).orElse(null);
        if (active != null) return active;
        return sprints.findByProjectIdAndStatusOrderByCreatedAtDescIdDesc(project.getId(), SprintStatus.COMPLETED)
                .stream().findFirst().orElseGet(() ->
                        sprints.findByProjectIdOrderByCreatedAtDescIdDesc(project.getId()).stream()
                                .findFirst().orElse(null));
    }

    private static int points(AgileTimelineService.Snapshot s) {
        return s.storyPoints() == null ? 0 : Math.max(0, s.storyPoints());
    }

    private static double percent(int completedPoints, int totalPoints, int completedItems, int totalItems) {
        if (totalPoints > 0) return round(completedPoints * 100.0 / totalPoints);
        if (totalItems > 0) return round(completedItems * 100.0 / totalItems);
        return 0;
    }

    private static double round(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(properties.getTimezone() == null ? "UTC" : properties.getTimezone());
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }

    private Instant startOfDay(LocalDate date) {
        return date.atStartOfDay(zone()).toInstant();
    }

    private Instant endOfDay(LocalDate date) {
        return date.plusDays(1).atStartOfDay(zone()).toInstant().minusNanos(1);
    }

    private Instant clampEndOfDay(LocalDate day, Instant boundary) {
        Instant end = endOfDay(day);
        return end.isAfter(boundary) ? boundary : end;
    }

    private LocalDate toDate(Instant instant) {
        return instant.atZone(zone()).toLocalDate();
    }

    private static Integer parseInt(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final class WorkloadAcc {
        final Long userId;
        int assignedItems;
        int openItems;
        int inProgressItems;
        int doneItems;
        int storyPoints;
        int doneStoryPoints;
        int completedInRange;
        int reopenedInRange;

        WorkloadAcc(Long userId) { this.userId = userId; }
    }
}
