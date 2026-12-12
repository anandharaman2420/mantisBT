package com.mantis.web;

import com.mantis.domain.SprintStatus;
import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.SprintService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Phase 8: Sprint CRUD, lifecycle, planning and dashboard endpoints for Scrum projects. */
@RestController
@Transactional
public class SprintController {
    private final SprintService sprints;
    private final CurrentUser current;

    public SprintController(SprintService sprints, CurrentUser current) {
        this.sprints = sprints;
        this.current = current;
    }

    @GetMapping("/api/projects/{projectId}/sprints")
    @Transactional(readOnly = true)
    public List<SprintSummaryView> list(
            @PathVariable Long projectId,
            @RequestParam(required = false) SprintStatus status) {
        return sprints.listByProject(current.get(), projectId, status);
    }

    @PostMapping("/api/projects/{projectId}/sprints")
    public SprintSummaryView create(
            @PathVariable Long projectId,
            @Valid @RequestBody SprintForm form) {
        return sprints.create(current.get(), projectId, form);
    }

    @GetMapping("/api/sprints/{sprintId}")
    @Transactional(readOnly = true)
    public SprintDashboardView get(@PathVariable Long sprintId) {
        return sprints.getDashboard(current.get(), sprintId);
    }

    @PutMapping("/api/sprints/{sprintId}")
    public SprintSummaryView update(
            @PathVariable Long sprintId,
            @Valid @RequestBody SprintForm form) {
        return sprints.update(current.get(), sprintId, form);
    }

    @DeleteMapping("/api/sprints/{sprintId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long sprintId) {
        sprints.delete(current.get(), sprintId);
    }

    @PostMapping("/api/sprints/{sprintId}/start")
    public SprintSummaryView start(@PathVariable Long sprintId) {
        return sprints.start(current.get(), sprintId);
    }

    @PostMapping("/api/sprints/{sprintId}/complete")
    public SprintSummaryView complete(
            @PathVariable Long sprintId,
            @RequestBody(required = false) SprintCompleteForm form) {
        return sprints.complete(current.get(), sprintId, form);
    }

    @PostMapping("/api/sprints/{sprintId}/issues")
    public SprintDashboardView addIssues(
            @PathVariable Long sprintId,
            @RequestBody SprintIssuesForm form) {
        return sprints.addIssues(current.get(), sprintId, form);
    }

    @DeleteMapping("/api/sprints/{sprintId}/issues/{issueId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeIssue(
            @PathVariable Long sprintId,
            @PathVariable Long issueId) {
        sprints.removeIssue(current.get(), sprintId, issueId);
    }
}
