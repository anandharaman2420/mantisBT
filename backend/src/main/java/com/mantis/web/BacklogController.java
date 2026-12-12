package com.mantis.web;

import com.mantis.dto.Dtos.BacklogItemView;
import com.mantis.dto.Dtos.BacklogReorderForm;
import com.mantis.security.CurrentUser;
import com.mantis.service.BacklogService;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Phase 8: Product Backlog endpoints for Scrum projects. */
@RestController
@RequestMapping("/api/projects/{projectId}/backlog")
@Transactional
public class BacklogController {
    private final BacklogService backlog;
    private final CurrentUser current;

    public BacklogController(BacklogService backlog, CurrentUser current) {
        this.backlog = backlog;
        this.current = current;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<BacklogItemView> list(
            @PathVariable Long projectId,
            @RequestParam(required = false) Integer issueType,
            @RequestParam(required = false) Long epicId,
            @RequestParam(required = false) Integer priority,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Long handlerId,
            @RequestParam(required = false) String q,
            @RequestParam(required = false, defaultValue = "rank") String sortBy,
            @RequestParam(required = false, defaultValue = "asc") String dir,
            @RequestParam(required = false, defaultValue = "false") boolean includeSubtasks) {
        return backlog.list(current.get(), projectId, issueType, epicId, priority, status, handlerId,
                q, sortBy, dir, includeSubtasks);
    }

    @PutMapping("/reorder")
    public List<BacklogItemView> reorder(
            @PathVariable Long projectId,
            @Valid @RequestBody BacklogReorderForm form) {
        return backlog.reorder(current.get(), projectId, form.issueIds());
    }
}
