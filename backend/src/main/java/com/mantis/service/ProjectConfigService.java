package com.mantis.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.ProjectConfigHistoryRepository;
import com.mantis.repo.ProjectConfigurationRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * Phase 11 project-level configuration. Every section is stored as validated JSON in its own
 * column; defaults are generated on read so existing projects start with safe behaviour and no
 * destructive migration of the existing project settings is needed.
 */
@Service
@Transactional
public class ProjectConfigService {
    public static final String BOARD = "board";
    public static final String FILTER = "filter";
    public static final String CUSTOM_FIELDS = "customFields";
    public static final String BUG_AGING = "bugAging";
    public static final String AUDIT = "audit";
    public static final String DASHBOARD_DEFAULTS = "dashboardDefaults";
    public static final String IMPORT_EXPORT = "importExport";
    public static final String STATUS_CATEGORIES = "statusCategories";
    public static final String REPORT_VISIBILITY = "reportVisibility";

    private static final Set<String> SECTIONS = Set.of(BOARD, FILTER, CUSTOM_FIELDS, BUG_AGING, AUDIT,
            DASHBOARD_DEFAULTS, IMPORT_EXPORT, STATUS_CATEGORIES, REPORT_VISIBILITY);
    private static final List<String> AUDIT_COLUMNS = List.of("created", "createdBy", "lastUpdated",
            "lastUpdatedBy", "lastStatusChange", "lastStatusChangeBy", "assignedDate", "assignedBy",
            "resolvedDate", "fixedDate", "closedDate", "reopenedDate", "dueDate", "sprintAddedDate",
            "sprintRemovedDate", "lastCommentDate");
    private static final Set<String> BUG_AGE_REFERENCES = Set.of("CREATED", "LAST_STATUS_CHANGE",
            "LAST_UPDATED", "DUE_DATE");

    private final ProjectConfigurationRepository repo;
    private final ProjectConfigHistoryRepository historyRepo;
    private final AccessService access;
    private final StatusCategoryService statusCategories;
    private final ObjectMapper mapper;

    public ProjectConfigService(ProjectConfigurationRepository repo, ProjectConfigHistoryRepository historyRepo,
                                AccessService access, StatusCategoryService statusCategories, ObjectMapper mapper) {
        this.repo = repo; this.historyRepo = historyRepo; this.access = access;
        this.statusCategories = statusCategories; this.mapper = mapper;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    private ProjectConfiguration row(Project p, boolean create) {
        Optional<ProjectConfiguration> existing = repo.findByProjectId(p.getId());
        if (existing.isPresent()) return existing.get();
        if (!create) return null;
        ProjectConfiguration c = new ProjectConfiguration();
        c.setProject(p);
        return c;
    }

    @Transactional(readOnly = true)
    public ProjectConfigView view(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        ProjectConfiguration c = row(p, false);
        return new ProjectConfigView(projectId,
                read(c == null ? null : c.getBoardConfig(), BOARD),
                read(c == null ? null : c.getFilterConfig(), FILTER),
                read(c == null ? null : c.getCustomFieldConfig(), CUSTOM_FIELDS),
                read(c == null ? null : c.getBugAgingConfig(), BUG_AGING),
                read(c == null ? null : c.getAuditConfig(), AUDIT),
                read(c == null ? null : c.getDashboardDefaults(), DASHBOARD_DEFAULTS),
                read(c == null ? null : c.getImportExportConfig(), IMPORT_EXPORT),
                read(c == null ? null : c.getStatusCategoryConfig(), STATUS_CATEGORIES),
                read(c == null ? null : c.getReportVisibilityConfig(), REPORT_VISIBILITY),
                c == null ? null : c.getUpdatedAt(), c == null ? null : Mapper.ref(c.getUpdatedBy()));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> section(Long projectId, String section) {
        requireSection(section);
        Project p = access.projectOrThrow(projectId);
        ProjectConfiguration c = row(p, false);
        return read(column(c, section), section);
    }

    public Map<String, Object> updateSection(User me, Long projectId, String section, Map<String, Object> body) {
        requireSection(section);
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        if (body == null) throw bad("Configuration body is required");
        Map<String, Object> normalized = validateAndNormalize(section, body);
        ProjectConfiguration c = row(p, true);
        String old = column(c, section);
        String next = write(normalized);
        setColumn(c, section, next);
        c.setUpdatedAt(Instant.now());
        c.setUpdatedBy(me);
        repo.save(c);
        logHistory(p, section, old, next, me);
        return normalized;
    }

    /** Internal save with no additional permission check (callers already checked). */
    public void saveSectionInternal(Project p, User by, String section, Map<String, Object> normalized) {
        requireSection(section);
        ProjectConfiguration c = row(p, true);
        String old = column(c, section);
        String next = write(normalized);
        setColumn(c, section, next);
        c.setUpdatedAt(Instant.now());
        c.setUpdatedBy(by);
        repo.save(c);
        logHistory(p, section, old, next, by);
    }

    private void logHistory(Project p, String section, String oldValue, String newValue, User by) {
        ProjectConfigHistory h = new ProjectConfigHistory();
        h.setProject(p); h.setSection(section); h.setOldValue(oldValue); h.setNewValue(newValue);
        h.setChangedBy(by); h.setChangedAt(Instant.now());
        historyRepo.save(h);
    }

    @Transactional(readOnly = true)
    public List<ProjectConfigHistoryView> history(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        return historyRepo.findByProjectIdOrderByChangedAtDescIdDesc(projectId, PageRequest.of(0, 100)).stream()
                .map(h -> new ProjectConfigHistoryView(h.getId(), h.getSection(), h.getOldValue(),
                        h.getNewValue(), Mapper.ref(h.getChangedBy()), h.getChangedAt()))
                .toList();
    }

    // ------------------------------------------------------------------ bug aging

    @Transactional(readOnly = true)
    public BugAgingConfig bugAgingConfig(Long projectId) {
        Map<String, Object> raw = section(projectId, BUG_AGING);
        return toBugAgingConfig(raw);
    }

    @Transactional(readOnly = true)
    public BugAgingConfig bugAgingConfigForProject(Project p) {
        ProjectConfiguration c = row(p, false);
        return toBugAgingConfig(read(c == null ? null : c.getBugAgingConfig(), BUG_AGING));
    }

    public BugAgingConfig updateBugAgingConfig(User me, Long projectId, BugAgingConfig form) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        if (form == null) throw bad("Bug aging configuration is required");
        Map<String, Object> normalized = validateAndNormalize(BUG_AGING, bugAgingToMap(form));
        saveSectionInternal(p, me, BUG_AGING, normalized);
        return toBugAgingConfig(normalized);
    }

    @Transactional(readOnly = true)
    public List<String> auditColumns(Long projectId) {
        Map<String, Object> cfg = section(projectId, AUDIT);
        Object cols = cfg.get("columns");
        List<String> out = new ArrayList<>();
        if (cols instanceof Collection<?> c) for (Object o : c) if (o != null) out.add(String.valueOf(o));
        if (out.isEmpty()) return defaultAuditColumns();
        return out.stream().filter(AUDIT_COLUMNS::contains).distinct().toList();
    }

    public static List<String> defaultAuditColumns() {
        return List.of("created", "createdBy", "lastUpdated", "lastUpdatedBy", "lastStatusChange",
                "assignedDate", "resolvedDate", "closedDate", "reopenedDate", "dueDate", "lastCommentDate");
    }

    public static List<String> allAuditColumns() { return AUDIT_COLUMNS; }

    // ------------------------------------------------------------------ status categories

    /** Effective status id -> category for a project (global default merged with project overrides). */
    @Transactional(readOnly = true)
    public Map<Integer, StatusCategory> effectiveStatusCategories(Long projectId) {
        Map<Integer, StatusCategory> out = new LinkedHashMap<>();
        statusCategories.mapping().forEach((k, v) -> out.put(k, StatusCategory.parse(v)));
        Map<String, Object> raw = section(projectId, STATUS_CATEGORIES);
        Object overrides = raw.get("overrides");
        Map<String, Object> map = overrides instanceof Map<?, ?> m ? castMap(m) : raw;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            Integer status = parseInt(e.getKey());
            if (status != null && Lookups.STATUS.containsKey(status)) {
                out.put(status, StatusCategory.parse(String.valueOf(e.getValue())));
            }
        }
        return out;
    }

    @Transactional(readOnly = true)
    public StatusCategory statusCategory(Long projectId, Integer statusId) {
        if (statusId == null) return StatusCategory.TO_DO;
        Map<Integer, StatusCategory> map = effectiveStatusCategories(projectId);
        return map.getOrDefault(statusId, StatusCategory.TO_DO);
    }

    // ------------------------------------------------------------------ defaults + validation

    private Map<String, Object> read(String json, String section) {
        if (json != null && !json.isBlank()) {
            try {
                Map<String, Object> parsed = mapper.readValue(json, new TypeReference<Map<String, Object>>() {});
                if (parsed != null) return parsed;
            } catch (Exception ignored) { /* fall through to defaults */ }
        }
        return defaults(section);
    }

    public Map<String, Object> defaults(String section) {
        Map<String, Object> m = new LinkedHashMap<>();
        switch (section) {
            case AUDIT -> m.put("columns", defaultAuditColumns());
            case BUG_AGING -> {
                m.put("warningDays", 8);
                m.put("highDays", 15);
                m.put("criticalDays", 31);
                m.put("reference", "CREATED");
                m.put("issueTypes", List.of(Lookups.TYPE_BUG));
                m.put("priorities", List.of(40, 50, 60));
                m.put("statusCategories", List.of("TO_DO", "IN_PROGRESS"));
                m.put("includeReopened", true);
            }
            case STATUS_CATEGORIES -> m.put("overrides", Map.of());
            case DASHBOARD_DEFAULTS -> {
                m.put("defaultVisibility", "PRIVATE");
                m.put("defaultRefreshSeconds", 300);
                m.put("maxWidgets", 30);
            }
            case FILTER -> {
                m.put("maxSavedFiltersPerUser", 100);
                m.put("allowPublicSharing", true);
                m.put("defaultResultColumns", List.of("id", "issueType", "status", "priority", "summary",
                        "handler", "lastUpdated"));
            }
            case REPORT_VISIBILITY -> {
                m.put("minimumRole", Lookups.VIEWER);
                m.put("allowAuditExport", false);
            }
            case IMPORT_EXPORT -> {
                m.put("maxImportRows", 5000);
                m.put("allowBoardConfigImport", true);
                m.put("exportAuditColumns", true);
            }
            case CUSTOM_FIELDS -> m.put("enforceIssueTypeRules", true);
            case BOARD -> m.put("defaultCardFields", List.of("issueType", "priority", "assignee", "storyPoints"));
            default -> { }
        }
        return m;
    }

    private Map<String, Object> validateAndNormalize(String section, Map<String, Object> body) {
        Map<String, Object> out = new LinkedHashMap<>();
        switch (section) {
            case BUG_AGING -> {
                int warning = requirePositiveInt(body.get("warningDays"), "warningDays");
                int high = requirePositiveInt(body.get("highDays"), "highDays");
                int critical = requirePositiveInt(body.get("criticalDays"), "criticalDays");
                if (!(warning < high && high < critical))
                    throw bad("Bug aging thresholds must satisfy warningDays < highDays < criticalDays");
                String reference = body.get("reference") == null ? "CREATED" : String.valueOf(body.get("reference")).toUpperCase(Locale.ROOT);
                if (!BUG_AGE_REFERENCES.contains(reference)) throw bad("Unsupported bug aging reference");
                out.put("warningDays", warning); out.put("highDays", high); out.put("criticalDays", critical);
                out.put("reference", reference);
                out.put("issueTypes", intList(body.get("issueTypes"), Lookups.ISSUE_TYPE, "issueTypes"));
                out.put("priorities", intList(body.get("priorities"), Lookups.PRIORITY, "priorities"));
                out.put("statusCategories", categoryList(body.get("statusCategories")));
                out.put("includeReopened", body.get("includeReopened") == null || Boolean.TRUE.equals(body.get("includeReopened")));
            }
            case AUDIT -> {
                List<String> cols = new ArrayList<>();
                if (body.get("columns") instanceof Collection<?> c) {
                    for (Object o : c) {
                        String col = String.valueOf(o);
                        if (!AUDIT_COLUMNS.contains(col)) throw bad("Unknown audit column: " + col);
                        if (!cols.contains(col)) cols.add(col);
                    }
                } else if (body.get("columns") != null) throw bad("columns must be a list");
                if (cols.isEmpty()) cols = defaultAuditColumns();
                out.put("columns", cols);
            }
            case STATUS_CATEGORIES -> {
                Map<String, Object> overrides = new LinkedHashMap<>();
                Map<String, Object> src = body.get("overrides") instanceof Map<?, ?> m ? castMap(m) : body;
                for (Map.Entry<String, Object> e : src.entrySet()) {
                    Integer status = parseInt(e.getKey());
                    if (status == null || !Lookups.STATUS.containsKey(status))
                        throw bad("Unknown status id in status category mapping: " + e.getKey());
                    String raw = String.valueOf(e.getValue()).toUpperCase(Locale.ROOT);
                    if (!Set.of("TO_DO", "IN_PROGRESS", "DONE").contains(raw))
                        throw bad("Status category must be TO_DO, IN_PROGRESS or DONE");
                    overrides.put(String.valueOf(status), raw);
                }
                out.put("overrides", overrides);
            }
            case REPORT_VISIBILITY -> {
                Object role = body.get("minimumRole");
                if (role != null) {
                    int r = asInt(role, "minimumRole");
                    if (!Lookups.ACCESS.containsKey(r) || r <= 0) throw bad("Invalid minimumRole");
                    out.put("minimumRole", r);
                } else out.put("minimumRole", Lookups.VIEWER);
                out.put("allowAuditExport", body.get("allowAuditExport") == null ? false : Boolean.TRUE.equals(body.get("allowAuditExport")));
                copyIfPresent(body, out, "hideForRoles");
            }
            case IMPORT_EXPORT -> {
                int maxRows = body.get("maxImportRows") == null ? 5000 : asInt(body.get("maxImportRows"), "maxImportRows");
                if (maxRows < 1 || maxRows > 50000) throw bad("maxImportRows must be between 1 and 50000");
                out.put("maxImportRows", maxRows);
                out.put("allowBoardConfigImport", body.get("allowBoardConfigImport") == null || Boolean.TRUE.equals(body.get("allowBoardConfigImport")));
                out.put("exportAuditColumns", body.get("exportAuditColumns") == null || Boolean.TRUE.equals(body.get("exportAuditColumns")));
            }
            case FILTER -> {
                int max = body.get("maxSavedFiltersPerUser") == null ? 100 : asInt(body.get("maxSavedFiltersPerUser"), "maxSavedFiltersPerUser");
                if (max < 1 || max > 1000) throw bad("maxSavedFiltersPerUser must be between 1 and 1000");
                out.put("maxSavedFiltersPerUser", max);
                out.put("allowPublicSharing", body.get("allowPublicSharing") == null || Boolean.TRUE.equals(body.get("allowPublicSharing")));
                out.put("defaultResultColumns", stringList(body.get("defaultResultColumns")));
            }
            case DASHBOARD_DEFAULTS -> {
                String vis = body.get("defaultVisibility") == null ? "PRIVATE" : String.valueOf(body.get("defaultVisibility")).toUpperCase(Locale.ROOT);
                if (!Set.of("PRIVATE", "PROJECT").contains(vis)) throw bad("defaultVisibility must be PRIVATE or PROJECT");
                out.put("defaultVisibility", vis);
                int refresh = body.get("defaultRefreshSeconds") == null ? 300 : asInt(body.get("defaultRefreshSeconds"), "defaultRefreshSeconds");
                if (refresh < 30 || refresh > 3600) throw bad("defaultRefreshSeconds must be between 30 and 3600");
                out.put("defaultRefreshSeconds", refresh);
                int maxWidgets = body.get("maxWidgets") == null ? 30 : asInt(body.get("maxWidgets"), "maxWidgets");
                if (maxWidgets < 1 || maxWidgets > 100) throw bad("maxWidgets must be between 1 and 100");
                out.put("maxWidgets", maxWidgets);
            }
            case CUSTOM_FIELDS -> out.put("enforceIssueTypeRules",
                    body.get("enforceIssueTypeRules") == null || Boolean.TRUE.equals(body.get("enforceIssueTypeRules")));
            case BOARD -> {
                out.put("defaultCardFields", stringList(body.get("defaultCardFields")));
                copyIfPresent(body, out, "defaultBoardType");
            }
            default -> out.putAll(body);
        }
        return out;
    }

    private static void copyIfPresent(Map<String, Object> src, Map<String, Object> dst, String key) {
        if (src.containsKey(key)) dst.put(key, src.get(key));
    }

    private List<Integer> intList(Object raw, Map<Integer, String> allowed, String name) {
        if (raw == null) return List.of();
        if (!(raw instanceof Collection<?> c)) throw bad(name + " must be a list");
        List<Integer> out = new ArrayList<>();
        for (Object o : c) {
            int v = asInt(o, name);
            if (!allowed.containsKey(v)) throw bad("Invalid value in " + name + ": " + v);
            if (!out.contains(v)) out.add(v);
        }
        return out;
    }

    private List<String> categoryList(Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof Collection<?> c)) throw bad("statusCategories must be a list");
        List<String> out = new ArrayList<>();
        for (Object o : c) {
            String v = String.valueOf(o).toUpperCase(Locale.ROOT);
            if (!Set.of("TO_DO", "IN_PROGRESS", "DONE").contains(v)) throw bad("Invalid status category: " + v);
            if (!out.contains(v)) out.add(v);
        }
        return out;
    }

    private List<String> stringList(Object raw) {
        if (raw == null) return List.of();
        if (!(raw instanceof Collection<?> c)) throw bad("Expected a list of strings");
        List<String> out = new ArrayList<>();
        for (Object o : c) {
            String s = String.valueOf(o).trim();
            if (!s.isEmpty() && !out.contains(s)) out.add(s);
        }
        return out;
    }

    private static int requirePositiveInt(Object raw, String name) {
        int v = asInt(raw, name);
        if (v < 1) throw bad(name + " must be at least 1");
        return v;
    }

    private static int asInt(Object raw, String name) {
        if (raw instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(raw).trim()); }
        catch (Exception e) { throw bad(name + " must be a number"); }
    }

    private static Integer parseInt(String raw) {
        try { return Integer.parseInt(raw.trim()); } catch (Exception e) { return null; }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static void requireSection(String section) {
        if (section == null || !SECTIONS.contains(section))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown configuration section");
    }

    private String column(ProjectConfiguration c, String section) {
        if (c == null) return null;
        return switch (section) {
            case BOARD -> c.getBoardConfig();
            case FILTER -> c.getFilterConfig();
            case CUSTOM_FIELDS -> c.getCustomFieldConfig();
            case BUG_AGING -> c.getBugAgingConfig();
            case AUDIT -> c.getAuditConfig();
            case DASHBOARD_DEFAULTS -> c.getDashboardDefaults();
            case IMPORT_EXPORT -> c.getImportExportConfig();
            case STATUS_CATEGORIES -> c.getStatusCategoryConfig();
            case REPORT_VISIBILITY -> c.getReportVisibilityConfig();
            default -> null;
        };
    }

    private void setColumn(ProjectConfiguration c, String section, String value) {
        switch (section) {
            case BOARD -> c.setBoardConfig(value);
            case FILTER -> c.setFilterConfig(value);
            case CUSTOM_FIELDS -> c.setCustomFieldConfig(value);
            case BUG_AGING -> c.setBugAgingConfig(value);
            case AUDIT -> c.setAuditConfig(value);
            case DASHBOARD_DEFAULTS -> c.setDashboardDefaults(value);
            case IMPORT_EXPORT -> c.setImportExportConfig(value);
            case STATUS_CATEGORIES -> c.setStatusCategoryConfig(value);
            case REPORT_VISIBILITY -> c.setReportVisibilityConfig(value);
            default -> { }
        }
    }

    private String write(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize project configuration", e); }
    }

    public static BugAgingConfig toBugAgingConfig(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) return BugAgingConfig.defaults();
        int warning = intOf(raw.get("warningDays"), 8);
        int high = intOf(raw.get("highDays"), 15);
        int critical = intOf(raw.get("criticalDays"), 31);
        String reference = raw.get("reference") == null ? "CREATED" : String.valueOf(raw.get("reference"));
        List<Integer> issueTypes = intCollection(raw.get("issueTypes"));
        if (issueTypes.isEmpty()) issueTypes = List.of(Lookups.TYPE_BUG);
        List<Integer> priorities = intCollection(raw.get("priorities"));
        List<String> cats = new ArrayList<>();
        if (raw.get("statusCategories") instanceof Collection<?> c)
            for (Object o : c) cats.add(String.valueOf(o));
        if (cats.isEmpty()) cats = List.of("TO_DO", "IN_PROGRESS");
        boolean includeReopened = raw.get("includeReopened") == null || Boolean.parseBoolean(String.valueOf(raw.get("includeReopened")));
        return new BugAgingConfig(warning, high, critical, reference, issueTypes, priorities, cats, includeReopened);
    }

    public static Map<String, Object> bugAgingToMap(BugAgingConfig c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("warningDays", c.warningDays());
        m.put("highDays", c.highDays());
        m.put("criticalDays", c.criticalDays());
        m.put("reference", c.reference());
        m.put("issueTypes", c.issueTypes());
        m.put("priorities", c.priorities());
        m.put("statusCategories", c.statusCategories());
        m.put("includeReopened", c.includeReopened());
        return m;
    }

    private static int intOf(Object raw, int fallback) {
        if (raw instanceof Number n) return n.intValue();
        try { return Integer.parseInt(String.valueOf(raw)); } catch (Exception e) { return fallback; }
    }

    private static List<Integer> intCollection(Object raw) {
        List<Integer> out = new ArrayList<>();
        if (raw instanceof Collection<?> c) for (Object o : c) {
            int v = intOf(o, Integer.MIN_VALUE);
            if (v != Integer.MIN_VALUE) out.add(v);
        }
        return out;
    }
}
