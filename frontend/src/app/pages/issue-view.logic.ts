import type { BugAgingConfig } from '../core/models';

const REFERENCE_LABELS: Record<string, string> = {
  CREATED: 'Created date',
  LAST_STATUS_CHANGE: 'Last status change',
  LAST_UPDATED: 'Last updated',
  DUE_DATE: 'Due date'
};

/** Human-readable label for the configured aging reference date type. */
export function agingReferenceLabel(reference: string | null | undefined): string {
  const key = String(reference ?? 'CREATED').toUpperCase();
  return REFERENCE_LABELS[key] ?? REFERENCE_LABELS.CREATED;
}

/** Compact summary of the project's aging thresholds for the issue-detail card. */
export function agingThresholdSummary(config: BugAgingConfig | null | undefined): string {
  if (!config) return '';
  return `Warning ${config.warningDays}d · High ${config.highDays}d · Critical ${config.criticalDays}d`;
}
