import test from 'node:test';
import assert from 'node:assert/strict';
import {
  canAddIssueToSprint,
  eligibleTargetSprints,
  resolveScrumProjectId,
  swapOrder,
  validateSprintDates
} from '../agile/scrum.logic.ts';
import type { BacklogItemView, ProjectView, SprintSummaryView } from '../core/models.ts';

const proj = (id: number, methodology: number): ProjectView => ({
  id, name: `P${id}`, status: 10, enabled: true, viewState: 10,
  description: '', myAccess: 55, parentId: null, inheritParent: true, methodology
});

test('resolveScrumProjectId prefers current Scrum project and falls back when All Projects selected', () => {
  const scrum1 = proj(1, 20);
  const scrum2 = proj(2, 20);
  const basic = proj(3, 10);

  assert.equal(resolveScrumProjectId(scrum2, [scrum1, scrum2], null), 2);
  assert.equal(resolveScrumProjectId(basic, [scrum1, scrum2], null), null);
  assert.equal(resolveScrumProjectId(null, [scrum1, scrum2], 2), 2);
  assert.equal(resolveScrumProjectId(null, [scrum1, scrum2], 99), 1);
  assert.equal(resolveScrumProjectId(null, [], null), null);
});

test('validateSprintDates enforces endDate after startDate and required dates when starting', () => {
  assert.equal(validateSprintDates(null, null, false), null);
  assert.equal(validateSprintDates(null, null, true), 'Start date and end date are required.');
  assert.equal(validateSprintDates('2026-05-10', '2026-05-10', false), 'End date must be after start date.');
  assert.equal(validateSprintDates('2026-05-10', '2026-05-09', false), 'End date must be after start date.');
  assert.equal(validateSprintDates('2026-05-10', '2026-05-24', true), null);
});

test('swapOrder swaps adjacent items and returns null at boundaries', () => {
  const list = [{ id: 10 }, { id: 20 }, { id: 30 }];
  assert.deepEqual(swapOrder(list, 1, -1), [20, 10, 30]);
  assert.deepEqual(swapOrder(list, 1, 1), [10, 30, 20]);
  assert.equal(swapOrder(list, 0, -1), null);
  assert.equal(swapOrder(list, 2, 1), null);
});

test('canAddIssueToSprint excludes Epics, completed sprints, and items already in target sprint', () => {
  const base: BacklogItemView = {
    id: 1, projectId: 1, projectName: 'P1', summary: 'Item', issueType: 30, typeLabel: 'User Story',
    status: 10, statusLabel: 'new', priority: 30, priorityLabel: 'normal', handler: null, storyPoints: 5,
    parentIssueId: null, parentSummary: null, epicId: null, epicSummary: null, backlogRank: 1,
    dateSubmitted: '', lastUpdated: '', sprint: null
  };
  assert.equal(canAddIssueToSprint(base, 5, 'FUTURE'), true);
  assert.equal(canAddIssueToSprint({ ...base, issueType: 40 }, 5, 'FUTURE'), false);
  assert.equal(canAddIssueToSprint(base, 5, 'COMPLETED'), false);
  assert.equal(canAddIssueToSprint({ ...base, sprint: { id: 5, name: 'S5', status: 'ACTIVE' } }, 5, 'ACTIVE'), false);
  assert.equal(canAddIssueToSprint({ ...base, sprint: { id: 4, name: 'S4', status: 'FUTURE' } }, 5, 'ACTIVE'), true);
});

test('eligibleTargetSprints returns only other FUTURE sprints', () => {
  const mk = (id: number, status: 'FUTURE' | 'ACTIVE' | 'COMPLETED'): SprintSummaryView => ({
    id, projectId: 1, projectName: 'P1', name: `S${id}`, goal: '', startDate: null, endDate: null, status,
    itemCount: 0, totalStoryPoints: 0, completedItemCount: 0, completedStoryPoints: 0,
    createdBy: null, createdAt: '', updatedAt: '', startedAt: null, completedAt: null
  });
  const res = eligibleTargetSprints([mk(1, 'ACTIVE'), mk(2, 'FUTURE'), mk(3, 'COMPLETED'), mk(4, 'FUTURE')], 2);
  assert.deepEqual(res.map(s => s.id), [4]);
});
