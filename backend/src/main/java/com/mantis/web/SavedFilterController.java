package com.mantis.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mantis.domain.Lookups;
import com.mantis.domain.Project;
import com.mantis.domain.SavedFilter;
import com.mantis.domain.User;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.SavedFilterRepository;
import com.mantis.security.CurrentUser;
import com.mantis.security.TenantContext;
import com.mantis.service.AccessService;
import com.mantis.service.Mapper;
import com.mantis.service.OrganizationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** Saved filters / queries for issues (Mantis mantis_filters_table). */
@RestController
@RequestMapping("/api/filters")
@Transactional
public class SavedFilterController {
    private final SavedFilterRepository filters;
    private final CurrentUser current;
    private final AccessService access;
    private final ObjectMapper mapper;
    private final com.mantis.service.FilterService filterService;
    private final com.mantis.service.ProjectConfigService projectConfig;
    private final OrganizationService organizations;
    private final TenantContext tenant;

    public SavedFilterController(SavedFilterRepository filters, CurrentUser current,
                                 AccessService access, ObjectMapper mapper,
                                 com.mantis.service.FilterService filterService,
                                 com.mantis.service.ProjectConfigService projectConfig,
                                 OrganizationService organizations, TenantContext tenant) {
        this.filters = filters;
        this.current = current;
        this.access = access;
        this.mapper = mapper;
        this.filterService = filterService;
        this.projectConfig = projectConfig;
        this.organizations = organizations;
        this.tenant = tenant;
    }

    @GetMapping
    public List<SavedFilterView> list(@RequestParam(required = false) Long projectId) {
        User me = current.get();
        Long organizationId = tenant.requireTenant().organizationId();
        java.util.List<SavedFilterView> out = new java.util.ArrayList<>();
        for (SavedFilter f : filters.findByUserIdAndOrganizationIdOrderByNameAsc(me.getId(), organizationId)) {
            if (projectId == null || f.getProject() == null || f.getProject().getId().equals(projectId))
                out.add(toView(f, me));
        }
        // Phase 11: public filters shared inside a project (legacy unscoped public filters stay private).
        java.util.Map<Long, Integer> levels = access.levels(me);
        Iterable<Long> pids = projectId == null ? levels.keySet() : List.of(projectId);
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (SavedFilter own : filters.findByUserIdAndOrganizationIdOrderByNameAsc(me.getId(), organizationId))
            seen.add(own.getId());
        for (Long pid : pids) {
            if (!levels.containsKey(pid)) continue;
            for (SavedFilter f : filters.findByProjectIdAndIsPublicTrueOrderByNameAsc(pid)) {
                if (seen.add(f.getId())) out.add(toView(f, me));
            }
        }
        out.sort(java.util.Comparator.comparing(SavedFilterView::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    @PostMapping
    public SavedFilterView create(@Valid @RequestBody SavedFilterForm form) {
        User me = current.get();
        validateCriteria(form.criteria());
        Project p = null;
        if (form.projectId() != null) {
            p = access.projectOrThrow(form.projectId());
            access.require(me, p, Lookups.VIEWER);
        }
        if (form.criteria() != null && form.criteria().projectId() != null) {
            Project cp = access.projectOrThrow(form.criteria().projectId());
            access.require(me, cp, Lookups.VIEWER);
            if (p == null) p = cp;
        }

        SavedFilter f = new SavedFilter();
        f.setOrganization(p != null ? p.getOrganization()
                : organizations.requireEnabledOrganization(tenant.requireTenant().organizationId()));
        f.setUser(me);
        f.setProject(p);
        f.setName(form.name().trim());
        f.setPublic(publicAllowed(me, p, form.isPublic()));
        f.setFilterString(toJson(form.criteria()));

        return toView(filters.save(f), me);
    }

    @PutMapping("/{id}")
    public SavedFilterView update(@PathVariable Long id, @Valid @RequestBody SavedFilterForm form) {
        User me = current.get();
        Long organizationId = tenant.requireTenant().organizationId();
        SavedFilter f = filters.findByIdAndUserIdAndOrganizationId(id, me.getId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filter not found"));
        validateCriteria(form.criteria());

        Project p = null;
        if (form.projectId() != null) {
            p = access.projectOrThrow(form.projectId());
            access.require(me, p, Lookups.VIEWER);
        }
        if (form.criteria() != null && form.criteria().projectId() != null) {
            Project cp = access.projectOrThrow(form.criteria().projectId());
            access.require(me, cp, Lookups.VIEWER);
            if (p == null) p = cp;
        }

        f.setOrganization(p != null ? p.getOrganization()
                : organizations.requireEnabledOrganization(organizationId));
        f.setName(form.name().trim());
        f.setProject(p);
        f.setPublic(publicAllowed(me, p, form.isPublic()));
        f.setFilterString(toJson(form.criteria()));

        return toView(f, me);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        User me = current.get();
        Long organizationId = tenant.requireTenant().organizationId();
        SavedFilter f = filters.findByIdAndUserIdAndOrganizationId(id, me.getId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filter not found"));

        filters.delete(f);
    }

    /** Execute any advanced filter criteria with the same visibility rules as the issue list. */
    @PostMapping({"/execute", "/search"})
    public PageResult<IssueSummary> execute(@RequestBody FilterCriteria criteria,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        User me = current.get();
        validateCriteria(criteria == null ? new FilterCriteria(null, null, null, null, null, null, null,
                null, true, null, null, null) : criteria);
        if (criteria != null && criteria.projectId() != null) {
            Project p = access.projectOrThrow(criteria.projectId());
            access.require(me, p, Lookups.VIEWER);
        }
        var result = filterService.search(me, criteria, page, size);
        return new PageResult<>(result.getContent().stream().map(Mapper::summary).toList(),
                result.getTotalElements(), result.getNumber(), result.getSize());
    }

    private boolean publicAllowed(User me, Project p, Boolean requested) {
        if (!Boolean.TRUE.equals(requested) || p == null) return false;
        Object allowed = projectConfig.section(p.getId(),
                com.mantis.service.ProjectConfigService.FILTER).get("allowPublicSharing");
        boolean permitted = allowed == null || Boolean.parseBoolean(String.valueOf(allowed));
        if (!permitted) throw bad("Public filter sharing is disabled for this project");
        return true;
    }

    private SavedFilterView toView(SavedFilter f, User me) {
        FilterCriteria crit = toCriteria(f.getFilterString());
        Long pid = f.getProject() != null ? f.getProject().getId() : null;
        String pname = f.getProject() != null ? f.getProject().getName() : null;
        boolean isPublic = f.isPublic() && pid != null;
        boolean owner = f.getUser() != null && f.getUser().getId().equals(me.getId());
        return new SavedFilterView(f.getId(), f.getName(), pid, pname, Mapper.ref(f.getUser()),
                isPublic, crit, owner, !owner && isPublic);
    }

    private void validateCriteria(FilterCriteria c) {
        if (c == null) throw bad("Filter criteria are required");
        if (c.projectId() != null && c.projectId() <= 0) throw bad("Invalid project in filter criteria");
        if (c.handlerId() != null && c.handlerId() < 0) throw bad("Invalid assignee in filter criteria");
        if (c.reporterId() != null && c.reporterId() <= 0) throw bad("Invalid reporter in filter criteria");
        if (c.categoryId() != null && c.categoryId() <= 0) throw bad("Invalid category in filter criteria");
        if (c.sortBy() != null && !com.mantis.service.FilterService.SORT_FIELDS.contains(c.sortBy()))
            throw bad("Invalid sort field in filter criteria");
        if (c.dir() != null && !c.dir().equalsIgnoreCase("asc") && !c.dir().equalsIgnoreCase("desc"))
            throw bad("Invalid sort direction in filter criteria");
        filterService.validateCriteria(c);
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private String toJson(FilterCriteria c) {
        if (c == null) return "{}";
        try {
            return mapper.writeValueAsString(c);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize saved filter criteria", e);
        }
    }

    private FilterCriteria toCriteria(String json) {
        if (json == null || json.isBlank()) return new FilterCriteria(null, null, null, null, null, null, null, null, true, null, null, null);
        try {
            return mapper.readValue(json, FilterCriteria.class);
        } catch (Exception e) {
            return new FilterCriteria(null, null, null, null, null, null, null, null, true, null, null, null);
        }
    }
}
