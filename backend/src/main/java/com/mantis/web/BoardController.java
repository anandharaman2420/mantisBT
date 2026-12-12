package com.mantis.web;

import com.mantis.dto.Dtos.KanbanBoardView;
import com.mantis.dto.Dtos.ScrumBoardView;
import com.mantis.dto.Dtos.WipLimitForm;
import com.mantis.security.CurrentUser;
import com.mantis.service.BoardService;
import jakarta.validation.Valid;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** Phase 9: Scrum Board and Kanban Board endpoints. */
@RestController
@RequestMapping("/api/projects/{projectId}")
@Transactional
public class BoardController {
    private final BoardService boards;
    private final CurrentUser current;

    public BoardController(BoardService boards, CurrentUser current) {
        this.boards = boards;
        this.current = current;
    }

    @GetMapping("/scrum-board")
    @Transactional(readOnly = true)
    public ScrumBoardView scrumBoard(
            @PathVariable Long projectId,
            @RequestParam(required = false) Integer issueType,
            @RequestParam(required = false) Long handlerId,
            @RequestParam(required = false) Integer priority,
            @RequestParam(required = false) String q) {
        return boards.scrumBoard(current.get(), projectId, issueType, handlerId, priority, q);
    }

    @GetMapping("/kanban-board")
    @Transactional(readOnly = true)
    public KanbanBoardView kanbanBoard(
            @PathVariable Long projectId,
            @RequestParam(required = false) Integer issueType,
            @RequestParam(required = false) Long handlerId,
            @RequestParam(required = false) Integer priority,
            @RequestParam(required = false) String q) {
        return boards.kanbanBoard(current.get(), projectId, issueType, handlerId, priority, q);
    }

    @PutMapping("/kanban-board/wip-limits")
    public KanbanBoardView updateWipLimits(
            @PathVariable Long projectId,
            @Valid @RequestBody WipLimitForm form) {
        return boards.updateWipLimits(current.get(), projectId, form);
    }
}
