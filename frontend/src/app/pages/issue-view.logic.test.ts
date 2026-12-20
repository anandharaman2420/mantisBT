import { readFileSync } from 'node:fs';
import test from 'node:test';
import assert from 'node:assert/strict';
import { agingReferenceLabel, agingThresholdSummary } from './issue-view.logic.ts';

test('issue aging labels every supported reference type with a readable fallback', () => {
  assert.equal(agingReferenceLabel('CREATED'), 'Created date');
  assert.equal(agingReferenceLabel('LAST_STATUS_CHANGE'), 'Last status change');
  assert.equal(agingReferenceLabel('LAST_UPDATED'), 'Last updated');
  assert.equal(agingReferenceLabel('DUE_DATE'), 'Due date');
  assert.equal(agingReferenceLabel('due_date'), 'Due date');
  assert.equal(agingReferenceLabel(''), 'Created date');
  assert.equal(agingReferenceLabel(null), 'Created date');
});

test('issue aging summarizes project thresholds', () => {
  const summary = agingThresholdSummary({
    warningDays: 8, highDays: 15, criticalDays: 31, reference: 'CREATED',
    issueTypes: [10], priorities: [40, 50, 60], statusCategories: ['TO_DO', 'IN_PROGRESS'],
    includeReopened: true
  });
  assert.match(summary, /Warning 8d/);
  assert.match(summary, /High 15d/);
  assert.match(summary, /Critical 31d/);
  assert.equal(agingThresholdSummary(null), '');
});

test('issue detail loads aging for the specific issue, shows explicit ineligible state and reloads safely', () => {
  const source = readFileSync(new URL('./issue-view.component.ts', import.meta.url), 'utf8');
  assert.match(source, /api\.issueAging\(/);
  assert.doesNotMatch(source, /bugAgingReport\(/);
  assert.match(source, /Not tracked by this project[’']s aging rules\./);
  assert.match(source, /agingRequestSeq/);
  assert.match(source, /agingThresholdSummary\(/);
  assert.match(source, /agingReferenceLabel\(/);
  assert.match(source, /Loading aging/);
  assert.match(source, /retryAging\(/);
});
