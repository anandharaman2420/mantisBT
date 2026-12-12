package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.KanbanWipLimitRepository;
import com.mantis.repo.SprintIssueRepository;
import com.mantis.repo.SprintRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phase 9: Scrum Board (active sprint) and Kanban Board (status workflow + optional WIP limits).
 * Operates on existing Issue records without duplicating issue tables.
 */
@Service
@Transactional
public class BoardService {
    private final BacklogService backlogService;
    private final IssueService issueService;
    private final SprintRepository sprints;
    private final SprintIssueRepository sprintIssues;
    private final KanbanWipLimitRepository wipLimits;
    private final AccessService access;
    private final EntitlementService entitlements;

    public BoardService(BacklogService backlogService, IssueService issueService,
                        SprintRepository sprints, SprintIssueRepository sprintIssues,
                        KanbanWipLimitRepository wipLimits, AccessService access,
                        EntitlementService entitlements) {
        this.backlogService = backlogService;
        this.issueService = issueService;
        this.sprints = sprints;
        this.sprintIssues = sprintIssues;
        this.wipLimits = wipLimits;
        this.access = access;
        this.entitlements = entitlements;
    }

    public Project requireKanbanProject(User me, Long projectId, int minAccess) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, minAccess);
        entitlements.requireFeature(Feature.KANBAN_BOARD);
        if (p.getMethodology() != Lookups.METHOD_KANBAN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Kanban Board is only available for Kanban projects.");
        }
        return p;
    }

    @Transactional(readOnly = true)
    public ScrumBoardView scrumBoard(User me, Long projectId, Integer issueType, Long handlerId,
                                     Integer priority, String q) {
        Project p = backlogService.requireScrumProject(me, projectId, Lookups.VIEWER);
        Optional<Sprint> activeOpt = sprints.findFirstByProjectIdAndStatus(projectId, SprintStatus.ACTIVE);
        if (activeOpt.isEmpty()) {
            return new ScrumBoardView(p.getId(), p.getName(), null, buildColumns(List.of(), Map.of()), List.of());
        }

        Sprint active = activeOpt.get();
        List<Issue> sprintAllVisible = sprintIssues.findBySprintIdOrderByIdAsc(active.getId()).stream()
                .map(SprintIssue::getIssue)
                .filter(i -> issueService.canSee(me, i))
                .toList();

        SprintSummaryView sprintSummary = toSprintSummary(active, sprintAllVisible);

        List<Issue> filtered = sprintAllVisible.stream()
                .filter(i -> matchesFilters(i, issueType, handlerId, priority, q))
                .toList();

        return new ScrumBoardView(
                p.getId(),
                p.getName(),
                sprintSummary,
                buildColumns(filtered, Map.of()),
                backlogService.toBacklogViews(filtered)
        );
    }

    @Transactional(readOnly = true)
    public KanbanBoardView kanbanBoard(User me, Long projectId, Integer issueType, Long handlerId,
                                       Integer priority, String q) {
        Project p = requireKanbanProject(me, projectId, Lookups.VIEWER);
        IssueService.Filter filter = new IssueService.Filter(
                projectId, null, handlerId, null, priority, null, null,
                q, false, null, List.of(), issueType);
        List<Issue> found = issueService.searchAll(me, filter, Sort.by(Sort.Direction.ASC, "id")).stream()
                .filter(i -> i.getProject().getId().equals(projectId))
                .toList();

        Map<Integer, Integer> limits = wipLimits.findByProjectId(projectId).stream()
                .filter(w -> w.getWipLimit() != null)
                .collect(Collectors.toMap(KanbanWipLimit::getStatus, KanbanWipLimit::getWipLimit, (a, b) -> a));

        return new KanbanBoardView(
                p.getId(),
                p.getName(),
                buildColumns(found, limits),
                backlogService.toBacklogViews(found)
        );
    }

    public KanbanBoardView updateWipLimits(User me, Long projectId, WipLimitForm form) {
        Project p = requireKanbanProject(me, projectId, Lookups.MANAGER);
        Map<Integer, KanbanWipLimit> existing = wipLimits.findByProjectId(projectId).stream()
                .collect(Collectors.toMap(KanbanWipLimit::getStatus, Function.identity(), (a, b) -> a));

        for (WipLimitEntry entry : form.limits()) {
            if (!Lookups.STATUS.containsKey(entry.status())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid status: " + entry.status());
            }
            if (entry.wipLimit() != null && entry.wipLimit() < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "WIP limit must be at least 1");
            }
            KanbanWipLimit row = existing.get(entry.status());
            if (entry.wipLimit() == null) {
                if (row != null) wipLimits.delete(row);
            } else {
                if (row == null) {
                    row = new KanbanWipLimit();
                    row.setProject(p);
                    row.setStatus(entry.status());
                }
                row.setWipLimit(entry.wipLimit());
                wipLimits.save(row);
            }
        }
        return kanbanBoard(me, projectId, null, null, null, null);
    }

    private static List<BoardColumnView> buildColumns(List<Issue> items, Map<Integer, Integer> limits) {
        Map<Integer, Integer> counts = new HashMap<>();
        for (Issue i : items) {
            counts.merge(i.getStatus(), 1, Integer::sum);
        }
        List<BoardColumnView> cols = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : Lookups.STATUS.entrySet()) {
            int st = entry.getKey();
            cols.add(new BoardColumnView(st, entry.getValue(), counts.getOrDefault(st, 0), limits.get(st)));
        }
        return cols;
    }

    private static boolean matchesFilters(Issue i, Integer issueType, Long handlerId, Integer priority, String q) {
        if (issueType != null && i.getIssueType() != issueType) return false;
        if (priority != null && i.getPriority() != priority) return false;
        if (handlerId != null) {
            if (handlerId == 0) {
                if (i.getHandler() != null) return false;
            } else if (i.getHandler() == null || !i.getHandler().getId().equals(handlerId)) {
                return false;
            }
        }
        if (q != null && !q.isBlank()) {
            String needle = q.trim().toLowerCase(Locale.ROOT);
            boolean idMatch = String.valueOf(i.getId()).equals(needle);
            boolean summaryMatch = i.getSummary() != null && i.getSummary().toLowerCase(Locale.ROOT).contains(needle);
            if (!idMatch && !summaryMatch) return false;
        }
        return true;
    }

    private static SprintSummaryView toSprintSummary(Sprint s, List<Issue> visible) {
        int totalPts = 0;
        int completedCount = 0;
        int completedPts = 0;
        for (Issue i : visible) {
            int pts = i.getStoryPoints() == null ? 0 : i.getStoryPoints();
            totalPts += pts;
            if (i.getStatus() >= Lookups.RESOLVED) {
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
}
