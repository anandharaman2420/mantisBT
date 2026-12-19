package com.mantis.web;

import com.mantis.dto.Dtos.*;
import com.mantis.security.CurrentUser;
import com.mantis.service.BoardConfigService;
import com.mantis.service.BugAgingService;
import com.mantis.service.ProjectConfigService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Phase 11: project configuration, board columns and bug aging endpoints. */
@RestController
@RequestMapping("/api/projects/{projectId}")
@Transactional
public class ProjectConfigController {
    private final ProjectConfigService config;
    private final BoardConfigService boardConfig;
    private final BugAgingService bugAging;
    private final CurrentUser current;

    public ProjectConfigController(ProjectConfigService config, BoardConfigService boardConfig,
                                   BugAgingService bugAging, CurrentUser current) {
        this.config = config;
        this.boardConfig = boardConfig;
        this.bugAging = bugAging;
        this.current = current;
    }

    // ------------------------------------------------------------------ project configuration

    @GetMapping("/config")
    @Transactional(readOnly = true)
    public ProjectConfigView view(@PathVariable Long projectId) {
        return config.view(current.get(), projectId);
    }

    @GetMapping("/config/history")
    @Transactional(readOnly = true)
    public List<ProjectConfigHistoryView> history(@PathVariable Long projectId) {
        return config.history(current.get(), projectId);
    }

    @GetMapping("/config/{section}")
    @Transactional(readOnly = true)
    public Map<String, Object> section(@PathVariable Long projectId, @PathVariable String section) {
        // view() enforces project visibility; section() itself is an internal helper
        config.view(current.get(), projectId);
        return config.section(projectId, section);
    }

    @PutMapping("/config/{section}")
    public Map<String, Object> updateSection(@PathVariable Long projectId, @PathVariable String section,
                                             @RequestBody Map<String, Object> body) {
        Map<String, Object> payload = body;
        if (body != null && body.size() == 1 && body.get("config") instanceof Map<?, ?> m) {
            @SuppressWarnings("unchecked")
            Map<String, Object> inner = (Map<String, Object>) m;
            payload = inner;
        }
        return config.updateSection(current.get(), projectId, section, payload);
    }

    // ------------------------------------------------------------------ board configuration

    @GetMapping("/board-config")
    @Transactional(readOnly = true)
    public BoardConfigView boardConfig(@PathVariable Long projectId,
                                       @RequestParam(required = false) String boardType,
                                       @RequestParam(defaultValue = "false") boolean personal) {
        return boardConfig.view(current.get(), projectId, boardType, personal);
    }

    @PutMapping("/board-config")
    public BoardConfigView updateBoardConfig(@PathVariable Long projectId,
                                             @RequestParam(required = false) String boardType,
                                             @RequestParam(defaultValue = "false") boolean personal,
                                             @RequestBody BoardConfigForm form) {
        return boardConfig.update(current.get(), projectId, boardType, personal, form);
    }

    // ------------------------------------------------------------------ bug aging

    @GetMapping("/bug-aging/config")
    @Transactional(readOnly = true)
    public BugAgingConfig bugAgingConfig(@PathVariable Long projectId) {
        return bugAging.configFor(current.get(), projectId);
    }

    @PutMapping("/bug-aging/config")
    public BugAgingConfig updateBugAgingConfig(@PathVariable Long projectId,
                                               @RequestBody BugAgingConfig form) {
        return bugAging.updateConfig(current.get(), projectId, form);
    }

    @GetMapping("/bug-aging/report")
    @Transactional(readOnly = true)
    public BugAgingReport bugAgingReport(@PathVariable Long projectId,
                                         @RequestParam(required = false) String level,
                                         @RequestParam(required = false) String issueType,
                                         @RequestParam(required = false) String assignee,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "50") int size) {
        return bugAging.report(current.get(), projectId, level, issueType, assignee, page, size);
    }
}
