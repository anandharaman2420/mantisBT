package com.mantis.web;

import com.mantis.domain.Issue;
import com.mantis.dto.Dtos.IssueAuditView;
import com.mantis.security.CurrentUser;
import com.mantis.service.IssueAuditService;
import com.mantis.service.IssueService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Phase 11: real-history audit timestamps/users for one issue. */
@RestController
@RequestMapping("/api/issues/{issueId}/audit")
@Transactional(readOnly = true)
public class IssueAuditController {
    private final IssueService issueService;
    private final IssueAuditService audit;
    private final CurrentUser current;

    public IssueAuditController(IssueService issueService, IssueAuditService audit, CurrentUser current) {
        this.issueService = issueService;
        this.audit = audit;
        this.current = current;
    }

    @GetMapping
    public IssueAuditView audit(@PathVariable Long issueId) {
        Issue issue = issueService.getVisible(current.get(), issueId);
        return audit.view(issue);
    }
}
