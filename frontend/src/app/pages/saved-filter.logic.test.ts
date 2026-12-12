import { test } from 'node:test';
import assert from 'node:assert/strict';
import type { FilterCriteria } from '../core/models.ts';
import { buildSavedFilterForm, canSubmitSavedFilter, restoreFilterCriteria } from './saved-filter.logic.ts';

test('restores every saved issue criterion and copies the status list', () => {
  const criteria: FilterCriteria = {
    q: 'crash', status: [10, 80], priority: 50, severity: 80, tag: 'urgent',
    reporterId: 7, categoryId: 8, handlerId: 0, hideClosed: false, sortBy: 'priority', dir: 'asc'
  };
  const restored = restoreFilterCriteria(criteria);
  assert.deepEqual(restored, criteria);
  assert.notEqual(restored.status, criteria.status);
  restored.status?.push(90);
  assert.deepEqual(criteria.status, [10, 80]);
});

test('missing criteria restore to the custom filter defaults', () => {
  assert.deepEqual(restoreFilterCriteria({}), { q: '', status: [], hideClosed: true });
});

test('save and update are disabled while pending or with an invalid name', () => {
  assert.equal(canSubmitSavedFilter('My filter', false), true);
  assert.equal(canSubmitSavedFilter('  ', false), false);
  assert.equal(canSubmitSavedFilter('x'.repeat(65), false), false);
  assert.equal(canSubmitSavedFilter('My filter', true), false);
});

test('save and update payloads retain every current criterion and trim the filter name', () => {
  const criteria: FilterCriteria = {
    projectId: 3, q: 'ISS-42', status: [10, 80], priority: 50, severity: 80, tag: ' urgent ',
    reporterId: 7, categoryId: 8, handlerId: 0, hideClosed: false, sortBy: 'priority', dir: 'asc'
  };
  const form = buildSavedFilterForm('  Critical issues  ', 3, criteria);
  assert.equal(form.name, 'Critical issues');
  assert.equal(form.projectId, 3);
  assert.deepEqual(form.criteria, criteria);
  assert.notEqual(form.criteria.status, criteria.status);
});
