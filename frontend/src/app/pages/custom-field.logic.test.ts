import { readFileSync } from 'node:fs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  ALL_ISSUE_TYPES, nextAvailableIssueType, normalizeRuleSequence, ruleForIssueType, ruleToForm,
  validateRuleDrafts
} from './custom-field.logic.ts';

test('saved custom field rules map into editable drafts without losing behavior', () => {
  const draft = ruleToForm({
    id: 4, fieldId: 9, issueType: 40, required: true, visible: true, editable: false,
    editAccessLevel: 55, sequence: 2, defaultValue: 'epic-default'
  });
  assert.deepEqual(draft, {
    id: 4, issueType: 40, required: true, visible: true, editable: false,
    editAccessLevel: 55, sequence: 2, defaultValue: 'epic-default'
  });
});

test('issue-type rule helpers pick unused types and apply specific rules before the all-types fallback', () => {
  const supported = [10, 20, 30, 40, 50];
  assert.equal(nextAvailableIssueType([], supported), ALL_ISSUE_TYPES);
  assert.equal(nextAvailableIssueType([0, 10, 20], supported), 30);
  assert.equal(nextAvailableIssueType([0, 10, 20, 30, 40, 50], supported), null);

  const rules = [
    { issueType: 30, visible: true, required: false },
    { issueType: ALL_ISSUE_TYPES, visible: true, required: true }
  ];
  assert.equal(ruleForIssueType(rules, 30)?.issueType, 30);
  assert.equal(ruleForIssueType(rules, 40)?.issueType, ALL_ISSUE_TYPES);
  assert.equal(ruleForIssueType(rules, 10)?.issueType, ALL_ISSUE_TYPES);
  assert.equal(ruleForIssueType([{ issueType: 40, visible: true }], 10), null);
});

test('rule draft validation rejects duplicates, unsupported types and invalid order', () => {
  assert.equal(validateRuleDrafts([{ issueType: 40 }, { issueType: 0 }], [10, 20, 30, 40, 50]), null);
  assert.match(validateRuleDrafts([{ issueType: 40 }, { issueType: 40 }], [40]) ?? '', /Duplicate/);
  assert.match(validateRuleDrafts([{ issueType: 99 }], [40]) ?? '', /Unsupported/);
  assert.match(validateRuleDrafts([{ issueType: 40, sequence: -1 }], [40]) ?? '', /zero or greater/);
  assert.deepEqual(
    normalizeRuleSequence([{ issueType: 40, sequence: -2 }, { issueType: 0, sequence: 3.8 }]),
    [{ issueType: 40, sequence: 0 }, { issueType: 0, sequence: 3 }]
  );
});

test('field definitions page loads, edits and saves issue-type rules in the same workspace', () => {
  const source = readFileSync(new URL('./custom-fields.component.ts', import.meta.url), 'utf8');
  assert.match(source, /Issue-type rules/);
  assert.match(source, /loadRules\(/);
  assert.match(source, /customFieldRules\(/);
  assert.match(source, /replaceCustomFieldRules\(/);
  assert.match(source, /nextAvailableIssueType/);
  assert.match(source, /validateRuleDrafts/);
  assert.match(source, /nameError/);
  assert.match(source, /Save Field & Rules/);
  assert.match(source, /Update Field & Rules/);
  assert.doesNotMatch(source, /\[disabled\]="busy \|\| rulesLoading \|\| !f\.name\.trim\(\)"/);
});
