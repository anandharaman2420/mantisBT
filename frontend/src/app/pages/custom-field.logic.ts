import type { CustomFieldRuleForm, CustomFieldRuleView } from '../core/models';

export const ALL_ISSUE_TYPES = 0;

/** Convert a persisted rule into the editable shape used by the field workspace. */
export function ruleToForm(r: CustomFieldRuleView): CustomFieldRuleForm {
  return {
    id: r.id,
    issueType: r.issueType,
    required: r.required,
    visible: r.visible,
    editable: r.editable,
    editAccessLevel: r.editAccessLevel,
    sequence: r.sequence,
    defaultValue: r.defaultValue
  };
}

/** Pick the first issue type that has no rule yet, starting with "all issue types". */
export function nextAvailableIssueType(used: number[], supported: number[]): number | null {
  for (const type of [ALL_ISSUE_TYPES, ...supported]) {
    if (!used.includes(type)) return type;
  }
  return null;
}

/** Keep sequences valid before sending them to the rule endpoint. */
export function normalizeRuleSequence(rules: CustomFieldRuleForm[]): CustomFieldRuleForm[] {
  return rules.map((rule, index) => {
    const raw = Number(rule.sequence);
    const sequence = Number.isFinite(raw) && raw >= 0 ? Math.trunc(raw) : index;
    return { ...rule, sequence };
  });
}

/** Mirror the backend validation so users get immediate feedback before saving. */
export function validateRuleDrafts(rules: CustomFieldRuleForm[], supported: number[] = []): string | null {
  const seen = new Set<number>();
  for (const rule of rules) {
    if (rule.issueType !== ALL_ISSUE_TYPES && supported.length && !supported.includes(rule.issueType)) {
      return `Unsupported issue type: ${rule.issueType}`;
    }
    if (seen.has(rule.issueType)) return `Duplicate rule for issue type ${rule.issueType}`;
    seen.add(rule.issueType);
    const sequence = Number(rule.sequence);
    if (rule.sequence !== undefined && rule.sequence !== null && (!Number.isFinite(sequence) || sequence < 0)) {
      return 'Rule order must be zero or greater';
    }
  }
  return null;
}

/** Specific issue-type rules take precedence; the 0 rule is the fallback for all other types. */
export function ruleForIssueType(rules: CustomFieldRuleForm[], issueType: number): CustomFieldRuleForm | null {
  if (!rules.length) return null;
  return rules.find(rule => rule.issueType === issueType)
    ?? rules.find(rule => rule.issueType === ALL_ISSUE_TYPES)
    ?? null;
}
