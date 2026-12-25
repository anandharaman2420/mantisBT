package com.mantis.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.*;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.criteria.*;
import org.hibernate.query.criteria.HibernateCriteriaBuilder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Phase 11 custom dashboards. Every query is evaluated through {@link FilterService}, which
 * reuses the phase 2-10 issue visibility specification, and every aggregate is computed by the
 * database with JPA Criteria group-by queries. No raw SQL is accepted or built from user input.
 */
@Service
@Transactional
public class DashboardService {
    private static final Set<String> WIDGET_TYPES = Set.of("COUNT", "KPI", "CHART", "TABLE", "AGILE", "TREND");
    private static final Set<String> VISUALIZATIONS = Set.of("KPI", "BAR", "HORIZONTAL_BAR", "STACKED_BAR",
            "PIE", "DONUT", "LINE", "AREA", "TABLE");
    private static final Set<String> GROUP_FIELDS = Set.of("status", "statusCategory", "priority", "severity",
            "issueType", "resolution", "assignee", "reporter", "category", "project", "storyPoints",
            "agingLevel", "age", "createdDay", "createdMonth", "resolvedDay", "resolvedMonth");
    private static final Set<String> METRICS = Set.of("count", "storyPoints", "avgStoryPoints", "avgAgeDays");
    private static final Set<String> QUERY_KEYS = Set.of("projectId", "status", "handlerId", "reporterId",
            "priority", "severity", "categoryId", "q", "hideClosed", "tag", "sortBy", "dir", "issueTypes",
            "statusCategories", "epicId", "parentIssueId", "sprintId", "release", "assigneeIds", "reporterIds",
            "priorities", "severities", "customFields", "createdFrom", "createdTo", "updatedFrom", "updatedTo",
            "resolvedFrom", "resolvedTo", "dueFrom", "dueTo", "lastStatusChangeFrom", "lastStatusChangeTo",
            "ageMinDays", "ageMaxDays", "ageReference", "storyPointsMin", "storyPointsMax", "labels",
            "conditions", "columns", "issueType", "advanced", "groupBy", "metric", "metrics", "dateRange",
            "maxRows", "page", "size", "visualization");

    private final DashboardRepository dashboards;
    private final DashboardShareRepository shares;
    private final DashboardWidgetRepository widgets;
    private final UserRepository users;
    private final AccessService access;
    private final EntitlementService entitlements;
    private final ProjectConfigService projectConfig;
    private final FilterService filterService;
    private final IssueRepository issues;
    private final EntityManager em;
    private final ObjectMapper mapper;

    public DashboardService(DashboardRepository dashboards, DashboardShareRepository shares,
                            DashboardWidgetRepository widgets, UserRepository users, AccessService access,
                            EntitlementService entitlements, ProjectConfigService projectConfig, FilterService filterService,
                            IssueRepository issues, EntityManager em, ObjectMapper mapper) {
        this.dashboards = dashboards; this.shares = shares; this.widgets = widgets; this.users = users;
        this.access = access; this.entitlements = entitlements;
        this.projectConfig = projectConfig; this.filterService = filterService;
        this.issues = issues; this.em = em; this.mapper = mapper;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException notFound(String m) { return new ResponseStatusException(HttpStatus.NOT_FOUND, m); }
    private static ResponseStatusException forbidden(String m) { return new ResponseStatusException(HttpStatus.FORBIDDEN, m); }

    private void requireAgileProject(Project project) {
        if (project.getMethodology() == Lookups.METHOD_BASIC)
            throw forbidden("Custom dashboards require a Scrum or Kanban project.");
        entitlements.requireMethodology(project.getMethodology());
    }

    // ------------------------------------------------------------------ permissions

    private record Access(Dashboard dashboard, int level, boolean canEdit, boolean canDelete, boolean owner) {}

    private Access require(User me, Long dashboardId, boolean edit) {
        Dashboard d = dashboards.findById(dashboardId).orElseThrow(() -> notFound("Dashboard not found"));
        Project p = d.getProject();
        int level = access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        boolean owner = d.getOwner().getId().equals(me.getId());
        boolean admin = access.isAdmin(me);
        boolean manager = level >= Lookups.MANAGER;
        boolean canEdit = owner || admin || manager;
        boolean canView = owner || admin || manager;
        if (!canView) {
            if ("PROJECT".equalsIgnoreCase(d.getVisibility()) && level >= d.getViewAccessLevel()) canView = true;
            for (DashboardShare s : shares.findByDashboardId(d.getId())) {
                boolean roleMatch = s.getUser() == null && level >= s.getAccessLevel();
                boolean userMatch = s.getUser() != null && s.getUser().getId().equals(me.getId())
                        && level >= s.getAccessLevel();
                if (roleMatch || userMatch) {
                    canView = true;
                    if (s.isCanEdit()) canEdit = true;
                }
            }
        }
        if (!canView) throw notFound("Dashboard not found");
        if (edit && !canEdit) throw forbidden("You may not edit this dashboard");
        boolean canDelete = owner || admin;
        return new Access(d, level, canEdit, canDelete, owner);
    }

    private Access requireProjectDashboard(User me, Long projectId, Long dashboardId, boolean edit) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        Dashboard d = dashboards.findByIdAndProjectId(dashboardId, projectId)
                .orElseThrow(() -> notFound("Dashboard not found"));
        Access a = require(me, dashboardId, edit);
        if (!a.dashboard().getProject().getId().equals(projectId)) throw notFound("Dashboard not found");
        return a;
    }

    // ------------------------------------------------------------------ dashboards CRUD

    @Transactional(readOnly = true)
    public List<DashboardView> list(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        List<DashboardView> out = new ArrayList<>();
        for (Dashboard d : dashboards.findByProjectIdOrderByNameAsc(projectId)) {
            try {
                Access a = require(me, d.getId(), false);
                out.add(toView(a.dashboard(), a));
            } catch (ResponseStatusException ignored) { /* not visible to this user */ }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public DashboardView get(User me, Long dashboardId) {
        Access a = require(me, dashboardId, false);
        return toView(a.dashboard(), a);
    }

    public DashboardView create(User me, Long projectId, DashboardForm form) {
        Project p = access.projectOrThrow(projectId);
        int level = access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        if (form == null) throw bad("Dashboard form is required");
        String name = form.name() == null ? "" : form.name().trim();
        if (name.isEmpty() || name.length() > 128) throw bad("Dashboard name is required (max 128 characters)");
        if (form.description() != null && form.description().length() > 2000) throw bad("Description is too long");
        Map<String, Object> defaults = projectConfig.section(projectId, ProjectConfigService.DASHBOARD_DEFAULTS);
        String visibility = form.visibility() == null ? String.valueOf(defaults.getOrDefault("defaultVisibility", "PRIVATE"))
                : form.visibility().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("PRIVATE", "PROJECT").contains(visibility)) throw bad("visibility must be PRIVATE or PROJECT");
        if ("PROJECT".equals(visibility) && level < Lookups.REPORTER)
            throw forbidden("Reporter access is required to publish a project dashboard");
        int viewAccess = form.viewAccessLevel() == null ? Lookups.VIEWER : form.viewAccessLevel();
        validateViewAccess(viewAccess);
        Dashboard d = new Dashboard();
        d.setProject(p); d.setOwner(me); d.setName(name);
        d.setDescription(form.description() == null ? "" : form.description().trim());
        d.setVisibility(visibility); d.setViewAccessLevel(viewAccess);
        d.setDefaultDashboard(Boolean.TRUE.equals(form.isDefault()));
        d.setLayoutJson(validateLayoutJson(form.layoutJson()));
        d.setTemplateKey(form.templateKey() == null || form.templateKey().isBlank() ? null : form.templateKey().trim());
        Instant now = Instant.now();
        d.setCreatedAt(now); d.setUpdatedAt(now); d.setUpdatedBy(me);
        if (d.isDefaultDashboard()) clearOtherDefaults(projectId, null);
        Dashboard saved = dashboards.save(d);
        if (saved.getTemplateKey() != null) applyTemplate(saved, me, saved.getTemplateKey());
        return toView(saved, new Access(saved, level, true, true, true));
    }

    public DashboardView update(User me, Long dashboardId, DashboardForm form) {
        Access a = require(me, dashboardId, true);
        Dashboard d = a.dashboard();
        if (form == null) throw bad("Dashboard form is required");
        if (form.name() != null) {
            String name = form.name().trim();
            if (name.isEmpty() || name.length() > 128) throw bad("Dashboard name is required (max 128 characters)");
            d.setName(name);
        }
        if (form.description() != null) {
            if (form.description().length() > 2000) throw bad("Description is too long");
            d.setDescription(form.description().trim());
        }
        if (form.visibility() != null) {
            String vis = form.visibility().trim().toUpperCase(Locale.ROOT);
            if (!Set.of("PRIVATE", "PROJECT").contains(vis)) throw bad("visibility must be PRIVATE or PROJECT");
            if ("PROJECT".equals(vis) && a.level() < Lookups.REPORTER)
                throw forbidden("Reporter access is required to publish a project dashboard");
            d.setVisibility(vis);
        }
        if (form.viewAccessLevel() != null) {
            validateViewAccess(form.viewAccessLevel());
            d.setViewAccessLevel(form.viewAccessLevel());
        }
        if (form.isDefault() != null) {
            if (form.isDefault()) clearOtherDefaults(d.getProject().getId(), d.getId());
            d.setDefaultDashboard(form.isDefault());
        }
        if (form.layoutJson() != null) d.setLayoutJson(validateLayoutJson(form.layoutJson()));
        d.setUpdatedAt(Instant.now()); d.setUpdatedBy(me);
        dashboards.save(d);
        return toView(d, new Access(d, a.level(), true, a.canDelete(), a.owner()));
    }

    private void validateViewAccess(int accessLevel) {
        if (!Lookups.ACCESS.containsKey(accessLevel) || accessLevel < Lookups.VIEWER)
            throw bad("Invalid viewAccessLevel");
    }

    private void clearOtherDefaults(Long projectId, Long keepId) {
        for (Dashboard other : dashboards.findByProjectIdAndDefaultDashboardTrue(projectId)) {
            if (keepId != null && keepId.equals(other.getId())) continue;
            other.setDefaultDashboard(false);
            dashboards.save(other);
        }
    }

    public DashboardView duplicate(User me, Long dashboardId, Long targetProjectId) {
        Access a = require(me, dashboardId, false);
        Dashboard src = a.dashboard();
        Project target = targetProjectId == null ? src.getProject() : access.projectOrThrow(targetProjectId);
        if (src.getProject().getOrganization() == null || target.getOrganization() == null
                || !src.getProject().getOrganization().getId().equals(target.getOrganization().getId()))
            throw notFound("Dashboard not found");
        int level = access.require(me, target, Lookups.VIEWER);
        requireAgileProject(target);
        Dashboard copy = new Dashboard();
        copy.setProject(target); copy.setOwner(me);
        String copyName = "Copy of " + src.getName();
        if (copyName.length() > 128) copyName = copyName.substring(0, 128);
        copy.setName(copyName);
        copy.setDescription(src.getDescription());
        copy.setVisibility("PRIVATE");
        copy.setViewAccessLevel(Lookups.VIEWER);
        copy.setDefaultDashboard(false);
        copy.setLayoutJson(src.getLayoutJson());
        copy.setTemplateKey(src.getTemplateKey());
        Instant now = Instant.now();
        copy.setCreatedAt(now); copy.setUpdatedAt(now); copy.setUpdatedBy(me);
        copy = dashboards.save(copy);
        List<DashboardWidget> newWidgets = new ArrayList<>();
        for (DashboardWidget w : widgets.findByDashboardIdOrderByPositionAscIdAsc(src.getId())) {
            DashboardWidget n = new DashboardWidget();
            n.setDashboard(copy); n.setWidgetType(w.getWidgetType()); n.setTitle(w.getTitle());
            n.setQueryJson(w.getQueryJson()); n.setVisualization(w.getVisualization());
            n.setConfigJson(w.getConfigJson()); n.setPosition(w.getPosition());
            n.setWidth(w.getWidth()); n.setHeight(w.getHeight()); n.setRefreshSeconds(w.getRefreshSeconds());
            n.setCreatedAt(now); n.setUpdatedAt(now);
            newWidgets.add(n);
        }
        widgets.saveAll(newWidgets);
        return toView(copy, new Access(copy, level, true, true, true));
    }

    public void delete(User me, Long dashboardId) {
        Access a = require(me, dashboardId, false);
        if (!a.canDelete()) throw forbidden("Only the owner or an administrator can delete this dashboard");
        Long id = a.dashboard().getId();
        widgets.deleteByDashboardId(id);
        shares.deleteByDashboardId(id);
        dashboards.delete(a.dashboard());
    }

    public DashboardView setDefault(User me, Long dashboardId, boolean isDefault) {
        Access a = require(me, dashboardId, true);
        Dashboard d = a.dashboard();
        if (isDefault) clearOtherDefaults(d.getProject().getId(), d.getId());
        d.setDefaultDashboard(isDefault);
        d.setUpdatedAt(Instant.now()); d.setUpdatedBy(me);
        dashboards.save(d);
        return toView(d, a);
    }

    public DashboardView setShares(User me, Long dashboardId, DashboardShareRequest request) {
        Access a = require(me, dashboardId, true);
        Dashboard d = a.dashboard();
        List<DashboardShareForm> forms = request == null || request.shares() == null ? List.of() : request.shares();
        if (forms.size() > 200) throw bad("Too many dashboard shares");
        List<DashboardShare> fresh = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (DashboardShareForm f : forms) {
            if (f == null) continue;
            int level = f.accessLevel() == null ? Lookups.VIEWER : f.accessLevel();
            validateViewAccess(level);
            User target = null;
            if (f.userId() != null) {
                target = users.findById(f.userId()).orElseThrow(() -> bad("User not found: " + f.userId()));
                if (target.isEnabled() == false) throw bad("User is disabled: " + target.getUsername());
                if (!access.isActiveOrganizationMember(target, d.getProject().getOrganization().getId()))
                    throw bad("Share target is not an active member of this organization");
                if (!seen.add("u:" + target.getId())) throw bad("Duplicate share for user " + target.getUsername());
            } else {
                if (!seen.add("r:" + level)) throw bad("Duplicate role share for access level " + level);
            }
            DashboardShare s = new DashboardShare();
            s.setDashboard(d); s.setUser(target); s.setAccessLevel(level);
            s.setCanEdit(Boolean.TRUE.equals(f.canEdit()));
            fresh.add(s);
        }
        shares.deleteByDashboardId(d.getId());
        shares.flush();
        shares.saveAll(fresh);
        return toView(d, a);
    }

    public DashboardView updateLayout(User me, Long dashboardId, DashboardLayoutForm form) {
        Access a = require(me, dashboardId, true);
        Dashboard d = a.dashboard();
        List<DashboardLayoutItem> items = form == null || form.items() == null ? List.of() : form.items();
        Map<Long, DashboardWidget> byId = widgets.findByDashboardIdOrderByPositionAscIdAsc(d.getId()).stream()
                .collect(Collectors.toMap(DashboardWidget::getId, w -> w));
        List<Map<String, Object>> layout = new ArrayList<>();
        for (DashboardLayoutItem it : items) {
            if (it == null || it.widgetId() == null) throw bad("Layout item requires a widgetId");
            DashboardWidget w = byId.get(it.widgetId());
            if (w == null) throw bad("Widget does not belong to this dashboard: " + it.widgetId());
            if (it.position() != null) w.setPosition(Math.max(0, it.position()));
            if (it.width() != null) {
                if (it.width() < 1 || it.width() > 12) throw bad("Widget width must be between 1 and 12");
                w.setWidth(it.width());
            }
            if (it.height() != null) {
                if (it.height() < 1 || it.height() > 12) throw bad("Widget height must be between 1 and 12");
                w.setHeight(it.height());
            }
            w.setUpdatedAt(Instant.now());
            widgets.save(w);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("widgetId", w.getId()); m.put("position", w.getPosition());
            m.put("width", w.getWidth()); m.put("height", w.getHeight());
            layout.add(m);
        }
        d.setLayoutJson(write(layout));
        d.setUpdatedAt(Instant.now()); d.setUpdatedBy(me);
        dashboards.save(d);
        return toView(d, a);
    }

    private String validateLayoutJson(String layoutJson) {
        if (layoutJson == null || layoutJson.isBlank()) return "[]";
        if (layoutJson.length() > 50_000) throw bad("Layout is too large");
        try {
            List<Map<String, Object>> parsed = mapper.readValue(layoutJson, new TypeReference<List<Map<String, Object>>>() {});
            if (parsed == null) return "[]";
            if (parsed.size() > 100) throw bad("Layout contains too many items");
            return write(parsed);
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw bad("layoutJson must be a JSON array"); }
    }

    // ------------------------------------------------------------------ widgets

    @Transactional(readOnly = true)
    public List<DashboardWidgetView> listWidgets(User me, Long dashboardId) {
        Access a = require(me, dashboardId, false);
        return widgets.findByDashboardIdOrderByPositionAscIdAsc(a.dashboard().getId()).stream()
                .map(this::toWidgetView).toList();
    }

    public DashboardWidgetView createWidget(User me, Long dashboardId, WidgetForm form) {
        Access a = require(me, dashboardId, true);
        Dashboard d = a.dashboard();
        Map<String, Object> defaults = projectConfig.section(d.getProject().getId(), ProjectConfigService.DASHBOARD_DEFAULTS);
        int maxWidgets = intValue(defaults.get("maxWidgets"), 30);
        if (widgets.findByDashboardIdOrderByPositionAscIdAsc(d.getId()).size() >= maxWidgets)
            throw bad("This dashboard already has the maximum number of widgets (" + maxWidgets + ")");
        DashboardWidget w = new DashboardWidget();
        w.setDashboard(d);
        applyWidgetForm(w, form, d.getProject().getId());
        Instant now = Instant.now();
        w.setCreatedAt(now); w.setUpdatedAt(now);
        if (w.getRefreshSeconds() == null)
            w.setRefreshSeconds(intValue(defaults.get("defaultRefreshSeconds"), 300));
        DashboardWidget saved = widgets.save(w);
        touch(d, me);
        return toWidgetView(saved);
    }

    public DashboardWidgetView updateWidget(User me, Long widgetId, WidgetForm form) {
        DashboardWidget w = widgets.findById(widgetId).orElseThrow(() -> notFound("Widget not found"));
        Access a = require(me, w.getDashboard().getId(), true);
        applyWidgetForm(w, form, a.dashboard().getProject().getId());
        w.setUpdatedAt(Instant.now());
        widgets.save(w);
        touch(a.dashboard(), me);
        return toWidgetView(w);
    }

    public void deleteWidget(User me, Long widgetId) {
        DashboardWidget w = widgets.findById(widgetId).orElseThrow(() -> notFound("Widget not found"));
        Access a = require(me, w.getDashboard().getId(), true);
        Long dashboardId = a.dashboard().getId();
        widgets.delete(w);
        touch(a.dashboard(), me);
    }

    private void touch(Dashboard d, User me) {
        d.setUpdatedAt(Instant.now()); d.setUpdatedBy(me);
        dashboards.save(d);
    }

    private void applyWidgetForm(DashboardWidget w, WidgetForm f, Long projectId) {
        if (f == null) throw bad("Widget form is required");
        String type = f.widgetType() == null ? w.getWidgetType() : f.widgetType().trim().toUpperCase(Locale.ROOT);
        if (Set.of("KPI", "AGING", "KPI_CARD").contains(type)) type = "KPI";
        if (!WIDGET_TYPES.contains(type)) throw bad("Unsupported widget type: " + f.widgetType());
        String title = f.title() == null ? w.getTitle() : f.title().trim();
        if (title == null || title.isBlank()) throw bad("Widget title is required");
        if (title.length() > 128) throw bad("Widget title is too long (max 128)");
        w.setWidgetType(type); w.setTitle(title);
        if (f.query() != null) w.setQueryJson(validateQuery(f.query(), projectId));
        if (f.visualization() != null) {
            String vis = f.visualization().trim().toUpperCase(Locale.ROOT);
            if (!VISUALIZATIONS.contains(vis)) throw bad("Unsupported visualization: " + f.visualization());
            w.setVisualization(vis);
        } else if (w.getVisualization() == null || w.getVisualization().isBlank()) {
            w.setVisualization("KPI");
        }
        if (f.config() != null) w.setConfigJson(validateConfig(f.config()));
        if (f.position() != null) w.setPosition(Math.max(0, f.position()));
        if (f.width() != null) {
            if (f.width() < 1 || f.width() > 12) throw bad("Widget width must be between 1 and 12");
            w.setWidth(f.width());
        }
        if (f.height() != null) {
            if (f.height() < 1 || f.height() > 12) throw bad("Widget height must be between 1 and 12");
            w.setHeight(f.height());
        }
        if (f.refreshSeconds() != null) {
            if (f.refreshSeconds() < 0 || f.refreshSeconds() > 86_400) throw bad("refreshSeconds is out of range");
            w.setRefreshSeconds(f.refreshSeconds() == 0 ? null : f.refreshSeconds());
        }
    }

    private String validateQuery(Object query, Long projectId) {
        Map<String, Object> map = toMap(query);
        if (map == null) map = new LinkedHashMap<>();
        for (String key : map.keySet())
            if (!QUERY_KEYS.contains(key)) throw bad("Unsupported query field: " + key);
        Object cProject = map.get("projectId");
        if (cProject != null && !String.valueOf(projectId).equals(String.valueOf(cProject)))
            throw bad("A widget query must stay inside its dashboard project");
        map.put("projectId", projectId);
        FilterCriteria criteria = mapToCriteria(map);
        filterService.validateCriteria(criteria);
        if (map.size() > 60) throw bad("Query is too large");
        String json = write(map);
        if (json.length() > 50_000) throw bad("Query configuration is too large");
        return json;
    }

    private String validateConfig(Object config) {
        Map<String, Object> map = toMap(config);
        if (map == null) map = new LinkedHashMap<>();
        if (map.size() > 50) throw bad("Widget configuration is too large");
        if (map.get("groupBy") != null) {
            String g = String.valueOf(map.get("groupBy")).trim();
            if (!GROUP_FIELDS.contains(g)) throw bad("Unsupported groupBy field: " + g);
        }
        if (map.get("metric") != null && !METRICS.contains(String.valueOf(map.get("metric")).trim()))
            throw bad("Unsupported metric: " + map.get("metric"));
        if (map.get("sortBy") != null && !FilterService.SORT_FIELDS.contains(String.valueOf(map.get("sortBy"))))
            throw bad("Unsupported sort field: " + map.get("sortBy"));
        if (map.get("columns") instanceof Collection<?> cols) {
            for (Object o : cols) if (o == null || !FilterService.allowedColumn(String.valueOf(o)))
                throw bad("Unsupported result column: " + o);
        }
        if (map.get("maxRows") != null) {
            int v = intValue(map.get("maxRows"), 50);
            if (v < 1 || v > 500) throw bad("maxRows must be between 1 and 500");
        }
        try {
            String json = write(map);
            if (json.length() > 50_000) throw bad("Widget configuration is too large");
            return json;
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw bad("Widget configuration must be a JSON object"); }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> toMap(Object value) {
        if (value == null) return null;
        if (value instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            m.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        if (value instanceof String s && !s.isBlank()) {
            try { return mapper.readValue(s, new TypeReference<Map<String, Object>>() {}); }
            catch (Exception e) { throw bad("Configuration must be a JSON object"); }
        }
        try { return mapper.convertValue(value, new TypeReference<Map<String, Object>>() {}); }
        catch (Exception e) { throw bad("Configuration must be a JSON object"); }
    }

    private FilterCriteria mapToCriteria(Map<String, Object> map) {
        Map<String, Object> crit = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (Set.of("groupBy", "metric", "metrics", "dateRange", "maxRows", "page", "size", "visualization")
                    .contains(e.getKey())) continue;
            crit.put(e.getKey(), e.getValue());
        }
        try { return mapper.convertValue(crit, FilterCriteria.class); }
        catch (Exception e) { throw bad("Invalid query definition: " + rootMessage(e)); }
    }

    private static String rootMessage(Exception e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage() == null ? e.getClass().getSimpleName() : t.getMessage();
    }

    // ------------------------------------------------------------------ catalog / templates

    @Transactional(readOnly = true)
    public List<WidgetCatalogItem> catalog(User me) {
        return catalog();
    }

    @Transactional(readOnly = true)
    public List<WidgetCatalogItem> catalog() {
        List<WidgetCatalogItem> out = new ArrayList<>();
        out.add(catalogItem("open-by-status", "Open issues by status", "Issues", "CHART", "BAR",
                "Counts visible issues grouped by workflow status.",
                Map.of("hideClosed", true, "statusCategories", List.of("TO_DO", "IN_PROGRESS")),
                Map.of("groupBy", "status", "metric", "count", "maxRows", 20)));
        out.add(catalogItem("open-by-priority", "Open issues by priority", "Issues", "CHART", "PIE",
                "Counts visible issues grouped by priority.",
                Map.of("hideClosed", true),
                Map.of("groupBy", "priority", "metric", "count", "maxRows", 20)));
        out.add(catalogItem("by-assignee", "Issues by assignee", "People", "CHART", "HORIZONTAL_BAR",
                "Workload grouped by assignee.",
                Map.of("hideClosed", true),
                Map.of("groupBy", "assignee", "metric", "count", "maxRows", 20)));
        out.add(catalogItem("story-points-status", "Story points by status", "Agile", "CHART", "STACKED_BAR",
                "Sum of story points grouped by status.",
                Map.of(),
                Map.of("groupBy", "status", "metric", "storyPoints", "maxRows", 20)));
        out.add(catalogItem("bug-aging", "Open bug aging risk", "Quality", "CHART", "BAR",
                "Open bugs grouped by configured aging level.",
                Map.of("issueTypes", List.of(Lookups.TYPE_BUG)),
                Map.of("groupBy", "agingLevel", "metric", "count", "maxRows", 20)));
        out.add(catalogItem("created-trend", "Issues created trend", "Trends", "TREND", "LINE",
                "Issues created per day based on the project creation dates.",
                Map.of(), Map.of("groupBy", "createdDay", "metric", "count", "dateRange", "30d", "maxRows", 60)));
        out.add(catalogItem("resolved-trend", "Issues resolved trend", "Trends", "TREND", "AREA",
                "Issues resolved per day/months.",
                Map.of(), Map.of("groupBy", "resolvedDay", "metric", "count", "dateRange", "30d", "maxRows", 60)));
        out.add(catalogItem("kpi-total", "Total visible issues", "KPI", "KPI", "KPI",
                "Single number KPI using the safe query engine.",
                Map.of(), Map.of("metric", "count")));
        out.add(catalogItem("kpi-open", "Open issues", "KPI", "KPI", "KPI",
                "Count of open visible issues.", Map.of("hideClosed", true), Map.of("metric", "count")));
        out.add(catalogItem("issue-table", "Issue table", "Tables", "TABLE", "TABLE",
                "Paginated issue list using the filter engine.",
                Map.of("hideClosed", true), Map.of("sortBy", "lastUpdated", "size", 10,
                        "columns", List.of("id", "issueType", "status", "priority", "summary", "handler", "lastUpdated"))));
        out.add(catalogItem("sprint-issues", "Issues in a sprint", "Agile", "CHART", "BAR",
                "Counts issues in one sprint grouped by status.",
                Map.of("sprintId", 0), Map.of("groupBy", "status", "metric", "count", "maxRows", 10)));
        out.add(catalogItem("epic-issues", "Issues in an epic", "Agile", "CHART", "DONUT",
                "Counts issues in one epic grouped by status.",
                Map.of("epicId", 0), Map.of("groupBy", "status", "metric", "count", "maxRows", 10)));
        return out;
    }

    private static WidgetCatalogItem catalogItem(String key, String label, String category, String type,
                                                 String viz, String desc, Map<String, Object> q, Map<String, Object> cfg) {
        return new WidgetCatalogItem(key, label, category, type, viz, desc, q, cfg);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> templates(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        return templates();
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> templates() {
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(Map.of("key", "delivery-overview", "name", "Delivery Overview",
                "description", "Open issues, workload and story points by status.",
                "widgets", List.of(
                        Map.of("widgetType", "KPI", "title", "Open issues", "visualization", "KPI",
                                "query", Map.of("hideClosed", true), "config", Map.of("metric", "count")),
                        Map.of("widgetType", "CHART", "title", "Issues by status", "visualization", "BAR",
                                "query", Map.of(), "config", Map.of("groupBy", "status", "metric", "count")),
                        Map.of("widgetType", "CHART", "title", "Story points by status", "visualization", "STACKED_BAR",
                                "query", Map.of(), "config", Map.of("groupBy", "status", "metric", "storyPoints")),
                        Map.of("widgetType", "CHART", "title", "Workload by assignee", "visualization", "HORIZONTAL_BAR",
                                "query", Map.of("hideClosed", true),
                                "config", Map.of("groupBy", "assignee", "metric", "count")))));
        out.add(Map.of("key", "bug-triage", "name", "Bug Triage",
                "description", "Bug aging, priority distribution and triage table.",
                "widgets", List.of(
                        Map.of("widgetType", "CHART", "title", "Bug aging risk", "visualization", "BAR",
                                "query", Map.of("issueTypes", List.of(Lookups.TYPE_BUG)),
                                "config", Map.of("groupBy", "agingLevel", "metric", "count")),
                        Map.of("widgetType", "CHART", "title", "Bugs by priority", "visualization", "PIE",
                                "query", Map.of("issueTypes", List.of(Lookups.TYPE_BUG)),
                                "config", Map.of("groupBy", "priority", "metric", "count")),
                        Map.of("widgetType", "TABLE", "title", "Open bugs", "visualization", "TABLE",
                                "query", Map.of("issueTypes", List.of(Lookups.TYPE_BUG), "hideClosed", true),
                                "config", Map.of("sortBy", "priority", "sortDir", "desc", "size", 15)))));
        out.add(Map.of("key", "sprint-health", "name", "Sprint Health",
                "description", "Sprint status distribution and creation trend.",
                "widgets", List.of(
                        Map.of("widgetType", "CHART", "title", "By status", "visualization", "DONUT",
                                "query", Map.of(), "config", Map.of("groupBy", "status", "metric", "count")),
                        Map.of("widgetType", "TREND", "title", "Created trend", "visualization", "LINE",
                                "query", Map.of(), "config", Map.of("groupBy", "createdDay", "dateRange", "30d")),
                        Map.of("widgetType", "TABLE", "title", "Recent issues", "visualization", "TABLE",
                                "query", Map.of(), "config", Map.of("sortBy", "lastUpdated", "size", 10)))));
        out.add(Map.of("key", "project-status", "name", "Project Status",
                "description", "KPIs and issue distribution for stakeholders.",
                "widgets", List.of(
                        Map.of("widgetType", "KPI", "title", "All issues", "visualization", "KPI",
                                "query", Map.of(), "config", Map.of("metric", "count")),
                        Map.of("widgetType", "KPI", "title", "Open issues", "visualization", "KPI",
                                "query", Map.of("hideClosed", true), "config", Map.of("metric", "count")),
                        Map.of("widgetType", "CHART", "title", "By severity", "visualization", "BAR",
                                "query", Map.of(), "config", Map.of("groupBy", "severity", "metric", "count")),
                        Map.of("widgetType", "CHART", "title", "By type", "visualization", "PIE",
                                "query", Map.of(), "config", Map.of("groupBy", "issueType", "metric", "count")))));
        return out;
    }

    private void applyTemplate(Dashboard d, User me, String key) {
        Map<String, Object> template = templates().stream().filter(t -> key.equals(t.get("key"))).findFirst()
                .orElseThrow(() -> bad("Unknown dashboard template: " + key));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> defs = (List<Map<String, Object>>) template.get("widgets");
        Map<String, Object> defaults = projectConfig.section(d.getProject().getId(),
                ProjectConfigService.DASHBOARD_DEFAULTS);
        int defaultRefresh = intValue(defaults.get("defaultRefreshSeconds"), 300);
        int pos = 0;
        for (Map<String, Object> def : defs) {
            DashboardWidget w = new DashboardWidget();
            w.setDashboard(d);
            w.setPosition(pos++);
            w.setWidgetType(String.valueOf(def.get("widgetType")));
            w.setTitle(String.valueOf(def.get("title")));
            w.setVisualization(String.valueOf(def.get("visualization")));
            w.setQueryJson(validateQuery(def.get("query"), d.getProject().getId()));
            w.setConfigJson(validateConfig(def.get("config")));
            w.setWidth(6); w.setHeight(2);
            w.setRefreshSeconds(defaultRefresh);
            Instant now = Instant.now();
            w.setCreatedAt(now); w.setUpdatedAt(now);
            widgets.save(w);
        }
    }

    // ------------------------------------------------------------------ data execution

    public WidgetDataResponse widgetData(User me, Long widgetId, WidgetDataRequest request) {
        DashboardWidget w = widgets.findById(widgetId).orElseThrow(() -> notFound("Widget not found"));
        Access a = require(me, w.getDashboard().getId(), false);
        return executeWidget(me, a.dashboard().getProject(), w, request);
    }

    public WidgetDataResponse dashboardWidgetData(User me, Long dashboardId, Long widgetId, WidgetDataRequest request) {
        Access a = require(me, dashboardId, false);
        DashboardWidget w = widgets.findById(widgetId).orElseThrow(() -> notFound("Widget not found"));
        if (!w.getDashboard().getId().equals(dashboardId)) throw notFound("Widget not found");
        return executeWidget(me, a.dashboard().getProject(), w, request);
    }

    public QueryPreviewResponse preview(User me, Long projectId, QueryPreviewRequest req) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        requireAgileProject(p);
        FilterCriteria criteria = req == null || req.criteria() == null ? new FilterCriteria(projectId, null,
                null, null, null, null, null, null, true, null, null, null) : req.criteria();
        criteria = withProject(criteria, projectId);
        if (req != null && req.dateRange() != null) criteria = applyDateRange(criteria, req.dateRange());
        filterService.validateCriteria(criteria);
        Specification spec = filterService.specification(me, criteria);
        if (spec == null) return new QueryPreviewResponse(0, List.of(), List.of(), null);
        long count = count(spec);
        List<GroupValue> groups = List.of();
        if (req != null && req.groupBy() != null && !req.groupBy().isBlank()) {
            String g = req.groupBy().trim();
            if (!GROUP_FIELDS.contains(g)) throw bad("Unsupported groupBy field: " + g);
            String metric = req.metric() == null ? "count" : req.metric();
            if (!METRICS.contains(metric)) throw bad("Unsupported metric: " + metric);
            groups = groupBy(me, p, spec, g, metric, 50);
        }
        Page<Issue> sample = issues.findAll(spec, PageRequest.of(0, Math.min(Math.max(
                req == null || req.size() == null ? 5 : req.size(), 1), 50), filterService.sort(criteria)));
        return new QueryPreviewResponse(count, groups,
                sample.getContent().stream().map(Mapper::summary).toList(), null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private WidgetDataResponse executeWidget(User me, Project project, DashboardWidget w, WidgetDataRequest req) {
        Map<String, Object> queryMap = readMap(w.getQueryJson());
        Map<String, Object> configMap = readMap(w.getConfigJson());
        if (req != null && req.query() != null) {
            Map<String, Object> override = toMap(req.query());
            if (override != null) queryMap.putAll(override);
        }
        queryMap.put("projectId", project.getId());
        FilterCriteria criteria = mapToCriteria(queryMap);
        criteria = withProject(criteria, project.getId());
        String dateRange = req != null && req.dateRange() != null ? req.dateRange()
                : (configMap.get("dateRange") != null ? String.valueOf(configMap.get("dateRange"))
                : (queryMap.get("dateRange") != null ? String.valueOf(queryMap.get("dateRange")) : null));
        if (dateRange != null && !dateRange.isBlank() && !"all".equalsIgnoreCase(dateRange))
            criteria = applyDateRange(criteria, dateRange);
        filterService.validateCriteria(criteria);

        String groupBy = req != null && req.groupBy() != null ? req.groupBy()
                : (configMap.get("groupBy") != null ? String.valueOf(configMap.get("groupBy"))
                : (queryMap.get("groupBy") != null ? String.valueOf(queryMap.get("groupBy")) : null));
        String metric = req != null && req.metric() != null ? req.metric()
                : (configMap.get("metric") != null ? String.valueOf(configMap.get("metric")) : "count");
        String visualization = req != null && req.visualization() != null ? req.visualization() : w.getVisualization();
        if (groupBy != null && !groupBy.isBlank() && !GROUP_FIELDS.contains(groupBy.trim()))
            throw bad("Unsupported groupBy field: " + groupBy);
        if (!METRICS.contains(metric)) throw bad("Unsupported metric: " + metric);
        if (visualization != null && !VISUALIZATIONS.contains(visualization.toUpperCase(Locale.ROOT)))
            throw bad("Unsupported visualization: " + visualization);
        if (groupBy != null) groupBy = groupBy.trim();

        Specification<Issue> spec = filterService.specification(me, criteria);
        if (spec == null) return new WidgetDataResponse(w.getWidgetType(), visualization, 0, 0L,
                List.of(), List.of(), List.of(), List.of(), "No issues are visible with this query.");

        String type = w.getWidgetType();
        boolean trend = "TREND".equals(type) || "createdDay".equals(groupBy) || "createdMonth".equals(groupBy)
                || "resolvedDay".equals(groupBy) || "resolvedMonth".equals(groupBy);
        if ("TABLE".equals(type) || "TABLE".equalsIgnoreCase(visualization)) {
            int page = req != null && req.page() != null ? Math.max(0, req.page()) : intValue(configMap.get("page"), 0);
            int size = req != null && req.size() != null ? req.size() : intValue(configMap.get("size"), 10);
            size = Math.min(Math.max(size, 1), 100);
            String sortBy = req != null && req.sortBy() != null ? req.sortBy()
                    : (configMap.get("sortBy") != null ? String.valueOf(configMap.get("sortBy")) : criteria.sortBy());
            String sortDir = req != null && req.sortDir() != null ? req.sortDir()
                    : (configMap.get("sortDir") != null ? String.valueOf(configMap.get("sortDir")) : criteria.dir());
            long total = count(spec);
            Page<Issue> rows = issues.findAll(spec, PageRequest.of(page, size, filterService.safeSort(sortBy, sortDir)));
            List<String> columns;
            if (req != null && req.columns() != null && !req.columns().isEmpty()) columns = req.columns();
            else if (configMap.get("columns") instanceof Collection<?> c)
                columns = c.stream().map(String::valueOf).toList();
            else columns = List.of("id", "issueType", "status", "priority", "summary", "handler", "lastUpdated");
            return new WidgetDataResponse(type, "TABLE", total, total,
                    List.of(), List.of(), rows.getContent().stream().map(Mapper::summary).toList(),
                    columns, null);
        }
        if (trend) {
            List<SeriesPoint> series = trendSeries(me, project, spec, criteria, groupBy, visualization);
            long total = count(spec);
            long sum = 0;
            for (SeriesPoint p : series) sum += p.count();
            return new WidgetDataResponse(type, "TREND", total, total, List.of(), series, List.of(), List.of(), null);
        }
        if ("KPI".equals(type) || "COUNT".equals(type) || (groupBy == null && "KPI".equalsIgnoreCase(visualization))) {
            Aggregate agg = aggregate(spec, metric, me, project);
            return new WidgetDataResponse(type, "KPI", agg.count, metricValue(agg, metric),
                    List.of(), List.of(), List.of(), List.of(), null);
        }
        if (groupBy == null || groupBy.isBlank()) groupBy = "status";
        int maxRows = req != null && req.maxRows() != null ? req.maxRows() : intValue(configMap.get("maxRows"), 50);
        if (maxRows < 1 || maxRows > 500) throw bad("maxRows must be between 1 and 500");
        long total = count(spec);
        List<GroupValue> groups = groupBy(me, project, spec, groupBy, metric, maxRows);
        return new WidgetDataResponse(type,
                visualization == null ? "BAR" : visualization.toUpperCase(Locale.ROOT),
                total, total, groups, List.of(), List.of(), List.of(), null);
    }

    private FilterCriteria withProject(FilterCriteria c, Long projectId) {
        if (c == null) return new FilterCriteria(projectId, null, null, null, null, null, null, null,
                true, null, null, null);
        return new FilterCriteria(projectId, c.status(), c.handlerId(), c.reporterId(), c.priority(),
                c.severity(), c.categoryId(), c.q(), c.hideClosed(), c.tag(), c.sortBy(), c.dir(),
                c.issueTypes(), c.statusCategories(), c.epicId(), c.parentIssueId(), c.sprintId(), c.release(),
                c.assigneeIds(), c.reporterIds(), c.priorities(), c.severities(), c.customFields(),
                c.createdFrom(), c.createdTo(), c.updatedFrom(), c.updatedTo(), c.resolvedFrom(), c.resolvedTo(),
                c.dueFrom(), c.dueTo(), c.lastStatusChangeFrom(), c.lastStatusChangeTo(), c.ageMinDays(),
                c.ageMaxDays(), c.ageReference(), c.storyPointsMin(), c.storyPointsMax(), c.labels(),
                c.conditions(), c.columns(), c.issueType(), c.advanced());
    }

    private FilterCriteria applyDateRange(FilterCriteria c, String range) {
        String r = range.trim().toLowerCase(Locale.ROOT);
        if (r.isEmpty() || "all".equals(r)) return c;
        if (c.createdFrom() != null) return c;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Instant from;
        if (r.matches("\\d+[dwmy]")) {
            int n = Integer.parseInt(r.substring(0, r.length() - 1));
            if (n < 1 || n > 3650) throw bad("dateRange is out of range");
            long days = switch (r.charAt(r.length() - 1)) {
                case 'd' -> n;
                case 'w' -> (long) n * 7;
                case 'm' -> (long) n * 30;
                default -> (long) n * 365;
            };
            from = today.minusDays(days - 1).atStartOfDay().toInstant(ZoneOffset.UTC);
        } else {
            int days = switch (r) {
                case "today" -> 1;
                case "week" -> 7;
                case "month" -> 30;
                case "quarter" -> 90;
                case "year" -> 365;
                default -> throw bad("Unsupported dateRange: " + range + " (use e.g. 7d, 30d, 12m or all)");
            };
            from = today.minusDays(days - 1).atStartOfDay().toInstant(ZoneOffset.UTC);
        }
        return new FilterCriteria(c.projectId(), c.status(), c.handlerId(), c.reporterId(), c.priority(),
                c.severity(), c.categoryId(), c.q(), c.hideClosed(), c.tag(), c.sortBy(), c.dir(),
                c.issueTypes(), c.statusCategories(), c.epicId(), c.parentIssueId(), c.sprintId(), c.release(),
                c.assigneeIds(), c.reporterIds(), c.priorities(), c.severities(), c.customFields(),
                from, c.createdTo(), c.updatedFrom(), c.updatedTo(), c.resolvedFrom(), c.resolvedTo(),
                c.dueFrom(), c.dueTo(), c.lastStatusChangeFrom(), c.lastStatusChangeTo(), c.ageMinDays(),
                c.ageMaxDays(), c.ageReference(), c.storyPointsMin(), c.storyPointsMax(), c.labels(),
                c.conditions(), c.columns(), c.issueType(), c.advanced());
    }

    // ------------------------------------------------------------------ DB aggregation

    private long count(Specification<Issue> spec) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Long> cq = cb.createQuery(Long.class);
        Root<Issue> root = cq.from(Issue.class);
        Predicate p = spec.toPredicate(root, cq, cb);
        cq.select(cb.count(root)).where(p);
        Long v = em.createQuery(cq).getSingleResult();
        return v == null ? 0 : v;
    }

    private record Aggregate(long count, double sum, double avg) {}

    private Aggregate aggregate(Specification<Issue> spec, String metric, User me, Project project) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<Issue> root = cq.from(Issue.class);
        Predicate p = spec.toPredicate(root, cq, cb);
        Expression<Double> sumExpr = cb.sum(root.<Integer>get("storyPoints").as(Double.class));
        cq.multiselect(cb.count(root).alias("c"),
                cb.coalesce(sumExpr, 0.0).alias("s"),
                cb.coalesce(cb.avg(root.<Integer>get("storyPoints").as(Double.class)), 0.0).alias("a")).where(p);
        Tuple t = em.createQuery(cq).getSingleResult();
        long c = ((Number) t.get("c")).longValue();
        double s = ((Number) t.get("s")).doubleValue();
        double a = ((Number) t.get("a")).doubleValue();
        return new Aggregate(c, s, a);
    }

    private double metricValue(Aggregate a, String metric) {
        return switch (metric) {
            case "storyPoints" -> a.sum;
            case "avgStoryPoints" -> a.avg;
            case "avgAgeDays" -> 0;
            default -> a.count;
        };
    }

    private List<GroupValue> groupBy(User me, Project project, Specification<Issue> spec, String groupBy,
                                     String metric, int maxRows) {
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<Issue> root = cq.from(Issue.class);
        Predicate p = spec.toPredicate(root, cq, cb);

        boolean isAging = "agingLevel".equals(groupBy) || "age".equals(groupBy);
        Expression<?> groupExpr;
        if (isAging) {
            groupExpr = agingGroupExpression(root, cb, project);
        } else if ("statusCategory".equals(groupBy)) {
            Map<Integer, StatusCategory> map = projectConfig.effectiveStatusCategories(project.getId());
            groupExpr = statusCategoryExpression(root, cb, map);
        } else {
            GroupField gf = groupField(root, cb, groupBy);
            groupExpr = gf.expr;
        }
        Expression<Double> sumExpr = cb.sum(root.<Integer>get("storyPoints").as(Double.class));
        Expression<Double> avgExpr = cb.avg(root.<Integer>get("storyPoints").as(Double.class));
        cq.multiselect(groupExpr.alias("k"), cb.count(root).alias("c"),
                cb.coalesce(sumExpr, 0.0).alias("s"), cb.coalesce(avgExpr, 0.0).alias("a"))
                .where(p).groupBy(groupExpr).orderBy(cb.desc(cb.count(root)));
        var query = em.createQuery(cq);
        query.setMaxResults(maxRows);
        List<Tuple> rows = query.getResultList();
        List<GroupValue> out = new ArrayList<>();
        for (Tuple t : rows) {
            Object rawKey = t.get("k");
            long c = ((Number) t.get("c")).longValue();
            double s = ((Number) t.get("s")).doubleValue();
            double a = ((Number) t.get("a")).doubleValue();
            String key = formatKey(rawKey);
            out.add(new GroupValue(key, labelForKey(groupBy, rawKey, project), c, s, a));
        }
        if (isAging && out.size() > 1) {
            List<String> order = List.of(BugAgingService.NORMAL, BugAgingService.WARNING, BugAgingService.HIGH,
                    BugAgingService.CRITICAL);
            out.sort(Comparator.comparingInt(g -> order.indexOf(g.key())));
        }
        return out;
    }

    private Expression<?> agingGroupExpression(Root<Issue> root, CriteriaBuilder cb, Project project) {
        BugAgingConfig cfg = projectConfig.bugAgingConfigForProject(project);
        String ref = cfg.reference() == null ? "CREATED" : cfg.reference().toUpperCase(Locale.ROOT);
        if ("DUE_DATE".equals(ref)) {
            LocalDate today = LocalDate.now(ZoneOffset.UTC);
            LocalDate warningCut = today.minusDays(cfg.warningDays());
            LocalDate highCut = today.minusDays(cfg.highDays());
            LocalDate criticalCut = today.minusDays(cfg.criticalDays());
            Expression<LocalDate> due = root.get("dueDate").as(LocalDate.class);
            return cb.<Object>selectCase()
                    .when(cb.lessThanOrEqualTo(due, criticalCut), BugAgingService.CRITICAL)
                    .when(cb.lessThanOrEqualTo(due, highCut), BugAgingService.HIGH)
                    .when(cb.lessThanOrEqualTo(due, warningCut), BugAgingService.WARNING)
                    .otherwise(BugAgingService.NORMAL);
        }
        Expression<Instant> refExpr = FilterService.ageReference(root, ref);
        Instant now = Instant.now();
        Instant warningCut = now.minus(Duration.ofDays(cfg.warningDays()));
        Instant highCut = now.minus(Duration.ofDays(cfg.highDays()));
        Instant criticalCut = now.minus(Duration.ofDays(cfg.criticalDays()));
        return cb.<Object>selectCase()
                .when(cb.lessThanOrEqualTo(refExpr, criticalCut), BugAgingService.CRITICAL)
                .when(cb.lessThanOrEqualTo(refExpr, highCut), BugAgingService.HIGH)
                .when(cb.lessThanOrEqualTo(refExpr, warningCut), BugAgingService.WARNING)
                .otherwise(BugAgingService.NORMAL);
    }

    private Expression<?> statusCategoryExpression(Root<Issue> root, CriteriaBuilder cb,
                                                   Map<Integer, StatusCategory> map) {
        CriteriaBuilder.Case<Object> c = cb.selectCase();
        for (StatusCategory cat : List.of(StatusCategory.IN_PROGRESS, StatusCategory.DONE, StatusCategory.TO_DO)) {
            List<Integer> ids = map.entrySet().stream().filter(e -> e.getValue() == cat)
                    .map(Map.Entry::getKey).toList();
            if (!ids.isEmpty()) c.when(root.get("status").in(ids), cat.name());
        }
        return c.otherwise("TO_DO");
    }

    private record GroupField(Expression<?> expr, String labelType) {}

    private GroupField groupField(Root<Issue> root, CriteriaBuilder cb, String groupBy) {
        return switch (groupBy) {
            case "status" -> new GroupField(root.get("status"), "status");
            case "priority" -> new GroupField(root.get("priority"), "priority");
            case "severity" -> new GroupField(root.get("severity"), "severity");
            case "issueType" -> new GroupField(root.get("issueType"), "issueType");
            case "resolution" -> new GroupField(root.get("resolution"), "resolution");
            case "storyPoints" -> new GroupField(root.get("storyPoints"), "storyPoints");
            case "assignee" -> new GroupField(root.join("handler", JoinType.LEFT).get("id"), "user");
            case "reporter" -> new GroupField(root.get("reporter").get("id"), "user");
            case "category" -> new GroupField(root.join("category", JoinType.LEFT).get("name"), "category");
            case "project" -> new GroupField(root.get("project").get("name"), "project");
            default -> new GroupField(root.get("status"), "status");
        };
    }

    private static String formatKey(Object raw) {
        if (raw == null) return "0";
        if (raw instanceof Number n) return String.valueOf(n.longValue());
        return String.valueOf(raw);
    }

    private String labelForKey(String groupBy, Object raw, Project project) {
        if (raw == null) return "Unassigned";
        return switch (groupBy) {
            case "status" -> Lookups.label(Lookups.STATUS, ((Number) raw).intValue());
            case "priority" -> Lookups.label(Lookups.PRIORITY, ((Number) raw).intValue());
            case "severity" -> Lookups.label(Lookups.SEVERITY, ((Number) raw).intValue());
            case "issueType" -> Lookups.label(Lookups.ISSUE_TYPE, ((Number) raw).intValue());
            case "resolution" -> Lookups.label(Lookups.RESOLUTION, ((Number) raw).intValue());
            case "storyPoints" -> String.valueOf(raw);
            case "assignee", "reporter" -> {
                long id = raw instanceof Number n ? n.longValue() : 0;
                if (id == 0) yield "Unassigned";
                yield users.findById(id).map(u -> u.getRealname() == null || u.getRealname().isBlank()
                        ? u.getUsername() : u.getRealname()).orElse("User #" + id);
            }
            case "agingLevel" -> switch (String.valueOf(raw)) {
                case "CRITICAL" -> "Critical";
                case "HIGH" -> "High";
                case "WARNING" -> "Warning";
                default -> "Normal";
            };
            case "statusCategory" -> switch (String.valueOf(raw)) {
                case "IN_PROGRESS" -> "In progress";
                case "DONE" -> "Done";
                default -> "To do";
            };
            default -> String.valueOf(raw);
        };
    }

    // ------------------------------------------------------------------ trend series

    private List<SeriesPoint> trendSeries(User me, Project project, Specification<Issue> spec,
                                          FilterCriteria criteria, String groupBy, String visualization) {
        boolean month = "createdMonth".equals(groupBy) || "resolvedMonth".equals(groupBy);
        boolean resolved = "resolvedDay".equals(groupBy) || "resolvedMonth".equals(groupBy);
        String property = resolved ? "resolvedDate" : "dateSubmitted";
        LocalDate end = LocalDate.now(ZoneOffset.UTC);
        LocalDate start;
        if (criteria.createdFrom() != null) start = criteria.createdFrom().atZone(ZoneOffset.UTC).toLocalDate();
        else start = month ? end.minusMonths(11).withDayOfMonth(1) : end.minusDays(29);
        if (start.isAfter(end)) start = end;
        // Group in the database by year / month / day using dialect-aware extraction.
        CriteriaBuilder cb = em.getCriteriaBuilder();
        CriteriaQuery<Tuple> cq = cb.createTupleQuery();
        Root<Issue> root = cq.from(Issue.class);
        Predicate p = spec.toPredicate(root, cq, cb);
        List<Predicate> extra = new ArrayList<>();
        extra.add(cb.isNotNull(root.get(property)));
        Instant rangeStart = start.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant rangeEnd = end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        extra.add(cb.greaterThanOrEqualTo(root.<Instant>get(property), rangeStart));
        extra.add(cb.lessThan(root.<Instant>get(property), rangeEnd));
        Predicate all = cb.and(p, cb.and(extra.toArray(new Predicate[0])));
        HibernateCriteriaBuilder hcb = (HibernateCriteriaBuilder) cb;
        Expression<Integer> year = hcb.year(root.get(property));
        Expression<Integer> monthExpr = hcb.month(root.get(property));
        Expression<Integer> dayExpr = hcb.day(root.get(property));
        Expression<Double> sumExpr = cb.sum(root.<Integer>get("storyPoints").as(Double.class));
        if (month) {
            cq.multiselect(year.alias("y"), monthExpr.alias("m"), cb.count(root).alias("c"),
                    cb.coalesce(sumExpr, 0.0).alias("s")).where(all).groupBy(year, monthExpr);
        } else {
            cq.multiselect(year.alias("y"), monthExpr.alias("m"), dayExpr.alias("d"), cb.count(root).alias("c"),
                    cb.coalesce(sumExpr, 0.0).alias("s")).where(all).groupBy(year, monthExpr, dayExpr);
        }
        Map<String, long[]> created = new HashMap<>();
        for (Tuple t : em.createQuery(cq).getResultList()) {
            LocalDate date = LocalDate.of(((Number) t.get("y")).intValue(), ((Number) t.get("m")).intValue(),
                    month ? 1 : ((Number) t.get("d")).intValue());
            String key = month ? date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"))
                    : date.toString();
            created.put(key, new long[]{((Number) t.get("c")).longValue(), ((Number) t.get("s")).longValue()});
        }
        // resolved counts without loading issues: same aggregation on resolved_date
        Map<String, Long> resolvedCounts = new HashMap<>();
        boolean wantsResolved = resolved || !month || true;
        if (wantsResolved) {
            CriteriaBuilder cb2 = em.getCriteriaBuilder();
            CriteriaQuery<Tuple> cq2 = cb2.createTupleQuery();
            Root<Issue> root2 = cq2.from(Issue.class);
            Predicate p2 = spec.toPredicate(root2, cq2, cb2);
            extra = new ArrayList<>();
            extra.add(cb2.isNotNull(root2.get("resolvedDate")));
            extra.add(cb2.greaterThanOrEqualTo(root2.<Instant>get("resolvedDate"), rangeStart));
            extra.add(cb2.lessThan(root2.<Instant>get("resolvedDate"), rangeEnd));
            Predicate all2 = cb2.and(p2, cb2.and(extra.toArray(new Predicate[0])));
            HibernateCriteriaBuilder hcb2 = (HibernateCriteriaBuilder) cb2;
            Expression<Integer> y2 = hcb2.year(root2.get("resolvedDate"));
            Expression<Integer> m2 = hcb2.month(root2.get("resolvedDate"));
            Expression<Integer> d2 = hcb2.day(root2.get("resolvedDate"));
            if (month) cq2.multiselect(y2.alias("y"), m2.alias("m"), cb2.count(root2).alias("c"))
                    .where(all2).groupBy(y2, m2);
            else cq2.multiselect(y2.alias("y"), m2.alias("m"), d2.alias("d"), cb2.count(root2).alias("c"))
                    .where(all2).groupBy(y2, m2, d2);
            for (Tuple t : em.createQuery(cq2).getResultList()) {
                LocalDate date = LocalDate.of(((Number) t.get("y")).intValue(), ((Number) t.get("m")).intValue(),
                        month ? 1 : ((Number) t.get("d")).intValue());
                String key = month ? date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"))
                        : date.toString();
                resolvedCounts.put(key, ((Number) t.get("c")).longValue());
            }
        }
        List<SeriesPoint> out = new ArrayList<>();
        if (month) {
            LocalDate cur = start.withDayOfMonth(1);
            while (!cur.isAfter(end)) {
                String key = cur.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
                long[] c = created.getOrDefault(key, new long[]{0, 0});
                out.add(new SeriesPoint(key, c[0], resolvedCounts.getOrDefault(key, 0L), c[0], c[1]));
                cur = cur.plusMonths(1);
            }
        } else {
            LocalDate cur = start;
            while (!cur.isAfter(end)) {
                String key = cur.toString();
                long[] c = created.getOrDefault(key, new long[]{0, 0});
                out.add(new SeriesPoint(key, c[0], resolvedCounts.getOrDefault(key, 0L), c[0], c[1]));
                cur = cur.plusDays(1);
            }
        }
        int max = 400;
        if (out.size() > max) out = new ArrayList<>(out.subList(out.size() - max, out.size()));
        return out;
    }

    // ------------------------------------------------------------------ mapping

    private DashboardView toView(Dashboard d, Access a) {
        List<DashboardWidget> ws = widgets.findByDashboardIdOrderByPositionAscIdAsc(d.getId());
        List<DashboardShareView> shareViews = List.of();
        if (a.canEdit()) {
            shareViews = shares.findByDashboardId(d.getId()).stream()
                    .map(s -> new DashboardShareView(s.getId(), Mapper.ref(s.getUser()), s.getAccessLevel(), s.isCanEdit()))
                    .toList();
        }
        return new DashboardView(d.getId(), d.getProject().getId(), d.getProject().getName(), Mapper.ref(d.getOwner()),
                d.getName(), d.getDescription(), d.getVisibility(), d.getViewAccessLevel(), d.isDefaultDashboard(),
                d.getLayoutJson(), d.getTemplateKey(), d.getCreatedAt(), d.getUpdatedAt(),
                a.canEdit(), a.canDelete(), shareViews, ws.size());
    }

    private DashboardWidgetView toWidgetView(DashboardWidget w) {
        Object query; Object config;
        try { query = mapper.readValue(w.getQueryJson(), Object.class); } catch (Exception e) { query = Map.of(); }
        try { config = mapper.readValue(w.getConfigJson(), Object.class); } catch (Exception e) { config = Map.of(); }
        return new DashboardWidgetView(w.getId(), w.getDashboard().getId(), w.getWidgetType(), w.getTitle(),
                query, w.getVisualization(), config, w.getPosition(), w.getWidth(), w.getHeight(),
                w.getRefreshSeconds());
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            Map<String, Object> m = mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
            return m == null ? new LinkedHashMap<>() : new LinkedHashMap<>(m);
        } catch (Exception e) { return new LinkedHashMap<>(); }
    }

    private String write(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize dashboard configuration", e); }
    }

    private static int intValue(Object v, int fallback) {
        if (v instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(v)); } catch (Exception e) { return fallback; }
    }
}
