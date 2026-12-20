package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.IssueRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Phase 11 configurable bug aging. Thresholds, reference timestamp, eligible issue types,
 * priorities and status categories all come from the project configuration - nothing is
 * hardcoded. The report is filtered/paginated in the database using the same reference column
 * that is stored on the issue, so it does not load every issue into memory.
 */
@Service
@Transactional(readOnly = true)
public class BugAgingService {
    public static final String NORMAL = "NORMAL", WARNING = "WARNING", HIGH = "HIGH", CRITICAL = "CRITICAL";
    private static final Set<String> LEVELS = Set.of(NORMAL, WARNING, HIGH, CRITICAL);

    private final ProjectConfigService config;
    private final IssueService issueService;
    private final IssueRepository issues;
    private final AccessService access;

    public BugAgingService(ProjectConfigService config, IssueService issueService,
                           IssueRepository issues, AccessService access) {
        this.config = config; this.issueService = issueService; this.issues = issues; this.access = access;
    }

    public BugAgingConfig configFor(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        return config.bugAgingConfigForProject(p);
    }

    public BugAgingConfig updateConfig(User me, Long projectId, BugAgingConfig form) {
        return config.updateBugAgingConfig(me, projectId, form);
    }

    public static Instant referenceDate(Issue i, BugAgingConfig cfg) {
        String ref = cfg.reference() == null ? "CREATED" : cfg.reference().toUpperCase(Locale.ROOT);
        return switch (ref) {
            case "LAST_STATUS_CHANGE" -> i.getLastStatusChange() != null ? i.getLastStatusChange() : i.getDateSubmitted();
            case "LAST_UPDATED" -> i.getLastUpdated() != null ? i.getLastUpdated() : i.getDateSubmitted();
            case "DUE_DATE" -> i.getDueDate() != null
                    ? i.getDueDate().atStartOfDay(java.time.ZoneOffset.UTC).toInstant() : i.getDateSubmitted();
            default -> i.getDateSubmitted();
        };
    }

    public static int ageDays(Instant reference, Instant now) {
        if (reference == null) return 0;
        long days = Duration.between(reference, now).toDays();
        return (int) Math.max(0, days);
    }

    public static String levelFor(int ageDays, BugAgingConfig cfg) {
        if (ageDays < cfg.warningDays()) return NORMAL;
        if (ageDays < cfg.highDays()) return WARNING;
        if (ageDays < cfg.criticalDays()) return HIGH;
        return CRITICAL;
    }

    /**
     * Aging for one visible issue using the same project configuration, eligibility rules and
     * age/level calculation as the project report.
     */
    public IssueAgingView issueAging(User me, Long issueId) {
        Issue i = issueService.getVisible(me, issueId);
        Project p = i.getProject();
        BugAgingConfig cfg = config.bugAgingConfigForProject(p);
        Set<Integer> allowedStatuses = allowedStatuses(p.getId(), cfg);
        if (!isEligible(i, allowedStatuses, cfg)) {
            return new IssueAgingView(i.getId(), p.getId(), false, null, null,
                    i.getDueDate(), null, cfg);
        }
        Instant ref = referenceDate(i, cfg);
        int age = ageDays(ref, Instant.now());
        return new IssueAgingView(i.getId(), p.getId(), true, levelFor(age, cfg), age,
                i.getDueDate(), ref, cfg);
    }

    private Set<Integer> allowedStatuses(Long projectId, BugAgingConfig cfg) {
        Map<Integer, StatusCategory> categories = config.effectiveStatusCategories(projectId);
        Set<Integer> allowedStatuses = new LinkedHashSet<>();
        for (Map.Entry<Integer, StatusCategory> e : categories.entrySet()) {
            if (cfg.statusCategories() == null || cfg.statusCategories().isEmpty()
                    || cfg.statusCategories().contains(e.getValue().name())) {
                allowedStatuses.add(e.getKey());
            }
        }
        if (allowedStatuses.isEmpty()) allowedStatuses.addAll(Lookups.STATUS.keySet());
        return allowedStatuses;
    }

    /** Same eligibility rules as the report query: issue type, priority, status category and reopened filter. */
    public static boolean isEligible(Issue i, Set<Integer> allowedStatuses, BugAgingConfig cfg) {
        if (cfg.issueTypes() != null && !cfg.issueTypes().isEmpty()
                && !cfg.issueTypes().contains(i.getIssueType())) return false;
        if (cfg.priorities() != null && !cfg.priorities().isEmpty()
                && !cfg.priorities().contains(i.getPriority())) return false;
        if (!allowedStatuses.contains(i.getStatus())) return false;
        if (Boolean.FALSE.equals(cfg.includeReopened())
                && i.getResolution() == Lookups.RES_REOPENED) return false;
        return true;
    }

    public BugAgingReport report(User me, Long projectId, String level, String issueType, String assignee,
                                 int page, int size) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.VIEWER);
        BugAgingConfig cfg = config.bugAgingConfigForProject(p);
        Instant now = Instant.now();
        Set<Integer> allowedStatuses = allowedStatuses(projectId, cfg);

        String wantedLevel = level == null || level.isBlank() ? null : level.trim().toUpperCase(Locale.ROOT);
        if (wantedLevel != null && !LEVELS.contains(wantedLevel))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid aging level: " + level);
        Integer wantedType = parseNullableInt(issueType);
        Integer wantedAssignee = parseNullableInt(assignee);
        if (wantedType != null && !Lookups.ISSUE_TYPE.containsKey(wantedType))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid issue type: " + issueType);

        String reference = cfg.reference() == null ? "CREATED" : cfg.reference().toUpperCase(Locale.ROOT);
        boolean dueDateReference = "DUE_DATE".equals(reference);
        String referenceProperty = switch (reference) {
            case "LAST_STATUS_CHANGE" -> "lastStatusChange";
            case "LAST_UPDATED" -> "lastUpdated";
            case "DUE_DATE" -> "dueDate";
            default -> "dateSubmitted";
        };
        Specification<Issue> base = issueService.visibleIssues(me, projectId);
        if (base == null) return new BugAgingReport(projectId, cfg, 0, emptyLevels(), List.of(), page, size);
        Instant nowRef = now;
        Specification<Issue> extra = (root, q, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (wantedType != null) ps.add(cb.equal(root.get("issueType"), wantedType));
            else if (cfg.issueTypes() != null && !cfg.issueTypes().isEmpty()) ps.add(root.get("issueType").in(cfg.issueTypes()));
            if (cfg.priorities() != null && !cfg.priorities().isEmpty())
                ps.add(root.get("priority").in(cfg.priorities()));
            ps.add(root.get("status").in(allowedStatuses));
            // Reopened issues are unresolved (status below resolved) and stay in the configured
            // unresolved categories. When includeReopened is explicitly false, exclude them.
            if (Boolean.FALSE.equals(cfg.includeReopened()))
                ps.add(cb.notEqual(root.get("resolution"), Lookups.RES_REOPENED));
            if (wantedLevel != null) {
                if (dueDateReference) {
                    java.time.LocalDate today = nowRef.atZone(java.time.ZoneOffset.UTC).toLocalDate();
                    java.time.LocalDate warningCut = today.minusDays(cfg.warningDays());
                    java.time.LocalDate highCut = today.minusDays(cfg.highDays());
                    java.time.LocalDate criticalCut = today.minusDays(cfg.criticalDays());
                    jakarta.persistence.criteria.Expression<java.time.LocalDate> due =
                            root.get("dueDate").as(java.time.LocalDate.class);
                    switch (wantedLevel) {
                        case WARNING -> ps.add(cb.and(cb.lessThanOrEqualTo(due, warningCut),
                                cb.greaterThan(due, highCut)));
                        case HIGH -> ps.add(cb.and(cb.lessThanOrEqualTo(due, highCut),
                                cb.greaterThan(due, criticalCut)));
                        case CRITICAL -> ps.add(cb.lessThanOrEqualTo(due, criticalCut));
                        default -> ps.add(cb.greaterThan(due, warningCut));
                    }
                } else {
                    Instant warningCut = nowRef.minus(Duration.ofDays(cfg.warningDays()));
                    Instant highCut = nowRef.minus(Duration.ofDays(cfg.highDays()));
                    Instant criticalCut = nowRef.minus(Duration.ofDays(cfg.criticalDays()));
                    switch (wantedLevel) {
                        case WARNING -> ps.add(cb.and(cb.lessThanOrEqualTo(root.get(referenceProperty), warningCut),
                                cb.greaterThan(root.get(referenceProperty), highCut)));
                        case HIGH -> ps.add(cb.and(cb.lessThanOrEqualTo(root.get(referenceProperty), highCut),
                                cb.greaterThan(root.get(referenceProperty), criticalCut)));
                        case CRITICAL -> ps.add(cb.lessThanOrEqualTo(root.get(referenceProperty), criticalCut));
                        default -> ps.add(cb.greaterThan(root.get(referenceProperty), warningCut));
                    }
                }
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Page<Issue> result = issues.findAll(base.and(extra), PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Direction.ASC, referenceProperty).and(Sort.by(Sort.Direction.ASC, "id"))));

        Map<String, Long> byLevel = emptyLevels();
        List<BugAgingItem> items = new ArrayList<>();
        for (Issue i : result.getContent()) {
            Instant ref = referenceDate(i, cfg);
            int age = ageDays(ref, now);
            String lvl = levelFor(age, cfg);
            byLevel.merge(lvl, 1L, Long::sum);
            items.add(new BugAgingItem(i.getId(), i.getSummary(), i.getIssueType(),
                    IssueService.typeLabel(i.getIssueType()), i.getStatus(),
                    Lookups.label(Lookups.STATUS, i.getStatus()), i.getPriority(),
                    Lookups.label(Lookups.PRIORITY, i.getPriority()),
                    i.getHandler() == null ? null : i.getHandler().getUsername(),
                    age, lvl, i.getDueDate(), ref));
        }
        return new BugAgingReport(projectId, cfg, (int) result.getTotalElements(), byLevel, items, safePage, safeSize);
    }

    private static Map<String, Long> emptyLevels() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put(NORMAL, 0L); m.put(WARNING, 0L); m.put(HIGH, 0L); m.put(CRITICAL, 0L);
        return m;
    }

    private static Integer parseNullableInt(String s) {
        if (s == null || s.isBlank()) return null;
        try { return Integer.valueOf(s.trim()); }
        catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a number: " + s); }
    }
}
