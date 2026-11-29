import type { FilterCriteria, SavedFilterForm } from '../core/models';

/** Restore saved criteria into the All Issues controls without sharing mutable arrays. */
export function restoreFilterCriteria(criteria: FilterCriteria): FilterCriteria {
  return {
    ...criteria,
    q: criteria.q ?? '',
    status: [...(criteria.status ?? [])],
    hideClosed: criteria.hideClosed ?? true
  };
}

/** Shared guard for create/update actions, including the backend's name limit. */
export function canSubmitSavedFilter(name: string, pending: boolean): boolean {
  const trimmed = name.trim();
  return !pending && trimmed.length > 0 && trimmed.length <= 64;
}

/** Build the same complete payload for creating a filter or updating the selected one. */
export function buildSavedFilterForm(name: string, projectId: number | null, criteria: FilterCriteria): SavedFilterForm {
  return { name: name.trim(), projectId, criteria: restoreFilterCriteria(criteria) };
}
