import test from 'node:test';
import assert from 'node:assert/strict';
import {
  canMoveCard,
  groupItemsByStatus,
  isWipExceeded,
  resolveMethodologyProjectId
} from '../agile/board.logic.ts';
import type { BacklogItemView, BoardColumnView, ProjectView } from '../core/models.ts';

const proj = (id: number, methodology: number): ProjectView => ({
  id, name: `P${id}`, status: 10, enabled: true, viewState: 10,
  description: '', myAccess: 55, parentId: null, inheritParent: true, methodology
});

const item = (id: number, status: number): BacklogItemView => ({
  id, projectId: 1, projectName: 'P1', summary: `Issue ${id}`, issueType: 30, typeLabel: 'User Story',
  status, statusLabel: String(status), priority: 30, priorityLabel: 'normal', handler: null, storyPoints: 3,
  parentIssueId: null, parentSummary: null, epicId: null, epicSummary: null, backlogRank: null,
  dateSubmitted: '', lastUpdated: '', sprint: null
});

test('resolveMethodologyProjectId matches current project methodology or falls back', () => {
  const k1 = proj(10, 30);
  const k2 = proj(11, 30);
  const s1 = proj(12, 20);

  assert.equal(resolveMethodologyProjectId(k2, [k1, k2], null), 11);
  assert.equal(resolveMethodologyProjectId(s1, [k1, k2], null), null);
  assert.equal(resolveMethodologyProjectId(null, [k1, k2], 11), 11);
  assert.equal(resolveMethodologyProjectId(null, [k1, k2], 999), 10);
  assert.equal(resolveMethodologyProjectId(null, [], null), null);
});

test('groupItemsByStatus places items into matching status columns', () => {
  const cols: BoardColumnView[] = [
    { status: 10, label: 'new', count: 1, wipLimit: null },
    { status: 50, label: 'assigned', count: 2, wipLimit: 1 },
    { status: 80, label: 'resolved', count: 0, wipLimit: null }
  ];
  const grouped = groupItemsByStatus(cols, [item(1, 10), item(2, 50), item(3, 50)]);
  assert.equal(grouped[0].items.length, 1);
  assert.equal(grouped[1].items.length, 2);
  assert.equal(grouped[2].items.length, 0);
  assert.equal(isWipExceeded(cols[1], grouped[1].items.length), true);
  assert.equal(isWipExceeded(cols[0], grouped[0].items.length), false);
});

test('canMoveCard enforces permissions, resolved-item guard, and in-flight lock', () => {
  const openItem = item(1, 10);
  const resolvedItem = item(2, 80);

  assert.equal(canMoveCard(openItem, 50, true, false, null), true);
  assert.equal(canMoveCard(openItem, 10, true, false, null), false); // same column
  assert.equal(canMoveCard(openItem, 50, false, false, null), false); // < developer
  assert.equal(canMoveCard(openItem, 50, true, false, 99), false); // update in flight
  assert.equal(canMoveCard(resolvedItem, 50, true, false, null), false); // resolved requires manager
  assert.equal(canMoveCard(resolvedItem, 50, true, true, null), true); // manager can reopen
});
