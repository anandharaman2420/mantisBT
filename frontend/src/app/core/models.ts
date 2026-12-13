export interface UserRef { id: number; username: string; realname: string; }
export interface UserView { id: number; username: string; realname: string; email: string; accessLevel: number;
  enabled: boolean; protectedUser: boolean; dateCreated: string; lastVisit: string | null; emailEnabled: boolean; }
export interface LoginResponse { token: string; user: UserView; }
export interface ProjectView { id: number; name: string; status: number; enabled: boolean; viewState: number;
  description: string; myAccess: number; parentId: number | null; inheritParent: boolean; methodology: number; }
export interface CategoryView { id: number; name: string; defaultHandlerId: number | null; defaultHandlerName: string | null; inherited: boolean; }
export interface VersionView { id: number; version: string; description: string; released: boolean; obsolete: boolean; dateOrder: string; inherited: boolean; }
export interface MemberView { userId: number; username: string; realname: string; accessLevel: number; }
export interface TagView { id: number; name: string; description: string; }
export interface IssueSummary { id: number; projectId: number; projectName: string; summary: string; status: number;
  resolution: number; priority: number; severity: number; reporter: UserRef; handler: UserRef | null;
  category: string | null; dateSubmitted: string; lastUpdated: string; viewState: number; sticky: boolean;
  issueType: number; parentIssueId: number | null; epicId: number | null; storyPoints: number | null; }
export interface IssueView {
  id: number; projectId: number; projectName: string; categoryId: number | null; category: string | null;
  summary: string; description: string; stepsToReproduce: string; additionalInformation: string;
  status: number; resolution: number; priority: number; severity: number; reproducibility: number;
  projection: number; eta: number; reporter: UserRef; handler: UserRef | null; duplicateId: number | null;
  os: string; osBuild: string; platform: string; version: string; fixedInVersion: string; targetVersion: string;
  build: string; viewState: number; sticky: boolean; dateSubmitted: string; lastUpdated: string;
  tags: string[]; monitors: UserRef[]; monitoring: boolean; canUpdate: boolean; canChangeStatus: boolean;
  canDelete: boolean; canAddNote: boolean; canAttach: boolean; customFields: IssueFieldValue[]; timeMinutes: number;
  issueType: number; parentIssueId: number | null; epicId: number | null; storyPoints: number | null;
  acceptanceCriteria: string | null; startDate: string | null; dueDate: string | null;
}
export type IssueForm = Partial<{
  projectId: number; categoryId: number | null; summary: string; description: string; stepsToReproduce: string;
  additionalInformation: string; priority: number; severity: number; reproducibility: number; status: number;
  resolution: number; projection: number; eta: number; handlerId: number | null; clearHandler: boolean;
  duplicateId: number; os: string; osBuild: string; platform: string; version: string; fixedInVersion: string;
  targetVersion: string; build: string; viewState: number; sticky: boolean; tags: string[];
  customFields: Record<number, string>;
  issueType: number; parentIssueId: number | null; epicId: number | null; storyPoints: number | null;
  acceptanceCriteria: string | null; startDate: string | null; dueDate: string | null;
}>;
// ---- agile hierarchy (phase 7)
export type AgileKind = 'epics' | 'stories' | 'tasks' | 'subtasks';
export interface AgileIssueBody {
  projectId: number; categoryId?: number | null; summary: string; description: string;
  parentIssueId?: number | null; epicId?: number | null; storyPoints?: number | null;
  acceptanceCriteria?: string | null; priority?: number; severity?: number; handlerId?: number | null;
  startDate?: string | null; dueDate?: string | null;
}
export interface ParentIssueView { id: number; issueType: number; typeLabel: string; summary: string;
  status: number; statusLabel: string; }
export interface HierarchyNode {
  id: number; issueType: number; typeLabel: string; summary: string; status: number; statusLabel: string;
  assignee: UserRef | null; storyPoints: number | null; parentIssueId: number | null; epicId: number | null;
  children: HierarchyNode[];
}
export interface EpicHierarchy {
  id: number; summary: string; issueType: number; typeLabel: string; status: number; statusLabel: string;
  assignee: UserRef | null; storyPoints: number | null; acceptanceCriteria: string | null;
  startDate: string | null; dueDate: string | null; children: HierarchyNode[];
}

export interface NoteView { id: number; reporter: UserRef; text: string; viewState: number; noteType: number; timeMinutes: number;
  dateSubmitted: string; lastModified: string; canEdit: boolean; }
export interface AttachmentView { id: number; title: string; filename: string; filesize: number; fileType: string;
  dateAdded: string; canDelete: boolean; }
export interface HistoryView { id: number; user: UserRef | null; field: string; oldValue: string | null;
  newValue: string | null; type: number; date: string; }
export interface RelationshipView { id: number; type: number; typeLabel: string; otherIssueId: number;
  otherSummary: string; otherStatus: number; }
export interface NewsView { id: number; projectId: number | null; poster: UserRef; headline: string; body: string;
  viewState: number; announcement: boolean; datePosted: string; }
export interface PageResult<T> { items: T[]; total: number; page: number; size: number; }
export interface CountEntry { key: number; label: string; count: number; }
export interface SummaryView { total: number; byStatus: CountEntry[]; byPriority: CountEntry[]; bySeverity: CountEntry[];
  unassigned: number; open: number; }
export interface CustomFieldView { id: number; name: string; type: number; possibleValues: string; defaultValue: string;
  validRegexp: string; accessLevelR: number; accessLevelRw: number; lengthMin: number; lengthMax: number;
  requireReport: boolean; requireUpdate: boolean; displayReport: boolean; displayUpdate: boolean;
  displayResolved: boolean; displayClosed: boolean; filterBy: boolean; projectIds?: number[]; }
/** one custom field of an issue (or of the report form): definition + current value */
export interface IssueFieldValue { fieldId: number; name: string; type: number; value: string; options: string[];
  required: boolean; canEdit: boolean; }
export const CF_TYPES = [
  { value: 0, label: 'String' }, { value: 10, label: 'Text area' }, { value: 1, label: 'Number (integer)' },
  { value: 2, label: 'Number (decimal)' }, { value: 4, label: 'E-mail' }, { value: 8, label: 'Date' },
  { value: 3, label: 'Enumeration (select)' }, { value: 6, label: 'List' }, { value: 9, label: 'Radio' },
  { value: 5, label: 'Checkbox (multiple)' }, { value: 7, label: 'Multi-select list' }
];
export interface BulkFailure { issueId: number; message: string; }
export interface BulkResult { succeeded: number; failures: BulkFailure[]; }
export interface AppConfig { timeTracking: boolean; edition: string; features: string[]; methodologies: number[]; }
export interface TimeEntry { issueId: number; summary: string; projectName: string; user: UserRef; date: string; minutes: number; note: string; }
export interface TimeUserTotal { user: UserRef; minutes: number; }
export interface TimeReport { entries: TimeEntry[]; byUser: TimeUserTotal[]; totalMinutes: number; }
export interface RowMessage { row: number; value: string; message: string; }
export interface ImportResult { created: number; updated: number; skipped: number; removed: number; problems: RowMessage[]; }
export interface CopyResult { categories: number; versions: number; members: number; customFields: number; problems: RowMessage[]; }
export interface MyViewBox { key: string; title: string; total: number; items: IssueSummary[]; }
export interface MyView { boxes: MyViewBox[]; }
export interface ReleaseItem { id: number; summary: string; status: number; resolution: number; priority: number; handler: string; category: string; }
export interface ReleaseBlock { projectId: number; projectName: string; versionId: number; version: string; description: string;
  dateOrder: string | null; released: boolean; total: number; resolved: number; issues: ReleaseItem[]; }
export interface ReleaseNotes { versions: ReleaseBlock[]; truncated: boolean; }
export interface SummaryCount { key: string; label: string; total: number; open: number; }
export interface SummaryPerson { id: number | null; name: string; open: number; resolved: number; closed: number; total: number; }
export interface SummaryDay { days: number; opened: number; resolved: number; }
export interface SummaryAge { label: string; count: number; }
export interface SummaryOldIssue { id: number; summary: string; status: number; handler: string; ageDays: number; }
export interface SummaryActiveIssue { id: number; summary: string; status: number; notes: number; }
export interface SummaryReport {
  total: number; open: number; resolved: number; closed: number;
  byStatus: SummaryCount[]; bySeverity: SummaryCount[]; byPriority: SummaryCount[]; byResolution: SummaryCount[];
  byCategory: SummaryCount[]; byProject: SummaryCount[]; byHandler: SummaryPerson[]; byReporter: SummaryPerson[];
  byDate: SummaryDay[]; openAge: SummaryAge[]; longestOpen: SummaryOldIssue[]; mostActive: SummaryActiveIssue[];
}
export type Meta = Record<string, Record<string, string>>;

export interface IssueQuery {
  projectId?: number | null; status?: number[]; handlerId?: number | null; reporterId?: number | null;
  priority?: number | null; severity?: number | null; categoryId?: number | null; q?: string; tag?: string;
  hideClosed?: boolean; sortBy?: string; dir?: string; page?: number; size?: number; advanced?: string;
  issueType?: number | null;
}

export const ACCESS = { VIEWER: 10, REPORTER: 25, UPDATER: 40, DEVELOPER: 55, MANAGER: 70, ADMINISTRATOR: 90 };
/** Project methodology codes (phase 7.2); labels come from /api/meta. */
export const METHODOLOGY = { BASIC: 10, SCRUM: 20, KANBAN: 30 } as const;

export interface FilterCriteria {
  projectId?: number | null;
  status?: number[];
  handlerId?: number | null;
  reporterId?: number | null;
  priority?: number | null;
  severity?: number | null;
  categoryId?: number | null;
  q?: string;
  hideClosed?: boolean;
  tag?: string;
  sortBy?: string;
  dir?: string;
  advanced?: string;
}

export interface SavedFilterView {
  id: number;
  name: string;
  projectId: number | null;
  projectName: string | null;
  user: UserRef;
  isPublic: boolean;
  criteria: FilterCriteria;
}

export interface SavedFilterForm {
  name: string;
  projectId?: number | null;
  isPublic?: boolean;
  criteria: FilterCriteria;
}

// ---- Phase 8: Product Backlog & Sprint Management
export type SprintStatus = 'FUTURE' | 'ACTIVE' | 'COMPLETED';
export interface SprintSummaryRef { id: number; name: string; status: SprintStatus; }
export interface BacklogItemView {
  id: number; projectId: number; projectName: string; summary: string;
  issueType: number; typeLabel: string; status: number; statusLabel: string;
  priority: number; priorityLabel: string; handler: UserRef | null; storyPoints: number | null;
  parentIssueId: number | null; parentSummary: string | null; epicId: number | null; epicSummary: string | null;
  backlogRank: number | null; dateSubmitted: string; lastUpdated: string;
  sprint: SprintSummaryRef | null;
}
export interface SprintForm { name: string; goal?: string; startDate?: string | null; endDate?: string | null; }
export interface SprintSummaryView {
  id: number; projectId: number; projectName: string; name: string; goal: string;
  startDate: string | null; endDate: string | null; status: SprintStatus;
  itemCount: number; totalStoryPoints: number; completedItemCount: number; completedStoryPoints: number;
  createdBy: UserRef | null; createdAt: string; updatedAt: string; startedAt: string | null; completedAt: string | null;
}
export interface SprintGroupCount { key: string; label: string; count: number; storyPoints: number; }
export interface SprintAssigneeGroup {
  userId: number | null; name: string; totalCount: number; completedCount: number;
  totalStoryPoints: number; completedStoryPoints: number;
}
export interface SprintHistoryView { id: number; user: UserRef | null; eventType: string; details: string; createdAt: string; }
export interface SprintDashboardView {
  sprint: SprintSummaryView;
  totalItems: number; totalStoryPoints: number;
  completedItems: number; completedStoryPoints: number;
  remainingItems: number; remainingStoryPoints: number;
  unassignedItems: number;
  byType: SprintGroupCount[]; byStatus: SprintGroupCount[]; byAssignee: SprintAssigneeGroup[];
  items: BacklogItemView[]; history: SprintHistoryView[];
}

// ---- Phase 9: Scrum & Kanban Boards
export interface BoardColumnView { status: number; label: string; count: number; wipLimit: number | null; }
export interface ScrumBoardView {
  projectId: number; projectName: string; activeSprint: SprintSummaryView | null;
  columns: BoardColumnView[]; items: BacklogItemView[];
}
export interface KanbanBoardView {
  projectId: number; projectName: string;
  columns: BoardColumnView[]; items: BacklogItemView[];
}
export interface WipLimitEntry { status: number; wipLimit: number | null; }

// ---- Phase 10: Agile Reports & Analytics
export type StatusCategory = 'TO_DO' | 'IN_PROGRESS' | 'DONE';
export interface StatusCategoryEntry { status: number; label: string; category: StatusCategory; }
export interface BurndownPointView {
  date: string; remainingItems: number; remainingStoryPoints: number;
  completedItems: number; completedStoryPoints: number; scopeItems: number; scopeStoryPoints: number;
}
export interface SprintBurndownView {
  sprintId: number | null; sprintName: string | null; sprintStatus: string | null;
  startDate: string | null; endDate: string | null; totalItems: number; totalStoryPoints: number;
  historicalOnly: boolean; points: BurndownPointView[]; warnings: string[];
}
export interface VelocitySprintView {
  sprintId: number; sprintName: string; startDate: string | null; endDate: string | null;
  completedAt: string | null; committedItems: number; committedStoryPoints: number;
  completedItems: number; completedStoryPoints: number; addedItems: number; addedStoryPoints: number;
  removedItems: number; removedStoryPoints: number;
}
export interface VelocityView {
  projectId: number; projectName: string; metric: string;
  averageCommitted: number; averageCompleted: number; sprintCount: number; sprints: VelocitySprintView[];
}
export interface ReportIssueView {
  issueId: number; summary: string; issueType: number; typeLabel: string;
  status: number; statusLabel: string; storyPoints: number | null; assignee: string; completed: boolean;
}
export interface SprintReportView {
  sprintId: number; sprintName: string; sprintStatus: string;
  startDate: string | null; endDate: string | null;
  committedItems: number; committedStoryPoints: number;
  completedItems: number; completedStoryPoints: number;
  notCompletedItems: number; notCompletedStoryPoints: number;
  completedIssues: ReportIssueView[]; notCompletedIssues: ReportIssueView[];
  addedDuringSprint: ReportIssueView[]; removedDuringSprint: ReportIssueView[];
  committedIssues: ReportIssueView[]; historicalOnly: boolean;
}
export interface EpicProgressView {
  epicId: number; summary: string; status: number; statusLabel: string;
  totalIssues: number; completedIssues: number; totalStoryPoints: number; completedStoryPoints: number;
  percentComplete: number; startDate: string | null; targetDate: string | null;
}
export interface ReleaseProgressView {
  version: string; released: boolean; obsolete: boolean;
  totalIssues: number; completedIssues: number; totalStoryPoints: number; completedStoryPoints: number;
  percentComplete: number;
}
export interface WorkloadRow {
  userId: number; name: string; assignedItems: number; openItems: number; inProgressItems: number;
  doneItems: number; storyPoints: number; doneStoryPoints: number; completedInRange: number; reopenedInRange: number;
}
export interface DeveloperWorkloadView { projectId: number; from: string; to: string; rows: WorkloadRow[]; }
export interface SprintComparisonRow {
  sprintId: number; sprintName: string; startDate: string | null; endDate: string | null;
  committedItems: number; committedStoryPoints: number; completedItems: number; completedStoryPoints: number;
  addedItems: number; removedItems: number; notCompletedItems: number; notCompletedStoryPoints: number;
}
export interface SprintComparisonView { projectId: number; sprints: SprintComparisonRow[]; }
export interface HistoryDayPoint {
  date: string; created: number; completed: number; reopened: number;
  statusChanges: number; storyPointChanges: number; sprintChanges: number;
}
export interface AgileHistoryView {
  projectId: number; from: string; to: string; eventCount: number;
  historicalOnly: boolean; days: HistoryDayPoint[];
}
export interface ReportsOverviewView {
  projectId: number; projectName: string; statusCategories: StatusCategoryEntry[];
  recentSprints: SprintSummaryView[]; burndown: SprintBurndownView; velocity: VelocityView;
  epics: EpicProgressView[]; releases: ReleaseProgressView[];
  workload: DeveloperWorkloadView; history: AgileHistoryView;
}
