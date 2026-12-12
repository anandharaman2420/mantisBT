/** Shared labels / colours for the Phase 7 agile hierarchy. */
export const ISSUE_TYPE = { BUG: 10, TASK: 20, STORY: 30, EPIC: 40, SUBTASK: 50 } as const;

export interface IssueTypeInfo { label: string; short: string; className: string; icon: string; }

export const ISSUE_TYPE_INFO: Record<number, IssueTypeInfo> = {
  10: { label: 'Bug', short: 'BUG', className: 'type-bug', icon: 'bug' },
  20: { label: 'Task', short: 'TASK', className: 'type-task', icon: 'check-circle' },
  30: { label: 'User Story', short: 'STORY', className: 'type-story', icon: 'tag' },
  40: { label: 'Epic', short: 'EPIC', className: 'type-epic', icon: 'map' },
  50: { label: 'Subtask', short: 'SUBTASK', className: 'type-subtask', icon: 'git-pull-request' }
};

export function typeInfo(type: number): IssueTypeInfo {
  return ISSUE_TYPE_INFO[type] ?? { label: 'Issue', short: 'ISSUE', className: 'type-other', icon: 'bug' };
}

export function statusClass(status: number): string {
  return 's' + status;
}

/** Type options offered by the edit form (all five agile types). */
export const EDITABLE_TYPES = [10, 20, 30, 40, 50];
