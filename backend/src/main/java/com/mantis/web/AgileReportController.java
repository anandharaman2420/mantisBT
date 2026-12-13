package com.mantis.web;

import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.AgileReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * Phase 10: Agile reports and analytics. All endpoints are scoped to a project and require
 * at least VIEWER access to it; a sprint or version from another project is never accepted.
 */
@RestController
@Transactional(readOnly = true)
public class AgileReportController {
    private final AgileReportService reports;
    private final CurrentUser current;

    public AgileReportController(AgileReportService reports, CurrentUser current) {
        this.reports = reports;
        this.current = current;
    }

    @GetMapping("/api/projects/{projectId}/reports/status-categories")
    public List<StatusCategoryEntry> statusCategories(@PathVariable Long projectId) {
        reports.requireProject(current.get(), projectId);   // consistent 404/403 before returning config
        return reports.statusCategories();
    }

    @GetMapping("/api/projects/{projectId}/reports/overview")
    public ReportsOverviewView overview(@PathVariable Long projectId) {
        return reports.overview(current.get(), projectId);
    }

    @GetMapping("/api/projects/{projectId}/reports/burndown")
    public SprintBurndownView burndown(@PathVariable Long projectId,
                                       @RequestParam(required = false) Long sprintId) {
        return reports.burndown(current.get(), projectId, sprintId);
    }

    @GetMapping("/api/projects/{projectId}/reports/velocity")
    public VelocityView velocity(@PathVariable Long projectId,
                                 @RequestParam(required = false) Integer count) {
        return reports.velocity(current.get(), projectId, count);
    }

    @GetMapping("/api/projects/{projectId}/reports/sprints")
    public List<SprintSummaryView> sprints(@PathVariable Long projectId) {
        return reports.sprintList(current.get(), projectId);
    }

    @GetMapping("/api/projects/{projectId}/reports/sprints/{sprintId}")
    public SprintReportView sprintReport(@PathVariable Long projectId, @PathVariable Long sprintId) {
        return reports.sprintReport(current.get(), projectId, sprintId);
    }

    @GetMapping("/api/projects/{projectId}/reports/epics")
    public List<EpicProgressView> epics(@PathVariable Long projectId) {
        return reports.epics(current.get(), projectId);
    }

    @GetMapping("/api/projects/{projectId}/reports/releases")
    public List<ReleaseProgressView> releases(@PathVariable Long projectId) {
        return reports.releases(current.get(), projectId);
    }

    @GetMapping("/api/projects/{projectId}/reports/workload")
    public DeveloperWorkloadView workload(
            @PathVariable Long projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.workload(current.get(), projectId, from, to);
    }

    @GetMapping("/api/projects/{projectId}/reports/sprint-comparison")
    public SprintComparisonView comparison(
            @PathVariable Long projectId,
            @RequestParam(required = false) List<Long> sprintIds) {
        return reports.comparison(current.get(), projectId, sprintIds);
    }

    @GetMapping("/api/projects/{projectId}/reports/history")
    public AgileHistoryView history(
            @PathVariable Long projectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.history(current.get(), projectId, from, to);
    }
}
