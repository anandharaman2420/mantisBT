package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.CustomFieldProjectRepository;
import com.mantis.repo.CustomFieldRepository;
import com.mantis.repo.CustomFieldRuleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/** Phase 11 per-issue-type custom field rules (required / visible / editable / order / role). */
@Service
@Transactional
public class CustomFieldRuleService {
    private final CustomFieldRepository fields;
    private final CustomFieldRuleRepository rules;
    private final CustomFieldProjectRepository links;
    private final CustomFieldService fieldService;
    private final AccessService access;

    public CustomFieldRuleService(CustomFieldRepository fields, CustomFieldRuleRepository rules,
                                  CustomFieldProjectRepository links, CustomFieldService fieldService,
                                  AccessService access) {
        this.fields = fields; this.rules = rules; this.links = links;
        this.fieldService = fieldService; this.access = access;
    }

    private static ResponseStatusException bad(String m) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, m);
    }

    @Transactional(readOnly = true)
    public List<CustomFieldRuleView> list(User me, Long fieldId) {
        if (me.getAccessLevel() < Lookups.DEVELOPER)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
        if (!fields.existsById(fieldId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Custom field not found");
        return rules.findByFieldId(fieldId).stream().sorted(Comparator.comparingInt(CustomFieldRule::getIssueType)
                .thenComparingInt(CustomFieldRule::getSequence)).map(CustomFieldService::ruleView).toList();
    }

    public List<CustomFieldRuleView> replace(User me, Long fieldId, List<CustomFieldRuleForm> forms) {
        access.requireAdmin(me);
        CustomField field = fields.findById(fieldId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Custom field not found"));
        if (forms == null) forms = List.of();
        if (forms.size() > Lookups.ISSUE_TYPE.size() + 1) throw bad("Too many issue type rules");
        Set<Integer> types = new HashSet<>();
        List<CustomFieldRule> toSave = new ArrayList<>();
        for (CustomFieldRuleForm f : forms) {
            if (f == null) throw bad("Rule is required");
            int type = f.issueType() == null ? 0 : f.issueType();
            if (type != 0 && !Lookups.ISSUE_TYPE.containsKey(type)) throw bad("Invalid issue type: " + type);
            if (!types.add(type)) throw bad("Duplicate rule for issue type: " + type);
            int editLevel = f.editAccessLevel() == null ? 0 : f.editAccessLevel();
            if (editLevel != 0 && (!Lookups.ACCESS.containsKey(editLevel) || editLevel < Lookups.VIEWER))
                throw bad("Invalid edit access level: " + editLevel);
            int sequence = f.sequence() == null ? 0 : f.sequence();
            if (sequence < 0) throw bad("Sequence must be >= 0");
            if (f.defaultValue() != null) {
                String def = f.defaultValue().trim();
                if (def.length() > 10_000) throw bad("Default value is too long");
                try { CustomFieldService.validate(field, def); }
                catch (ResponseStatusException e) { throw bad("Invalid default value: " + e.getReason()); }
            }
            CustomFieldRule r = f.id() == null ? new CustomFieldRule() : rules.findById(f.id()).orElse(new CustomFieldRule());
            if (r.getField() != null && !r.getField().getId().equals(fieldId)) throw bad("Rule does not belong to this field");
            r.setField(field);
            r.setIssueType(type);
            r.setRequired(Boolean.TRUE.equals(f.required()));
            r.setVisible(f.visible() == null || f.visible());
            r.setEditable(f.editable() == null || f.editable());
            r.setEditAccessLevel(editLevel);
            r.setSequence(sequence);
            r.setDefaultValue(f.defaultValue() == null ? null : f.defaultValue().trim());
            toSave.add(r);
        }
        rules.deleteByFieldId(fieldId);
        rules.flush();
        rules.saveAll(toSave);
        return toSave.stream().map(CustomFieldService::ruleView).toList();
    }

    public void delete(User me, Long fieldId, Long ruleId) {
        access.requireAdmin(me);
        CustomFieldRule r = rules.findById(ruleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found"));
        if (!r.getField().getId().equals(fieldId)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Rule not found");
        rules.delete(r);
    }

    @Transactional(readOnly = true)
    public List<CustomFieldConfigView> projectConfig(User me, Long projectId) {
        Project p = access.projectOrThrow(projectId);
        access.require(me, p, Lookups.MANAGER);
        List<CustomFieldProject> ls = fieldService.effectiveLinks(p);
        if (ls.isEmpty()) return List.of();
        List<Long> ids = ls.stream().map(l -> l.getField().getId()).toList();
        Map<Long, List<CustomFieldRule>> byField = new HashMap<>();
        for (CustomFieldRule r : rules.findByFieldIdIn(ids))
            byField.computeIfAbsent(r.getField().getId(), k -> new ArrayList<>()).add(r);
        List<CustomFieldConfigView> out = new ArrayList<>();
        for (CustomFieldProject l : ls) {
            CustomField f = l.getField();
            List<CustomFieldRuleView> ruleViews = byField.getOrDefault(f.getId(), List.of()).stream()
                    .sorted(Comparator.comparingInt(CustomFieldRule::getIssueType)
                            .thenComparingInt(CustomFieldRule::getSequence))
                    .map(CustomFieldService::ruleView).toList();
            out.add(new CustomFieldConfigView(f.getId(), f.getName(),
                    f.getDescription() == null ? "" : f.getDescription(), f.getType(), f.getPossibleValues(),
                    f.getDefaultValue(), f.getAccessLevelR(), f.getAccessLevelRw(), f.isFilterBy(), ruleViews));
        }
        return out;
    }
}
