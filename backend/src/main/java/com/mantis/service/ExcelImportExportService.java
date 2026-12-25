package com.mantis.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.*;
import com.mantis.service.ExcelWorkbookService.SheetRow;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Phase 11 Excel export / import. Export produces a re-importable workbook with the 12 sheets.
 * Import validates into a preview report first and then applies rows parent-before-child in
 * per-row transactions, recording a tracked ImportJob and preserving stable external keys.
 */
@Service
public class ExcelImportExportService {
    private static final Pattern LEGACY_KEY = Pattern.compile("(?i)^ISSUE-(\\d+)$");
    private static final Set<String> ISSUE_HEADERS = ExcelWorkbookService.ISSUE_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());
    private static final Set<String> SPRINT_HEADERS = ExcelWorkbookService.SPRINT_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());
    private static final Set<String> RELEASE_HEADERS = ExcelWorkbookService.RELEASE_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());
    private static final Set<String> ASSIGNMENT_HEADERS = ExcelWorkbookService.ASSIGNMENT_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());
    private static final Set<String> CF_HEADERS = ExcelWorkbookService.CUSTOM_FIELD_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());
    private static final Set<String> LINK_HEADERS = ExcelWorkbookService.LINK_HEADERS.stream()
            .map(ExcelWorkbookService::normHeader).collect(Collectors.toSet());

    private final ExcelWorkbookService workbook;
    private final IssueService issueService;
    private final FilterService filterService;
    private final AccessService access;
    private final CustomFieldService customFieldService;
    private final ProjectConfigService projectConfig;
    private final IssueAuditService issueAudit;
    private final IssueRepository issues;
    private final CategoryRepository categories;
    private final VersionRepository versions;
    private final SprintRepository sprints;
    private final SprintIssueRepository sprintIssues;
    private final RelationshipRepository relationships;
    private final CustomFieldRepository fields;
    private final CustomFieldValueRepository fieldValues;
    private final UserRepository users;
    private final ProjectUserRepository projectUsers;
    private final SavedFilterRepository savedFilters;
    private final ImportJobRepository importJobs;
    private final ObjectMapper mapper;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readTx;

    public ExcelImportExportService(ExcelWorkbookService workbook, IssueService issueService,
                                    FilterService filterService, AccessService access,
                                    CustomFieldService customFieldService, ProjectConfigService projectConfig,
                                    IssueAuditService issueAudit, IssueRepository issues,
                                    CategoryRepository categories, VersionRepository versions,
                                    SprintRepository sprints, SprintIssueRepository sprintIssues,
                                    RelationshipRepository relationships, CustomFieldRepository fields,
                                    CustomFieldValueRepository fieldValues, UserRepository users,
                                    ProjectUserRepository projectUsers, SavedFilterRepository savedFilters,
                                    ImportJobRepository importJobs, ObjectMapper mapper,
                                    PlatformTransactionManager txManager) {
        this.workbook = workbook; this.issueService = issueService; this.filterService = filterService;
        this.access = access; this.customFieldService = customFieldService; this.projectConfig = projectConfig;
        this.issueAudit = issueAudit; this.issues = issues; this.categories = categories; this.versions = versions;
        this.sprints = sprints; this.sprintIssues = sprintIssues; this.relationships = relationships;
        this.fields = fields; this.fieldValues = fieldValues; this.users = users; this.projectUsers = projectUsers;
        this.savedFilters = savedFilters; this.importJobs = importJobs; this.mapper = mapper;
        this.writeTx = new TransactionTemplate(txManager);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static ResponseStatusException notFound(String m) { return new ResponseStatusException(HttpStatus.NOT_FOUND, m); }
    private static ResponseStatusException conflict(String m) { return new ResponseStatusException(HttpStatus.CONFLICT, m); }

    private static String keyOf(Issue i) {
        return i.getExternalKey() != null && !i.getExternalKey().isBlank()
                ? i.getExternalKey() : "ISSUE-" + i.getId();
    }

    public static String typeName(int type) {
        return switch (type) {
            case Lookups.TYPE_EPIC -> "Epic";
            case Lookups.TYPE_USER_STORY -> "User Story";
            case Lookups.TYPE_TASK -> "Task";
            case Lookups.TYPE_SUBTASK -> "Subtask";
            default -> "Bug";
        };
    }

    private static String labelOrEmpty(Map<Integer, String> map, int v) {
        String s = map.get(v);
        return s == null ? "" : s;
    }

    // ================================================================ export

    public byte[] template(User me, Long projectId, boolean sample) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        return workbook.template(sample, p.getMethodology());
    }

    @Transactional(readOnly = true)
    public byte[] exportProject(User me, Long projectId, String scope, Long filterId, Long sprintId, Long epicId,
                                List<Long> issueIds, boolean includeChildren, Boolean includeAudit) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        String mode = scope == null || scope.isBlank() ? "ALL" : scope.trim().toUpperCase(Locale.ROOT);
        boolean agile = p.getMethodology() != Lookups.METHOD_BASIC;
        if (!agile && (mode.equals("SPRINT") || mode.equals("EPIC") || mode.equals("HIERARCHY")))
            throw bad("Sprint and epic exports are only available for Agile projects");

        List<Issue> allProject = issues.findByProjectIdOrderByIdAsc(projectId);
        Map<Long, Issue> byId = new LinkedHashMap<>();
        Map<String, Issue> byKey = new LinkedHashMap<>();
        for (Issue i : allProject) {
            byId.put(i.getId(), i);
            byKey.putIfAbsent(keyOf(i), i);
        }

        List<Issue> selected = new ArrayList<>();
        switch (mode) {
            case "ALL", "PROJECT", "FULL" -> {
                for (Issue i : allProject) if (issueService.canSee(me, i)) selected.add(i);
            }
            case "BUGS", "BUG" -> {
                for (Issue i : allProject)
                    if (i.getIssueType() == Lookups.TYPE_BUG && issueService.canSee(me, i)) selected.add(i);
            }
            case "FILTER", "SAVED_FILTER" -> {
                if (filterId == null) throw bad("filterId is required for scope FILTER");
                SavedFilter f = savedFilters.findById(filterId)
                        .orElseThrow(() -> notFound("Saved filter not found"));
                if (f.getOrganization() == null || p.getOrganization() == null
                        || !f.getOrganization().getId().equals(p.getOrganization().getId()))
                    throw notFound("Saved filter not found");
                boolean owner = f.getUser().getId().equals(me.getId());
                boolean shared = f.isPublic() && f.getProject() != null
                        && f.getProject().getId().equals(projectId)
                        && access.levelIn(me, p) >= Lookups.VIEWER;
                if (!owner && !shared && !access.isAdmin(me))
                    throw notFound("Saved filter not found");
                FilterCriteria criteria;
                try {
                    criteria = mapper.readValue(f.getFilterString(), FilterCriteria.class);
                } catch (Exception e) {
                    throw bad("Saved filter does not contain a compatible query");
                }
                FilterCriteria scoped = withProject(criteria, projectId);
                Specification<Issue> spec = filterService.specification(me, scoped);
                if (spec != null) {
                    spec = spec.and((root, q, cb) -> cb.equal(root.get("project").get("id"), projectId));
                    selected.addAll(issues.findAll(spec, Sort.by(Sort.Direction.ASC, "id")));
                }
            }
            case "SPRINT" -> {
                if (sprintId == null) throw bad("sprintId is required for scope SPRINT");
                Sprint sp = sprints.findById(sprintId).orElseThrow(() -> notFound("Sprint not found"));
                if (!sp.getProject().getId().equals(projectId)) throw bad("Sprint does not belong to this project");
                for (SprintIssue si : sprintIssues.findBySprintIdOrderByIdAsc(sprintId)) {
                    Issue i = si.getIssue();
                    if (i.getProject().getId().equals(projectId) && issueService.canSee(me, i)) selected.add(i);
                }
            }
            case "EPIC", "HIERARCHY" -> {
                if (epicId == null) throw bad("epicId is required for scope EPIC");
                Issue epic = byId.get(epicId);
                if (epic == null || !issueService.canSee(me, epic)) throw notFound("Epic not found");
                Map<Long, List<Issue>> children = new HashMap<>();
                for (Issue i : allProject) {
                    if (i.getParentIssue() != null)
                        children.computeIfAbsent(i.getParentIssue().getId(), k -> new ArrayList<>()).add(i);
                }
                Deque<Issue> todo = new ArrayDeque<>();
                Set<Long> seen = new LinkedHashSet<>();
                todo.add(epic);
                while (!todo.isEmpty()) {
                    Issue cur = todo.pop();
                    if (!seen.add(cur.getId())) continue;
                    if (issueService.canSee(me, cur)) selected.add(cur);
                    for (Issue ch : children.getOrDefault(cur.getId(), List.of())) todo.add(ch);
                    for (Issue i : allProject) {
                        if (cur.getId().equals(i.getEpicId()) && seen.add(i.getId())) todo.add(i);
                    }
                }
            }
            case "SELECTIVE", "SELECTED", "ISSUES" -> {
                if (issueIds == null || issueIds.isEmpty()) throw bad("issueIds is required for scope SELECTIVE");
                Set<Long> wanted = new LinkedHashSet<>(issueIds);
                if (includeChildren) {
                    boolean changed = true;
                    while (changed) {
                        changed = false;
                        for (Issue i : allProject) {
                            if (i.getParentIssue() != null && wanted.contains(i.getParentIssue().getId())
                                    && wanted.add(i.getId())) changed = true;
                            if (i.getEpicId() != null && wanted.contains(i.getEpicId()) && wanted.add(i.getId()))
                                changed = true;
                        }
                    }
                }
                for (Issue i : allProject) {
                    if (wanted.contains(i.getId()) && issueService.canSee(me, i)) selected.add(i);
                }
            }
            default -> throw bad("Unsupported export scope: " + scope);
        }
        if (!agile) selected.removeIf(i -> i.getIssueType() != Lookups.TYPE_BUG);
        selected.sort(Comparator.comparing(Issue::getId));
        Map<Long, Issue> selectedById = new LinkedHashMap<>();
        for (Issue i : selected) selectedById.put(i.getId(), i);
        Set<String> selectedKeys = selected.stream().map(ExcelImportExportService::keyOf)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        boolean audit = includeAudit == null
                ? !Boolean.FALSE.equals(projectConfig.section(projectId, ProjectConfigService.IMPORT_EXPORT)
                        .get("exportAuditColumns"))
                : includeAudit;

        List<String> issueSheetNames = agile ? ExcelWorkbookService.ISSUE_SHEETS
                : List.of(ExcelWorkbookService.BUGS);
        List<String> issueHeaders = agile ? ExcelWorkbookService.ISSUE_HEADERS
                : ExcelWorkbookService.BASIC_ISSUE_HEADERS;
        try (Workbook out = workbook.newWorkbook(true, p.getMethodology())) {
            workbook.writeProjectSheet(out, p.getName(), selected.size(), null);
            Map<String, Sheet> issueSheets = new LinkedHashMap<>();
            for (String name : issueSheetNames)
                issueSheets.put(name, workbook.createIssueSheet(out, name, issueHeaders));
            Sheet sprintSheet = agile ? workbook.createSprintSheet(out) : null;
            Sheet releaseSheet = workbook.createReleaseSheet(out);
            Sheet assignmentSheet = agile ? workbook.createAssignmentSheet(out) : null;
            Sheet customFieldSheet = workbook.createCustomFieldSheet(out);
            Sheet linkSheet = workbook.createLinkSheet(out);

            // issue rows
            for (Issue i : selected) {
                String sheetName = sheetForType(i.getIssueType());
                String epicKey = i.getEpicId() == null ? "" : keyOf(byId.get(i.getEpicId()) == null
                        ? i : byId.get(i.getEpicId()));
                if (i.getEpicId() != null && !byId.containsKey(i.getEpicId())) {
                    Issue e = issues.findById(i.getEpicId()).orElse(null);
                    epicKey = e == null ? "" : keyOf(e);
                }
                String parentKey = i.getParentIssue() == null ? "" : null;
                if (i.getParentIssue() != null) {
                    Issue par = byId.get(i.getParentIssue().getId());
                    parentKey = par != null ? keyOf(par) : keyOf(i.getParentIssue());
                }
                List<String> tagNames = i.getTags().stream().map(Tag::getName)
                        .sorted(String.CASE_INSENSITIVE_ORDER).toList();
                List<String> sprintNames = sprintIssues.findByIssueId(i.getId()).stream()
                        .map(si -> si.getSprint().getName()).distinct().toList();
                List<Object> row = new ArrayList<>(Arrays.asList(
                        keyOf(i), typeName(i.getIssueType()), i.getSummary(), i.getDescription(),
                        i.getStepsToReproduce(), i.getAdditionalInformation(),
                        labelOrEmpty(Lookups.STATUS, i.getStatus()), labelOrEmpty(Lookups.PRIORITY, i.getPriority()),
                        labelOrEmpty(Lookups.SEVERITY, i.getSeverity()),
                        labelOrEmpty(Lookups.RESOLUTION, i.getResolution()),
                        i.getCategory() == null ? "" : i.getCategory().getName(),
                        i.getHandler() == null ? "" : i.getHandler().getUsername(),
                        i.getReporter() == null ? "" : i.getReporter().getUsername(),
                        i.getStoryPoints() == null ? "" : String.valueOf(i.getStoryPoints()),
                        i.getAcceptanceCriteria() == null ? "" : i.getAcceptanceCriteria(),
                        i.getStartDate() == null ? "" : i.getStartDate().toString(),
                        i.getDueDate() == null ? "" : i.getDueDate().toString(),
                        epicKey, parentKey, i.getTargetVersion() == null ? "" : i.getTargetVersion(),
                        i.getFixedInVersion() == null ? "" : i.getFixedInVersion(),
                        String.join(", ", sprintNames), String.join(", ", tagNames),
                        labelOrEmpty(Lookups.VIEW_STATE, i.getViewState()), i.getPlatform() == null ? "" : i.getPlatform(),
                        i.getOs() == null ? "" : i.getOs(), i.getOsBuild() == null ? "" : i.getOsBuild(),
                        i.getBuild() == null ? "" : i.getBuild(),
                        labelOrEmpty(Lookups.REPRODUCIBILITY, i.getReproducibility()),
                        labelOrEmpty(Lookups.PROJECTION, i.getProjection()),
                        labelOrEmpty(Lookups.ETA, i.getEta()), i.isSticky() ? "true" : "false"));
                if (audit) {
                    row.add(instant(i.getLastStatusChange()));
                    row.add(instant(i.getAssignedDate()));
                    row.add(instant(i.getResolvedDate()));
                    row.add(instant(i.getClosedDate()));
                    row.add(instant(i.getReopenedDate()));
                    row.add(instant(i.getFixedDate()));
                    row.add(instant(i.getLastCommentDate()));
                } else {
                    for (int k = 0; k < 7; k++) row.add("");
                }
                Map<String, Object> rowByHeader = new HashMap<>();
                for (int column = 0; column < ExcelWorkbookService.ISSUE_HEADERS.size(); column++)
                    rowByHeader.put(ExcelWorkbookService.ISSUE_HEADERS.get(column), row.get(column));
                workbook.appendRow(issueSheets.get(sheetName), issueHeaders.stream()
                        .map(header -> rowByHeader.getOrDefault(header, "")).toList());
            }

            // sprints + memberships
            if (agile) {
                List<Sprint> projectSprints = sprints.findByProjectIdOrderByCreatedAtDescIdDesc(projectId);
                for (Sprint sp : projectSprints) {
                    List<SprintIssue> members = sprintIssues.findBySprintIdOrderByIdAsc(sp.getId());
                    boolean wrote = false;
                    for (SprintIssue si : members) {
                        Issue i = si.getIssue();
                        if (!i.getProject().getId().equals(projectId)) continue;
                        String k = keyOf(i);
                        if (!selectedKeys.contains(k)) continue;
                        workbook.appendRow(sprintSheet, List.of(sp.getName(), sp.getName(), sp.getStatus().name(),
                                sp.getStartDate() == null ? "" : sp.getStartDate().toString(),
                                sp.getEndDate() == null ? "" : sp.getEndDate().toString(),
                                sp.getGoal() == null ? "" : sp.getGoal(), k));
                        wrote = true;
                    }
                    if (!wrote && selectedKeys.isEmpty()) {
                        workbook.appendRow(sprintSheet, List.of(sp.getName(), sp.getName(), sp.getStatus().name(),
                                sp.getStartDate() == null ? "" : sp.getStartDate().toString(),
                                sp.getEndDate() == null ? "" : sp.getEndDate().toString(),
                                sp.getGoal() == null ? "" : sp.getGoal(), ""));
                    }
                }
            }

            // releases
            for (ProjectVersion v : versions.findByProjectIdOrderByDateOrderDesc(projectId)) {
                workbook.appendRow(releaseSheet, List.of(v.getVersion(), v.getDescription() == null ? "" : v.getDescription(),
                        v.isReleased() ? "true" : "false", v.isObsolete() ? "true" : "false", ""));
            }

            // users / assignments
            if (agile) {
                List<ProjectUser> members = projectUsers.findByProjectId(projectId);
                Set<Long> memberIds = new LinkedHashSet<>();
                for (ProjectUser pu : members) {
                    if (!memberIds.add(pu.getUser().getId())) continue;
                    User u = pu.getUser();
                    workbook.appendRow(assignmentSheet, List.of(u.getUsername(), u.getRealname() == null ? "" : u.getRealname(),
                            u.getEmail() == null ? "" : u.getEmail(), String.valueOf(pu.getAccessLevel()), "MEMBER", ""));
                }
                for (Issue i : selected) {
                    if (i.getHandler() == null) continue;
                    User u = i.getHandler();
                    workbook.appendRow(assignmentSheet, List.of(u.getUsername(), u.getRealname() == null ? "" : u.getRealname(),
                            u.getEmail() == null ? "" : u.getEmail(),
                            String.valueOf(access.levelIn(u, p)), "ASSIGNEE", keyOf(i)));
                }
            }

            // custom fields
            for (Issue i : selected) {
                for (CustomFieldValue v : fieldValues.findByIssueId(i.getId())) {
                    if (v.getValue() == null || v.getValue().isEmpty()) continue;
                    workbook.appendRow(customFieldSheet, List.of(keyOf(i), v.getField().getName(),
                            v.getValue(), customFieldTypeName(v.getField().getType())));
                }
            }

            // issue links (both endpoints in the exported set so the slice is self-contained)
            Set<Long> seenRelations = new HashSet<>();
            for (Issue i : selected) {
                for (IssueRelationship rel : relationships.findAllFor(i.getId())) {
                    if (!seenRelations.add(rel.getId())) continue;
                    Issue src = rel.getSource();
                    Issue dst = rel.getDestination();
                    if (!src.getProject().getId().equals(projectId) || !dst.getProject().getId().equals(projectId))
                        continue;
                    String sk = keyOf(src), dk = keyOf(dst);
                    if (!selectedKeys.contains(sk) || !selectedKeys.contains(dk)) continue;
                    workbook.appendRow(linkSheet, List.of(sk, dk,
                            Lookups.label(Lookups.RELATIONSHIP, rel.getRelationshipType())));
                }
            }
            return workbook.toBytes(out);
        } catch (Exception e) {
            if (e instanceof ResponseStatusException r) throw r;
            throw new IllegalStateException("Could not export Excel workbook: " + e.getMessage(), e);
        }
    }

    private static String instant(Instant i) { return i == null ? "" : i.toString(); }

    private static String sheetForType(int type) {
        return switch (type) {
            case Lookups.TYPE_EPIC -> ExcelWorkbookService.EPICS;
            case Lookups.TYPE_USER_STORY -> ExcelWorkbookService.STORIES;
            case Lookups.TYPE_TASK -> ExcelWorkbookService.TASKS;
            case Lookups.TYPE_SUBTASK -> ExcelWorkbookService.SUBTASKS;
            default -> ExcelWorkbookService.BUGS;
        };
    }

    private static String customFieldTypeName(int type) {
        return switch (type) {
            case CustomField.NUMERIC -> "Numeric";
            case CustomField.FLOAT -> "Float";
            case CustomField.ENUM -> "Enum";
            case CustomField.EMAIL -> "Email";
            case CustomField.CHECKBOX -> "Checkbox";
            case CustomField.LIST -> "List";
            case CustomField.MULTILIST -> "Multilist";
            case CustomField.DATE -> "Date";
            case CustomField.RADIO -> "Radio";
            case CustomField.TEXTAREA -> "Textarea";
            default -> "String";
        };
    }

    private static FilterCriteria withProject(FilterCriteria c, Long projectId) {
        if (c == null) return new FilterCriteria(projectId, null, null, null, null, null, null, null,
                false, null, null, null);
        return new FilterCriteria(projectId, c.status(), c.handlerId(), c.reporterId(), c.priority(), c.severity(),
                c.categoryId(), c.q(), c.hideClosed(), c.tag(), c.sortBy(), c.dir(), c.issueTypes(),
                c.statusCategories(), c.epicId(), c.parentIssueId(), c.sprintId(), c.release(), c.assigneeIds(),
                c.reporterIds(), c.priorities(), c.severities(), c.customFields(), c.createdFrom(), c.createdTo(),
                c.updatedFrom(), c.updatedTo(), c.resolvedFrom(), c.resolvedTo(), c.dueFrom(), c.dueTo(),
                c.lastStatusChangeFrom(), c.lastStatusChangeTo(), c.ageMinDays(), c.ageMaxDays(), c.ageReference(),
                c.storyPointsMin(), c.storyPointsMax(), c.labels(), c.conditions(), c.columns(), c.issueType(),
                c.advanced());
    }

    // ================================================================ preview / execute entry points

    @Transactional
    public ImportResultView preview(User me, Long projectId, byte[] bytes, String filename, String modeParam) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        long started = System.currentTimeMillis();
        Plan plan = buildPlan(me, p, bytes, modeParam);
        ImportReport report = buildReport(plan);
        ImportJob job = new ImportJob();
        job.setProject(p);
        job.setUser(me);
        job.setFilename(truncate(filename, 255));
        job.setMode(plan.mode);
        job.setStatus("VALIDATED");
        job.setTotalRows(report.totalRows());
        job.setNewCount(report.create());
        job.setUpdatedCount(report.update());
        job.setSkippedCount(report.skip());
        job.setFailedCount(report.reject());
        job.setFileChecksum(checksum(bytes));
        job.setCreatedAt(Instant.now());
        job.setFinishedAt(Instant.now());
        job.setReportJson(json(report));
        importJobs.save(job);
        return new ImportResultView(toJobView(job), report);
    }

    public ImportResultView execute(User me, Long projectId, byte[] bytes, String filename, String modeParam,
                                    Long jobId, String idempotencyKey) {
        Project p = access.projectOrThrow(projectId);
        int lvl = access.require(me, p, Lookups.MANAGER);
        if (bytes == null || bytes.length == 0) throw bad("The uploaded file is empty");
        String idem = idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim();
        if (idem != null && idem.length() > 128) throw bad("idempotencyKey is too long (max 128)");
        if (idem != null) {
            ImportJob previous = importJobs.findFirstByUserIdAndIdempotencyKeyOrderByIdDesc(me.getId(), idem)
                    .orElse(null);
            if (previous != null && !previous.getProject().getId().equals(projectId))
                throw conflict("idempotencyKey was already used for another project");
            if (previous != null && ("COMPLETED".equals(previous.getStatus()) || "PARTIAL".equals(previous.getStatus())))
                return new ImportResultView(toJobView(previous), readReport(previous));
        }
        ImportJob job;
        String executionMode = normalizeMode(modeParam);
        if (jobId != null) {
            job = importJobs.findByIdAndProjectId(jobId, projectId)
                    .orElseThrow(() -> notFound("Import job not found"));
            if (!job.getUser().getId().equals(me.getId()) && !access.isAdmin(me))
                throw notFound("Import job not found");
            if (!"VALIDATED".equals(job.getStatus()))
                throw conflict("Import job is not in VALIDATED state");
            String uploadedChecksum = checksum(bytes);
            if (!Objects.equals(job.getFileChecksum(), uploadedChecksum))
                throw conflict("Workbook differs from the validated preview; preview this file again");
            if (modeParam == null || modeParam.isBlank()) {
                executionMode = normalizeMode(job.getMode());
            } else if (!executionMode.equals(normalizeMode(job.getMode()))) {
                throw conflict("Import mode differs from the validated preview; preview this mode again");
            }
            job.setStatus("RUNNING");
            job.setStartedAt(Instant.now());
            job.setErrorMessage(null);
            if (filename != null && !filename.isBlank()) job.setFilename(truncate(filename, 255));
            if (idem != null) job.setIdempotencyKey(idem);
            importJobs.save(job);
        } else {
            job = new ImportJob();
            job.setProject(p);
            job.setUser(me);
            job.setFilename(truncate(filename, 255));
            job.setMode(executionMode);
            job.setStatus("RUNNING");
            job.setCreatedAt(Instant.now());
            job.setStartedAt(Instant.now());
            job.setFileChecksum(checksum(bytes));
            job.setIdempotencyKey(idem);
            importJobs.save(job);
        }

        try {
            String planMode = executionMode;
            Plan plan = readTx.execute(status -> buildPlan(me, p, bytes, planMode));
            if (plan == null) throw new IllegalStateException("Could not parse workbook");
            job.setMode(plan.mode);
            applyPlan(me, p, plan, lvl);
            ImportReport report = buildReport(plan);
            int errors = report.errors() == null ? 0 : report.errors().size();
            job.setTotalRows(report.totalRows());
            job.setNewCount(report.create());
            job.setUpdatedCount(report.update());
            job.setSkippedCount(report.skip());
            job.setFailedCount(report.reject());
            job.setStatus(errors == 0 ? "COMPLETED"
                    : (report.create() + report.update() == 0 && report.totalRows() > 0 ? "FAILED" : "PARTIAL"));
            job.setFinishedAt(Instant.now());
            job.setReportJson(json(report));
            importJobs.save(job);
            return new ImportResultView(toJobView(job), report);
        } catch (RuntimeException e) {
            job.setStatus("FAILED");
            job.setErrorMessage(e.getMessage());
            job.setFinishedAt(Instant.now());
            importJobs.save(job);
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public List<ImportJobView> jobs(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        int lvl = access.require(me, p, Lookups.DEVELOPER);
        return importJobs.findByProjectIdOrderByCreatedAtDescIdDesc(projectId).stream().limit(200)
                .filter(j -> lvl >= Lookups.MANAGER || access.isAdmin(me) || j.getUser().getId().equals(me.getId()))
                .map(this::toJobView).toList();
    }

    @Transactional(readOnly = true)
    public ImportJobView job(User me, Long projectId, Long jobId) {
        Project p = access.projectOrThrow(projectId);
        int lvl = access.require(me, p, Lookups.DEVELOPER);
        ImportJob j = importJobs.findByIdAndProjectId(jobId, projectId)
                .orElseThrow(() -> notFound("Import job not found"));
        if (lvl < Lookups.MANAGER && !access.isAdmin(me) && !j.getUser().getId().equals(me.getId()))
            throw notFound("Import job not found");
        return toJobView(j);
    }

    @Transactional(readOnly = true)
    public byte[] errorReport(User me, Long projectId, Long jobId) {
        ImportJobView view = job(me, projectId, jobId);
        ImportReport report = view.report();
        return workbook.errorReport(report == null ? List.of() : report.errors(),
                report == null ? List.of() : report.warnings());
    }

    // ================================================================ plan model

    private enum Kind { CREATE, UPDATE, REJECT, FAILED }

    private static class IssueRow {
        String sheet;
        int row;
        int type;
        String key = "";
        SheetRow cells;
        String action = "CREATE";
        String finalAction;
        boolean rejected;
        Long existingId;
        int existingIssueType;
        String existingExternalKey;
        Integer status, resolution, priority, severity, reproducibility, projection, eta, viewState;
        Integer storyPoints;
        Boolean sticky;
        LocalDate startDate, dueDate;
        Long categoryId;
        String categoryName;
        boolean pendingCategory;
        Long handlerId;
        boolean assigneeBlank;
        boolean assigneeUnknown;
        String assigneeRaw = "";
        String parentKey = "", epicKey = "";
        Long parentExistingId, epicExistingId;
        IssueRow parentDep, epicDep;
        String targetVersion = "", fixedInVersion = "";
        boolean pendingTargetVersion, pendingFixedVersion;
        List<String> tags = new ArrayList<>();
        List<String> sprintNames = new ArrayList<>();
        Map<Long, String> customFields = new LinkedHashMap<>();
        List<String> messages = new ArrayList<>();
        int order;
    }

    private static class PlannedSprint {
        String key;
        String name;
        String status; // nullable = preserve/default FUTURE
        LocalDate startDate, endDate;
        boolean hasStart, hasEnd;
        String goal;
        boolean hasGoal;
        Set<String> issueKeys = new LinkedHashSet<>();
        List<int[]> sourceRows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
    }

    private static class PlannedRelease {
        String version;
        String description;
        boolean hasDescription;
        Boolean released;
        Boolean obsolete;
        Set<String> issueKeys = new LinkedHashSet<>();
        List<int[]> sourceRows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
    }

    private static class Membership {
        String sprintName;
        String issueKey;
        String sheet;
        int row;
    }

    private static class LinkRow {
        String sheet;
        int row;
        String sourceKey, targetKey;
        int type;
        boolean rejected;
        String finalAction = "CREATE";
    }

    private static class Plan {
        Project project;
        String mode;
        String templateVersion = ExcelWorkbookService.TEMPLATE_VERSION;
        List<IssueRow> issueRows = new ArrayList<>();
        List<IssueRow> ordered = new ArrayList<>();
        List<ImportRowIssue> errors = new ArrayList<>();
        List<ImportRowIssue> warnings = new ArrayList<>();
        List<String> duplicateKeys = new ArrayList<>();
        List<String> missingParents = new ArrayList<>();
        List<String> assigneeMappings = new ArrayList<>();
        Map<String, Integer> byType = new LinkedHashMap<>();
        Map<String, Long> existingIdsByKey = new LinkedHashMap<>();
        Map<Long, String> existingKeysById = new LinkedHashMap<>();
        Map<String, Long> categoryIds = new LinkedHashMap<>();
        Set<String> pendingCategories = new LinkedHashSet<>();
        Map<String, Long> versionIds = new LinkedHashMap<>();
        Set<String> pendingVersions = new LinkedHashSet<>();
        List<PlannedSprint> plannedSprints = new ArrayList<>();
        List<PlannedRelease> plannedReleases = new ArrayList<>();
        List<Membership> memberships = new ArrayList<>();
        List<LinkRow> links = new ArrayList<>();
        Map<String, Long> sprintIdsByName = new LinkedHashMap<>();
        Map<String, String> sprintAliases = new LinkedHashMap<>();
        Map<String, CustomField> fieldByName = new LinkedHashMap<>();
        Set<Long> linkedFieldIds = new HashSet<>();
        Map<String, User> usersByUsername = new LinkedHashMap<>();
        Map<String, Long> releaseVersionIdByIssueKey = new LinkedHashMap<>();
        int maxRows = 5000;
        int skipped = 0;
    }

    private static String normalizeMode(String raw) {
        String m = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (m.isEmpty() || "CREATE_OR_UPDATE".equals(m) || "UPSERT".equals(m) || "CREATE_UPDATE".equals(m))
            return "CREATE_OR_UPDATE";
        if ("CREATE_NEW".equals(m) || "CREATE".equals(m) || "NEW".equals(m)) return "CREATE_NEW";
        if ("UPDATE_EXISTING".equals(m) || "UPDATE".equals(m) || "EXISTING".equals(m)) return "UPDATE_EXISTING";
        throw bad("mode must be CREATE_NEW, UPDATE_EXISTING or CREATE_OR_UPDATE");
    }

    private void error(Plan plan, IssueRow r, String sheet, int row, String field, String msg) {
        ImportRowIssue e = new ImportRowIssue(sheet, row, field, msg, "ERROR", r == null ? null : r.key);
        plan.errors.add(e);
        if (r != null) { r.rejected = true; r.messages.add(msg); }
    }

    private void warning(Plan plan, IssueRow r, String sheet, int row, String field, String msg) {
        plan.warnings.add(new ImportRowIssue(sheet, row, field, msg, "WARNING", r == null ? null : r.key));
        if (r != null) r.messages.add("Warning: " + msg);
    }

    // ================================================================ plan builder

    private Plan buildPlan(User me, Project p, byte[] bytes, String requestedMode) {
        Plan plan = new Plan();
        plan.project = p;
        plan.mode = normalizeMode(requestedMode);
        Map<String, Object> ieCfg = projectConfig.section(p.getId(), ProjectConfigService.IMPORT_EXPORT);
        Object maxRowsObj = ieCfg.get("maxImportRows");
        if (maxRowsObj instanceof Number n) plan.maxRows = Math.max(1, n.intValue());
        else if (maxRowsObj != null) {
            try { plan.maxRows = Integer.parseInt(String.valueOf(maxRowsObj)); } catch (Exception ignored) { }
        }

        Workbook wb = workbook.open(bytes);
        try {
            // --- project metadata sheet (optional)
            Sheet projectSheet = workbook.sheet(wb, ExcelWorkbookService.PROJECT);
            if (projectSheet != null) {
                Map<String, Integer> h = workbook.headerMap(projectSheet);
                Integer keyIdx = h.get("key"), valIdx = h.get("value");
                if (keyIdx != null && valIdx != null) {
                    for (int r = projectSheet.getFirstRowNum() + 1; r <= projectSheet.getLastRowNum(); r++) {
                        var row = projectSheet.getRow(r);
                        if (row == null) continue;
                        String k = workbook.cellText(wb, row.getCell(keyIdx), null, null);
                        String v = workbook.cellText(wb, row.getCell(valIdx), null, null);
                        if ("TemplateVersion".equalsIgnoreCase(k) && v != null && !v.isBlank()) {
                            plan.templateVersion = v.trim();
                            if (!ExcelWorkbookService.TEMPLATE_VERSION.equals(plan.templateVersion))
                                plan.warnings.add(new ImportRowIssue(ExcelWorkbookService.PROJECT, r + 1,
                                        "TemplateVersion", "Template version " + plan.templateVersion
                                        + " differs from supported version " + ExcelWorkbookService.TEMPLATE_VERSION
                                        + "; columns are matched by header name", "WARNING", null));
                        }
                    }
                }
            }

            // --- reference data
            Map<String, Long> existingIds = new LinkedHashMap<>();
            Map<Long, String> existingKeys = new LinkedHashMap<>();
            Map<Long, Integer> existingTypes = new LinkedHashMap<>();
            Map<String, String> existingExternalByProject = new LinkedHashMap<>();
            List<Issue> allProject = issues.findByProjectIdOrderByIdAsc(p.getId());
            for (Issue i : allProject) {
                String k = keyOf(i);
                existingIds.putIfAbsent(k, i.getId());
                existingKeys.put(i.getId(), k);
                existingTypes.put(i.getId(), i.getIssueType());
                if (i.getExternalKey() != null && !i.getExternalKey().isBlank())
                    existingExternalByProject.put(i.getExternalKey(), String.valueOf(i.getId()));
            }
            plan.existingIdsByKey = existingIds;
            plan.existingKeysById = existingKeys;

            Map<String, Category> categoriesByName = new LinkedHashMap<>();
            for (Project chain : projectChain(p)) {
                for (Category c : categories.findByProjectIdOrderByName(chain.getId()))
                    categoriesByName.putIfAbsent(c.getName().toLowerCase(Locale.ROOT), c);
            }
            Map<String, ProjectVersion> versionsByName = new LinkedHashMap<>();
            for (ProjectVersion v : versions.findByProjectIdOrderByDateOrderDesc(p.getId()))
                versionsByName.putIfAbsent(v.getVersion().toLowerCase(Locale.ROOT), v);
            Map<String, Sprint> sprintsByName = new LinkedHashMap<>();
            for (Sprint s : sprints.findByProjectIdOrderByCreatedAtDescIdDesc(p.getId()))
                sprintsByName.putIfAbsent(s.getName().toLowerCase(Locale.ROOT), s);

            Map<String, User> usersByName = new LinkedHashMap<>();
            for (User u : users.findAllByOrderByUsername())
                if (access.isActiveOrganizationMember(u, p.getOrganization().getId()))
                    usersByName.putIfAbsent(u.getUsername().toLowerCase(Locale.ROOT), u);
            plan.usersByUsername = usersByName;

            for (CustomField f : fields.findByOrganizationIdOrderByName(p.getOrganization().getId()))
                plan.fieldByName.put(f.getName().toLowerCase(Locale.ROOT), f);
            for (CustomFieldProject link : customFieldService.effectiveLinks(p))
                plan.linkedFieldIds.add(link.getField().getId());

            // --- read all issue rows
            int order = 0;
            for (String sheetName : ExcelWorkbookService.ISSUE_SHEETS) {
                Sheet sh = workbook.sheet(wb, sheetName);
                if (sh == null) continue;
                List<SheetRow> rows = workbook.readRows(wb, sh, ISSUE_HEADERS);
                int sheetType = ExcelWorkbookService.SHEET_ISSUE_TYPE.get(sheetName);
                for (SheetRow sr : rows) {
                    IssueRow r = new IssueRow();
                    r.sheet = sheetName; r.row = sr.rowNumber(); r.type = sheetType;
                    r.cells = sr; r.order = order++;
                    String key = firstNonBlank(sr.get("ExternalKey"), sr.get("Key"));
                    r.key = key == null ? "" : key.trim();
                    plan.issueRows.add(r);
                    if (p.getMethodology() == Lookups.METHOD_BASIC && sheetType != Lookups.TYPE_BUG)
                        error(plan, r, sheetName, sr.rowNumber(), "IssueType",
                                "Agile work items cannot be imported into a Basic project");
                }
            }
            if (plan.issueRows.size() > plan.maxRows)
                throw bad("Workbook contains " + plan.issueRows.size()
                        + " issue rows which exceeds the configured limit of " + plan.maxRows);

            // count by type
            for (String sheetName : ExcelWorkbookService.ISSUE_SHEETS) {
                int count = (int) plan.issueRows.stream().filter(r -> r.sheet.equals(sheetName)).count();
                if (count > 0) plan.byType.put(sheetName, count);
            }

            // duplicates
            Map<String, List<IssueRow>> byKey = new LinkedHashMap<>();
            for (IssueRow r : plan.issueRows) {
                if (r.key.isEmpty()) {
                    error(plan, r, r.sheet, r.row, "ExternalKey", "ExternalKey is required");
                } else {
                    byKey.computeIfAbsent(r.key, k -> new ArrayList<>()).add(r);
                }
            }
            Set<String> duplicateKeySet = new LinkedHashSet<>();
            for (Map.Entry<String, List<IssueRow>> e : byKey.entrySet()) {
                if (e.getValue().size() > 1) {
                    duplicateKeySet.add(e.getKey());
                    for (IssueRow r : e.getValue())
                        error(plan, r, r.sheet, r.row, "ExternalKey",
                                "Duplicate ExternalKey in workbook: " + e.getKey());
                }
            }
            plan.duplicateKeys.addAll(duplicateKeySet);

            // existing key resolution for all keys referenced in the workbook
            Set<String> referencedKeys = new LinkedHashSet<>();
            for (IssueRow r : plan.issueRows) {
                if (!r.key.isEmpty()) referencedKeys.add(r.key);
                String pk = r.cells.get("ParentKey"); if (!pk.isBlank()) referencedKeys.add(pk.trim());
                String ek = r.cells.get("EpicKey"); if (!ek.isBlank()) referencedKeys.add(ek.trim());
            }
            Set<Long> legacyIds = new LinkedHashSet<>();
            for (String k : referencedKeys) {
                Matcher m = LEGACY_KEY.matcher(k);
                if (m.matches()) legacyIds.add(Long.parseLong(m.group(1)));
            }
            Map<Long, Issue> legacyIssues = new HashMap<>();
            if (!legacyIds.isEmpty()) {
                for (Issue i : issues.findAllById(legacyIds)) {
                    if (i.getProject().getId().equals(p.getId())) legacyIssues.put(i.getId(), i);
                }
            }
            for (String k : referencedKeys) {
                Matcher m = LEGACY_KEY.matcher(k);
                if (m.matches()) {
                    Issue i = legacyIssues.get(Long.parseLong(m.group(1)));
                    if (i != null) {
                        existingIds.putIfAbsent(k, i.getId());
                        existingKeys.putIfAbsent(i.getId(), keyOf(i));
                        existingTypes.putIfAbsent(i.getId(), i.getIssueType());
                    }
                }
            }

            // --- custom fields sheet
            Map<String, List<CfRow>> cfByKey = new LinkedHashMap<>();
            Sheet cfSheet = workbook.sheet(wb, ExcelWorkbookService.CUSTOM_FIELDS);
            if (cfSheet != null) {
                for (SheetRow sr : workbook.readRows(wb, cfSheet, CF_HEADERS)) {
                    String key = sr.get("ExternalKey").trim();
                    if (key.isEmpty()) continue;
                    String fieldName = sr.get("FieldName").trim();
                    String value = sr.get("FieldValue");
                    if (fieldName.isEmpty()) continue;
                    cfByKey.computeIfAbsent(key, k -> new ArrayList<>())
                            .add(new CfRow(sr.rowNumber(), key, fieldName, value));
                }
            }
            Map<String, IssueRow> rowByKey = new LinkedHashMap<>();
            for (IssueRow r : plan.issueRows) if (!r.key.isEmpty()) rowByKey.putIfAbsent(r.key, r);

            // --- validate each issue row
            for (IssueRow r : plan.issueRows) {
                if (r.key.isEmpty() || r.rejected) continue;
                validateIssueRow(plan, r, p, categoriesByName, versionsByName, usersByName, legacyIssues, lvl(me, p));
                if (p.getMethodology() == Lookups.METHOD_BASIC) {
                    for (String field : List.of("StoryPoints", "AcceptanceCriteria", "StartDate", "DueDate",
                            "EpicKey", "ParentKey", "Sprint")) {
                        if (!r.cells.get(field).isBlank()) {
                            error(plan, r, r.sheet, r.row, field,
                                    "Agile planning fields cannot be imported into a Basic project");
                            break;
                        }
                    }
                }
                // custom fields for this row
                List<CfRow> cfs = cfByKey.get(r.key);
                if (cfs != null) {
                    for (CfRow cf : cfs) {
                        CustomField f = plan.fieldByName.get(cf.fieldName.toLowerCase(Locale.ROOT));
                        if (f == null) {
                            warning(plan, r, ExcelWorkbookService.CUSTOM_FIELDS, cf.row, "FieldName",
                                    "Unknown custom field: " + cf.fieldName + " (ignored)");
                            continue;
                        }
                        if (!plan.linkedFieldIds.contains(f.getId())) {
                            warning(plan, r, ExcelWorkbookService.CUSTOM_FIELDS, cf.row, "FieldName",
                                    "Custom field '" + f.getName() + "' is not linked to this project (ignored)");
                            continue;
                        }
                        try {
                            CustomFieldService.validate(f, cf.value);
                        } catch (ResponseStatusException e) {
                            plan.errors.add(new ImportRowIssue(ExcelWorkbookService.CUSTOM_FIELDS, cf.row,
                                    "FieldValue", e.getReason(), "ERROR", r.key));
                            error(plan, r, r.sheet, r.row, "CustomFields", e.getReason());
                            continue;
                        }
                        r.customFields.put(f.getId(), cf.value);
                    }
                }
            }
            for (Map.Entry<String, List<CfRow>> e : cfByKey.entrySet()) {
                if (!rowByKey.containsKey(e.getKey()) && !existingIds.containsKey(e.getKey())) {
                    for (CfRow cf : e.getValue())
                        plan.warnings.add(new ImportRowIssue(ExcelWorkbookService.CUSTOM_FIELDS, cf.row,
                                "ExternalKey", "No issue row exists for ExternalKey '" + e.getKey()
                                + "' (custom field row ignored)", "WARNING", e.getKey()));
                }
            }

            // --- sprints sheet
            readSprints(plan, wb, p, sprintsByName, existingIds, existingTypes);
            // --- releases sheet
            readReleases(plan, wb, p, versionsByName, existingIds);

            // resolve release sheet IssueKey -> targetVersion on matching issue row when blank
            for (PlannedRelease rel : plan.plannedReleases) {
                for (String issueKey : rel.issueKeys) {
                    IssueRow row = rowByKey.get(issueKey);
                    if (row != null && row.targetVersion.isBlank()) {
                        row.targetVersion = rel.version;
                    }
                }
            }

            // --- hierarchy validation + dependency resolution
            validateHierarchy(plan, rowByKey, existingIds, existingTypes);

            // --- order parent before child
            plan.ordered = topologicalOrder(plan);

            // --- links sheet
            readLinks(plan, wb, rowByKey, existingIds);

            // --- Sprints sheet memberships referencing issue keys (validated after rejection propagation)
            validateMemberships(plan, rowByKey, existingIds);

        } finally {
            try { wb.close(); } catch (Exception ignored) { }
        }
        // final actions + messages -> records are built in buildReport
        for (IssueRow r : plan.issueRows) r.finalAction = r.rejected ? "REJECT" : r.action;
        return plan;
    }

    private int lvl(User me, Project p) { return access.levelIn(me, p); }

    private List<Project> projectChain(Project p) {
        List<Project> out = new ArrayList<>();
        out.add(p);
        out.addAll(access.inheritedAncestors(p));
        return out;
    }

    private static class CfRow {
        int row; String key, fieldName, value;
        CfRow(int row, String key, String fieldName, String value) {
            this.row = row; this.key = key; this.fieldName = fieldName; this.value = value;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v.trim();
        return "";
    }

    private void validateIssueRow(Plan plan, IssueRow r, Project p, Map<String, Category> categoriesByName,
                                  Map<String, ProjectVersion> versionsByName, Map<String, User> usersByName,
                                  Map<Long, Issue> legacyIssues, int userLevel) {
        SheetRow sr = r.cells;
        // issue type
        String typeCell = sr.get("IssueType");
        if (!typeCell.isBlank()) {
            Integer t = parseType(typeCell);
            if (t == null) error(plan, r, r.sheet, r.row, "IssueType", "Unknown IssueType: " + typeCell);
            else if (t != r.type) error(plan, r, r.sheet, r.row, "IssueType",
                    "IssueType '" + typeCell + "' does not match sheet " + r.sheet);
        }
        if (sr.get("Summary").isBlank())
            error(plan, r, r.sheet, r.row, "Summary", "Summary is required");
        if (sr.get("Description").isBlank() && !isUpdateCandidate(plan, r))
            error(plan, r, r.sheet, r.row, "Description", "Description is required for new issues");

        r.status = parseLookup(plan, r, "Status", Lookups.STATUS, "Status");
        r.priority = parseLookup(plan, r, "Priority", Lookups.PRIORITY, "Priority");
        r.severity = parseLookup(plan, r, "Severity", Lookups.SEVERITY, "Severity");
        r.resolution = parseLookup(plan, r, "Resolution", Lookups.RESOLUTION, "Resolution");
        r.viewState = parseLookup(plan, r, "ViewState", Lookups.VIEW_STATE, "ViewState");
        r.reproducibility = parseLookup(plan, r, "Reproducibility", Lookups.REPRODUCIBILITY, "Reproducibility");
        r.projection = parseLookup(plan, r, "Projection", Lookups.PROJECTION, "Projection");
        r.eta = parseLookup(plan, r, "ETA", Lookups.ETA, "ETA");
        String sp = sr.get("StoryPoints");
        if (!sp.isBlank()) {
            try {
                int v = Integer.parseInt(stripDecimal(sp));
                if (v < 0 || v > 1000) throw new NumberFormatException();
                r.storyPoints = v;
            } catch (Exception e) {
                error(plan, r, r.sheet, r.row, "StoryPoints", "StoryPoints must be an integer between 0 and 1000");
            }
        }
        String sticky = sr.get("Sticky");
        if (!sticky.isBlank()) {
            Boolean b = parseBool(sticky);
            if (b == null) error(plan, r, r.sheet, r.row, "Sticky", "Sticky must be true or false");
            else r.sticky = b;
        }
        r.startDate = parseDate(plan, r, "StartDate");
        r.dueDate = parseDate(plan, r, "DueDate");
        if (r.startDate != null && r.dueDate != null && r.dueDate.isBefore(r.startDate))
            error(plan, r, r.sheet, r.row, "DueDate", "DueDate cannot be before StartDate");

        // category
        String cat = sr.get("Category").trim();
        if (!cat.isEmpty()) {
            Category c = categoriesByName.get(cat.toLowerCase(Locale.ROOT));
            if (c != null) r.categoryId = c.getId();
            else {
                r.categoryName = cat;
                r.pendingCategory = true;
                plan.pendingCategories.add(cat);
                warning(plan, r, r.sheet, r.row, "Category", "Category '" + cat + "' will be created");
            }
        }

        // assignee
        String assignee = sr.get("Assignee").trim();
        r.assigneeRaw = assignee;
        if (assignee.isEmpty()) {
            r.assigneeBlank = true;
        } else {
            User u = usersByName.get(assignee.toLowerCase(Locale.ROOT));
            if (u == null) {
                r.assigneeUnknown = true;
                String msg = r.sheet + " row " + r.row + ": assignee '" + assignee
                        + "' -> unassigned (user not found)";
                plan.assigneeMappings.add(msg);
                warning(plan, r, r.sheet, r.row, "Assignee", msg);
            } else if (!u.isEnabled() || access.levelIn(u, p) < Lookups.DEVELOPER) {
                r.assigneeUnknown = true;
                String msg = r.sheet + " row " + r.row + ": assignee '" + assignee
                        + "' -> unassigned (no developer access in project)";
                plan.assigneeMappings.add(msg);
                warning(plan, r, r.sheet, r.row, "Assignee", msg);
            } else {
                r.handlerId = u.getId();
            }
        }

        // versions
        String tv = sr.get("TargetVersion").trim();
        r.targetVersion = tv;
        if (!tv.isEmpty()) {
            ProjectVersion v = versionsByName.get(tv.toLowerCase(Locale.ROOT));
            if (v == null) {
                r.pendingTargetVersion = true;
                plan.pendingVersions.add(tv);
                warning(plan, r, r.sheet, r.row, "TargetVersion", "Release '" + tv + "' will be created");
            } else {
                plan.versionIds.putIfAbsent(tv.toLowerCase(Locale.ROOT), v.getId());
            }
        }
        String fv = sr.get("FixedInVersion").trim();
        r.fixedInVersion = fv;
        if (!fv.isEmpty()) {
            ProjectVersion v = versionsByName.get(fv.toLowerCase(Locale.ROOT));
            if (v == null) {
                r.pendingFixedVersion = true;
                plan.pendingVersions.add(fv);
                warning(plan, r, r.sheet, r.row, "FixedInVersion", "Release '" + fv + "' will be created");
            } else {
                plan.versionIds.putIfAbsent(fv.toLowerCase(Locale.ROOT), v.getId());
            }
        }

        // tags + sprint names
        r.tags = splitList(sr.get("Tags"));
        r.sprintNames = splitList(sr.get("Sprint")).stream().distinct().toList();

        // parent/epic keys
        r.parentKey = sr.get("ParentKey").trim();
        r.epicKey = sr.get("EpicKey").trim();

        // mode + existing issue resolution
        Issue existing = null;
        if (!r.key.isEmpty()) {
            Long id = plan.existingIdsByKey.get(r.key);
            if (id == null) {
                Matcher m = LEGACY_KEY.matcher(r.key);
                if (m.matches()) {
                    Issue legacy = legacyIssues.get(Long.parseLong(m.group(1)));
                    if (legacy != null) { existing = legacy; id = legacy.getId(); }
                }
            } else {
                existing = issues.findById(id).orElse(null);
                if (existing != null && !existing.getProject().getId().equals(p.getId())) existing = null;
            }
            if (existing != null) r.existingId = existing.getId();
        }
        if (r.existingId != null) {
            Issue existingIssue = issues.findById(r.existingId).orElse(null);
            if (existingIssue != null) {
                r.existingIssueType = existingIssue.getIssueType();
                r.existingExternalKey = existingIssue.getExternalKey();
            }
            r.action = "UPDATE";
            if ("CREATE_NEW".equals(plan.mode))
                error(plan, r, r.sheet, r.row, "ExternalKey",
                        "Issue with ExternalKey '" + r.key + "' already exists (CREATE_NEW mode)");
        } else {
            r.action = "CREATE";
            if ("UPDATE_EXISTING".equals(plan.mode))
                error(plan, r, r.sheet, r.row, "ExternalKey",
                        "No existing issue found for ExternalKey '" + r.key + "' (UPDATE_EXISTING mode)");
        }
    }

    private boolean isUpdateCandidate(Plan plan, IssueRow r) {
        if (r.key.isEmpty()) return false;
        if (plan.existingIdsByKey.containsKey(r.key)) return true;
        Matcher m = LEGACY_KEY.matcher(r.key);
        return m.matches() && plan.existingIdsByKey.containsKey(r.key);
    }

    private Integer parseLookup(Plan plan, IssueRow r, String header, Map<Integer, String> lookup, String field) {
        String raw = r.cells.get(header).trim();
        if (raw.isEmpty()) return null;
        String compact = stripDecimal(raw);
        try {
            int v = Integer.parseInt(compact);
            if (lookup.containsKey(v)) return v;
            error(plan, r, r.sheet, r.row, field, "Invalid " + field + " value: " + raw);
            return null;
        } catch (NumberFormatException ignored) { }
        String wanted = raw.toLowerCase(Locale.ROOT).replace('_', ' ').trim();
        for (Map.Entry<Integer, String> e : lookup.entrySet()) {
            String label = e.getValue().toLowerCase(Locale.ROOT);
            if (label.equals(wanted) || label.replace(" ", "").equals(wanted.replace(" ", ""))) return e.getKey();
        }
        error(plan, r, r.sheet, r.row, field, "Invalid " + field + " value: " + raw);
        return null;
    }

    private static Integer parseType(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT).replace("_", " ").replace("-", " ");
        if (s.equals("epic")) return Lookups.TYPE_EPIC;
        if (s.equals("story") || s.equals("user story") || s.equals("userstory")) return Lookups.TYPE_USER_STORY;
        if (s.equals("task")) return Lookups.TYPE_TASK;
        if (s.equals("bug")) return Lookups.TYPE_BUG;
        if (s.equals("subtask") || s.equals("sub task")) return Lookups.TYPE_SUBTASK;
        try { int v = Integer.parseInt(stripDecimal(s)); return Lookups.ISSUE_TYPE.containsKey(v) ? v : null; }
        catch (Exception e) { return null; }
    }

    private static String stripDecimal(String raw) {
        String s = raw.trim();
        if (s.endsWith(".0")) return s.substring(0, s.length() - 2);
        return s;
    }

    private LocalDate parseDate(Plan plan, IssueRow r, String header) {
        String raw = r.cells.get(header).trim();
        if (raw.isEmpty()) return null;
        String candidate = raw;
        if (candidate.length() > 10 && (candidate.charAt(10) == ' ' || candidate.charAt(10) == 'T'))
            candidate = candidate.substring(0, 10);
        try {
            return LocalDate.parse(candidate);
        } catch (Exception e) {
            error(plan, r, r.sheet, r.row, header, header + " must be a date (yyyy-MM-dd): " + raw);
            return null;
        }
    }

    private static Boolean parseBool(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (s.equals("true") || s.equals("yes") || s.equals("1") || s.equals("y")) return true;
        if (s.equals("false") || s.equals("no") || s.equals("0") || s.equals("n")) return false;
        return null;
    }

    private static List<String> splitList(String raw) {
        if (raw == null || raw.isBlank()) return new ArrayList<>();
        return Arrays.stream(raw.split("[,;\\n]")).map(String::trim).filter(s -> !s.isEmpty())
                .distinct().collect(Collectors.toCollection(ArrayList::new));
    }

    private static boolean allowedParentType(int child, int parent) {
        return switch (child) {
            case Lookups.TYPE_USER_STORY -> parent == Lookups.TYPE_EPIC;
            case Lookups.TYPE_TASK -> parent == Lookups.TYPE_EPIC || parent == Lookups.TYPE_USER_STORY;
            case Lookups.TYPE_BUG -> parent == Lookups.TYPE_EPIC || parent == Lookups.TYPE_USER_STORY
                    || parent == Lookups.TYPE_TASK;
            case Lookups.TYPE_SUBTASK -> parent == Lookups.TYPE_USER_STORY || parent == Lookups.TYPE_TASK
                    || parent == Lookups.TYPE_BUG;
            default -> false;
        };
    }

    private void readSprints(Plan plan, Workbook wb, Project p, Map<String, Sprint> sprintsByName,
                             Map<String, Long> existingIds, Map<Long, Integer> existingTypes) {
        Sheet sh = workbook.sheet(wb, ExcelWorkbookService.SPRINTS);
        if (sh == null) return;
        List<SheetRow> rows = workbook.readRows(wb, sh, SPRINT_HEADERS);
        if (p.getMethodology() == Lookups.METHOD_BASIC) {
            for (SheetRow row : rows)
                plan.errors.add(new ImportRowIssue(ExcelWorkbookService.SPRINTS, row.rowNumber(), "Sprint",
                        "Sprints cannot be imported into a Basic project", "ERROR", null));
            return;
        }
        Map<String, PlannedSprint> byKey = new LinkedHashMap<>();
        for (SheetRow sr : rows) {
            String sprintKey = firstNonBlank(sr.get("SprintKey"), sr.get("Name"));
            if (sprintKey.isEmpty()) {
                plan.errors.add(new ImportRowIssue(ExcelWorkbookService.SPRINTS, sr.rowNumber(), "SprintKey",
                        "SprintKey or Name is required", "ERROR", null));
                continue;
            }
            PlannedSprint ps = byKey.get(sprintKey);
            if (ps == null) {
                ps = new PlannedSprint();
                ps.key = sprintKey;
                ps.name = firstNonBlank(sr.get("Name"), sprintKey);
                byKey.put(sprintKey, ps);
            }
            ps.sourceRows.add(new int[]{sr.rowNumber()});
            String name = sr.get("Name").trim();
            if (!name.isEmpty()) ps.name = name;
            String status = sr.get("Status").trim().toUpperCase(Locale.ROOT);
            if (!status.isEmpty()) {
                if (!Set.of("FUTURE", "ACTIVE", "COMPLETED").contains(status))
                    ps.errors.add("Row " + sr.rowNumber() + ": invalid sprint status '" + status + "'");
                else ps.status = status;
            }
            String st = sr.get("StartDate").trim();
            if (!st.isEmpty()) {
                LocalDate d = parseDateCell(st);
                if (d == null) ps.errors.add("Row " + sr.rowNumber() + ": invalid StartDate '" + st + "'");
                else { ps.startDate = d; ps.hasStart = true; }
            }
            String en = sr.get("EndDate").trim();
            if (!en.isEmpty()) {
                LocalDate d = parseDateCell(en);
                if (d == null) ps.errors.add("Row " + sr.rowNumber() + ": invalid EndDate '" + en + "'");
                else { ps.endDate = d; ps.hasEnd = true; }
            }
            if (ps.startDate != null && ps.endDate != null && !ps.endDate.isAfter(ps.startDate))
                ps.errors.add("Row " + sr.rowNumber() + ": EndDate must be after StartDate");
            String goal = sr.get("Goal");
            if (!goal.isEmpty()) { ps.goal = goal; ps.hasGoal = true; }
            for (String issueKey : splitList(sr.get("IssueKey"))) ps.issueKeys.add(issueKey);
        }
        // validate active sprint uniqueness
        Set<String> plannedActive = new HashSet<>();
        for (PlannedSprint ps : byKey.values()) {
            Sprint existing = sprintsByName.get(ps.name.toLowerCase(Locale.ROOT));
            if (existing != null && ps.hasStart == false && ps.hasEnd == false) {
                // keep existing dates unless explicitly provided
            }
            String effectiveStatus = ps.status != null ? ps.status
                    : (existing != null ? existing.getStatus().name() : "FUTURE");
            if ("ACTIVE".equals(effectiveStatus)) {
                if (ps.hasStart && ps.hasEnd && ps.startDate != null && ps.endDate != null
                        && !ps.endDate.isAfter(ps.startDate))
                    ps.errors.add("Active sprint requires EndDate after StartDate");
                if (!plannedActive.add(ps.name.toLowerCase(Locale.ROOT)))
                    ps.errors.add("More than one ACTIVE sprint is defined in the workbook");
                for (Sprint other : sprintsByName.values()) {
                    if (other.getStatus() == SprintStatus.ACTIVE
                            && !other.getName().equalsIgnoreCase(ps.name))
                        ps.errors.add("Project already has an active sprint: " + other.getName());
                }
            }
            if (!ps.errors.isEmpty()) {
                for (String msg : ps.errors) for (int[] row : ps.sourceRows)
                    plan.errors.add(new ImportRowIssue(ExcelWorkbookService.SPRINTS, row[0], "Sprint",
                            msg, "ERROR", null));
            } else {
                plan.plannedSprints.add(ps);
                plan.sprintAliases.put(ps.key.toLowerCase(Locale.ROOT), ps.name);
                plan.sprintAliases.put(ps.name.toLowerCase(Locale.ROOT), ps.name);
                if (existing != null) plan.sprintIdsByName.put(ps.name.toLowerCase(Locale.ROOT), existing.getId());
            }
        }

        // resolve Sprint values on issue rows (create missing FUTURE sprints with a warning)
        for (IssueRow r : plan.issueRows) {
            List<String> resolved = new ArrayList<>();
            for (String rawSprint : r.sprintNames) {
                String alias = plan.sprintAliases.get(rawSprint.toLowerCase(Locale.ROOT));
                String name = alias != null ? alias : rawSprint;
                Sprint existing = sprintsByName.get(name.toLowerCase(Locale.ROOT));
                if (alias == null && existing == null) {
                    boolean planned = plan.plannedSprints.stream()
                            .anyMatch(ps -> ps.name.equalsIgnoreCase(name));
                    if (!planned) {
                        PlannedSprint ps = new PlannedSprint();
                        ps.key = name; ps.name = name;
                        plan.plannedSprints.add(ps);
                        plan.sprintAliases.put(name.toLowerCase(Locale.ROOT), name);
                        warning(plan, r, r.sheet, r.row, "Sprint", "Sprint '" + name + "' will be created");
                    }
                }
                if (!resolved.contains(name)) resolved.add(name);
            }
            r.sprintNames = resolved;
        }

        // Sprints sheet IssueKey memberships
        for (PlannedSprint ps : plan.plannedSprints) {
            for (String issueKey : ps.issueKeys) {
                if (!plan.existingIdsByKey.containsKey(issueKey) && !issueRowExists(plan, issueKey)) {
                    plan.errors.add(new ImportRowIssue(ExcelWorkbookService.SPRINTS,
                            ps.sourceRows.isEmpty() ? 1 : ps.sourceRows.get(0)[0], "IssueKey",
                            "Unknown issue ExternalKey in Sprints sheet: " + issueKey, "ERROR", issueKey));
                    continue;
                }
                Membership m = new Membership();
                m.sprintName = ps.name; m.issueKey = issueKey;
                m.sheet = ExcelWorkbookService.SPRINTS;
                m.row = ps.sourceRows.isEmpty() ? 1 : ps.sourceRows.get(0)[0];
                plan.memberships.add(m);
            }
        }
        // Issue-row Sprint column memberships
        for (IssueRow r : plan.issueRows) {
            if (r.rejected) continue;
            for (String sprintName : r.sprintNames) {
                Membership m = new Membership();
                m.sprintName = sprintName; m.issueKey = r.key;
                m.sheet = r.sheet; m.row = r.row;
                plan.memberships.add(m);
            }
        }
    }

    private boolean issueRowExists(Plan plan, String key) {
        return plan.issueRows.stream().anyMatch(r -> r.key.equals(key));
    }

    private static LocalDate parseDateCell(String raw) {
        String candidate = raw;
        if (candidate.length() > 10 && (candidate.charAt(10) == ' ' || candidate.charAt(10) == 'T'))
            candidate = candidate.substring(0, 10);
        try { return LocalDate.parse(candidate); } catch (Exception e) { return null; }
    }

    private void readReleases(Plan plan, Workbook wb, Project p, Map<String, ProjectVersion> versionsByName,
                              Map<String, Long> existingIds) {
        Sheet sh = workbook.sheet(wb, ExcelWorkbookService.RELEASES);
        if (sh == null) return;
        Map<String, PlannedRelease> byName = new LinkedHashMap<>();
        List<ImportRowIssue> releaseErrors = new ArrayList<>();
        for (SheetRow sr : workbook.readRows(wb, sh, RELEASE_HEADERS)) {
            String version = sr.get("Release").trim();
            if (version.isEmpty()) {
                releaseErrors.add(new ImportRowIssue(ExcelWorkbookService.RELEASES, sr.rowNumber(), "Release",
                        "Release name is required", "ERROR", null));
                continue;
            }
            PlannedRelease pr = byName.get(version.toLowerCase(Locale.ROOT));
            if (pr == null) {
                pr = new PlannedRelease();
                pr.version = version;
                byName.put(version.toLowerCase(Locale.ROOT), pr);
            }
            pr.sourceRows.add(new int[]{sr.rowNumber()});
            String desc = sr.get("Description");
            if (!desc.isEmpty()) { pr.description = desc; pr.hasDescription = true; }
            String rel = sr.get("Released").trim();
            if (!rel.isEmpty()) {
                Boolean b = parseBool(rel);
                if (b == null) pr.errors.add("Row " + sr.rowNumber() + ": Released must be true or false");
                else pr.released = b;
            }
            String obs = sr.get("Obsolete").trim();
            if (!obs.isEmpty()) {
                Boolean b = parseBool(obs);
                if (b == null) pr.errors.add("Row " + sr.rowNumber() + ": Obsolete must be true or false");
                else pr.obsolete = b;
            }
            for (String issueKey : splitList(sr.get("IssueKey"))) {
                if (!existingIds.containsKey(issueKey) && !issueRowExists(plan, issueKey))
                    pr.errors.add("Row " + sr.rowNumber() + ": unknown issue ExternalKey '" + issueKey + "'");
                else pr.issueKeys.add(issueKey);
            }
        }
        plan.errors.addAll(releaseErrors);
        for (PlannedRelease pr : byName.values()) {
            if (!pr.errors.isEmpty()) {
                for (String msg : pr.errors) for (int[] row : pr.sourceRows)
                    plan.errors.add(new ImportRowIssue(ExcelWorkbookService.RELEASES, row[0], "Release",
                            msg, "ERROR", null));
                continue;
            }
            plan.plannedReleases.add(pr);
            ProjectVersion existing = versionsByName.get(pr.version.toLowerCase(Locale.ROOT));
            if (existing != null) plan.versionIds.put(pr.version.toLowerCase(Locale.ROOT), existing.getId());
            else plan.pendingVersions.add(pr.version);
        }
    }

    private void validateHierarchy(Plan plan, Map<String, IssueRow> rowByKey, Map<String, Long> existingIds,
                                   Map<Long, Integer> existingTypes) {
        // first pass: resolve direct dependencies + missing parents/compatibility
        for (IssueRow r : plan.issueRows) {
            if (r.rejected) continue;
            if (!r.parentKey.isEmpty()) {
                if (r.parentKey.equals(r.key)) {
                    error(plan, r, r.sheet, r.row, "ParentKey", "Circular parent reference: issue cannot be its own parent");
                } else {
                    IssueRow dep = rowByKey.get(r.parentKey);
                    if (dep != null) {
                        if (plan.duplicateKeys.contains(r.parentKey)) {
                            addMissingParent(plan, r.parentKey);
                            error(plan, r, r.sheet, r.row, "ParentKey",
                                    "Parent ExternalKey is duplicated in workbook: " + r.parentKey);
                        } else if (dep.type == r.type && r.type == Lookups.TYPE_EPIC) {
                            error(plan, r, r.sheet, r.row, "ParentKey", "An epic cannot have a parent issue");
                        } else if (!allowedParentType(r.type, dep.type)) {
                            error(plan, r, r.sheet, r.row, "ParentKey",
                                    "A " + typeName(r.type) + " cannot be a child of a " + typeName(dep.type));
                        } else {
                            r.parentDep = dep;
                            if (dep.existingId != null) r.parentExistingId = dep.existingId;
                            else if (!dep.key.isEmpty() && existingIds.containsKey(dep.key)) r.parentExistingId = existingIds.get(dep.key);
                        }
                    } else if (existingIds.containsKey(r.parentKey)) {
                        r.parentExistingId = existingIds.get(r.parentKey);
                        // type check against existing parent when known
                        Integer parentType = existingTypes.get(r.parentExistingId);
                        if (parentType != null && parentType != Lookups.TYPE_EPIC && parentType != Lookups.TYPE_USER_STORY
                                && parentType != Lookups.TYPE_TASK && parentType != Lookups.TYPE_BUG
                                && parentType != Lookups.TYPE_SUBTASK) {
                            // unknown existing type, let the service validate
                        }
                    } else {
                        addMissingParent(plan, r.parentKey);
                        error(plan, r, r.sheet, r.row, "ParentKey",
                                "Missing parent ExternalKey: " + r.parentKey);
                    }
                }
            }
            if (!r.epicKey.isEmpty()) {
                if (r.epicKey.equals(r.key))
                    error(plan, r, r.sheet, r.row, "EpicKey", "An issue cannot be its own epic");
                else if (r.type == Lookups.TYPE_EPIC)
                    error(plan, r, r.sheet, r.row, "EpicKey", "An epic cannot belong to another epic");
                else {
                    IssueRow dep = rowByKey.get(r.epicKey);
                    if (dep != null) {
                        if (dep.type != Lookups.TYPE_EPIC)
                            error(plan, r, r.sheet, r.row, "EpicKey",
                                    "EpicKey must reference an Epic: " + r.epicKey);
                        else {
                            r.epicDep = dep;
                            if (dep.existingId != null) r.epicExistingId = dep.existingId;
                            else if (existingIds.containsKey(dep.key)) r.epicExistingId = existingIds.get(dep.key);
                        }
                    } else if (existingIds.containsKey(r.epicKey)) {
                        Long eid = existingIds.get(r.epicKey);
                        Integer et = existingTypes.get(eid);
                        if (et != null && et != Lookups.TYPE_EPIC)
                            error(plan, r, r.sheet, r.row, "EpicKey", "EpicKey must reference an Epic: " + r.epicKey);
                        else r.epicExistingId = eid;
                    } else {
                        addMissingParent(plan, r.epicKey);
                        error(plan, r, r.sheet, r.row, "EpicKey", "Missing epic ExternalKey: " + r.epicKey);
                    }
                }
            }
        }

        // epic must match parent's epic when both are supplied
        for (IssueRow r : plan.issueRows) {
            if (r.rejected || r.parentDep == null || r.epicKey.isEmpty()) continue;
            String expected = r.parentDep.type == Lookups.TYPE_EPIC ? r.parentDep.key : r.parentDep.epicKey;
            if (!expected.isEmpty() && !expected.equals(r.epicKey))
                error(plan, r, r.sheet, r.row, "EpicKey", "EpicKey does not match the parent issue's epic");
        }

        // cycle detection over parent dependencies
        Set<String> cycleKeys = new LinkedHashSet<>();
        for (IssueRow r : plan.issueRows) {
            if (r.rejected || r.parentDep == null) continue;
            Set<String> path = new LinkedHashSet<>();
            IssueRow cur = r;
            while (cur != null) {
                if (!path.add(cur.key)) {
                    boolean inCycle = false;
                    for (String k : path) {
                        if (k.equals(cur.key)) inCycle = true;
                        if (inCycle) cycleKeys.add(k);
                    }
                    break;
                }
                cur = cur.parentDep;
            }
            if (path.contains(r.key) && r.parentDep == r) cycleKeys.add(r.key);
        }
        // second simple self/2-node check (path logic above covers arbitrary depth)
        for (IssueRow r : plan.issueRows) {
            if (r.rejected) continue;
            if (cycleKeys.contains(r.key)) {
                error(plan, r, r.sheet, r.row, "ParentKey", "Circular parent reference");
            }
        }

        // propagate rejection from dependencies that are new issues
        boolean changed = true;
        int safe = 0;
        while (changed && safe++ < 100) {
            changed = false;
            for (IssueRow r : plan.issueRows) {
                if (r.rejected) continue;
                if (r.parentDep != null && r.parentDep.rejected && r.parentExistingId == null) {
                    error(plan, r, r.sheet, r.row, "ParentKey",
                            "Parent issue row was rejected: " + r.parentDep.key);
                    changed = true;
                }
                if (r.epicDep != null && r.epicDep.rejected && r.epicExistingId == null) {
                    error(plan, r, r.sheet, r.row, "EpicKey",
                            "Epic issue row was rejected: " + r.epicDep.key);
                    changed = true;
                }
            }
        }
    }

    private void addMissingParent(Plan plan, String key) {
        if (!plan.missingParents.contains(key)) plan.missingParents.add(key);
    }

    private List<IssueRow> topologicalOrder(Plan plan) {
        Map<String, IssueRow> active = new LinkedHashMap<>();
        for (IssueRow r : plan.issueRows) if (!r.rejected) active.put(r.key, r);
        Map<String, Integer> indegree = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        for (IssueRow r : active.values()) {
            indegree.put(r.key, 0);
            if (r.parentDep != null && !r.parentDep.rejected && r.parentExistingId == null
                    && active.containsKey(r.parentDep.key) && !r.parentDep.key.equals(r.key)) {
                indegree.merge(r.key, 1, Integer::sum);
                dependents.computeIfAbsent(r.parentDep.key, k -> new ArrayList<>()).add(r.key);
            }
            if (r.epicDep != null && !r.epicDep.rejected && r.epicExistingId == null
                    && active.containsKey(r.epicDep.key) && !r.epicDep.key.equals(r.key)) {
                indegree.merge(r.key, 1, Integer::sum);
                dependents.computeIfAbsent(r.epicDep.key, k -> new ArrayList<>()).add(r.key);
            }
        }
        PriorityQueue<IssueRow> ready = new PriorityQueue<>(Comparator.comparingInt(r -> r.order));
        for (IssueRow r : active.values()) if (indegree.getOrDefault(r.key, 0) == 0) ready.add(r);
        List<IssueRow> out = new ArrayList<>();
        Set<String> emitted = new HashSet<>();
        while (!ready.isEmpty()) {
            IssueRow r = ready.poll();
            if (!emitted.add(r.key)) continue;
            out.add(r);
            for (String depKey : dependents.getOrDefault(r.key, List.of())) {
                int next = indegree.merge(depKey, -1, Integer::sum);
                if (next == 0 && active.containsKey(depKey)) ready.add(active.get(depKey));
            }
        }
        // any remaining non-rejected rows are part of an unresolved cycle: reject safely
        for (IssueRow r : active.values()) {
            if (!emitted.contains(r.key)) {
                error(plan, r, r.sheet, r.row, "ParentKey", "Circular dependency prevents ordering");
                r.finalAction = "REJECT";
            }
        }
        // include rejected rows at the end only for records (not executed)
        for (IssueRow r : plan.issueRows) if (r.rejected) out.add(r);
        return out;
    }

    private int parseRelationType(String raw) {
        if (raw == null || raw.isBlank()) return 1;
        String s = raw.trim().toLowerCase(Locale.ROOT);
        try {
            int v = Integer.parseInt(stripDecimal(s));
            return Lookups.RELATIONSHIP.containsKey(v) ? v : -1;
        } catch (Exception ignored) { }
        for (Map.Entry<Integer, String> e : Lookups.RELATIONSHIP.entrySet()) {
            String label = e.getValue().toLowerCase(Locale.ROOT);
            if (label.equals(s) || label.replace(" ", "").equals(s.replace(" ", "").replace("_", "")))
                return e.getKey();
        }
        return switch (s) {
            case "related", "relates", "relates to" -> 1;
            case "duplicate", "duplicates", "duplicate_of" -> 0;
            case "blocks", "parent", "parent_of" -> 2;
            case "blocked", "child", "child_of", "depends" -> 3;
            default -> -1;
        };
    }

    private void readLinks(Plan plan, Workbook wb, Map<String, IssueRow> rowByKey, Map<String, Long> existingIds) {
        Sheet sh = workbook.sheet(wb, ExcelWorkbookService.ISSUE_LINKS);
        if (sh == null) return;
        for (SheetRow sr : workbook.readRows(wb, sh, LINK_HEADERS)) {
            LinkRow l = new LinkRow();
            l.sheet = ExcelWorkbookService.ISSUE_LINKS; l.row = sr.rowNumber();
            l.sourceKey = sr.get("SourceKey").trim();
            l.targetKey = sr.get("TargetKey").trim();
            String typeRaw = sr.get("RelationshipType");
            l.type = parseRelationType(typeRaw);
            if (l.sourceKey.isEmpty() || l.targetKey.isEmpty()) {
                l.rejected = true; l.finalAction = "REJECT";
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, "SourceKey/TargetKey",
                        "SourceKey and TargetKey are required", "ERROR", null));
                continue;
            }
            if (l.sourceKey.equals(l.targetKey)) {
                l.rejected = true; l.finalAction = "REJECT";
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, "TargetKey",
                        "An issue cannot be linked to itself", "ERROR", l.sourceKey));
                continue;
            }
            if (l.type < 0) {
                l.rejected = true; l.finalAction = "REJECT";
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, "RelationshipType",
                        "Unknown RelationshipType: " + typeRaw, "ERROR", l.sourceKey));
                continue;
            }
            boolean srcKnown = rowByKey.containsKey(l.sourceKey) || existingIds.containsKey(l.sourceKey);
            boolean dstKnown = rowByKey.containsKey(l.targetKey) || existingIds.containsKey(l.targetKey);
            if (!srcKnown || !dstKnown) {
                l.rejected = true; l.finalAction = "REJECT";
                String missing = !srcKnown ? l.sourceKey : l.targetKey;
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, !srcKnown ? "SourceKey" : "TargetKey",
                        "Issue link references an unknown ExternalKey: " + missing, "ERROR", l.sourceKey));
                continue;
            }
            plan.links.add(l);
        }
    }

    private void validateMemberships(Plan plan, Map<String, IssueRow> rowByKey, Map<String, Long> existingIds) {
        // drop memberships whose issue row was rejected and the issue does not already exist
        List<Membership> kept = new ArrayList<>();
        for (Membership m : plan.memberships) {
            IssueRow row = rowByKey.get(m.issueKey);
            if (row != null && row.rejected && !existingIds.containsKey(m.issueKey)) {
                plan.warnings.add(new ImportRowIssue(m.sheet, m.row, "IssueKey",
                        "Sprint membership skipped because issue row " + m.issueKey + " was rejected",
                        "WARNING", m.issueKey));
                continue;
            }
            kept.add(m);
        }
        plan.memberships = kept;
    }

    // ================================================================ report

    private ImportReport buildReport(Plan plan) {
        int create = 0, update = 0, reject = 0;
        List<ImportRecordView> records = new ArrayList<>();
        for (IssueRow r : plan.issueRows) {
            String action = r.finalAction == null ? (r.rejected ? "REJECT" : r.action) : r.finalAction;
            if ("CREATE".equals(action)) create++;
            else if ("UPDATE".equals(action)) update++;
            else if ("REJECT".equals(action) || "FAILED".equals(action)) reject++;
            records.add(new ImportRecordView(r.sheet, r.row, r.key, action, r.cells.get("Summary"),
                    r.cells.get("ParentKey"), typeName(r.type), List.copyOf(r.messages)));
        }
        int total = plan.issueRows.size();
        int valid = create + update;
        return new ImportReport(total, valid, create, update, plan.skipped, reject, new LinkedHashMap<>(plan.byType),
                List.copyOf(plan.errors), List.copyOf(plan.warnings), records,
                List.copyOf(plan.duplicateKeys), List.copyOf(plan.missingParents),
                List.copyOf(plan.assigneeMappings), plan.templateVersion);
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("Could not serialize import report", e); }
    }

    private ImportReport readReport(ImportJob job) {
        if (job.getReportJson() == null || job.getReportJson().isBlank()) return null;
        try { return mapper.readValue(job.getReportJson(), ImportReport.class); }
        catch (Exception e) { return null; }
    }

    private ImportJobView toJobView(ImportJob j) {
        return new ImportJobView(j.getId(), j.getProject().getId(), j.getFilename(), j.getMode(), j.getStatus(),
                j.getTotalRows(), j.getNewCount(), j.getUpdatedCount(), j.getSkippedCount(), j.getFailedCount(),
                j.getCreatedAt(), j.getStartedAt(), j.getFinishedAt(), j.getErrorMessage(), readReport(j));
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String checksum(byte[] bytes) {
        try {
            byte[] dig = MessageDigest.getInstance("SHA-256").digest(bytes == null ? new byte[0] : bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : dig) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // ================================================================ apply plan

    private void applyPlan(User me, Project p, Plan plan, int lvl) {
        // 1. pending categories
        Map<String, Long> catIds = new LinkedHashMap<>(plan.categoryIds);
        for (String name : plan.pendingCategories) {
            writeTx.executeWithoutResult(status -> {
                Category existing = null;
                for (Category c : categories.findByProjectIdOrderByName(p.getId()))
                    if (c.getName().equalsIgnoreCase(name)) { existing = c; break; }
                if (existing == null) {
                    Category c = new Category();
                    c.setProject(p);
                    c.setName(name);
                    c = categories.save(c);
                    catIds.put(name.toLowerCase(Locale.ROOT), c.getId());
                } else {
                    catIds.put(name.toLowerCase(Locale.ROOT), existing.getId());
                }
            });
        }
        for (IssueRow r : plan.issueRows) {
            if (r.pendingCategory && r.categoryName != null)
                r.categoryId = catIds.get(r.categoryName.toLowerCase(Locale.ROOT));
        }

        // 2. pending versions + release sheet definitions
        Map<String, Long> versionIds = new LinkedHashMap<>(plan.versionIds);
        for (String name : plan.pendingVersions) {
            writeTx.executeWithoutResult(status -> {
                ProjectVersion v = versions.findByProjectIdOrderByDateOrderDesc(p.getId()).stream()
                        .filter(x -> x.getVersion().equalsIgnoreCase(name)).findFirst().orElse(null);
                if (v == null) {
                    v = new ProjectVersion();
                    v.setProject(p);
                    v.setVersion(name);
                    v.setDescription("");
                    v.setDateOrder(Instant.now());
                    v = versions.save(v);
                }
                versionIds.put(name.toLowerCase(Locale.ROOT), v.getId());
            });
        }
        for (PlannedRelease pr : plan.plannedReleases) {
            try {
                writeTx.executeWithoutResult(status -> {
                    ProjectVersion v = versions.findByProjectIdOrderByDateOrderDesc(p.getId()).stream()
                            .filter(x -> x.getVersion().equalsIgnoreCase(pr.version)).findFirst().orElse(null);
                    if (v == null) {
                        v = new ProjectVersion();
                        v.setProject(p);
                        v.setVersion(pr.version);
                        v.setDescription(pr.hasDescription ? pr.description : "");
                        v.setReleased(Boolean.TRUE.equals(pr.released));
                        v.setObsolete(Boolean.TRUE.equals(pr.obsolete));
                        v.setDateOrder(Instant.now());
                    } else {
                        if (pr.hasDescription) v.setDescription(pr.description);
                        if (pr.released != null) v.setReleased(pr.released);
                        if (pr.obsolete != null) v.setObsolete(pr.obsolete);
                    }
                    v = versions.save(v);
                    versionIds.put(pr.version.toLowerCase(Locale.ROOT), v.getId());
                });
            } catch (RuntimeException e) {
                for (int[] row : pr.sourceRows)
                    plan.errors.add(new ImportRowIssue(ExcelWorkbookService.RELEASES, row[0], "Release",
                            failureMessage(e), "ERROR", null));
            }
        }

        // 3. sprint definitions
        Map<String, Long> sprintIds = new LinkedHashMap<>();
        for (PlannedSprint ps : plan.plannedSprints) {
            try {
                writeTx.executeWithoutResult(status -> {
                    Sprint s = sprints.findFirstByProjectIdAndNameIgnoreCaseOrderByIdAsc(p.getId(), ps.name)
                            .orElse(null);
                    Instant now = Instant.now();
                    if (s == null) {
                        s = new Sprint();
                        s.setProject(p);
                        s.setName(ps.name);
                        s.setCreatedBy(me);
                        s.setCreatedAt(now);
                        s.setStartedAt(null);
                        s.setCompletedAt(null);
                    } else if (s.getStatus() == SprintStatus.COMPLETED && ps.status != null
                            && !"COMPLETED".equals(ps.status)) {
                        throw bad("Completed sprint cannot be modified: " + ps.name);
                    }
                    if (ps.hasGoal) s.setGoal(ps.goal);
                    if (ps.hasStart) s.setStartDate(ps.startDate);
                    if (ps.hasEnd) s.setEndDate(ps.endDate);
                    if (ps.status != null) {
                        SprintStatus target = SprintStatus.valueOf(ps.status);
                        if (target == SprintStatus.ACTIVE && s.getStatus() != SprintStatus.ACTIVE) {
                            if (sprints.existsByProjectIdAndStatus(p.getId(), SprintStatus.ACTIVE)) {
                                // allow if existing active is this same sprint only
                                Sprint active = sprints.findFirstByProjectIdAndStatus(p.getId(), SprintStatus.ACTIVE)
                                        .orElse(null);
                                if (active == null || !active.getId().equals(s.getId()))
                                    throw bad("Project already has an active sprint: "
                                            + (active == null ? "" : active.getName()));
                            }
                            if (s.getStartDate() == null || s.getEndDate() == null)
                                throw bad("Active sprint requires StartDate and EndDate");
                            s.setStartedAt(now);
                        }
                        if (target == SprintStatus.COMPLETED && s.getStatus() != SprintStatus.COMPLETED)
                            s.setCompletedAt(now);
                        s.setStatus(target);
                    }
                    s.setUpdatedAt(now);
                    s = sprints.save(s);
                    sprintIds.put(ps.name.toLowerCase(Locale.ROOT), s.getId());
                });
            } catch (RuntimeException e) {
                for (int[] row : ps.sourceRows)
                    plan.errors.add(new ImportRowIssue(ExcelWorkbookService.SPRINTS, row[0], "Sprint",
                            failureMessage(e), "ERROR", null));
            }
        }
        // existing sprint ids
        for (Sprint s : sprints.findByProjectIdOrderByCreatedAtDescIdDesc(p.getId()))
            sprintIds.putIfAbsent(s.getName().toLowerCase(Locale.ROOT), s.getId());

        // 4. issue rows in parent-before-child order
        Map<String, Long> createdIds = new LinkedHashMap<>(plan.existingIdsByKey);
        for (IssueRow r : plan.ordered) {
            if (r.rejected) continue;
            try {
                Long id = writeTx.execute(status -> {
                    Long issueId = applyIssueRow(me, p, plan, r, createdIds);
                    if (issueId != null) createdIds.put(r.key, issueId);
                    return issueId;
                });
                if (id != null) createdIds.put(r.key, id);
            } catch (RuntimeException e) {
                r.finalAction = "FAILED";
                String msg = failureMessage(e);
                plan.errors.add(new ImportRowIssue(r.sheet, r.row, "row", msg, "ERROR", r.key));
                r.messages.add(msg);
            }
        }

        // 5. sprint memberships
        for (Membership m : plan.memberships) {
            Long issueId = createdIds.get(m.issueKey);
            Long sprintId = sprintIds.get(m.sprintName.toLowerCase(Locale.ROOT));
            if (issueId == null || sprintId == null) {
                plan.warnings.add(new ImportRowIssue(m.sheet, m.row, "Sprint",
                        "Sprint membership skipped: " + (issueId == null ? "issue not available: " + m.issueKey
                                : "sprint not available: " + m.sprintName), "WARNING", m.issueKey));
                continue;
            }
            try {
                writeTx.executeWithoutResult(status -> {
                    if (sprintIssues.existsBySprintIdAndIssueId(sprintId, issueId)) return;
                    Sprint s = sprints.findById(sprintId).orElse(null);
                    Issue i = issues.findById(issueId).orElse(null);
                    if (s == null || i == null) return;
                    SprintIssue si = new SprintIssue();
                    si.setSprint(s); si.setIssue(i); si.setAddedBy(me); si.setAddedAt(Instant.now());
                    sprintIssues.save(si);
                    issueAudit.applySprintAdded(i, Instant.now());
                    issues.save(i);
                });
            } catch (RuntimeException e) {
                plan.warnings.add(new ImportRowIssue(m.sheet, m.row, "Sprint",
                        "Sprint membership skipped: " + failureMessage(e), "WARNING", m.issueKey));
            }
        }

        // 6. issue links
        for (LinkRow l : plan.links) {
            Long srcId = createdIds.get(l.sourceKey);
            Long dstId = createdIds.get(l.targetKey);
            if (srcId == null || dstId == null) {
                l.finalAction = "REJECT";
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, "IssueLink",
                        "Issue link skipped because an endpoint was not imported", "ERROR", l.sourceKey));
                continue;
            }
            try {
                writeTx.executeWithoutResult(status -> {
                    if (relationships.existsBetween(srcId, dstId)) {
                        plan.warnings.add(new ImportRowIssue(l.sheet, l.row, "IssueLink",
                                "Relationship already exists between " + l.sourceKey + " and " + l.targetKey
                                        + " (skipped)", "WARNING", l.sourceKey));
                        return;
                    }
                    Issue src = issues.findById(srcId).orElseThrow(() -> bad("Source issue not found"));
                    Issue dst = issues.findById(dstId).orElseThrow(() -> bad("Target issue not found"));
                    IssueRelationship rel = new IssueRelationship();
                    rel.setSource(src); rel.setDestination(dst); rel.setRelationshipType(l.type);
                    relationships.save(rel);
                });
            } catch (RuntimeException e) {
                l.finalAction = "REJECT";
                plan.errors.add(new ImportRowIssue(l.sheet, l.row, "IssueLink",
                        failureMessage(e), "ERROR", l.sourceKey));
            }
        }
    }

    private Long applyIssueRow(User me, Project p, Plan plan, IssueRow r, Map<String, Long> ids) {
        Long parentId = null;
        if (!r.parentKey.isEmpty()) {
            parentId = r.parentExistingId != null ? r.parentExistingId : ids.get(r.parentKey);
            if (parentId == null) throw bad("Parent issue not found for parent key: " + r.parentKey);
        }
        Long epicId = null;
        if (!r.epicKey.isEmpty()) {
            epicId = r.epicExistingId != null ? r.epicExistingId : ids.get(r.epicKey);
            if (epicId == null) throw bad("Epic issue not found for epic key: " + r.epicKey);
        }
        // For a blank EpicKey column, clear the epic on update (0 = clear) and let the service derive from parent.
        Long formEpicId = !r.epicKey.isEmpty() ? epicId
                : (r.cells.has("EpicKey") && r.action.equals("UPDATE") ? 0L : null);
        Long formParentId = !r.parentKey.isEmpty() ? parentId
                : (r.cells.has("ParentKey") && r.action.equals("UPDATE") ? 0L : null);

        Map<Long, String> cf = new LinkedHashMap<>(r.customFields);

        if ("CREATE".equals(r.action)) {
            List<String> tags = r.cells.has("Tags") ? r.tags : null;
            IssueForm form = new IssueForm(p.getId(), r.categoryId, r.cells.get("Summary"),
                    r.cells.get("Description"), r.cells.has("StepsToReproduce") ? r.cells.get("StepsToReproduce") : null,
                    r.cells.has("AdditionalInformation") ? r.cells.get("AdditionalInformation") : null,
                    r.priority, r.severity, r.reproducibility, null, null, r.projection, r.eta,
                    r.handlerId, false, null, r.cells.has("OS") ? r.cells.get("OS") : null,
                    r.cells.has("OSBuild") ? r.cells.get("OSBuild") : null,
                    r.cells.has("Platform") ? r.cells.get("Platform") : null,
                    null, null, r.targetVersion.isEmpty() ? null : r.targetVersion,
                    r.cells.has("Build") ? r.cells.get("Build") : null, r.viewState, r.sticky,
                    tags, cf, r.type, formParentId, formEpicId, r.storyPoints,
                    r.cells.has("AcceptanceCriteria") ? r.cells.get("AcceptanceCriteria") : null,
                    r.startDate, r.dueDate);
            Issue created = issueService.create(me, form);
            if (created == null || created.getId() == null) throw bad("Issue could not be created");
            Long id = created.getId();
            Issue managed = issues.findById(id).orElseThrow(() -> bad("Created issue not found"));
            if (r.existingExternalKey == null || r.existingExternalKey.isBlank()) {
                if (managed.getExternalKey() == null || managed.getExternalKey().isBlank())
                    managed.setExternalKey(r.key);
            }
            if (!r.fixedInVersion.isEmpty()) managed.setFixedInVersion(r.fixedInVersion);
            issues.save(managed);

            if (r.status != null || r.resolution != null) {
                int targetStatus = r.status != null ? r.status : managed.getStatus();
                if (targetStatus != managed.getStatus()
                        || (r.resolution != null && r.resolution != managed.getResolution())) {
                    issueService.changeStatus(me, id, new StatusChange(targetStatus, r.resolution, null, null, null));
                }
            }
            return id;
        } else {
            Long id = r.existingId != null ? r.existingId : ids.get(r.key);
            if (id == null) throw bad("Existing issue not found for ExternalKey: " + r.key);
            Issue existing = issues.findById(id).orElseThrow(() -> bad("Issue not found"));
            if (!existing.getProject().getId().equals(p.getId()))
                throw bad("Existing issue belongs to another project");

            List<String> tags = r.cells.has("Tags") ? r.tags : null;
            boolean clearHandler = r.cells.has("Assignee") && r.assigneeBlank;
            Long handlerId = r.assigneeUnknown ? null : r.handlerId;
            String targetVersion = r.cells.has("TargetVersion") ? r.targetVersion : null;
            String fixedInVersion = r.cells.has("FixedInVersion") ? r.fixedInVersion : null;
            Integer issueType = r.existingIssueType != r.type ? r.type : null;
            IssueForm form = new IssueForm(null, r.categoryId, r.cells.get("Summary"),
                    r.cells.get("Description").isBlank() ? null : r.cells.get("Description"),
                    r.cells.has("StepsToReproduce") ? r.cells.get("StepsToReproduce") : null,
                    r.cells.has("AdditionalInformation") ? r.cells.get("AdditionalInformation") : null,
                    r.priority, r.severity, r.reproducibility, r.status, r.resolution, r.projection, r.eta,
                    handlerId, clearHandler, null,
                    r.cells.has("OS") ? r.cells.get("OS") : null,
                    r.cells.has("OSBuild") ? r.cells.get("OSBuild") : null,
                    r.cells.has("Platform") ? r.cells.get("Platform") : null,
                    null, null, targetVersion, r.cells.has("Build") ? r.cells.get("Build") : null,
                    r.viewState, r.sticky, tags, cf, issueType, formParentId, formEpicId, r.storyPoints,
                    r.cells.has("AcceptanceCriteria") ? r.cells.get("AcceptanceCriteria") : null,
                    r.startDate, r.dueDate);
            Issue updated = issueService.update(me, id, form);
            Issue managed = updated != null ? updated : issues.findById(id).orElseThrow();
            if ((managed.getExternalKey() == null || managed.getExternalKey().isBlank())
                    && !r.key.isBlank()) {
                managed.setExternalKey(r.key);
                issues.save(managed);
            }
            return id;
        }
    }

    private static String failureMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && !(t instanceof ResponseStatusException)) t = t.getCause();
        if (t instanceof ResponseStatusException rse && rse.getReason() != null) return rse.getReason();
        String msg = t.getMessage();
        return msg == null || msg.isBlank() ? t.getClass().getSimpleName() : msg;
    }
}
