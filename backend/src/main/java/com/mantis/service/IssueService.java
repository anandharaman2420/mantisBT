package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.*;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Port of Mantis bug_api.php (+ the permission rules of access_api / config thresholds). */
@Service
@Transactional
public class IssueService {
    private static final Set<String> LONG_TEXT = Set.of("description", "steps_to_reproduce", "additional_information",
            "acceptance_criteria");

    private final IssueRepository issues;
    private final CategoryRepository categories;
    private final UserRepository users;
    private final TagRepository tags;
    private final NoteRepository notes;
    private final AttachmentRepository attachments;
    private final HistoryRepository historyRepo;
    private final MonitorRepository monitors;
    private final RelationshipRepository relationships;
    private final AccessService access;
    private final HistoryService history;
    private final NotificationService notifier;
    private final boolean trackTime;
    private final CustomFieldService customFields;
    private final CustomFieldValueRepository fieldValues;
    private final SprintIssueRepository sprintIssues;
    private final AgileEventService agileEvents;
    private final IssueAuditService audit;

    public IssueService(IssueRepository issues, CategoryRepository categories, UserRepository users, TagRepository tags,
                        NoteRepository notes, AttachmentRepository attachments, HistoryRepository historyRepo,
                        MonitorRepository monitors, RelationshipRepository relationships, AccessService access,
                        HistoryService history, NotificationService notifier,
                        CustomFieldService customFields, CustomFieldValueRepository fieldValues,
                        SprintIssueRepository sprintIssues, AgileEventService agileEvents,
                        IssueAuditService audit,
                        @org.springframework.beans.factory.annotation.Value("${app.time-tracking.enabled}") boolean trackTime) {
        this.issues = issues; this.categories = categories; this.users = users; this.tags = tags;
        this.notes = notes; this.attachments = attachments; this.historyRepo = historyRepo; this.monitors = monitors;
        this.relationships = relationships; this.access = access; this.history = history; this.notifier = notifier;
        this.customFields = customFields; this.fieldValues = fieldValues; this.sprintIssues = sprintIssues;
        this.agileEvents = agileEvents;
        this.audit = audit;
        this.trackTime = trackTime;
    }

    // ------------------------------------------------------------------ errors
    static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    static ResponseStatusException denied() { return new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied"); }
    static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND, "Issue not found"); }

    // ------------------------------------------------------------------ visibility
    public boolean canSee(User me, Issue i) { return access.canSee(me, i); }

    /** 404 (not 403) for invisible issues so that ids cannot be probed. */
    public Issue getVisible(User me, Long id) {
        Issue i = issues.findById(id).orElseThrow(IssueService::notFound);
        if (!canSee(me, i)) throw notFound();
        return i;
    }

    /** Visibility check + DTO mapping in one transaction (used by the REST/SOAP compatibility layer). */
    @Transactional(readOnly = true)
    public IssueView viewById(User me, Long id) {
        return view(me, getVisible(me, id));
    }

    /** Search that maps to DTOs inside the transaction (used by the REST compatibility layer). */
    @Transactional(readOnly = true)
    public Page<IssueView> searchViews(User me, Filter f, Pageable pg) {
        return search(me, f, pg).map(i -> view(me, i));
    }

    // ------------------------------------------------------------------ search (view_all_bug_page / filter_api)
    public record AdvancedCondition(String field, String operator, String value, String join) {}

    public record Filter(Long projectId, List<Integer> status, Long handlerId, Long reporterId, Integer priority,
                         Integer severity, Long categoryId, String search, boolean hideClosed, String tag,
                         List<AdvancedCondition> advanced, Integer issueType) {
        public Filter(Long projectId, List<Integer> status, Long handlerId, Long reporterId, Integer priority,
                      Integer severity, Long categoryId, String search, boolean hideClosed, String tag,
                      List<AdvancedCondition> advanced) {
            this(projectId, status, handlerId, reporterId, priority, severity, categoryId, search, hideClosed, tag,
                    advanced, null);
        }
        public Filter(Long projectId, List<Integer> status, Long handlerId, Long reporterId, Integer priority,
                      Integer severity, Long categoryId, String search, boolean hideClosed, String tag) {
            this(projectId, status, handlerId, reporterId, priority, severity, categoryId, search, hideClosed, tag,
                    List.of(), null);
        }
    }

    @Transactional(readOnly = true)
    public Page<Issue> search(User me, Filter f, Pageable pg) {
        Specification<Issue> spec = buildSpecification(me, f);
        if (spec == null) return Page.empty(pg);
        return issues.findAll(spec, pg);
    }

    /**
     * The visibility rules of the normal search (accessible projects, private issues, project scope incl. sub-projects) as a
     * reusable criteria, for reports that aggregate in the database. null = the user can see nothing (or not that project).
     */
    public Specification<Issue> visibleIssues(User me, Long projectId) {
        return buildSpecification(me, new Filter(projectId, null, null, null, null, null, null, null, false, null));
    }

    /** like search(), plus an extra criteria on top of the normal visibility rules (roadmap, changelog, My View ...) */
    @Transactional(readOnly = true)
    public Page<Issue> search(User me, Filter f, Specification<Issue> extra, Pageable pg) {
        Specification<Issue> spec = buildSpecification(me, f);
        if (spec == null) return Page.empty(pg);
        return issues.findAll(spec.and(extra), pg);
    }

    @Transactional(readOnly = true)
    public List<Issue> searchAll(User me, Filter f, org.springframework.data.domain.Sort sort) {
        Specification<Issue> spec = buildSpecification(me, f);
        if (spec == null) return List.of();
        return issues.findAll(spec, sort);
    }

    private Specification<Issue> buildSpecification(User me, Filter f) {
        Map<Long, Integer> levels = access.levels(me);
        if (f.projectId() != null && !levels.containsKey(f.projectId())) return null;
        if (levels.isEmpty()) return null;
        Set<Long> devProjects = levels.entrySet().stream().filter(e -> e.getValue() >= Lookups.DEVELOPER)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        // selecting a project also shows the issues of its sub-projects (that the user may see)
        final Set<Long> scope = f.projectId() == null ? levels.keySet() : new HashSet<>(access.subtreeIds(f.projectId()));
        if (f.projectId() != null) scope.retainAll(levels.keySet());

        return (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            Join<Issue, User> handlerJoin = root.join("handler", JoinType.LEFT);   // handler may be NULL
            Path<Long> pid = root.get("project").get("id");
            ps.add(pid.in(scope));

            // private issues: reporter, handler, or developer+ in that project
            List<Predicate> vis = new ArrayList<>();
            vis.add(cb.equal(root.get("viewState"), Lookups.VS_PUBLIC));
            vis.add(cb.equal(root.get("reporter").get("id"), me.getId()));
            vis.add(cb.equal(handlerJoin.get("id"), me.getId()));
            if (!devProjects.isEmpty()) vis.add(pid.in(devProjects));
            ps.add(cb.or(vis.toArray(new Predicate[0])));

            if (f.status() != null && !f.status().isEmpty()) ps.add(root.get("status").in(f.status()));
            else if (f.hideClosed()) ps.add(cb.lessThan(root.<Integer>get("status"), Lookups.CLOSED));
            if (f.issueType() != null) ps.add(cb.equal(root.get("issueType"), f.issueType()));
            if (f.handlerId() != null) {
                ps.add(f.handlerId() == 0 ? cb.isNull(handlerJoin.get("id")) : cb.equal(handlerJoin.get("id"), f.handlerId()));
            }
            if (f.reporterId() != null) ps.add(cb.equal(root.get("reporter").get("id"), f.reporterId()));
            if (f.priority() != null) ps.add(cb.equal(root.get("priority"), f.priority()));
            if (f.severity() != null) ps.add(cb.equal(root.get("severity"), f.severity()));
            if (f.categoryId() != null) ps.add(cb.equal(root.get("category").get("id"), f.categoryId()));
            if (f.tag() != null && !f.tag().isBlank()) {
                Join<Issue, Tag> t = root.join("tags");
                ps.add(cb.equal(cb.lower(t.get("name")), f.tag().toLowerCase()));
            }
            if (f.advanced() != null && !f.advanced().isEmpty()) {
                Predicate advanced = null;
                for (AdvancedCondition c : f.advanced()) {
                    Predicate next = advancedPredicate(root, cb, c);
                    if (next == null) continue;
                    advanced = advanced == null ? next :
                            ("OR".equalsIgnoreCase(c.join()) ? cb.or(advanced, next) : cb.and(advanced, next));
                }
                if (advanced != null) ps.add(advanced);
                if (f.advanced().stream().anyMatch(c -> c != null && "tag".equalsIgnoreCase(c.field()))) q.distinct(true);
            }
            if (f.search() != null && !f.search().isBlank()) {
                String like = "%" + f.search().trim().toLowerCase().replace("%", "\\%").replace("_", "\\_") + "%";
                List<Predicate> or = new ArrayList<>();
                or.add(cb.like(cb.lower(root.get("summary")), like, '\\'));
                or.add(cb.like(cb.lower(root.get("description")), like, '\\'));
                or.add(cb.like(cb.lower(root.get("additionalInformation")), like, '\\'));
                try { or.add(cb.equal(root.get("id"), Long.parseLong(f.search().trim()))); } catch (NumberFormatException ignored) {}
                ps.add(cb.or(or.toArray(new Predicate[0])));
            }
            if (f.tag() != null && !f.tag().isBlank()) q.distinct(true);
            return cb.and(ps.toArray(new Predicate[0]));
        };
    }

    private Predicate advancedPredicate(jakarta.persistence.criteria.Root<Issue> root,
                                                jakarta.persistence.criteria.CriteriaBuilder cb,
                                                AdvancedCondition c) {
        if (c == null || c.field() == null || c.value() == null || c.value().isBlank()) return null;
        String field = c.field().toLowerCase(Locale.ROOT);
        String op = c.operator() == null ? "=" : c.operator().toUpperCase(Locale.ROOT);
        String value = c.value().trim();
        Path<?> path = switch (field) {
            case "status", "priority", "severity" -> root.get(field);
            case "issue_type", "issuetype" -> root.get("issueType");
            case "assignee" -> root.join("handler", JoinType.LEFT).get("id");
            case "reporter" -> root.get("reporter").get("id");
            case "category" -> root.get("category").get("id");
            case "summary" -> root.get("summary");
            case "tag" -> root.join("tags", JoinType.LEFT).get("name");
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported advanced-search field: " + field);
        };
        if ("IN".equals(op)) {
            if (!"status".equals(field)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "IN is supported for status only");
            List<Integer> values;
            try {
                values = Arrays.stream(value.split(",")).map(String::trim).filter(v -> !v.isEmpty()).map(Integer::valueOf).toList();
            } catch (NumberFormatException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Status IN requires numeric values");
            }
            return path.in(values);
        }
        Predicate result;
        if ("summary".equals(field) || "tag".equals(field)) {
            String escaped = value.toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_");
            result = "~".equals(op)
                    ? cb.like(cb.lower(path.as(String.class)), "%" + escaped + "%", '\\')
                    : cb.equal(cb.lower(path.as(String.class)), value.toLowerCase(Locale.ROOT));
        } else {
            long number;
            try { number = Long.parseLong(value); }
            catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " requires a numeric value"); }
            result = cb.equal(path, number);
        }
        if ("!=".equals(op)) return cb.not(result);
        if (!"=".equals(op) && !"~".equals(op))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported operator: " + op);
        return result;
    }

    // ------------------------------------------------------------------ view
    @Transactional(readOnly = true)
    public IssueView view(User me, Issue i) {
        int lvl = access.levelIn(me, i.getProject());
        boolean readonly = i.getStatus() >= Lookups.RESOLVED;
        boolean canUpdate = lvl >= Lookups.UPDATER && (!readonly || lvl >= Lookups.MANAGER);
        List<IssueMonitor> ms = monitors.findByIssueId(i.getId());
        boolean monitoring = ms.stream().anyMatch(m -> m.getUser().getId().equals(me.getId()));
        List<UserRef> monitorRefs = lvl >= Lookups.DEVELOPER
                ? ms.stream().map(m -> Mapper.ref(m.getUser())).toList() : List.of();
        List<String> tagNames = i.getTags().stream().map(Tag::getName).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        return new IssueView(i.getId(), i.getProject().getId(), i.getProject().getName(),
                i.getCategory() == null ? null : i.getCategory().getId(),
                i.getCategory() == null ? null : i.getCategory().getName(),
                i.getSummary(), i.getDescription(), i.getStepsToReproduce(), i.getAdditionalInformation(),
                i.getStatus(), i.getResolution(), i.getPriority(), i.getSeverity(), i.getReproducibility(),
                i.getProjection(), i.getEta(), Mapper.ref(i.getReporter()), Mapper.ref(i.getHandler()),
                i.getDuplicateId(), i.getOs(), i.getOsBuild(), i.getPlatform(), i.getVersion(),
                i.getFixedInVersion(), i.getTargetVersion(), i.getBuild(), i.getViewState(), i.isSticky(),
                i.getDateSubmitted(), i.getLastUpdated(), tagNames, monitorRefs, monitoring,
                canUpdate, lvl >= Lookups.DEVELOPER, lvl >= Lookups.DEVELOPER,
                lvl >= Lookups.REPORTER && (!readonly || lvl >= Lookups.DEVELOPER), lvl >= Lookups.REPORTER,
                customFields.forIssue(i, lvl),
                trackTime && lvl >= Lookups.DEVELOPER ? (int) notes.sumMinutes(i.getId()) : 0,
                i.getIssueType(), i.getParentIssue() == null ? null : i.getParentIssue().getId(),
                i.getEpicId(), i.getStoryPoints(), i.getAcceptanceCriteria(), i.getStartDate(), i.getDueDate());
    }

    // ------------------------------------------------------------------ create (bug_report.php / bug_api bug_create)
    public Issue create(User me, IssueForm f) {
        if (f.projectId() == null) throw bad("projectId is required");
        Project p = access.projectOrThrow(f.projectId());
        int lvl = access.require(me, p, Lookups.REPORTER);
        if (blank(f.summary())) throw bad("summary is required");
        if (blank(f.description())) throw bad("description is required");

        Issue i = new Issue();
        i.setProject(p);
        i.setReporter(me);
        i.setSummary(f.summary().trim());
        i.setDescription(f.description());
        if (f.stepsToReproduce() != null) i.setStepsToReproduce(f.stepsToReproduce());
        if (f.additionalInformation() != null) i.setAdditionalInformation(f.additionalInformation());
        if (f.priority() != null) i.setPriority(valid(Lookups.PRIORITY, f.priority(), "priority"));
        if (f.severity() != null) i.setSeverity(valid(Lookups.SEVERITY, f.severity(), "severity"));
        if (f.reproducibility() != null) i.setReproducibility(valid(Lookups.REPRODUCIBILITY, f.reproducibility(), "reproducibility"));
        if (f.projection() != null) i.setProjection(valid(Lookups.PROJECTION, f.projection(), "projection"));
        if (f.eta() != null) i.setEta(valid(Lookups.ETA, f.eta(), "eta"));
        if (f.viewState() != null) i.setViewState(valid(Lookups.VIEW_STATE, f.viewState(), "viewState"));
        if (f.os() != null) i.setOs(f.os());
        if (f.osBuild() != null) i.setOsBuild(f.osBuild());
        if (f.platform() != null) i.setPlatform(f.platform());
        if (f.version() != null) i.setVersion(f.version());
        if (f.targetVersion() != null && lvl >= Lookups.DEVELOPER) i.setTargetVersion(f.targetVersion());
        if (f.build() != null) i.setBuild(f.build());
        if (f.sticky() != null && lvl >= Lookups.MANAGER) i.setSticky(f.sticky());

        // agile hierarchy: legacy callers omit issueType and keep getting a plain Bug
        int issueType = f.issueType() == null ? Lookups.TYPE_BUG
                : valid(Lookups.ISSUE_TYPE, f.issueType(), "issueType");
        Long parentId = f.parentIssueId() == null || f.parentIssueId() <= 0 ? null : f.parentIssueId();
        Long epicId = f.epicId() == null || f.epicId() <= 0 ? null : f.epicId();
        validateProjectIssueType(p, issueType, parentId, epicId);
        i.setIssueType(issueType);
        HierarchyResolution hierarchy = validateHierarchy(me, null, p, issueType, parentId, epicId);
        i.setParentIssue(hierarchy.parent());
        i.setEpicId(hierarchy.epicId());
        if (f.storyPoints() != null) i.setStoryPoints(validStoryPoints(f.storyPoints()));
        if (f.acceptanceCriteria() != null) i.setAcceptanceCriteria(f.acceptanceCriteria());
        if (f.startDate() != null) i.setStartDate(f.startDate());
        if (f.dueDate() != null) i.setDueDate(f.dueDate());
        validateDates(i.getStartDate(), i.getDueDate());

        if (f.categoryId() != null) i.setCategory(categoryOf(p, f.categoryId()));

        if (f.handlerId() != null) {
            if (lvl < Lookups.DEVELOPER) throw denied();
            i.setHandler(handlerFor(p, f.handlerId()));
        } else if (i.getCategory() != null && i.getCategory().getDefaultHandler() != null
                && access.levelIn(i.getCategory().getDefaultHandler(), p) >= Lookups.DEVELOPER) {
            i.setHandler(i.getCategory().getDefaultHandler());          // Mantis: category default assignee
        }
        if (i.getHandler() != null) i.setStatus(Lookups.ASSIGNED);       // $g_auto_set_status_to_assigned
        Instant createdNow = Instant.now();
        i.setDateSubmitted(createdNow);
        i.setLastUpdated(createdNow);
        audit.applyCreated(i, me, createdNow);

        issues.save(i);
        history.log(me, i, "", null, null, Lookups.H_NEW_BUG);
        if (f.tags() != null) syncTags(me, i, f.tags(), false);
        customFields.apply(me, i, f.customFields(), true, lvl);
        notifier.issueCreated(me, i);
        return i;
    }

    // ------------------------------------------------------------------ update (bug_update.php)
    public Issue update(User me, Long id, IssueForm f) {
        history.begin();
        try {
            Issue i = doUpdate(me, id, f);
            notifier.issueUpdated(me, i, history.changes(), null);
            return i;
        } finally {
            history.end();
        }
    }

    private Issue doUpdate(User me, Long id, IssueForm f) {
        Issue i = getVisible(me, id);
        Project p = i.getProject();
        int lvl = access.require(me, p, Lookups.UPDATER);
        if (i.getStatus() >= Lookups.RESOLVED && lvl < Lookups.MANAGER)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Issue is read-only (resolved/closed). Reopen it first.");

        // agile hierarchy: validate the final type/parent/epic combination before changing anything
        int finalType = f.issueType() == null ? i.getIssueType()
                : valid(Lookups.ISSUE_TYPE, f.issueType(), "issueType");
        Long currentParentId = i.getParentIssue() == null ? null : i.getParentIssue().getId();
        Long finalParentId = f.parentIssueId() == null ? currentParentId
                : (f.parentIssueId() <= 0 ? null : f.parentIssueId());
        Long finalEpicId = f.epicId() == null ? i.getEpicId()
                : (f.epicId() <= 0 ? null : f.epicId());
        validateProjectIssueType(p, finalType, finalParentId, finalEpicId);
        HierarchyResolution hierarchy = validateHierarchy(me, i, p, finalType, finalParentId, finalEpicId);
        if (finalType != i.getIssueType()) {
            validateChildrenForType(i, finalType);
            history.log(me, i, "issue_type", i.getIssueType(), finalType);
            i.setIssueType(finalType);
        }
        if (f.parentIssueId() != null) {
            Long newParentId = hierarchy.parent() == null ? null : hierarchy.parent().getId();
            if (!Objects.equals(currentParentId, newParentId)) {
                history.log(me, i, "parent_issue_id", currentParentId, newParentId);
                i.setParentIssue(hierarchy.parent());
            }
        }
        if ((f.parentIssueId() != null || f.epicId() != null)
                && !Objects.equals(i.getEpicId(), hierarchy.epicId())) {
            history.log(me, i, "epic_id", i.getEpicId(), hierarchy.epicId());
            i.setEpicId(hierarchy.epicId());
        }

        // plain fields
        upd(me, i, "summary", i.getSummary(), f.summary() == null ? null : f.summary().trim(), i::setSummary);
        upd(me, i, "description", i.getDescription(), f.description(), i::setDescription);
        upd(me, i, "steps_to_reproduce", i.getStepsToReproduce(), f.stepsToReproduce(), i::setStepsToReproduce);
        upd(me, i, "additional_information", i.getAdditionalInformation(), f.additionalInformation(), i::setAdditionalInformation);
        upd(me, i, "priority", i.getPriority(), f.priority() == null ? null : valid(Lookups.PRIORITY, f.priority(), "priority"), i::setPriority);
        upd(me, i, "severity", i.getSeverity(), f.severity() == null ? null : valid(Lookups.SEVERITY, f.severity(), "severity"), i::setSeverity);
        upd(me, i, "reproducibility", i.getReproducibility(), f.reproducibility() == null ? null : valid(Lookups.REPRODUCIBILITY, f.reproducibility(), "reproducibility"), i::setReproducibility);
        upd(me, i, "projection", i.getProjection(), f.projection() == null ? null : valid(Lookups.PROJECTION, f.projection(), "projection"), i::setProjection);
        upd(me, i, "eta", i.getEta(), f.eta() == null ? null : valid(Lookups.ETA, f.eta(), "eta"), i::setEta);
        upd(me, i, "os", i.getOs(), f.os(), i::setOs);
        upd(me, i, "os_build", i.getOsBuild(), f.osBuild(), i::setOsBuild);
        upd(me, i, "platform", i.getPlatform(), f.platform(), i::setPlatform);
        upd(me, i, "version", i.getVersion(), f.version(), i::setVersion);
        upd(me, i, "build", i.getBuild(), f.build(), i::setBuild);
        upd(me, i, "view_state", i.getViewState(), f.viewState() == null ? null : valid(Lookups.VIEW_STATE, f.viewState(), "viewState"), i::setViewState);
        upd(me, i, "story_points", i.getStoryPoints(),
                f.storyPoints() == null ? null : validStoryPoints(f.storyPoints()), i::setStoryPoints);
        upd(me, i, "acceptance_criteria", i.getAcceptanceCriteria(), f.acceptanceCriteria(),
                i::setAcceptanceCriteria);
        if (f.startDate() != null || f.dueDate() != null) {
            validateDates(f.startDate() == null ? i.getStartDate() : f.startDate(),
                    f.dueDate() == null ? i.getDueDate() : f.dueDate());
        }
        upd(me, i, "start_date", i.getStartDate(), f.startDate(), i::setStartDate);
        upd(me, i, "due_date", i.getDueDate(), f.dueDate(), i::setDueDate);

        // Version fields: null = unchanged, "" = clear (the column stores "" for "no version").
        // NOTE: upd() ignores null, so a cleared value must stay "" and must not be mapped to null.
        String fixedInVersion = f.fixedInVersion() == null ? null : f.fixedInVersion().trim();
        String targetVersion = f.targetVersion() == null ? null : f.targetVersion().trim();

        if (f.categoryId() != null) {
            Long old = i.getCategory() == null ? null : i.getCategory().getId();
            if (!f.categoryId().equals(old)) {
                Category c = categoryOf(p, f.categoryId());
                history.log(me, i, "category_id", old, c.getId());
                i.setCategory(c);
            }
        }
        // developer-only fields
        boolean devFieldTouched =
                (fixedInVersion != null && !fixedInVersion.equals(blankIfNull(i.getFixedInVersion())))
                || (targetVersion != null && !targetVersion.equals(blankIfNull(i.getTargetVersion())))
                || (f.sticky() != null && f.sticky() != i.isSticky())
                || (f.status() != null && f.status() != i.getStatus())
                || (f.resolution() != null && f.resolution() != i.getResolution())
                || (f.handlerId() != null && (i.getHandler() == null || !i.getHandler().getId().equals(f.handlerId())))
                || Boolean.TRUE.equals(f.clearHandler())
                || (f.duplicateId() != null && !Objects.equals(f.duplicateId() <= 0 ? null : f.duplicateId(), i.getDuplicateId()));
        if (devFieldTouched) {
            if (lvl < Lookups.DEVELOPER) {
                // reporters-with-update rights may only touch nothing here; sticky needs manager
                throw denied();
            }
            upd(me, i, "fixed_in_version", i.getFixedInVersion(), fixedInVersion, i::setFixedInVersion);
            upd(me, i, "target_version", i.getTargetVersion(), targetVersion, i::setTargetVersion);
            if (f.sticky() != null) {
                if (lvl < Lookups.MANAGER) throw denied();
                upd(me, i, "sticky", i.isSticky(), f.sticky(), i::setSticky);
            }
            if (f.duplicateId() != null) {
                if (f.duplicateId() > 0) {
                    Issue dup = issues.findById(f.duplicateId()).orElseThrow(() -> bad("Duplicate issue not found"));
                    if (!canSee(me, dup) || !sameOrganization(i.getProject(), dup.getProject()))
                        throw bad("Duplicate issue not found");
                    if (dup.getId().equals(i.getId())) throw bad("An issue cannot be a duplicate of itself");
                }
                if (f.duplicateId() <= 0) {
                    if (i.getDuplicateId() != null) { history.log(me, i, "duplicate_id", i.getDuplicateId(), null); i.setDuplicateId(null); }
                } else {
                    upd(me, i, "duplicate_id", i.getDuplicateId(), f.duplicateId(), i::setDuplicateId);
                }
            }
            applyWorkflow(me, i, lvl, f.status(), f.resolution(), f.handlerId(), Boolean.TRUE.equals(f.clearHandler()));
        }
        if (f.tags() != null) {
            if (lvl < Lookups.UPDATER) throw denied();
            syncTags(me, i, f.tags(), true);
        }
        customFields.apply(me, i, f.customFields(), false, lvl);
        Instant updatedNow = Instant.now();
        i.setLastUpdated(updatedNow);
        audit.applyUpdated(i, me, updatedNow);
        return issues.save(i);
    }

    /** bug_api "change status" + assign: status, resolution, handler rules in one place. */
    public Issue changeStatus(User me, Long id, StatusChange c) {
        history.begin();
        try {
            Issue i = doChangeStatus(me, id, c);
            notifier.issueUpdated(me, i, history.changes(), c.note());
            return i;
        } finally {
            history.end();
        }
    }

    private Issue doChangeStatus(User me, Long id, StatusChange c) {
        Issue i = getVisible(me, id);
        int lvl = access.require(me, i.getProject(), Lookups.DEVELOPER);
        if (i.getStatus() >= Lookups.RESOLVED && lvl < Lookups.MANAGER)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Issue is read-only (resolved/closed)");
        if (c.duplicateId() != null) {
            Issue dup = issues.findById(c.duplicateId()).orElseThrow(() -> bad("Duplicate issue not found"));
            if (!canSee(me, dup) || !sameOrganization(i.getProject(), dup.getProject()))
                throw bad("Duplicate issue not found");
            if (dup.getId().equals(i.getId())) throw bad("An issue cannot be a duplicate of itself");
            upd(me, i, "duplicate_id", i.getDuplicateId(), c.duplicateId(), i::setDuplicateId);
        }
        applyWorkflow(me, i, lvl, c.status(), c.resolution(), c.handlerId(), false);
        if (!blank(c.note())) {
            Note n = new Note();
            n.setIssue(i); n.setReporter(me); n.setText(c.note());
            notes.save(n);
            history.log(me, i, "", null, n.getId(), Lookups.H_NOTE_ADDED);
            audit.applyComment(i, Instant.now());
        }
        Instant changedNow = Instant.now();
        i.setLastUpdated(changedNow);
        audit.applyUpdated(i, me, changedNow);
        return issues.save(i);
    }

    private void applyWorkflow(User me, Issue i, int lvl, Integer newStatus, Integer newResolution,
                               Long newHandlerId, boolean clearHandler) {
        int oldStatus = i.getStatus();
        boolean handlerChanged = false;

        Instant eventNow = Instant.now();
        if (clearHandler && i.getHandler() != null) {
            history.log(me, i, "handler_id", i.getHandler().getId(), null);
            i.setHandler(null);
            handlerChanged = true;
        } else if (newHandlerId != null && (i.getHandler() == null || !i.getHandler().getId().equals(newHandlerId))) {
            User h = handlerFor(i.getProject(), newHandlerId);
            history.log(me, i, "handler_id", i.getHandler() == null ? null : i.getHandler().getId(), h.getId());
            i.setHandler(h);
            handlerChanged = true;
            audit.applyAssignment(i, me, eventNow);
        }

        Integer target = newStatus;
        if (target == null && handlerChanged && i.getHandler() != null && oldStatus < Lookups.ASSIGNED)
            target = Lookups.ASSIGNED;                                   // auto-set to assigned
        if (target != null) valid(Lookups.STATUS, target, "status");

        boolean reopen = target != null && oldStatus >= Lookups.RESOLVED && target < Lookups.RESOLVED;
        if (target != null && target == Lookups.ASSIGNED && i.getHandler() == null) {
            i.setHandler(me);                                            // Mantis assigns to the acting user
            history.log(me, i, "handler_id", null, me.getId());
            audit.applyAssignment(i, me, eventNow);
        }
        if (target != null && target != oldStatus) {
            history.log(me, i, "status", oldStatus, target);
            i.setStatus(target);
            audit.applyStatusChange(i, me, oldStatus, target, eventNow);
        }

        Integer res = newResolution;
        if (res == null && reopen) res = Lookups.RES_REOPENED;
        if (res == null && target != null && target == Lookups.RESOLVED && i.getResolution() == Lookups.RES_OPEN)
            res = Lookups.RES_FIXED;
        if (res != null) {
            valid(Lookups.RESOLUTION, res, "resolution");
            if (res != i.getResolution()) {
                history.log(me, i, "resolution", i.getResolution(), res);
                i.setResolution(res);
                audit.applyResolution(i, res, eventNow);
            }
        }
    }

    // ------------------------------------------------------------------ move / copy (bug_move / bug_copy)
    /** Moves an issue to another project: category is mapped by name, handler is dropped if not a developer there. */
    public Issue move(User me, Long id, Long targetProjectId) {
        history.begin();
        try {
            Issue i = getVisible(me, id);
            Project from = i.getProject();
            Project to = access.projectOrThrow(targetProjectId);
            if (from.getId().equals(to.getId())) throw bad("The issue is already in this project");
            int lvl = access.require(me, from, Lookups.DEVELOPER);
            access.require(me, to, Lookups.REPORTER);
            if (i.getStatus() >= Lookups.RESOLVED && lvl < Lookups.MANAGER)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Issue is read-only (resolved/closed)");

            history.log(me, i, "project_id", from.getId(), to.getId());
            i.setProject(to);

            Category oldCat = i.getCategory();
            if (oldCat != null) {
                Category mapped = categoryByName(to, oldCat.getName());
                history.log(me, i, "category_id", oldCat.getId(), mapped == null ? null : mapped.getId());
                i.setCategory(mapped);
            }
            if (i.getHandler() != null && access.levelIn(i.getHandler(), to) < Lookups.DEVELOPER) {
                history.log(me, i, "handler_id", i.getHandler().getId(), null);
                i.setHandler(null);
                if (i.getStatus() == Lookups.ASSIGNED) {
                    history.log(me, i, "status", Lookups.ASSIGNED, Lookups.NEW);
                    i.setStatus(Lookups.NEW);
                }
            }
            customFields.afterMove(i, to);
            sprintIssues.findOpenMembershipByIssueId(i.getId(), SprintStatus.COMPLETED).ifPresent(si -> {
                history.log(me, i, "sprint", si.getSprint().getName(), null);
                sprintIssues.delete(si);
            });
            i.setBacklogRank(null);
            i.setLastUpdated(Instant.now());
            issues.save(i);
            notifier.issueUpdated(me, i, history.changes(), null);
            return i;
        } finally {
            history.end();
        }
    }

    /** Clones an issue (new id, you are the reporter, status "new", unassigned). Returns the new issue. */
    public Issue copy(User me, Long id, CopyForm f) {
        Issue src = getVisible(me, id);
        Project to = f.projectId() == null ? src.getProject() : access.projectOrThrow(f.projectId());
        access.require(me, to, Lookups.REPORTER);
        boolean sameProject = to.getId().equals(src.getProject().getId());

        Issue n = new Issue();
        n.setProject(to);
        n.setReporter(me);
        n.setSummary(src.getSummary());
        n.setDescription(src.getDescription());
        n.setStepsToReproduce(src.getStepsToReproduce());
        n.setAdditionalInformation(src.getAdditionalInformation());
        n.setPriority(src.getPriority()); n.setSeverity(src.getSeverity()); n.setReproducibility(src.getReproducibility());
        n.setProjection(src.getProjection()); n.setEta(src.getEta());
        n.setOs(src.getOs()); n.setOsBuild(src.getOsBuild()); n.setPlatform(src.getPlatform());
        n.setViewState(src.getViewState());
        if (sameProject) { n.setVersion(src.getVersion()); n.setBuild(src.getBuild()); n.setTargetVersion(src.getTargetVersion()); }
        if (src.getCategory() != null) n.setCategory(categoryByName(to, src.getCategory().getName()));
        n.getTags().addAll(src.getTags());
        issues.save(n);
        history.log(me, n, "", null, null, Lookups.H_NEW_BUG);
        customFields.copyValues(src, n, to);

        int srcLvl = access.levelIn(me, src.getProject());
        if (Boolean.TRUE.equals(f.copyNotes())) {
            for (Note o : notes.findByIssueIdOrderByDateSubmittedAsc(src.getId())) {
                boolean own = o.getReporter().getId().equals(me.getId());
                if (o.getViewState() == Lookups.VS_PRIVATE && srcLvl < Lookups.DEVELOPER && !own) continue;
                Note c = new Note();
                c.setIssue(n); c.setReporter(o.getReporter()); c.setText(o.getText()); c.setViewState(o.getViewState());
                c.setNoteType(o.getNoteType()); c.setDateSubmitted(o.getDateSubmitted()); c.setLastModified(o.getLastModified());
                notes.save(c);
            }
        }
        if (Boolean.TRUE.equals(f.copyAttachments())) {
            for (Attachment o : attachments.findByIssueId(src.getId())) {
                Attachment c = new Attachment();
                c.setIssue(n); c.setUser(o.getUser()); c.setTitle(o.getTitle()); c.setDescription(o.getDescription());
                c.setFilename(o.getFilename()); c.setFilesize(o.getFilesize()); c.setFileType(o.getFileType());
                c.setDateAdded(o.getDateAdded()); c.setContent(o.getContent());
                attachments.save(c);
            }
        }
        if (f.linkToOriginal() == null || f.linkToOriginal()) {
            IssueRelationship r = new IssueRelationship();
            r.setSource(n); r.setDestination(src); r.setRelationshipType(1);     // related to
            relationships.save(r);
            history.log(me, n, "", null, src.getId() + ":" + Lookups.label(Lookups.RELATIONSHIP, 1), Lookups.H_REL_ADDED);
            history.log(me, src, "", null, n.getId() + ":" + Lookups.label(Lookups.RELATIONSHIP, 1), Lookups.H_REL_ADDED);
        }
        notifier.issueCreated(me, n);
        return n;
    }

    /** category with this name in the project or (inherited) in its parent projects; null if none */
    public Category categoryByName(Project p, String name) {
        List<Project> chain = new ArrayList<>(List.of(p));
        chain.addAll(access.inheritedAncestors(p));
        for (Project x : chain) {
            Category c = categories.findByProjectIdOrderByName(x.getId()).stream()
                    .filter(k -> k.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
            if (c != null) return c;
        }
        return null;
    }

    // ------------------------------------------------------------------ delete
    public void delete(User me, Long id) {
        Issue i = getVisible(me, id);
        access.require(me, i.getProject(), Lookups.DEVELOPER);           // delete_bug_threshold
        // Phase 10: preserve a reporting snapshot before the issue (and its history) is deleted.
        Long sprintId = sprintIssues.findByIssueId(i.getId()).stream()
                .map(SprintIssue::getSprint)
                .filter(sp -> sp.getStatus() != SprintStatus.COMPLETED)
                .map(Sprint::getId)
                .findFirst()
                .orElse(null);
        agileEvents.recordIssueDeleted(me, i, sprintId);
        // keep the hierarchy intact: children become top-level and direct epic links are cleared
        for (Issue child : issues.findByParentIssueIdOrderByIdAsc(i.getId())) {
            child.setParentIssue(null);
            issues.save(child);
        }
        for (Issue linked : issues.findByEpicIdOrderByIdAsc(i.getId())) {
            if (linked.getId().equals(i.getId())) continue;
            linked.setEpicId(null);
            issues.save(linked);
        }
        relationships.deleteAllFor(i.getId());
        sprintIssues.deleteByIssueId(i.getId());
        fieldValues.deleteByIssueId(i.getId());
        notes.deleteByIssueId(i.getId());
        attachments.deleteByIssueId(i.getId());
        monitors.deleteByIssueId(i.getId());
        historyRepo.deleteByIssueId(i.getId());
        i.getTags().clear();
        issues.delete(i);
    }

    // ------------------------------------------------------------------ dashboard
    @Transactional(readOnly = true)
    public SummaryView summary(User me, Long projectId) {
        Map<Long, Integer> levels = access.levels(me);
        Set<Long> ids = levels.keySet();
        if (projectId != null) {
            ids = new HashSet<>(levels.containsKey(projectId) ? access.subtreeIds(projectId) : Set.of());
            ids.retainAll(levels.keySet());
        }
        if (ids.isEmpty()) return new SummaryView(0, List.of(), List.of(), List.of(), 0, 0);
        List<CountEntry> st = counts(issues.countByStatus(ids), Lookups.STATUS);
        long total = st.stream().mapToLong(CountEntry::count).sum();
        long open = st.stream().filter(c -> c.key() < Lookups.RESOLVED).mapToLong(CountEntry::count).sum();
        return new SummaryView(total, st, counts(issues.countOpenByPriority(ids), Lookups.PRIORITY),
                counts(issues.countOpenBySeverity(ids), Lookups.SEVERITY), issues.countUnassigned(ids), open);
    }

    private static List<CountEntry> counts(List<Object[]> rows, Map<Integer, String> labels) {
        return rows.stream().map(r -> new CountEntry(((Number) r[0]).intValue(),
                        Lookups.label(labels, ((Number) r[0]).intValue()), ((Number) r[1]).longValue()))
                .sorted(Comparator.comparingInt(CountEntry::key)).toList();
    }

    // ------------------------------------------------------------------ agile hierarchy helpers
    private record HierarchyResolution(Issue parent, Long epicId) {}

    private static void validateProjectIssueType(Project project, int issueType, Long parentId, Long epicId) {
        if (project.getMethodology() == Lookups.METHOD_BASIC
                && (issueType != Lookups.TYPE_BUG || parentId != null || epicId != null))
            throw bad("Basic projects only support Bug issues without Agile hierarchy");
    }

    /** Validates the final (type, parent, epic) state and resolves the effective epic. */
    private HierarchyResolution validateHierarchy(User me, Issue self, Project project, int type,
                                                  Long parentId, Long epicId) {
        if (!Lookups.ISSUE_TYPE.containsKey(type)) throw bad("Invalid issue type: " + type);

        if (type == Lookups.TYPE_EPIC) {
            if (parentId != null) throw bad("An epic cannot have a parent issue");
            if (epicId != null) throw bad("An epic cannot belong to another epic");
            return new HierarchyResolution(null, null);
        }
        if (type == Lookups.TYPE_SUBTASK && parentId == null)
            throw bad("A subtask requires a parent issue");

        Issue parent = null;
        if (parentId != null) {
            if (self != null && self.getId().equals(parentId))
                throw bad("An issue cannot be its own parent");
            parent = issues.findById(parentId).orElseThrow(() -> bad("Parent issue not found"));
            if (!canSee(me, parent)) throw bad("Parent issue not found");
            if (!parent.getProject().getId().equals(project.getId()))
                throw bad("Parent issue must belong to the same project");
            if (!allowedParentType(type, parent.getIssueType()))
                throw bad("A " + typeLabel(type) + " cannot be a child of a " + typeLabel(parent.getIssueType()));
            if (self != null && inParentChain(self.getId(), parent))
                throw bad("Circular parent-child relationship is not allowed");

            Long derivedEpic = parent.getIssueType() == Lookups.TYPE_EPIC ? parent.getId() : parent.getEpicId();
            if (epicId != null && derivedEpic != null && !epicId.equals(derivedEpic))
                throw bad("The selected epic does not match the parent issue's epic");
            if (epicId == null) epicId = derivedEpic;
        }

        if (epicId != null) {
            if (self != null && self.getId().equals(epicId))
                throw bad("An issue cannot be its own epic");
            Issue epic = issues.findById(epicId).orElseThrow(() -> bad("Epic not found"));
            if (!canSee(me, epic)) throw bad("Epic not found");
            if (epic.getIssueType() != Lookups.TYPE_EPIC)
                throw bad("The selected issue is not an epic");
            if (!epic.getProject().getId().equals(project.getId()))
                throw bad("Epic must belong to the same project");
        }
        return new HierarchyResolution(parent, epicId);
    }

    private static boolean allowedParentType(int childType, int parentType) {
        return switch (childType) {
            case Lookups.TYPE_USER_STORY -> parentType == Lookups.TYPE_EPIC;
            case Lookups.TYPE_TASK -> parentType == Lookups.TYPE_EPIC || parentType == Lookups.TYPE_USER_STORY;
            case Lookups.TYPE_BUG -> parentType == Lookups.TYPE_EPIC || parentType == Lookups.TYPE_USER_STORY
                    || parentType == Lookups.TYPE_TASK;
            case Lookups.TYPE_SUBTASK -> parentType == Lookups.TYPE_USER_STORY || parentType == Lookups.TYPE_TASK
                    || parentType == Lookups.TYPE_BUG;
            default -> false;
        };
    }

    private static boolean sameOrganization(Project first, Project second) {
        return first.getOrganization() != null && second.getOrganization() != null
                && first.getOrganization().getId().equals(second.getOrganization().getId());
    }

    /** Type changes must not orphan children whose type is no longer permitted under the new parent type. */
    private void validateChildrenForType(Issue issue, int newType) {
        for (Issue child : issues.findByParentIssueIdOrderByIdAsc(issue.getId())) {
            if (!allowedParentType(child.getIssueType(), newType))
                throw bad("Cannot change the issue type: child #" + child.getId() + " ("
                        + typeLabel(child.getIssueType()) + ") is not allowed under a " + typeLabel(newType));
        }
    }

    private static boolean inParentChain(Long ancestorId, Issue node) {
        Set<Long> seen = new HashSet<>();
        Issue current = node;
        while (current != null && seen.add(current.getId())) {
            if (current.getId().equals(ancestorId)) return true;
            current = current.getParentIssue();
        }
        return false;
    }

    private static int validStoryPoints(int value) {
        if (value < 0 || value > 1000) throw bad("storyPoints must be between 0 and 1000");
        return value;
    }

    private static void validateDates(LocalDate start, LocalDate due) {
        if (start != null && due != null && due.isBefore(start))
            throw bad("dueDate cannot be before startDate");
    }

    public static String typeLabel(int type) {
        return Lookups.label(Lookups.ISSUE_TYPE, type);
    }

    // ------------------------------------------------------------------ helpers
    private <T> void upd(User me, Issue i, String field, T oldV, T newV, Consumer<T> setter) {
        if (newV == null || Objects.equals(oldV, newV)) return;
        if (LONG_TEXT.contains(field)) history.log(me, i, field, null, null);   // keep history small: just mark it
        else history.log(me, i, field, oldV, newV);
        setter.accept(newV);
    }

    private Category categoryOf(Project p, Long categoryId) {
        Category c = categories.findById(categoryId).orElseThrow(() -> bad("Category not found"));
        if (!categoryUsable(p, c)) throw bad("Category does not belong to this project");
        return c;
    }

    /** a category is usable in a project if it belongs to it or to a parent project it inherits from */
    public boolean categoryUsable(Project p, Category c) {
        Long owner = c.getProject().getId();
        return owner.equals(p.getId()) || access.inheritedAncestors(p).stream().anyMatch(a -> a.getId().equals(owner));
    }

    private User handlerFor(Project p, Long userId) {
        User h = users.findById(userId).orElseThrow(() -> bad("Handler not found"));
        if (!h.isEnabled() || access.levelIn(h, p) < Lookups.DEVELOPER)
            throw bad("Selected user cannot handle issues in this project");
        return h;
    }

    private void syncTags(User me, Issue i, List<String> names, boolean log) {
        Set<String> wanted = names.stream().map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(() -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)));
        for (Iterator<Tag> it = i.getTags().iterator(); it.hasNext(); ) {
            Tag t = it.next();
            if (!wanted.contains(t.getName())) { it.remove(); if (log) history.log(me, i, "", t.getName(), null, Lookups.H_TAG_DETACHED); }
        }
        Set<String> have = i.getTags().stream().map(t -> t.getName().toLowerCase()).collect(Collectors.toSet());
        Organization organization = i.getProject().getOrganization();
        for (String n : wanted) {
            if (have.contains(n.toLowerCase())) continue;
            if (n.length() > 100) throw bad("Tag name too long");
            Tag t = tags.findByNameIgnoreCaseAndOrganizationId(n, organization.getId()).orElseGet(() -> {
                Tag nt = new Tag();
                nt.setOrganization(organization);
                nt.setName(n);
                nt.setCreator(me);
                return tags.save(nt);
            });
            i.getTags().add(t);
            if (log) history.log(me, i, "", null, t.getName(), Lookups.H_TAG_ATTACHED);
        }
    }

    public static int valid(Map<Integer, String> allowed, int v, String field) {
        if (!allowed.containsKey(v)) throw bad("Invalid value for " + field + ": " + v);
        return v;
    }

    private static String blankIfNull(String s) { return s == null ? "" : s; }

    static boolean blank(String s) { return s == null || s.isBlank(); }
}
