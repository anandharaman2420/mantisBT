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
import com.mantis.service.AccessService;
import com.mantis.service.Mapper;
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

    public SavedFilterController(SavedFilterRepository filters, CurrentUser current,
                                 AccessService access, ObjectMapper mapper) {
        this.filters = filters;
        this.current = current;
        this.access = access;
        this.mapper = mapper;
    }

    @GetMapping
    public List<SavedFilterView> list(@RequestParam(required = false) Long projectId) {
        User me = current.get();
        return filters.findByUserIdOrderByNameAsc(me.getId()).stream()
                .filter(f -> projectId == null || f.getProject() == null || f.getProject().getId().equals(projectId))
                .map(this::toView)
                .toList();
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

        SavedFilter f = new SavedFilter();
        f.setUser(me);
        f.setProject(p);
        f.setName(form.name().trim());
        f.setPublic(false);
        f.setFilterString(toJson(form.criteria()));

        return toView(filters.save(f));
    }

    @PutMapping("/{id}")
    public SavedFilterView update(@PathVariable Long id, @Valid @RequestBody SavedFilterForm form) {
        User me = current.get();
        SavedFilter f = filters.findByIdAndUserId(id, me.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filter not found"));
        validateCriteria(form.criteria());

        Project p = null;
        if (form.projectId() != null) {
            p = access.projectOrThrow(form.projectId());
            access.require(me, p, Lookups.VIEWER);
        }

        f.setName(form.name().trim());
        f.setProject(p);
        f.setPublic(false);
        f.setFilterString(toJson(form.criteria()));

        return toView(f);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        User me = current.get();
        SavedFilter f = filters.findByIdAndUserId(id, me.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Filter not found"));

        filters.delete(f);
    }

    private SavedFilterView toView(SavedFilter f) {
        FilterCriteria crit = toCriteria(f.getFilterString());
        Long pid = f.getProject() != null ? f.getProject().getId() : null;
        String pname = f.getProject() != null ? f.getProject().getName() : null;
        return new SavedFilterView(f.getId(), f.getName(), pid, pname, Mapper.ref(f.getUser()), false, crit);
    }

    private void validateCriteria(FilterCriteria c) {
        if (c == null) throw bad("Filter criteria are required");
        if (c.projectId() != null && c.projectId() <= 0) throw bad("Invalid project in filter criteria");
        if (c.handlerId() != null && c.handlerId() < 0) throw bad("Invalid assignee in filter criteria");
        if (c.reporterId() != null && c.reporterId() <= 0) throw bad("Invalid reporter in filter criteria");
        if (c.categoryId() != null && c.categoryId() <= 0) throw bad("Invalid category in filter criteria");
        if (c.q() != null && c.q().length() > 500) throw bad("Search text is too long");
        if (c.tag() != null && c.tag().length() > 100) throw bad("Tag is too long");
        if (c.status() != null && c.status().stream().anyMatch(v -> !Lookups.STATUS.containsKey(v)))
            throw bad("Invalid status in filter criteria");
        if (c.priority() != null && !Lookups.PRIORITY.containsKey(c.priority()))
            throw bad("Invalid priority in filter criteria");
        if (c.severity() != null && !Lookups.SEVERITY.containsKey(c.severity()))
            throw bad("Invalid severity in filter criteria");
        if (c.sortBy() != null && !List.of("id", "lastUpdated", "dateSubmitted", "priority", "severity", "status", "summary").contains(c.sortBy()))
            throw bad("Invalid sort field in filter criteria");
        if (c.dir() != null && !c.dir().equalsIgnoreCase("asc") && !c.dir().equalsIgnoreCase("desc"))
            throw bad("Invalid sort direction in filter criteria");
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
