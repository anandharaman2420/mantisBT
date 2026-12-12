package com.mantis.service;

import com.mantis.domain.Issue;
import com.mantis.domain.Lookups;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.IssueRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.*;

/**
 * Agile hierarchy on top of the existing Issue entity: Epics, User Stories, Tasks, Bugs and Subtasks.
 * Creation/update/permissions stay in {@link IssueService}; this service only shapes the hierarchy DTOs.
 */
@Service
@Transactional
public class AgileService {
    private final IssueService issues;
    private final IssueRepository repo;

    public AgileService(IssueService issues, IssueRepository repo) {
        this.issues = issues;
        this.repo = repo;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    // ------------------------------------------------------------------ create

    public IssueView createEpic(User me, AgileIssueForm f) { return create(me, Lookups.TYPE_EPIC, f); }
    public IssueView createStory(User me, AgileIssueForm f) { return create(me, Lookups.TYPE_USER_STORY, f); }
    public IssueView createTask(User me, AgileIssueForm f) { return create(me, Lookups.TYPE_TASK, f); }
    public IssueView createSubtask(User me, AgileIssueForm f) { return create(me, Lookups.TYPE_SUBTASK, f); }

    private IssueView create(User me, int type, AgileIssueForm f) {
        Issue created = issues.create(me, toForm(type, f));
        return issues.view(me, created);
    }

    private static IssueForm toForm(int type, AgileIssueForm f) {
        return new IssueForm(f.projectId(), f.categoryId(), f.summary(), f.description(),
                null, null,
                f.priority(), f.severity(), null, null, null, null, null,
                f.handlerId(), null, null,
                null, null, null, null, null, null, null,
                null, null, null, null,
                type, f.parentIssueId(), f.epicId(), f.storyPoints(), f.acceptanceCriteria(),
                f.startDate(), f.dueDate());
    }

    private static IssueForm partialForm(Integer type, Long parentIssueId, Long epicId, Integer storyPoints,
                                         String acceptanceCriteria, LocalDate startDate, LocalDate dueDate) {
        return new IssueForm(null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                type, parentIssueId, epicId, storyPoints, acceptanceCriteria, startDate, dueDate);
    }

    // ------------------------------------------------------------------ lists / hierarchy

    /** All issues of one type the current user may see, optionally limited to a project (and its sub-projects). */
    @Transactional(readOnly = true)
    public List<IssueSummary> list(User me, Long projectId, int type) {
        if (!Lookups.ISSUE_TYPE.containsKey(type)) throw bad("Invalid issue type: " + type);
        IssueService.Filter filter = new IssueService.Filter(projectId, null, null, null, null, null, null,
                null, false, null, List.of(), type);
        return issues.searchAll(me, filter, Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(Mapper::summary).toList();
    }

    @Transactional(readOnly = true)
    public List<IssueSummary> children(User me, Long id) {
        Issue parent = issues.getVisible(me, id);
        return repo.findByParentIssueIdOrderByIdAsc(parent.getId()).stream()
                .filter(i -> issues.canSee(me, i))
                .map(Mapper::summary).toList();
    }

    @Transactional(readOnly = true)
    public ParentIssueView parent(User me, Long id) {
        Issue issue = issues.getVisible(me, id);
        Issue parent = issue.getParentIssue();
        if (parent == null || !issues.canSee(me, parent)) return null;
        return new ParentIssueView(parent.getId(), parent.getIssueType(),
                IssueService.typeLabel(parent.getIssueType()), parent.getSummary(), parent.getStatus(),
                Lookups.label(Lookups.STATUS, parent.getStatus()));
    }

    /** Complete Epic -> Story -> Task/Bug/Subtask tree (only visible issues are included). */
    @Transactional(readOnly = true)
    public EpicHierarchy hierarchy(User me, Long epicId) {
        Issue epic = issues.getVisible(me, epicId);
        if (epic.getIssueType() != Lookups.TYPE_EPIC)
            throw bad("Issue #" + epicId + " is not an epic");
        List<HierarchyNode> children = childNodes(me, epic, new HashSet<>());
        return new EpicHierarchy(epic.getId(), epic.getSummary(), epic.getIssueType(),
                IssueService.typeLabel(epic.getIssueType()), epic.getStatus(),
                Lookups.label(Lookups.STATUS, epic.getStatus()), Mapper.ref(epic.getHandler()),
                epic.getStoryPoints(), epic.getAcceptanceCriteria(), epic.getStartDate(), epic.getDueDate(),
                children);
    }

    private List<HierarchyNode> childNodes(User me, Issue parent, Set<Long> seen) {
        if (!seen.add(parent.getId())) return List.of();
        List<Issue> children = new ArrayList<>(repo.findByParentIssueIdOrderByIdAsc(parent.getId()));
        // Stories may be linked to an epic by epic_id without a parent row; show them under the epic.
        if (parent.getIssueType() == Lookups.TYPE_EPIC) {
            for (Issue story : repo.findByEpicIdOrderByIdAsc(parent.getId())) {
                if (story.getParentIssue() == null && story.getIssueType() == Lookups.TYPE_USER_STORY
                        && children.stream().noneMatch(c -> c.getId().equals(story.getId()))) {
                    children.add(story);
                }
            }
        }
        children.removeIf(c -> !issues.canSee(me, c));
        children.sort(Comparator.comparingInt(Issue::getIssueType).thenComparing(Issue::getId));
        return children.stream()
                .map(c -> new HierarchyNode(c.getId(), c.getIssueType(), IssueService.typeLabel(c.getIssueType()),
                        c.getSummary(), c.getStatus(), Lookups.label(Lookups.STATUS, c.getStatus()),
                        Mapper.ref(c.getHandler()), c.getStoryPoints(),
                        c.getParentIssue() == null ? null : c.getParentIssue().getId(), c.getEpicId(),
                        childNodes(me, c, seen)))
                .toList();
    }

    // ------------------------------------------------------------------ updates

    public IssueView updateHierarchy(User me, Long id, TypeParentForm f) {
        Issue updated = issues.update(me, id,
                partialForm(f.issueType(), f.parentIssueId(), f.epicId(), null, null, null, null));
        return issues.view(me, updated);
    }

    public IssueView updateStoryPoints(User me, Long id, StoryPointsForm f) {
        Issue updated = issues.update(me, id,
                partialForm(null, null, null, f.storyPoints(), null, null, null));
        return issues.view(me, updated);
    }

    public IssueView updateAcceptanceCriteria(User me, Long id, AcceptanceCriteriaForm f) {
        Issue updated = issues.update(me, id,
                partialForm(null, null, null, null, f.acceptanceCriteria(), null, null));
        return issues.view(me, updated);
    }
}
