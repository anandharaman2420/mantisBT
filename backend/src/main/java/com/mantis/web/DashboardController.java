package com.mantis.web;

import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.DashboardService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Phase 11: Azure DevOps-style custom dashboards, widgets, query preview and templates. */
@RestController
@RequestMapping("/api")
@Transactional
public class DashboardController {
    private final DashboardService dashboards;
    private final CurrentUser current;

    public DashboardController(DashboardService dashboards, CurrentUser current) {
        this.dashboards = dashboards;
        this.current = current;
    }

    // ------------------------------------------------------------------ dashboard CRUD

    @GetMapping("/projects/{projectId}/dashboards")
    @Transactional(readOnly = true)
    public List<DashboardView> list(@PathVariable Long projectId) {
        return dashboards.list(current.get(), projectId);
    }

    @PostMapping("/projects/{projectId}/dashboards")
    public DashboardView create(@PathVariable Long projectId, @RequestBody DashboardForm form) {
        return dashboards.create(current.get(), projectId, form);
    }

    @GetMapping("/dashboards/{id}")
    @Transactional(readOnly = true)
    public DashboardView get(@PathVariable Long id) {
        return dashboards.get(current.get(), id);
    }

    @PutMapping("/dashboards/{id}")
    public DashboardView update(@PathVariable Long id, @RequestBody DashboardForm form) {
        return dashboards.update(current.get(), id, form);
    }

    @DeleteMapping("/dashboards/{id}")
    public void delete(@PathVariable Long id) {
        dashboards.delete(current.get(), id);
    }

    @PostMapping("/dashboards/{id}/duplicate")
    public DashboardView duplicate(@PathVariable Long id,
                                   @RequestParam(required = false) Long projectId) {
        return dashboards.duplicate(current.get(), id, projectId);
    }

    @PutMapping("/dashboards/{id}/default")
    public DashboardView setDefault(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        boolean value = body == null || !body.containsKey("isDefault")
                || Boolean.parseBoolean(String.valueOf(body.get("isDefault")));
        return dashboards.setDefault(current.get(), id, value);
    }

    @PutMapping("/dashboards/{id}/shares")
    public DashboardView setShares(@PathVariable Long id, @RequestBody DashboardShareRequest request) {
        return dashboards.setShares(current.get(), id, request);
    }

    @PutMapping("/dashboards/{id}/layout")
    public DashboardView updateLayout(@PathVariable Long id, @RequestBody DashboardLayoutForm form) {
        return dashboards.updateLayout(current.get(), id, form);
    }

    @GetMapping("/projects/{projectId}/dashboard-templates")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> templates(@PathVariable Long projectId) {
        return dashboards.templates(current.get(), projectId);
    }

    // ------------------------------------------------------------------ widgets

    @GetMapping("/dashboards/{id}/widgets")
    @Transactional(readOnly = true)
    public List<DashboardWidgetView> listWidgets(@PathVariable Long id) {
        return dashboards.listWidgets(current.get(), id);
    }

    @PostMapping("/dashboards/{id}/widgets")
    public DashboardWidgetView createWidget(@PathVariable Long id, @RequestBody WidgetForm form) {
        return dashboards.createWidget(current.get(), id, form);
    }

    @PutMapping("/widgets/{widgetId}")
    public DashboardWidgetView updateWidget(@PathVariable Long widgetId, @RequestBody WidgetForm form) {
        return dashboards.updateWidget(current.get(), widgetId, form);
    }

    @DeleteMapping("/widgets/{widgetId}")
    public void deleteWidget(@PathVariable Long widgetId) {
        dashboards.deleteWidget(current.get(), widgetId);
    }

    @GetMapping("/widgets/{widgetId}/data")
    @Transactional(readOnly = true)
    public WidgetDataResponse widgetDataGet(@PathVariable Long widgetId) {
        return dashboards.widgetData(current.get(), widgetId, null);
    }

    @PostMapping("/widgets/{widgetId}/data")
    @Transactional(readOnly = true)
    public WidgetDataResponse widgetData(@PathVariable Long widgetId,
                                         @RequestBody(required = false) WidgetDataRequest request) {
        return dashboards.widgetData(current.get(), widgetId, request);
    }

    @GetMapping("/dashboards/{id}/widgets/{widgetId}/data")
    @Transactional(readOnly = true)
    public WidgetDataResponse dashboardWidgetDataGet(@PathVariable Long id, @PathVariable Long widgetId) {
        return dashboards.dashboardWidgetData(current.get(), id, widgetId, null);
    }

    @PostMapping("/dashboards/{id}/widgets/{widgetId}/data")
    @Transactional(readOnly = true)
    public WidgetDataResponse dashboardWidgetData(@PathVariable Long id, @PathVariable Long widgetId,
                                                  @RequestBody(required = false) WidgetDataRequest request) {
        return dashboards.dashboardWidgetData(current.get(), id, widgetId, request);
    }

    // ------------------------------------------------------------------ catalog / builder

    @GetMapping("/widgets/catalog")
    @Transactional(readOnly = true)
    public List<WidgetCatalogItem> catalog() {
        return dashboards.catalog(current.get());
    }

    @PostMapping("/projects/{projectId}/query/preview")
    @Transactional(readOnly = true)
    public QueryPreviewResponse preview(@PathVariable Long projectId, @RequestBody QueryPreviewRequest request) {
        return dashboards.preview(current.get(), projectId, request);
    }
}
