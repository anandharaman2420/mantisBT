import type { BurndownPointView, SprintComparisonRow, VelocitySprintView } from '../core/models';

/** Pure calculations for the Phase 10 reports dashboard (kept out of the component for unit tests). */

/** Reports always need one project; with "All Projects" fall back to the first Agile project. */
export function resolveReportProjectId(currentProjectId: number | null, agileProjectIds: number[]): number | null {
  if (currentProjectId !== null && agileProjectIds.includes(currentProjectId)) return currentProjectId;
  return agileProjectIds.length ? agileProjectIds[0] : null;
}

/** Returns a user-facing error for an invalid filter range, or null when the range is usable. */
export function dateRangeError(from: string, to: string, maxDays = 366): string | null {
  if (!from && !to) return null;
  if (!from || !to) return 'Choose both a start and an end date.';
  if (!/^\d{4}-\d{2}-\d{2}$/.test(from) || !/^\d{4}-\d{2}-\d{2}$/.test(to)) {
    return 'Dates must use the YYYY-MM-DD format.';
  }
  if (from > to) return 'The start date must not be after the end date.';
  const start = Date.parse(from + 'T00:00:00Z');
  const end = Date.parse(to + 'T00:00:00Z');
  if (Number.isNaN(start) || Number.isNaN(end)) return 'Dates are not valid calendar dates.';
  if (Math.round((end - start) / 86_400_000) + 1 > maxDays) {
    return `The range must not exceed ${maxDays} days.`;
  }
  return null;
}

/** Highest value in a chart series, never below zero. */
export function seriesMax(values: number[]): number {
  return values.reduce((max, v) => (Number.isFinite(v) && v > max ? v : max), 0);
}

/** Largest scope point value reached during a sprint; used as the burndown Y axis maximum. */
export function burndownMax(points: BurndownPointView[]): number {
  return seriesMax(points.flatMap(p => [p.scopeStoryPoints, p.remainingStoryPoints, p.scopeItems, p.remainingItems]));
}

function yFor(value: number, max: number, height: number, pad: number): number {
  const usable = Math.max(1, height - 2 * pad);
  const scale = max <= 0 ? 0 : Math.max(0, Math.min(1, value / max));
  return Math.round((height - pad - scale * usable) * 10) / 10;
}

/** Converts a series into SVG polyline coordinates, spread evenly across the chart width. */
export function linePoints(values: number[], width: number, height: number, pad = 12): string {
  if (!values.length) return '';
  const max = seriesMax(values);
  const usable = Math.max(1, width - 2 * pad);
  return values.map((value, i) => {
    const x = values.length === 1 ? width / 2 : pad + (i * usable) / (values.length - 1);
    return `${Math.round(x * 10) / 10},${yFor(value, max, height, pad)}`;
  }).join(' ');
}

/**
 * Straight "ideal" line from the starting scope to zero on the last day. It shares the
 * actual series' maximum so both lines can be drawn in the same coordinate space.
 */
export function idealLinePoints(scope: number, max: number, width: number, height: number, pad = 12): string {
  const top = yFor(scope, max, height, pad);
  const bottom = yFor(0, max, height, pad);
  return `${pad},${top} ${width - pad},${bottom}`;
}

/** Percentage used by CSS progress/bar heights; clamps and rounds to one decimal. */
export function barPercent(value: number, max: number): number {
  if (!Number.isFinite(value) || !Number.isFinite(max) || max <= 0 || value <= 0) return 0;
  return Math.round(Math.min(100, (value / max) * 100) * 10) / 10;
}

export function formatPercent(value: number): string {
  if (!Number.isFinite(value)) return '0%';
  return `${Math.round(Math.max(0, Math.min(100, value)) * 10) / 10}%`;
}

/** Average completion percentage for a velocity series (points first, then items). */
export function velocityCompletion(rows: VelocitySprintView[]): number {
  let points = 0;
  let committed = 0;
  let items = 0;
  let committedItems = 0;
  for (const r of rows) {
    points += r.completedStoryPoints;
    committed += r.committedStoryPoints;
    items += r.completedItems;
    committedItems += r.committedItems;
  }
  if (committed > 0) return Math.round((points * 1000) / committed) / 10;
  if (committedItems > 0) return Math.round((items * 1000) / committedItems) / 10;
  return 0;
}

/** Total of the comparison rows, so table bars share one scale. */
export function comparisonMax(rows: SprintComparisonRow[]): number {
  return seriesMax(rows.flatMap(r => [r.committedStoryPoints, r.completedStoryPoints,
    r.committedItems, r.completedItems]));
}

/** Sum helper used in KPI cards. */
export function sum(values: number[]): number {
  return values.reduce((total, v) => total + (Number.isFinite(v) ? v : 0), 0);
}
