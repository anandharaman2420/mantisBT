import test from 'node:test';
import assert from 'node:assert/strict';
import {
  barPercent,
  burndownMax,
  comparisonMax,
  dateRangeError,
  formatPercent,
  idealLinePoints,
  linePoints,
  resolveReportProjectId,
  seriesMax,
  sum,
  velocityCompletion
} from '../agile/reports.logic.ts';
import type { BurndownPointView, SprintComparisonRow, VelocitySprintView } from '../core/models.ts';

const point = (date: string, remainingPoints: number, scopePoints: number): BurndownPointView => ({
  date, remainingItems: remainingPoints, remainingStoryPoints: remainingPoints,
  completedItems: 0, completedStoryPoints: scopePoints - remainingPoints,
  scopeItems: scopePoints, scopeStoryPoints: scopePoints
});

const velocity = (committedPoints: number, completedPoints: number,
                  committedItems = 1, completedItems = 1): VelocitySprintView => ({
  sprintId: 1, sprintName: 'S1', startDate: null, endDate: null, completedAt: null,
  committedItems, committedStoryPoints: committedPoints,
  completedItems, completedStoryPoints: completedPoints,
  addedItems: 0, addedStoryPoints: 0, removedItems: 0, removedStoryPoints: 0
});

const comparison = (committed: number, completed: number): SprintComparisonRow => ({
  sprintId: 1, sprintName: 'S1', startDate: null, endDate: null,
  committedItems: committed, committedStoryPoints: committed,
  completedItems: completed, completedStoryPoints: completed,
  addedItems: 0, removedItems: 0, notCompletedItems: committed - completed,
  notCompletedStoryPoints: committed - completed
});

test('resolveReportProjectId keeps a valid selection and otherwise picks the first Agile project', () => {
  assert.equal(resolveReportProjectId(7, [5, 7]), 7);
  assert.equal(resolveReportProjectId(9, [5, 7]), 5);
  assert.equal(resolveReportProjectId(null, [5, 7]), 5);
  assert.equal(resolveReportProjectId(null, []), null);
});

test('dateRangeError rejects missing, reversed and oversized ranges and accepts valid ones', () => {
  assert.equal(dateRangeError('', ''), null);
  assert.equal(dateRangeError('2026-01-01', ''), 'Choose both a start and an end date.');
  assert.equal(dateRangeError('2026-12-31', '2026-01-01'), 'The start date must not be after the end date.');
  assert.equal(dateRangeError('01/01/2026', '2026-01-02'), 'Dates must use the YYYY-MM-DD format.');
  assert.equal(dateRangeError('2026-01-01', '2026-01-30'), null);
  assert.match(dateRangeError('2024-01-01', '2025-06-01') ?? '', /must not exceed/);
});

test('linePoints produces evenly spaced SVG coordinates and puts the largest value on top', () => {
  assert.equal(linePoints([], 100, 50), '');
  assert.equal(linePoints([42], 100, 50, 10), '50,10');

  const line = linePoints([0, 10, 5], 120, 60, 10).split(' ');
  assert.equal(line.length, 3);
  assert.equal(line[0].split(',')[0], '10');
  assert.equal(line[2].split(',')[0], '110');
  // highest value (10) is nearest the top; lowest (0) is on the baseline
  assert.equal(Number(line[1].split(',')[1]), 10);
  assert.equal(Number(line[0].split(',')[1]), 50);
  assert.equal(linePoints([0, 0], 100, 50, 10), '10,40 90,40');
});

test('idealLinePoints starts at the current scope and ends on the baseline', () => {
  const [start, end] = idealLinePoints(20, 20, 120, 60, 10).split(' ');
  assert.equal(start, '10,10');
  assert.equal(end, '110,50');
});

test('burndownMax considers both story points and item counts', () => {
  assert.equal(burndownMax([]), 0);
  assert.equal(burndownMax([point('2026-01-01', 5, 13), point('2026-01-02', 2, 13)]), 13);
  assert.equal(seriesMax([0, -4, 3, Number.NaN]), 3);
});

test('barPercent and formatPercent clamp values into a visible 0-100 range', () => {
  assert.equal(barPercent(5, 10), 50);
  assert.equal(barPercent(20, 10), 100);
  assert.equal(barPercent(-5, 10), 0);
  assert.equal(barPercent(1, 0), 0);
  assert.equal(formatPercent(64.44), '64.4%');
  assert.equal(formatPercent(140), '100%');
  assert.equal(formatPercent(Number.NaN), '0%');
});

test('velocityCompletion prefers story points and falls back to item counts', () => {
  assert.equal(velocityCompletion([velocity(13, 8), velocity(10, 5)]), 56.5);
  assert.equal(velocityCompletion([velocity(0, 0, 4, 1)]), 25);
  assert.equal(velocityCompletion([]), 0);
  assert.equal(sum([1, 2, Number.NaN, 3]), 6);
});

test('comparisonMax scales table bars across committed and completed values', () => {
  assert.equal(comparisonMax([comparison(13, 8), comparison(21, 18)]), 21);
  assert.equal(comparisonMax([]), 0);
});
