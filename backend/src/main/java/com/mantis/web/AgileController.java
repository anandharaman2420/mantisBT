package com.mantis.web;

import com.mantis.domain.Lookups;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.AgileService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Phase 7: Agile issue hierarchy on top of the existing issue table. */
@RestController
@RequestMapping("/api/agile")
@Transactional
public class AgileController {
    private final AgileService agile;
    private final CurrentUser current;

    public AgileController(AgileService agile, CurrentUser current) {
        this.agile = agile; this.current = current;
    }

    // ------------------------------------------------------------------ create
    @PostMapping("/epics")
    public IssueView createEpic(@RequestBody AgileIssueForm f) { return agile.createEpic(current.get(), f); }

    @PostMapping("/stories")
    public IssueView createStory(@RequestBody AgileIssueForm f) { return agile.createStory(current.get(), f); }

    @PostMapping("/tasks")
    public IssueView createTask(@RequestBody AgileIssueForm f) { return agile.createTask(current.get(), f); }

    @PostMapping("/subtasks")
    public IssueView createSubtask(@RequestBody AgileIssueForm f) { return agile.createSubtask(current.get(), f); }

    // ------------------------------------------------------------------ lists by type
    @GetMapping("/epics")
    public List<IssueSummary> epics(@RequestParam(required = false) Long projectId) {
        return agile.list(current.get(), projectId, Lookups.TYPE_EPIC);
    }

    @GetMapping("/stories")
    public List<IssueSummary> stories(@RequestParam(required = false) Long projectId) {
        return agile.list(current.get(), projectId, Lookups.TYPE_USER_STORY);
    }

    @GetMapping("/tasks")
    public List<IssueSummary> tasks(@RequestParam(required = false) Long projectId) {
        return agile.list(current.get(), projectId, Lookups.TYPE_TASK);
    }

    @GetMapping("/subtasks")
    public List<IssueSummary> subtasks(@RequestParam(required = false) Long projectId) {
        return agile.list(current.get(), projectId, Lookups.TYPE_SUBTASK);
    }

    // ------------------------------------------------------------------ hierarchy
    @GetMapping("/issues/{id}/children")
    public List<IssueSummary> children(@PathVariable Long id) { return agile.children(current.get(), id); }

    @GetMapping("/issues/{id}/parent")
    public ParentIssueView parent(@PathVariable Long id) { return agile.parent(current.get(), id); }

    @GetMapping("/epics/{id}/hierarchy")
    public EpicHierarchy hierarchy(@PathVariable Long id) { return agile.hierarchy(current.get(), id); }

    // ------------------------------------------------------------------ updates
    @PutMapping("/issues/{id}/hierarchy")
    public IssueView updateHierarchy(@PathVariable Long id, @RequestBody TypeParentForm f) {
        return agile.updateHierarchy(current.get(), id, f);
    }

    @PatchMapping("/issues/{id}/story-points")
    public IssueView updateStoryPoints(@PathVariable Long id, @RequestBody StoryPointsForm f) {
        return agile.updateStoryPoints(current.get(), id, f);
    }

    @PatchMapping("/issues/{id}/acceptance-criteria")
    public IssueView updateAcceptanceCriteria(@PathVariable Long id, @RequestBody AcceptanceCriteriaForm f) {
        return agile.updateAcceptanceCriteria(current.get(), id, f);
    }
}
