package com.mantis.service;

import com.mantis.domain.*;
import com.mantis.dto.Dtos.*;
import com.mantis.repo.CustomFieldProjectRepository;
import com.mantis.repo.CustomFieldValueRepository;
import com.mantis.repo.CustomFieldRuleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

/** Port of Mantis custom_field_api.php: definitions per project, per-issue values, validation, access levels. */
@Service
@Transactional
public class CustomFieldService {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final AccessService access;
    private final CustomFieldProjectRepository links;
    private final CustomFieldValueRepository values;
    private final HistoryService history;
    private final CustomFieldRuleRepository rules;

    public CustomFieldService(CustomFieldProjectRepository links, CustomFieldValueRepository values, HistoryService history,
                              AccessService access, CustomFieldRuleRepository rules) {
        this.links = links; this.values = values; this.history = history; this.access = access;
        this.rules = rules;
    }

    /** The rule that applies to one issue type: a type-specific rule wins over the 0 = all types fallback. */
    public static CustomFieldRule ruleFor(List<CustomFieldRule> fieldRules, int issueType) {
        if (fieldRules == null || fieldRules.isEmpty()) return null;
        CustomFieldRule fallback = null;
        for (CustomFieldRule r : fieldRules) {
            if (r.getIssueType() == issueType) return r;
            if (r.getIssueType() == 0) fallback = r;
        }
        return fallback;
    }

    /** True when an administrator configured rules for the field. A rule list without a match hides the field. */
    private static boolean hasConfiguredRules(List<CustomFieldRule> fieldRules) {
        return fieldRules != null && !fieldRules.isEmpty();
    }

    private Map<Long, List<CustomFieldRule>> rulesByField(List<CustomFieldProject> ls) {
        List<Long> ids = ls.stream().map(l -> l.getField().getId()).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        Map<Long, List<CustomFieldRule>> out = new HashMap<>();
        for (CustomFieldRule r : rules.findByFieldIdIn(ids))
            out.computeIfAbsent(r.getField().getId(), k -> new ArrayList<>()).add(r);
        return out;
    }

    public List<CustomFieldRuleView> views(Long fieldId) {
        return rules.findByFieldId(fieldId).stream().map(CustomFieldService::ruleView).toList();
    }

    public static CustomFieldRuleView ruleView(CustomFieldRule r) {
        return new CustomFieldRuleView(r.getId(), r.getField().getId(), r.getIssueType(), r.isRequired(),
                r.isVisible(), r.isEditable(), r.getEditAccessLevel(), r.getSequence(), r.getDefaultValue());
    }

    /** field links that apply to a project: its own plus those of the parent projects it inherits from (no duplicates) */
    public List<CustomFieldProject> effectiveLinks(Project p) {
        List<CustomFieldProject> out = new ArrayList<>(links.findByProjectIdOrderBySequenceAscIdAsc(p.getId()));
        Set<Long> have = out.stream().map(l -> l.getField().getId()).collect(Collectors.toSet());
        for (Project a : access.inheritedAncestors(p))
            for (CustomFieldProject l : links.findByProjectIdOrderBySequenceAscIdAsc(a.getId()))
                if (have.add(l.getField().getId())) out.add(l);
        return out;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }

    public static List<String> options(CustomField f) {
        if (f.getPossibleValues() == null || f.getPossibleValues().isBlank()) return List.of();
        return Arrays.stream(f.getPossibleValues().split("\\|")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public static CustomFieldView view(CustomField f) {
        return view(f, List.of());
    }

    public static CustomFieldView view(CustomField f, List<Long> projectIds) {
        return new CustomFieldView(f.getId(), f.getName(), f.getType(), f.getPossibleValues(), f.getDefaultValue(),
                f.getValidRegexp(), f.getAccessLevelR(), f.getAccessLevelRw(), f.getLengthMin(), f.getLengthMax(),
                f.isRequireReport(), f.isRequireUpdate(), f.isDisplayReport(), f.isDisplayUpdate(),
                f.isDisplayResolved(), f.isDisplayClosed(), f.isFilterBy(), projectIds == null ? List.of() : projectIds,
                f.getDescription() == null ? "" : f.getDescription());
    }

    // ------------------------------------------------------------------ read side
    /** fields shown on an existing issue (only those the user may read) */
    @Transactional(readOnly = true)
    public List<IssueFieldValue> forIssue(Issue i, int lvl) {
        Map<Long, String> vals = values.findByIssueId(i.getId()).stream()
                .collect(Collectors.toMap(v -> v.getField().getId(), CustomFieldValue::getValue, (a, b) -> a));
        List<CustomFieldProject> ls = effectiveLinks(i.getProject());
        Map<Long, List<CustomFieldRule>> ruleMap = rulesByField(ls);
        List<OrderedField> ordered = new ArrayList<>();
        int idx = 0;
        for (CustomFieldProject l : ls) {
            CustomField f = l.getField();
            idx++;
            if (lvl < f.getAccessLevelR()) continue;
            List<CustomFieldRule> fieldRules = ruleMap.get(f.getId());
            CustomFieldRule r = ruleFor(fieldRules, i.getIssueType());
            if (r == null && hasConfiguredRules(fieldRules)) continue;   // configured for other issue types only
            if (r != null && !r.isVisible()) continue;
            boolean required = r != null ? r.isRequired() : f.isRequireUpdate();
            boolean editable = lvl >= f.getAccessLevelRw()
                    && (r == null ? f.isDisplayUpdate()
                    : (r.isEditable() && (r.getEditAccessLevel() <= 0 || lvl >= r.getEditAccessLevel())));
            int seq = r != null ? r.getSequence() : idx;
            ordered.add(new OrderedField(seq, idx, new IssueFieldValue(f.getId(), f.getName(), f.getType(),
                    vals.getOrDefault(f.getId(), ""), options(f), required, editable)));
        }
        ordered.sort(Comparator.comparingInt(OrderedField::seq).thenComparingInt(OrderedField::idx));
        return ordered.stream().map(OrderedField::value).toList();
    }

    private record OrderedField(int seq, int idx, IssueFieldValue value) {}

    /** fields offered on the "report issue" form, pre-filled with default values */
    @Transactional(readOnly = true)
    public List<IssueFieldValue> forReport(Project p, int lvl) {
        return forReport(p, lvl, Lookups.TYPE_BUG);
    }

    @Transactional(readOnly = true)
    public List<IssueFieldValue> forReport(Project p, int lvl, int issueType) {
        List<CustomFieldProject> ls = effectiveLinks(p);
        Map<Long, List<CustomFieldRule>> ruleMap = rulesByField(ls);
        List<OrderedField> ordered = new ArrayList<>();
        int idx = 0;
        for (CustomFieldProject l : ls) {
            CustomField f = l.getField();
            idx++;
            List<CustomFieldRule> fieldRules = ruleMap.get(f.getId());
            CustomFieldRule r = ruleFor(fieldRules, issueType);
            if (r == null && hasConfiguredRules(fieldRules)) continue;   // configured for other issue types only
            boolean visible = r != null ? r.isVisible() : f.isDisplayReport();
            if (!visible) continue;
            int minEdit = r != null && r.getEditAccessLevel() > 0 ? r.getEditAccessLevel() : 0;
            boolean editable = lvl >= f.getAccessLevelRw()
                    && (r == null ? f.isDisplayReport() : (r.isEditable() && (minEdit <= 0 || lvl >= minEdit)));
            if (!editable) continue;
            String def = r != null && r.getDefaultValue() != null ? r.getDefaultValue()
                    : (f.getDefaultValue() == null ? "" : f.getDefaultValue());
            boolean required = r != null ? r.isRequired() : f.isRequireReport();
            int seq = r != null ? r.getSequence() : idx;
            ordered.add(new OrderedField(seq, idx, new IssueFieldValue(f.getId(), f.getName(), f.getType(), def,
                    options(f), required, editable)));
        }
        ordered.sort(Comparator.comparingInt(OrderedField::seq).thenComparingInt(OrderedField::idx));
        return ordered.stream().map(OrderedField::value).toList();
    }

    /** after an issue moved to another project: drop values of fields that project does not use */
    public void afterMove(Issue i, Project to) {
        Set<Long> linked = effectiveLinks(to).stream()
                .map(l -> l.getField().getId()).collect(Collectors.toSet());
        for (CustomFieldValue v : values.findByIssueId(i.getId()))
            if (!linked.contains(v.getField().getId())) values.delete(v);
    }

    /** copy the values of src to dst (only for fields that the target project uses) */
    public void copyValues(Issue src, Issue dst, Project to) {
        Set<Long> linked = effectiveLinks(to).stream()
                .map(l -> l.getField().getId()).collect(Collectors.toSet());
        for (CustomFieldValue v : values.findByIssueId(src.getId())) {
            if (!linked.contains(v.getField().getId())) continue;
            CustomFieldValue n = new CustomFieldValue();
            n.setField(v.getField()); n.setIssue(dst); n.setValue(v.getValue());
            values.save(n);
        }
    }

    // ------------------------------------------------------------------ write side
    /**
     * Validates and stores the submitted values.
     * @param input fieldId -> value (may be null); only fields linked to the project and writable by the user are touched
     */
    public void apply(User me, Issue i, Map<Long, String> input, boolean creating, int lvl) {
        List<CustomFieldProject> ls = effectiveLinks(i.getProject());
        if (ls.isEmpty()) return;
        Map<Long, List<CustomFieldRule>> ruleMap = rulesByField(ls);
        Map<Long, CustomFieldValue> existing = values.findByIssueId(i.getId()).stream()
                .collect(Collectors.toMap(v -> v.getField().getId(), v -> v, (a, b) -> a));
        Map<Long, String> current = new HashMap<>();
        existing.forEach((k, v) -> current.put(k, v.getValue()));

        for (CustomFieldProject l : ls) {
            CustomField f = l.getField();
            List<CustomFieldRule> fieldRules = ruleMap.get(f.getId());
            CustomFieldRule r = ruleFor(fieldRules, i.getIssueType());
            if (r == null && hasConfiguredRules(fieldRules)) continue;   // configured for other issue types only
            boolean visible = r != null ? r.isVisible() : (creating ? f.isDisplayReport() : true);
            if (!visible) continue;
            int minEdit = r != null && r.getEditAccessLevel() > 0 ? r.getEditAccessLevel() : 0;
            boolean writable = lvl >= f.getAccessLevelRw()
                    && (r == null ? (creating ? f.isDisplayReport() : f.isDisplayUpdate())
                    : (r.isEditable() && (minEdit <= 0 || lvl >= minEdit)));
            if (!writable) continue;
            String nv;
            if (input != null && input.containsKey(f.getId())) nv = input.get(f.getId()) == null ? "" : input.get(f.getId()).trim();
            else if (creating) nv = r != null && r.getDefaultValue() != null ? r.getDefaultValue()
                    : (f.getDefaultValue() == null ? "" : f.getDefaultValue());
            else continue;

            validate(f, nv);
            String old = current.getOrDefault(f.getId(), "");
            if (!old.equals(nv)) {
                CustomFieldValue v = existing.get(f.getId());
                if (v == null) { v = new CustomFieldValue(); v.setField(f); v.setIssue(i); }
                v.setValue(nv);
                values.save(v);
                history.log(me, i, f.getName(), old.isEmpty() ? null : old, nv.isEmpty() ? null : nv);
                current.put(f.getId(), nv);
            }
        }
        // required fields must have a value after the change (issue-type rules override the legacy flags)
        for (CustomFieldProject l : ls) {
            CustomField f = l.getField();
            List<CustomFieldRule> fieldRules = ruleMap.get(f.getId());
            CustomFieldRule r = ruleFor(fieldRules, i.getIssueType());
            if (r == null && hasConfiguredRules(fieldRules)) continue;   // configured for other issue types only
            boolean visible = r != null ? r.isVisible() : (creating ? f.isDisplayReport() : true);
            if (!visible) continue;
            int minEdit = r != null && r.getEditAccessLevel() > 0 ? r.getEditAccessLevel() : 0;
            boolean writable = lvl >= f.getAccessLevelRw()
                    && (r == null ? (creating ? f.isDisplayReport() : f.isDisplayUpdate())
                    : (r.isEditable() && (minEdit <= 0 || lvl >= minEdit)));
            boolean required = r != null ? r.isRequired() : (creating ? f.isRequireReport() : f.isRequireUpdate());
            if ((creating || writable) && required && current.getOrDefault(f.getId(), "").isBlank())
                throw bad("Custom field \"" + f.getName() + "\" is required");
        }
    }

    /** Port of custom_field_validate(): throws 400 when the value does not fit the field definition. */
    public static void validate(CustomField f, String v) {
        if (v == null || v.isEmpty()) return;
        String n = f.getName();
        if (v.length() > 10_000) throw bad("Custom field \"" + n + "\" is too long");
        switch (f.getType()) {
            case CustomField.NUMERIC -> {
                if (!v.matches("-?\\d+")) throw bad("\"" + n + "\" must be a whole number");
                bounds(f, Double.parseDouble(v));
            }
            case CustomField.FLOAT -> {
                try { bounds(f, Double.parseDouble(v)); }
                catch (NumberFormatException e) { throw bad("\"" + n + "\" must be a number"); }
            }
            case CustomField.EMAIL -> { if (!EMAIL.matcher(v).matches()) throw bad("\"" + n + "\" must be an e-mail address"); }
            case CustomField.DATE -> {
                try { LocalDate.parse(v); } catch (DateTimeParseException e) { throw bad("\"" + n + "\" must be a date (yyyy-MM-dd)"); }
            }
            case CustomField.ENUM, CustomField.LIST, CustomField.RADIO -> {
                if (!options(f).contains(v)) throw bad("\"" + n + "\": invalid choice");
            }
            case CustomField.CHECKBOX, CustomField.MULTILIST -> {
                List<String> opts = options(f);
                for (String part : v.split("\\|")) if (!part.isEmpty() && !opts.contains(part)) throw bad("\"" + n + "\": invalid choice");
            }
            default -> {   // string, textarea
                if (f.getLengthMin() > 0 && v.length() < f.getLengthMin()) throw bad("\"" + n + "\" is too short (min " + f.getLengthMin() + ")");
                if (f.getLengthMax() > 0 && v.length() > f.getLengthMax()) throw bad("\"" + n + "\" is too long (max " + f.getLengthMax() + ")");
                if (f.getValidRegexp() != null && !f.getValidRegexp().isBlank()) {
                    try { if (!v.matches(f.getValidRegexp())) throw bad("\"" + n + "\" has an invalid format"); }
                    catch (PatternSyntaxException e) { /* broken admin regexp: do not block users */ }
                }
            }
        }
    }

    private static void bounds(CustomField f, double d) {
        if (f.getLengthMin() != 0 && d < f.getLengthMin()) throw bad("\"" + f.getName() + "\" must be at least " + f.getLengthMin());
        if (f.getLengthMax() != 0 && d > f.getLengthMax()) throw bad("\"" + f.getName() + "\" must be at most " + f.getLengthMax());
    }
}
