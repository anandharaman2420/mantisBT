import type { BacklogItemView, ProjectView, SprintStatus, SprintSummaryView } from '../core/models';

export function resolveScrumProjectId(
  currentProject: ProjectView | null,
  scrumProjects: ProjectView[],
  selectedProjectId: number | null
): number | null {
  if (currentProject) {
    return scrumProjects.some(p => p.id === currentProject.id) ? currentProject.id : null;
  }
  if (selectedProjectId !== null && scrumProjects.some(p => p.id === selectedProjectId)) {
    return selectedProjectId;
  }
  return scrumProjects.length > 0 ? scrumProjects[0].id : null;
}

export function validateSprintDates(
  startDate: string | null | undefined,
  endDate: string | null | undefined,
  requireBoth = false
): string | null {
  const s = startDate?.trim() || null;
  const e = endDate?.trim() || null;
  if (requireBoth && (!s || !e)) {
    return 'Start date and end date are required.';
  }
  if (s && e && e <= s) {
    return 'End date must be after start date.';
  }
  return null;
}

export function swapOrder<T extends { id: number }>(items: T[], index: number, delta: -1 | 1): number[] | null {
  const target = index + delta;
  if (index < 0 || index >= items.length || target < 0 || target >= items.length) {
    return null;
  }
  const copy = items.map(i => i.id);
  const tmp = copy[index];
  copy[index] = copy[target];
  copy[target] = tmp;
  return copy;
}

export function canAddIssueToSprint(item: BacklogItemView, sprintId: number, sprintStatus: SprintStatus): boolean {
  if (sprintStatus === 'COMPLETED') return false;
  if (item.issueType === 40) return false; // Epics cannot be added directly to a sprint
  return item.sprint?.id !== sprintId;
}

export function eligibleTargetSprints(sprints: SprintSummaryView[], excludeSprintId: number): SprintSummaryView[] {
  return sprints.filter(s => s.id !== excludeSprintId && s.status === 'FUTURE');
}
