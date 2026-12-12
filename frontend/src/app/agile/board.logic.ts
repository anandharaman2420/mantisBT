import type { BacklogItemView, BoardColumnView, ProjectView } from '../core/models';

export function resolveMethodologyProjectId(
  currentProject: ProjectView | null,
  eligibleProjects: ProjectView[],
  selectedProjectId: number | null
): number | null {
  if (currentProject) {
    return eligibleProjects.some(p => p.id === currentProject.id) ? currentProject.id : null;
  }
  if (selectedProjectId !== null && eligibleProjects.some(p => p.id === selectedProjectId)) {
    return selectedProjectId;
  }
  return eligibleProjects.length > 0 ? eligibleProjects[0].id : null;
}

export function groupItemsByStatus(
  columns: BoardColumnView[],
  items: BacklogItemView[]
): { column: BoardColumnView; items: BacklogItemView[] }[] {
  const map = new Map<number, BacklogItemView[]>();
  for (const col of columns) {
    map.set(col.status, []);
  }
  for (const item of items) {
    const bucket = map.get(item.status);
    if (bucket) {
      bucket.push(item);
    }
  }
  return columns.map(column => ({
    column,
    items: map.get(column.status) ?? []
  }));
}

export function isWipExceeded(column: BoardColumnView, count: number): boolean {
  return column.wipLimit !== null && column.wipLimit !== undefined && count > column.wipLimit;
}

export function canMoveCard(
  item: BacklogItemView,
  targetStatus: number,
  canDevelop: boolean,
  canManage: boolean,
  updatingIssueId: number | null
): boolean {
  if (updatingIssueId !== null) return false;
  if (!canDevelop) return false;
  if (item.status === targetStatus) return false;
  if (item.status >= 80 && !canManage) return false;
  return true;
}
