package com.mantis.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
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
    private final BoardConfigService boardConfig;
    private final ProjectConfigService projectConfig;
    private final ObjectMapper mapper;

    public BoardService(BacklogService backlogService, IssueService issueService,
                        SprintRepository sprints, SprintIssueRepository sprintIssues,
                        KanbanWipLimitRepository wipLimits, AccessService access,
                        EntitlementService entitlements, BoardConfigService boardConfig,
                        ProjectConfigService projectConfig, ObjectMapper mapper) {
        this.backlogService = backlogService;
        this.issueService = issueService;
        this.sprints = sprints;
        this.sprintIssues = sprintIssues;
        this.wipLimits = wipLimits;
        this.access = access;
        this.entitlements = entitlements;
        this.boardConfig = boardConfig;
        this.projectConfig = projectConfig;
        this.mapper = mapper;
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
            return new ScrumBoardView(p.getId(), p.getName(), null,
                    configuredColumns(p, "SCRUM", List.of(), Map.of()), List.of());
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
                configuredColumns(p, "SCRUM", filtered, Map.of()),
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
                configuredColumns(p, "KANBAN", found, limits),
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

    /** Phase 11: configured columns (status grouping, WIP, per-column filter, card fields) with legacy fallback. */
    private List<BoardColumnView> configuredColumns(Project p, String boardType, List<Issue> items,
                                                    Map<Integer, Integer> legacyLimits) {
        List<BoardColumn> configured = boardConfig.effectiveColumns(p, boardType, null);
        if (configured.isEmpty()) return buildColumns(items, legacyLimits);
        Map<Integer, StatusCategory> categories = projectConfig.effectiveStatusCategories(p.getId());
        List<BoardColumnView> out = new ArrayList<>();
        for (BoardColumn c : configured) {
            if (c.isHidden()) continue;
            Set<Integer> statuses = new LinkedHashSet<>(BoardConfigService.parseStatusIds(c.getStatusIds()));
            if (c.getStatusCategory() != null && !c.getStatusCategory().isBlank()) {
                String wanted = c.getStatusCategory().toUpperCase(Locale.ROOT);
                categories.forEach((st, cat) -> { if (cat.name().equals(wanted)) statuses.add(st); });
            }
            if (statuses.isEmpty()) continue;
            Map<String, Object> filter = readMap(c.getFilterJson());
            List<String> cardFields = readList(c.getCardFields());
            int count = 0;
            for (Issue i : items) {
                if (!statuses.contains(i.getStatus())) continue;
                if (!matchesColumnFilter(i, filter)) continue;
                count++;
            }
            int firstStatus = statuses.iterator().next();
            String label = c.getName();
            Integer wip = c.getWipLimit() != null ? c.getWipLimit()
                    : statuses.stream().map(legacyLimits::get).filter(Objects::nonNull).findFirst().orElse(null);
            out.add(new BoardColumnView(firstStatus, label, count, wip, c.getId(), label,
                    List.copyOf(statuses), c.getStatusCategory(), false, cardFields));
        }
        return out;
    }

    private static boolean matchesColumnFilter(Issue i, Map<String, Object> filter) {
        if (filter == null || filter.isEmpty()) return true;
        Object pt = filter.get("priority");
        if (pt instanceof Number n && i.getPriority() != n.intValue()) return false;
        Object it = filter.get("issueType");
        if (it instanceof Number n && i.getIssueType() != n.intValue()) return false;
        Object hid = filter.get("handlerId") != null ? filter.get("handlerId") : filter.get("assigneeId");
        if (hid instanceof Number n) {
            long id = n.longValue();
            if (id == 0) { if (i.getHandler() != null) return false; }
            else if (i.getHandler() == null || !i.getHandler().getId().equals(id)) return false;
        }
        Object q = filter.get("q");
        if (q != null && !String.valueOf(q).isBlank()) {
            String needle = String.valueOf(q).trim().toLowerCase(Locale.ROOT);
            if (!String.valueOf(i.getId()).equals(needle)
                    && (i.getSummary() == null || !i.getSummary().toLowerCase(Locale.ROOT).contains(needle))) return false;
        }
        return true;
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try { return mapper.readValue(json, new TypeReference<Map<String, Object>>() {}); }
        catch (Exception e) { return Map.of(); }
    }

    private List<String> readList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try { return mapper.readValue(json, new TypeReference<List<String>>() {}); }
        catch (Exception e) { return List.of(); }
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
