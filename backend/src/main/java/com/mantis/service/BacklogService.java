package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.IssueRepository;
import com.mantis.repo.SprintIssueRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phase 8: Product Backlog queries, filtering, sorting, and prioritization for Scrum projects.
 */
@Service
@Transactional
public class BacklogService {
    private final IssueService issueService;
    private final IssueRepository issues;
    private final SprintIssueRepository sprintIssues;
    private final AccessService access;
    private final EntitlementService entitlements;

    public BacklogService(IssueService issueService, IssueRepository issues, SprintIssueRepository sprintIssues,
                          AccessService access, EntitlementService entitlements) {
        this.issueService = issueService;
        this.issues = issues;
        this.sprintIssues = sprintIssues;
        this.access = access;
        this.entitlements = entitlements;
    }

    /** Validates project existence, user access level, SCRUM_BACKLOG entitlement, and SCRUM methodology. */
    public Project requireScrumProject(User me, Long projectId, int minAccess) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, minAccess);
        entitlements.requireFeature(Feature.SCRUM_BACKLOG);
        if (p.getMethodology() != Lookups.METHOD_SCRUM) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Product Backlog and Sprint Management are only available for Scrum projects.");
        }
        return p;
    }

    @Transactional(readOnly = true)
    public List<BacklogItemView> list(User me, Long projectId, Integer issueType, Long epicId,
                                      Integer priority, Integer status, Long handlerId,
                                      String q, String sortBy, String dir, boolean includeSubtasks) {
        requireScrumProject(me, projectId, Lookups.VIEWER);
        List<Integer> statuses = status == null ? null : List.of(status);
        IssueService.Filter filter = new IssueService.Filter(
                projectId, statuses, handlerId, null, priority, null, null,
                q, false, null, List.of(), issueType);
        List<Issue> found = issueService.searchAll(me, filter, Sort.by(Sort.Direction.ASC, "id")).stream()
                .filter(i -> i.getProject().getId().equals(projectId))
                .filter(i -> issueType != null || includeSubtasks || i.getIssueType() != Lookups.TYPE_SUBTASK)
                .filter(i -> epicId == null || matchesEpic(i, epicId))
                .collect(Collectors.toCollection(ArrayList::new));

        Comparator<Issue> cmp = comparatorFor(sortBy, dir);
        found.sort(cmp);
        return toBacklogViews(found);
    }

    public List<BacklogItemView> reorder(User me, Long projectId, List<Long> issueIds) {
        requireScrumProject(me, projectId, Lookups.DEVELOPER);
        if (issueIds == null || issueIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "issueIds must not be empty");
        }
        List<Long> uniqueIds = new ArrayList<>(new LinkedHashSet<>(issueIds));
        Map<Long, Issue> byId = issues.findAllById(uniqueIds).stream()
                .collect(Collectors.toMap(Issue::getId, Function.identity()));

        List<Issue> ordered = new ArrayList<>(uniqueIds.size());
        for (Long id : uniqueIds) {
            Issue issue = byId.get(id);
            if (issue == null || !issueService.canSee(me, issue)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Issue not found: #" + id);
            }
            if (!issue.getProject().getId().equals(projectId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Issue #" + id + " does not belong to this project");
            }
            ordered.add(issue);
        }

        int rank = 1;
        for (Issue issue : ordered) {
            issue.setBacklogRank(rank++);
        }
        issues.saveAll(ordered);
        return toBacklogViews(ordered);
    }

    public List<BacklogItemView> toBacklogViews(List<Issue> list) {
        if (list.isEmpty()) return List.of();

        List<Long> issueIds = list.stream().map(Issue::getId).toList();
        Map<Long, SprintSummaryRef> openSprintByIssue = new HashMap<>();
        for (SprintIssue si : sprintIssues.findOpenMembershipsByIssueIds(issueIds, SprintStatus.COMPLETED)) {
            Sprint s = si.getSprint();
            openSprintByIssue.putIfAbsent(si.getIssue().getId(),
                    new SprintSummaryRef(s.getId(), s.getName(), s.getStatus().name()));
        }

        Map<Long, Long> refProjects = new HashMap<>();
        for (Issue i : list) {
            if (i.getParentIssue() != null) refProjects.put(i.getParentIssue().getId(), i.getProject().getId());
            if (i.getEpicId() != null) refProjects.put(i.getEpicId(), i.getProject().getId());
        }
        Map<Long, String> summaryById = refProjects.isEmpty() ? Map.of()
                : issues.findAllById(refProjects.keySet()).stream()
                        .filter(ref -> ref.getProject() != null
                                && ref.getProject().getId().equals(refProjects.get(ref.getId())))
                        .collect(Collectors.toMap(Issue::getId, Issue::getSummary));

        return list.stream().map(i -> {
            Long parentId = i.getParentIssue() == null ? null : i.getParentIssue().getId();
            String parentSummary = parentId == null ? null : summaryById.get(parentId);
            String epicSummary = i.getEpicId() == null ? null : summaryById.get(i.getEpicId());
            return new BacklogItemView(
                    i.getId(),
                    i.getProject().getId(),
                    i.getProject().getName(),
                    i.getSummary(),
                    i.getIssueType(),
                    IssueService.typeLabel(i.getIssueType()),
                    i.getStatus(),
                    Lookups.label(Lookups.STATUS, i.getStatus()),
                    i.getPriority(),
                    Lookups.label(Lookups.PRIORITY, i.getPriority()),
                    Mapper.ref(i.getHandler()),
                    i.getStoryPoints(),
                    parentId,
                    parentSummary,
                    i.getEpicId(),
                    epicSummary,
                    i.getBacklogRank(),
                    i.getDateSubmitted(),
                    i.getLastUpdated(),
                    openSprintByIssue.get(i.getId())
            );
        }).toList();
    }

    private static boolean matchesEpic(Issue i, Long epicId) {
        if (epicId.equals(i.getEpicId())) return true;
        if (i.getParentIssue() != null && epicId.equals(i.getParentIssue().getId())) return true;
        return epicId.equals(i.getId()) && i.getIssueType() == Lookups.TYPE_EPIC;
    }

    private static Comparator<Issue> comparatorFor(String sortBy, String dir) {
        boolean desc = "desc".equalsIgnoreCase(dir);
        String key = sortBy == null ? "rank" : sortBy.trim().toLowerCase(Locale.ROOT);
        Comparator<Issue> base = switch (key) {
            case "priority" -> Comparator.comparingInt(Issue::getPriority);
            case "storypoints", "story_points", "points" -> Comparator.comparing(
                    Issue::getStoryPoints,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case "created", "datesubmitted", "date_submitted" -> Comparator.comparing(Issue::getDateSubmitted);
            default -> Comparator.comparing(
                    Issue::getBacklogRank,
                    Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Comparator.comparingInt(Issue::getPriority).reversed());
        };
        if (desc && !"rank".equals(key) && !"backlogrank".equals(key)) {
            if ("storypoints".equals(key) || "story_points".equals(key) || "points".equals(key)) {
                base = Comparator.comparing(Issue::getStoryPoints,
                        Comparator.nullsLast(Comparator.reverseOrder()));
            } else {
                base = base.reversed();
            }
        }
        return base.thenComparing(Issue::getId);
    }
}
