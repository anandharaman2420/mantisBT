package com.mantis.web;

import com.mantis.dto.Dtos.CustomFieldConfigView;
import com.mantis.dto.Dtos.CustomFieldRuleForm;
import com.mantis.dto.Dtos.CustomFieldRuleView;
import com.mantis.security.CurrentUser;
import com.mantis.service.CustomFieldRuleService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Phase 11: per-issue-type custom field rules and project custom field hierarchy configuration. */
@RestController
@Transactional
public class CustomFieldRuleController {
    private final CustomFieldRuleService rules;
    private final CurrentUser current;

    public CustomFieldRuleController(CustomFieldRuleService rules, CurrentUser current) {
        this.rules = rules;
        this.current = current;
    }

    @GetMapping("/api/custom-fields/{fieldId}/rules")
    @Transactional(readOnly = true)
    public List<CustomFieldRuleView> list(@PathVariable Long fieldId) {
        return rules.list(current.get(), fieldId);
    }

    @PutMapping("/api/custom-fields/{fieldId}/rules")
    public List<CustomFieldRuleView> replace(@PathVariable Long fieldId,
                                             @RequestBody List<CustomFieldRuleForm> forms) {
        return rules.replace(current.get(), fieldId, forms);
    }

    @DeleteMapping("/api/custom-fields/{fieldId}/rules/{ruleId}")
    public void delete(@PathVariable Long fieldId, @PathVariable Long ruleId) {
        rules.delete(current.get(), fieldId, ruleId);
    }

    @GetMapping("/api/projects/{projectId}/custom-field-config")
    @Transactional(readOnly = true)
    public List<CustomFieldConfigView> projectConfig(@PathVariable Long projectId) {
        return rules.projectConfig(current.get(), projectId);
    }
}
