package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.CustomFieldRepository;
import com.mantis.repo.IssueRepository;
import jakarta.persistence.criteria.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Phase 11 advanced filter / query engine. Builds on the phase 2-10 visibility specification of
 * {@link IssueService} so every new filter, saved filter and dashboard widget obeys exactly the
 * same project/private-issue permissions. Conditions are allow-listed Java predicates - no SQL
 * fragments are ever accepted from a request.
 */
@Service
@Transactional(readOnly = true)
public class FilterService {
    public static final Set<String> SORT_FIELDS = Set.of("id", "lastUpdated", "dateSubmitted", "priority",
            "severity", "status", "summary", "issueType", "storyPoints", "resolvedDate", "closedDate",
            "assignedDate", "dueDate", "lastStatusChange", "externalKey");

    /** Allow-listed fields for the visual query builder / advanced conditions. */
    public static final Map<String, String> CONDITION_FIELDS = Map.ofEntries(
            Map.entry("status", "number"), Map.entry("priority", "number"), Map.entry("severity", "number"),
            Map.entry("issueType", "number"), Map.entry("issue_type", "number"),
            Map.entry("resolution", "number"), Map.entry("assignee", "number"),
            Map.entry("handlerId", "number"), Map.entry("reporter", "number"),
            Map.entry("reporterId", "number"), Map.entry("category", "number"),
            Map.entry("categoryId", "number"), Map.entry("project", "number"),
            Map.entry("projectId", "number"), Map.entry("epicId", "number"),
            Map.entry("parentIssueId", "number"), Map.entry("storyPoints", "number"),
            Map.entry("summary", "string"), Map.entry("description", "string"),
            Map.entry("tag", "string"), Map.entry("label", "string"),
            Map.entry("release", "string"), Map.entry("fixedInVersion", "string"),
            Map.entry("targetVersion", "string"), Map.entry("version", "string"),
            Map.entry("os", "string"), Map.entry("platform", "string"),
            Map.entry("created", "date"), Map.entry("dateSubmitted", "date"),
            Map.entry("updated", "date"), Map.entry("lastUpdated", "date"),
            Map.entry("resolvedDate", "date"), Map.entry("closedDate", "date"),
            Map.entry("assignedDate", "date"), Map.entry("dueDate", "date"),
            Map.entry("lastStatusChange", "date"), Map.entry("externalKey", "string"));

    private final IssueService issues;
    private final IssueRepository issueRepo;
    private final ProjectConfigService config;
    private final CustomFieldRepository customFields;

    public FilterService(IssueService issues, IssueRepository issueRepo,
                         ProjectConfigService config, CustomFieldRepository customFields) {
        this.issues = issues; this.issueRepo = issueRepo;
        this.config = config; this.customFields = customFields;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    public Sort sort(FilterCriteria c) {
        String field = c == null ? null : c.sortBy();
        if (field == null || !SORT_FIELDS.contains(field)) field = "lastUpdated";
        Sort.Direction dir = c != null && "asc".equalsIgnoreCase(c.dir()) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(dir, field).and(Sort.by(Sort.Direction.DESC, "id"));
    }

    public Sort safeSort(String sortBy, String sortDir) {
        String field = sortBy == null || !SORT_FIELDS.contains(sortBy) ? "lastUpdated" : sortBy;
        Sort.Direction dir = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(dir, field).and(Sort.by(Sort.Direction.DESC, "id"));
    }

    @Transactional(readOnly = true)
    public Page<Issue> search(User me, FilterCriteria c, Pageable pg) {
        FilterCriteria criteria = c == null ? new FilterCriteria(null, null, null, null, null, null, null,
                null, true, null, null, null) : c;
        Specification<Issue> spec = specification(me, criteria);
        if (spec == null) return Page.empty(pg);
        return issueRepo.findAll(spec, pg);
    }

    @Transactional(readOnly = true)
    public Page<Issue> search(User me, FilterCriteria c, int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        return search(me, c, PageRequest.of(safePage, safeSize, sort(c)));
    }

    @Transactional(readOnly = true)
    public List<Issue> searchAll(User me, FilterCriteria c) {
        FilterCriteria criteria = c == null ? new FilterCriteria(null, null, null, null, null, null, null,
                null, false, null, null, null) : c;
        Specification<Issue> spec = specification(me, criteria);
        if (spec == null) return List.of();
        return issueRepo.findAll(spec, sort(criteria));
    }

    /** Reuses the visibility specification of IssueService and layers every advanced condition on it. */
    public Specification<Issue> specification(User me, FilterCriteria f) {
        if (f == null) f = new FilterCriteria(null, null, null, null, null, null, null,
                null, true, null, null, null);
        final FilterCriteria c = f;
        Specification<Issue> visible = issues.visibleIssues(me, c.projectId());
        if (visible == null) return null;
        return visible.and((root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            applyCriteria(me, root, query, cb, c, ps);
            if (c.conditions() != null && !c.conditions().isEmpty()) {
                Predicate combined = null;
                for (QueryCondition cond : c.conditions()) {
                    Predicate next = conditionPredicate(root, query, cb, cond);
                    if (next == null) continue;
                    combined = combined == null ? next
                            : ("OR".equalsIgnoreCase(cond.join()) ? cb.or(combined, next) : cb.and(combined, next));
                }
                if (combined != null) ps.add(combined);
            }
            return cb.and(ps.toArray(new Predicate[0]));
        });
    }

    private void applyCriteria(User me, Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb,
                               FilterCriteria c, List<Predicate> ps) {
        if (c.status() != null && !c.status().isEmpty()) ps.add(root.get("status").in(c.status()));
        else if (Boolean.TRUE.equals(c.hideClosed())) ps.add(cb.lessThan(root.<Integer>get("status"), Lookups.CLOSED));
        if (c.issueType() != null) ps.add(cb.equal(root.get("issueType"), c.issueType()));
        if (c.issueTypes() != null && !c.issueTypes().isEmpty()) ps.add(root.get("issueType").in(c.issueTypes()));
        if (c.statusCategories() != null && !c.statusCategories().isEmpty()) {
            Long pid = root.get("project").get("id") == null ? null : c.projectId();
            Map<Integer, StatusCategory> mapping = config.effectiveStatusCategories(pid == null ? -1L : pid);
            Set<Integer> allowed = new LinkedHashSet<>();
            for (Map.Entry<Integer, StatusCategory> e : mapping.entrySet())
                if (c.statusCategories().contains(e.getValue().name())) allowed.add(e.getKey());
            if (allowed.isEmpty()) ps.add(cb.disjunction());
            else ps.add(root.get("status").in(allowed));
        }
        if (c.handlerId() != null) {
            if (c.handlerId() == 0) ps.add(cb.isNull(root.get("handler").get("id")));
            else ps.add(cb.equal(root.get("handler").get("id"), c.handlerId()));
        }
        if (c.assigneeIds() != null && !c.assigneeIds().isEmpty()) {
            List<Predicate> or = new ArrayList<>();
            for (Long id : c.assigneeIds()) {
                if (id == null) continue;
                if (id == 0) or.add(cb.isNull(root.get("handler").get("id")));
                else or.add(cb.equal(root.get("handler").get("id"), id));
            }
            if (!or.isEmpty()) ps.add(cb.or(or.toArray(new Predicate[0])));
        }
        if (c.reporterId() != null) ps.add(cb.equal(root.get("reporter").get("id"), c.reporterId()));
        if (c.reporterIds() != null && !c.reporterIds().isEmpty())
            ps.add(root.get("reporter").get("id").in(c.reporterIds()));
        if (c.priority() != null) ps.add(cb.equal(root.get("priority"), c.priority()));
        if (c.priorities() != null && !c.priorities().isEmpty()) ps.add(root.get("priority").in(c.priorities()));
        if (c.severity() != null) ps.add(cb.equal(root.get("severity"), c.severity()));
        if (c.severities() != null && !c.severities().isEmpty()) ps.add(root.get("severity").in(c.severities()));
        if (c.categoryId() != null) ps.add(cb.equal(root.get("category").get("id"), c.categoryId()));
        if (c.epicId() != null) {
            if (c.epicId() == 0) ps.add(cb.isNull(root.get("epicId")));
            else ps.add(cb.or(cb.equal(root.get("epicId"), c.epicId()), cb.equal(root.get("id"), c.epicId())));
        }
        if (c.parentIssueId() != null) {
            if (c.parentIssueId() <= 0) ps.add(cb.isNull(root.get("parentIssue").get("id")));
            else ps.add(cb.equal(root.get("parentIssue").get("id"), c.parentIssueId()));
        }
        if (c.sprintId() != null) {
            if (c.sprintId() <= 0) {
                Subquery<Long> sub = query.subquery(Long.class);
                Root<SprintIssue> si = sub.from(SprintIssue.class);
                sub.select(si.get("issue").get("id"));
                sub.where(cb.equal(si.get("issue").get("id"), root.get("id")));
                ps.add(cb.not(cb.exists(sub)));
            } else {
                ps.add(sprintPredicate(root, query, cb, c.sprintId()));
            }
        }
        if (c.release() != null && !c.release().isBlank()) {
            String rel = c.release().trim();
            ps.add(cb.or(cb.equal(root.get("fixedInVersion"), rel), cb.equal(root.get("targetVersion"), rel)));
        }
        if (c.q() != null && !c.q().isBlank()) ps.add(searchPredicate(root, cb, c.q()));
        List<String> tags = new ArrayList<>();
        if (c.tag() != null && !c.tag().isBlank()) tags.add(c.tag().trim());
        if (c.labels() != null) for (String l : c.labels()) if (l != null && !l.isBlank()) tags.add(l.trim());
        for (String tag : tags) ps.add(tagPredicate(root, query, cb, tag));
        if (c.customFields() != null) {
            for (Map.Entry<String, String> e : c.customFields().entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                ps.add(customFieldPredicate(root, query, cb, e.getKey(), e.getValue()));
            }
        }
        addRange(ps, cb, root.get("dateSubmitted"), "created", c.createdFrom(), c.createdTo());
        addRange(ps, cb, root.get("lastUpdated"), "updated", c.updatedFrom(), c.updatedTo());
        addRange(ps, cb, root.get("resolvedDate"), "resolved", c.resolvedFrom(), c.resolvedTo());
        addRange(ps, cb, root.get("lastStatusChange"), "lastStatusChange",
                c.lastStatusChangeFrom(), c.lastStatusChangeTo());
        if (c.dueFrom() != null) {
            LocalDate d = toLocalDate(c.dueFrom());
            ps.add(cb.greaterThanOrEqualTo(root.get("dueDate"), d));
        }
        if (c.dueTo() != null) {
            LocalDate d = toLocalDate(c.dueTo());
            ps.add(cb.lessThanOrEqualTo(root.get("dueDate"), d));
        }
        Instant now = Instant.now();
        String ageRef = c.ageReference() == null ? "CREATED" : c.ageReference().toUpperCase(Locale.ROOT);
        if ("DUE_DATE".equals(ageRef)) {
            Path<LocalDate> due = root.get("dueDate");
            LocalDate today = now.atZone(ZoneOffset.UTC).toLocalDate();
            if (c.ageMinDays() != null) {
                if (c.ageMinDays() < 0) throw bad("ageMinDays must be >= 0");
                ps.add(cb.lessThanOrEqualTo(due, today.minusDays(c.ageMinDays())));
            }
            if (c.ageMaxDays() != null) {
                if (c.ageMaxDays() < 0) throw bad("ageMaxDays must be >= 0");
                ps.add(cb.greaterThanOrEqualTo(due, today.minusDays(c.ageMaxDays())));
            }
        } else {
            Expression<Instant> ref = ageReference(root, ageRef);
            if (c.ageMinDays() != null) {
                if (c.ageMinDays() < 0) throw bad("ageMinDays must be >= 0");
                ps.add(cb.lessThanOrEqualTo(ref, now.minus(Duration.ofDays(c.ageMinDays()))));
            }
            if (c.ageMaxDays() != null) {
                if (c.ageMaxDays() < 0) throw bad("ageMaxDays must be >= 0");
                ps.add(cb.greaterThanOrEqualTo(ref, now.minus(Duration.ofDays(c.ageMaxDays()))));
            }
        }
        if (c.storyPointsMin() != null) ps.add(cb.greaterThanOrEqualTo(root.get("storyPoints"), c.storyPointsMin()));
        if (c.storyPointsMax() != null) ps.add(cb.lessThanOrEqualTo(root.get("storyPoints"), c.storyPointsMax()));
    }

    /** Builds the sprint predicate with the id because Criteria subqueries cannot be parameterised afterwards. */
    private Predicate sprintPredicate(Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb, long sprintId) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<SprintIssue> si = sub.from(SprintIssue.class);
        sub.select(si.get("issue").get("id"));
        sub.where(cb.equal(si.get("issue").get("id"), root.get("id")),
                cb.equal(si.get("sprint").get("id"), sprintId));
        return cb.exists(sub);
    }

    private Predicate tagPredicate(Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb, String tag) {
        Subquery<Long> sub = query.subquery(Long.class);
        Root<Issue> i2 = sub.from(Issue.class);
        Join<Issue, Tag> t = i2.join("tags");
        sub.select(i2.get("id"));
        sub.where(cb.equal(i2.get("id"), root.get("id")), cb.equal(cb.lower(t.get("name")), tag.toLowerCase(Locale.ROOT)));
        return cb.exists(sub);
    }

    public Predicate customFieldPredicate(Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb,
                                          String fieldName, String rawValue) {
        CustomField field = customFields.findAllByOrderByName().stream()
                .filter(f -> f.getName().equalsIgnoreCase(fieldName.trim())).findFirst()
                .orElseThrow(() -> bad("Unknown custom field: " + fieldName));
        String value = rawValue == null ? "" : rawValue.trim();
        boolean negate = value.startsWith("!");
        if (negate) value = value.substring(1).trim();
        Subquery<Long> sub = query.subquery(Long.class);
        Root<CustomFieldValue> v = sub.from(CustomFieldValue.class);
        sub.select(v.get("issue").get("id"));
        Predicate match;
        if (value.startsWith("~")) {
            String like = "%" + value.substring(1).toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
            match = cb.like(cb.lower(v.get("value")), like, '\\');
        } else if (value.isEmpty()) {
            match = cb.or(cb.isNull(v.get("value")), cb.equal(v.get("value"), ""));
        } else {
            match = cb.equal(cb.lower(v.get("value")), value.toLowerCase(Locale.ROOT));
        }
        sub.where(cb.equal(v.get("issue").get("id"), root.get("id")),
                cb.equal(v.get("field").get("id"), field.getId()), match);
        return negate ? cb.not(cb.exists(sub)) : cb.exists(sub);
    }

    private Predicate searchPredicate(Root<Issue> root, CriteriaBuilder cb, String q) {
        String like = "%" + q.trim().toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
        List<Predicate> or = new ArrayList<>();
        or.add(cb.like(cb.lower(root.get("summary")), like, '\\'));
        or.add(cb.like(cb.lower(root.get("description")), like, '\\'));
        or.add(cb.like(cb.lower(root.get("additionalInformation")), like, '\\'));
        if (root.get("externalKey") != null) or.add(cb.like(cb.lower(root.get("externalKey")), like, '\\'));
        try { or.add(cb.equal(root.get("id"), Long.parseLong(q.trim()))); } catch (NumberFormatException ignored) { }
        return cb.or(or.toArray(new Predicate[0]));
    }

    public static Expression<Instant> ageReference(Root<Issue> root, String ref) {
        return switch (ref == null ? "CREATED" : ref.toUpperCase(Locale.ROOT)) {
            case "LAST_STATUS_CHANGE" -> root.get("lastStatusChange");
            case "LAST_UPDATED" -> root.get("lastUpdated");
            // DUE_DATE is a LocalDate and is handled separately by callers that need date math
            case "DUE_DATE" -> root.get("dateSubmitted");
            default -> root.get("dateSubmitted");
        };
    }

    private static void addRange(List<Predicate> ps, CriteriaBuilder cb, Path<Instant> path, String name,
                                 Instant from, Instant to) {
        if (from != null) ps.add(cb.greaterThanOrEqualTo(path, from));
        if (to != null) ps.add(cb.lessThanOrEqualTo(path, to));
    }

    private static LocalDate toLocalDate(Instant i) {
        return i.atZone(ZoneOffset.UTC).toLocalDate();
    }

    // ------------------------------------------------------------------ visual query builder conditions

    public Predicate conditionPredicate(Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb, QueryCondition cond) {
        if (cond == null || cond.field() == null || cond.field().isBlank()) return null;
        String field = cond.field().trim();
        String key = field.toLowerCase(Locale.ROOT);
        String op = cond.operator() == null ? "=" : cond.operator().trim().toUpperCase(Locale.ROOT);
        String raw = cond.value() == null ? "" : cond.value().trim();

        if (key.startsWith("customfield:") || key.startsWith("custom_field:")) {
            String name = field.substring(field.indexOf(':') + 1);
            Predicate p = customFieldPredicate(root, query, cb, name, raw);
            return switch (op) {
                case "!=", "<>", "NOT_EQ" -> cb.not(p);
                default -> p;
            };
        }
        if (key.startsWith("cf:")) {
            Predicate p = customFieldPredicate(root, query, cb, field.substring(3), raw);
            return switch (op) {
                case "!=", "<>", "NOT_EQ" -> cb.not(p);
                default -> p;
            };
        }
        String type = CONDITION_FIELDS.get(field);
        if (type == null) type = CONDITION_FIELDS.get(key);
        if (type == null) throw bad("Unsupported condition field: " + field);

        String canonical = canonicalField(key);
        if ("sprintId".equals(key) || "sprint".equals(key)) {
            long sprintId = parseLong(raw, "sprint");
            boolean exists = "IS NULL".equals(op) || "IS_EMPTY".equals(op) ? false : true;
            if ("IS NULL".equals(op) || "IS_EMPTY".equals(op)) {
                Subquery<Long> sub = query.subquery(Long.class);
                Root<SprintIssue> si = sub.from(SprintIssue.class);
                sub.select(si.get("issue").get("id"));
                sub.where(cb.equal(si.get("issue").get("id"), root.get("id")));
                return cb.not(cb.exists(sub));
            }
            return sprintPredicate(root, query, cb, sprintId);
        }

        if ("tag".equals(key) || "label".equals(key)) {
            if (raw.isEmpty()) return cb.disjunction();
            Predicate p = tagPredicate(root, query, cb, raw);
            return ("!=".equals(op) || "<>".equals(op)) ? cb.not(p) : p;
        }

        if ("IS NULL".equals(op) || "IS_EMPTY".equals(op)) {
            Path<?> path = pathFor(root, query, cb, canonical, type);
            return cb.isNull(path);
        }
        if ("IS NOT NULL".equals(op) || "NOT_EMPTY".equals(op)) {
            Path<?> path = pathFor(root, query, cb, canonical, type);
            return cb.isNotNull(path);
        }
        if (raw.isEmpty()) throw bad("Condition value is required for field " + field);

        Path<?> path = pathFor(root, query, cb, canonical, type);
        if ("IN".equals(op) || "NOT IN".equals(op)) {
            List<String> values = Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
            if (values.isEmpty()) throw bad("IN requires at least one value");
            List<Object> typed = new ArrayList<>();
            for (String v : values) typed.add(parseValue(v, type, field));
            Predicate in = path.in(typed);
            return "NOT IN".equals(op) ? cb.not(in) : in;
        }
        if ("BETWEEN".equals(op)) {
            String[] parts = raw.split("\\.\\.|,", 2);
            if (parts.length != 2) throw bad("BETWEEN requires two values separated by ',' or '..'");
            Object lo = parseValue(parts[0].trim(), type, field);
            Object hi = parseValue(parts[1].trim(), type, field);
            return cb.between((Expression<Comparable>) path, (Comparable) lo, (Comparable) hi);
        }
        Object value = parseValue(raw, type, field);
        if ("string".equals(type)) {
            String s = String.valueOf(value).toLowerCase(Locale.ROOT);
            if ("~".equals(op) || "CONTAINS".equals(op)) {
                String like = "%" + s.replace("%", "\\%").replace("_", "\\_") + "%";
                return cb.like(cb.lower(path.as(String.class)), like, '\\');
            }
            if ("!~".equals(op) || "NOT CONTAINS".equals(op) || "NOT_CONTAINS".equals(op)) {
                String like = "%" + s.replace("%", "\\%").replace("_", "\\_") + "%";
                return cb.not(cb.like(cb.lower(path.as(String.class)), like, '\\'));
            }
            if ("!=".equals(op) || "<>".equals(op)) return cb.notEqual(cb.lower(path.as(String.class)), s);
            if ("=".equals(op)) return cb.equal(cb.lower(path.as(String.class)), s);
            throw bad("Unsupported operator for text field: " + op);
        }
        if ("date".equals(type)) {
            // date-only strings compare as local dates for dueDate, as instants for timestamps
            if (path.getJavaType() == LocalDate.class) {
                LocalDate d = toLocalDate((Instant) value);
                return switch (op) {
                    case ">", "GT" -> cb.greaterThan(path.as(LocalDate.class), d);
                    case ">=", "GTE" -> cb.greaterThanOrEqualTo(path.as(LocalDate.class), d);
                    case "<", "LT" -> cb.lessThan(path.as(LocalDate.class), d);
                    case "<=", "LTE" -> cb.lessThanOrEqualTo(path.as(LocalDate.class), d);
                    case "!=", "<>" -> cb.notEqual(path.as(LocalDate.class), d);
                    default -> cb.equal(path.as(LocalDate.class), d);
                };
            }
            Instant inst = (Instant) value;
            return switch (op) {
                case ">", "GT" -> cb.greaterThan(path.as(Instant.class), inst);
                case ">=", "GTE" -> cb.greaterThanOrEqualTo(path.as(Instant.class), inst);
                case "<", "LT" -> cb.lessThan(path.as(Instant.class), inst);
                case "<=", "LTE" -> cb.lessThanOrEqualTo(path.as(Instant.class), inst);
                case "!=", "<>" -> cb.notEqual(path.as(Instant.class), inst);
                default -> cb.equal(path.as(Instant.class), inst);
            };
        }
        Number number = (Number) value;
        return switch (op) {
            case "!=", "<>" -> cb.notEqual(path, number);
            case ">", "GT" -> cb.gt(path.as(Number.class), number);
            case ">=", "GTE" -> cb.ge(path.as(Number.class), number);
            case "<", "LT" -> cb.lt(path.as(Number.class), number);
            case "<=", "LTE" -> cb.le(path.as(Number.class), number);
            default -> cb.equal(path, number);
        };
    }

    private static String canonicalField(String key) {
        return switch (key) {
            case "issuetype", "issue_type" -> "issueType";
            case "handlerid", "handler_id", "assignee" -> "assignee";
            case "reporterid", "reporter_id", "reporter" -> "reporter";
            case "categoryid", "category_id", "category" -> "category";
            case "projectid", "project_id", "project" -> "project";
            case "epicid", "epic_id" -> "epicId";
            case "parentissueid", "parent_issue_id" -> "parentIssueId";
            case "storypoints", "story_points" -> "storyPoints";
            case "created", "datesubmitted", "date_submitted" -> "dateSubmitted";
            case "updated", "lastupdated", "last_updated" -> "lastUpdated";
            case "resolveddate", "resolved_date", "resolved" -> "resolvedDate";
            case "closeddate", "closed_date" -> "closedDate";
            case "assigneddate", "assigned_date" -> "assignedDate";
            case "duedate", "due_date" -> "dueDate";
            case "laststatuschange", "last_status_change" -> "lastStatusChange";
            case "release", "fixedinversion", "fixed_in_version" -> "fixedInVersion";
            case "targetversion", "target_version" -> "targetVersion";
            case "externalkey", "external_key" -> "externalKey";
            default -> key;
        };
    }

    private Path<?> pathFor(Root<Issue> root, CriteriaQuery<?> query, CriteriaBuilder cb, String field, String type) {
        return switch (field) {
            case "status" -> root.get("status");
            case "priority" -> root.get("priority");
            case "severity" -> root.get("severity");
            case "issueType" -> root.get("issueType");
            case "resolution" -> root.get("resolution");
            case "assignee" -> root.get("handler").get("id");
            case "reporter" -> root.get("reporter").get("id");
            case "category" -> root.get("category").get("id");
            case "project" -> root.get("project").get("id");
            case "epicId" -> root.get("epicId");
            case "parentIssueId" -> root.get("parentIssue").get("id");
            case "storyPoints" -> root.get("storyPoints");
            case "summary" -> root.get("summary");
            case "description" -> root.get("description");
            case "release" -> root.get("fixedInVersion");
            case "fixedInVersion" -> root.get("fixedInVersion");
            case "targetVersion" -> root.get("targetVersion");
            case "version" -> root.get("version");
            case "os" -> root.get("os");
            case "platform" -> root.get("platform");
            case "dateSubmitted" -> root.get("dateSubmitted");
            case "lastUpdated" -> root.get("lastUpdated");
            case "resolvedDate" -> root.get("resolvedDate");
            case "closedDate" -> root.get("closedDate");
            case "assignedDate" -> root.get("assignedDate");
            case "dueDate" -> root.get("dueDate");
            case "lastStatusChange" -> root.get("lastStatusChange");
            case "externalKey" -> root.get("externalKey");
            default -> throw bad("Unsupported condition field: " + field);
        };
    }

    private static Object parseValue(String raw, String type, String field) {
        String v = raw.trim();
        if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))))
            v = v.substring(1, v.length() - 1);
        try {
            return switch (type) {
                case "number" -> Long.parseLong(v);
                case "date" -> parseDate(v);
                default -> v;
            };
        } catch (NumberFormatException e) {
            throw bad(field + " requires a numeric value");
        }
    }

    public static Instant parseDate(String v) {
        try { return Instant.parse(v); } catch (DateTimeParseException ignored) { }
        try { return OffsetDateTime.parse(v).toInstant(); } catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(v).toInstant(ZoneOffset.UTC); } catch (DateTimeParseException ignored) { }
        try { return LocalDate.parse(v).atStartOfDay().toInstant(ZoneOffset.UTC); }
        catch (DateTimeParseException e) { throw bad("Invalid date value: " + v); }
    }

    private static long parseLong(String v, String field) {
        try { return Long.parseLong(v.trim()); } catch (Exception e) { throw bad(field + " requires a numeric value"); }
    }

    /** Validate criteria before saving a filter or executing a dashboard query. */
    public void validateCriteria(FilterCriteria c) {
        if (c == null) return;
        if (c.status() != null && c.status().stream().anyMatch(v -> v == null || !Lookups.STATUS.containsKey(v)))
            throw bad("Invalid status in filter criteria");
        if (c.issueTypes() != null && c.issueTypes().stream().anyMatch(v -> v == null || !Lookups.ISSUE_TYPE.containsKey(v)))
            throw bad("Invalid issue type in filter criteria");
        if (c.issueType() != null && !Lookups.ISSUE_TYPE.containsKey(c.issueType()))
            throw bad("Invalid issue type in filter criteria");
        if (c.statusCategories() != null && c.statusCategories().stream()
                .anyMatch(s -> s == null || !Set.of("TO_DO", "IN_PROGRESS", "DONE").contains(s.toUpperCase(Locale.ROOT))))
            throw bad("Invalid status category in filter criteria");
        if (c.priority() != null && !Lookups.PRIORITY.containsKey(c.priority())) throw bad("Invalid priority in filter criteria");
        if (c.priorities() != null && c.priorities().stream().anyMatch(v -> v == null || !Lookups.PRIORITY.containsKey(v)))
            throw bad("Invalid priority in filter criteria");
        if (c.severity() != null && !Lookups.SEVERITY.containsKey(c.severity())) throw bad("Invalid severity in filter criteria");
        if (c.severities() != null && c.severities().stream().anyMatch(v -> v == null || !Lookups.SEVERITY.containsKey(v)))
            throw bad("Invalid severity in filter criteria");
        if (c.q() != null && c.q().length() > 500) throw bad("Search text is too long");
        if (c.tag() != null && c.tag().length() > 100) throw bad("Tag is too long");
        if (c.ageReference() != null && !Set.of("CREATED", "LAST_STATUS_CHANGE", "LAST_UPDATED", "DUE_DATE")
                .contains(c.ageReference().toUpperCase(Locale.ROOT))) throw bad("Invalid age reference");
        if (c.ageMinDays() != null && c.ageMinDays() < 0) throw bad("ageMinDays must be >= 0");
        if (c.ageMaxDays() != null && c.ageMaxDays() < 0) throw bad("ageMaxDays must be >= 0");
        if (c.storyPointsMin() != null && c.storyPointsMin() < 0) throw bad("storyPointsMin must be >= 0");
        if (c.storyPointsMax() != null && c.storyPointsMax() < 0) throw bad("storyPointsMax must be >= 0");
        if (c.columns() != null && c.columns().stream().anyMatch(col -> col == null || !allowedColumn(col)))
            throw bad("Invalid result column in filter criteria");
        if (c.conditions() != null) {
            if (c.conditions().size() > 50) throw bad("Too many filter conditions");
            for (QueryCondition cond : c.conditions()) {
                if (cond == null || cond.field() == null || cond.field().isBlank())
                    throw bad("A condition requires a field");
                String lower = cond.field().toLowerCase(Locale.ROOT);
                if (!(lower.startsWith("customfield:") || lower.startsWith("cf:")
                        || CONDITION_FIELDS.containsKey(lower) || CONDITION_FIELDS.containsKey(cond.field())
                        || lower.equals("sprint") || lower.equals("sprintid") || lower.equals("label")))
                    throw bad("Unsupported condition field: " + cond.field());
                if (cond.value() != null && cond.value().length() > 500) throw bad("Condition value is too long");
            }
        }
        if (c.customFields() != null && c.customFields().size() > 30) throw bad("Too many custom field conditions");
    }

    public static boolean allowedColumn(String col) {
        return Set.of("id", "externalKey", "projectName", "issueType", "status", "resolution", "priority",
                "severity", "summary", "description", "handler", "reporter", "category", "storyPoints",
                "parentIssueId", "epicId", "dateSubmitted", "lastUpdated", "resolvedDate", "closedDate",
                "assignedDate", "dueDate", "lastStatusChange", "fixedInVersion", "targetVersion", "tags",
                "acceptanceCriteria").contains(col);
    }
}
