import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import * as M from './models';

/** Thin typed wrapper over the Spring Boot REST API (all paths below /api). */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private http = inject(HttpClient);
  private base = '/api';

  // auth
  login(username: string, password: string) { return this.http.post<M.LoginResponse>(`${this.base}/auth/login`, { username, password }); }
  me() { return this.http.get<M.UserView>(`${this.base}/auth/me`); }
  changePassword(currentPassword: string, newPassword: string) {
    return this.http.post<{ message: string }>(`${this.base}/auth/change-password`, { currentPassword, newPassword });
  }
  setPreferences(emailEnabled: boolean) { return this.http.put<M.UserView>(`${this.base}/auth/preferences`, { emailEnabled }); }
  meta() { return this.http.get<M.Meta>(`${this.base}/meta`); }

  // projects
  projects() { return this.http.get<M.ProjectView[]>(`${this.base}/projects`); }
  createProject(p: any) { return this.http.post<M.ProjectView>(`${this.base}/projects`, p); }
  updateProject(id: number, p: any) { return this.http.put<M.ProjectView>(`${this.base}/projects/${id}`, p); }
  deleteProject(id: number) { return this.http.delete<void>(`${this.base}/projects/${id}`); }
  categories(pid: number) { return this.http.get<M.CategoryView[]>(`${this.base}/projects/${pid}/categories`); }
  addCategory(pid: number, c: any) { return this.http.post<M.CategoryView>(`${this.base}/projects/${pid}/categories`, c); }
  updateCategory(cid: number, c: any) { return this.http.put<M.CategoryView>(`${this.base}/projects/categories/${cid}`, c); }
  deleteCategory(cid: number) { return this.http.delete<void>(`${this.base}/projects/categories/${cid}`); }
  versions(pid: number) { return this.http.get<M.VersionView[]>(`${this.base}/projects/${pid}/versions`); }
  addVersion(pid: number, v: any) { return this.http.post<M.VersionView>(`${this.base}/projects/${pid}/versions`, v); }
  updateVersion(vid: number, v: any) { return this.http.put<M.VersionView>(`${this.base}/projects/versions/${vid}`, v); }
  deleteVersion(vid: number) { return this.http.delete<void>(`${this.base}/projects/versions/${vid}`); }
  members(pid: number) { return this.http.get<M.MemberView[]>(`${this.base}/projects/${pid}/members`); }
  setMember(pid: number, userId: number, accessLevel: number) { return this.http.put<M.MemberView>(`${this.base}/projects/${pid}/members`, { userId, accessLevel }); }
  removeMember(pid: number, userId: number) { return this.http.delete<void>(`${this.base}/projects/${pid}/members/${userId}`); }

  // users
  users() { return this.http.get<M.ManagedUserView[]>(`${this.base}/users`); }
  userProjectAccess(id: number) { return this.http.get<M.ProjectAssignmentView[]>(`${this.base}/users/${id}/project-access`); }
  assignable(projectId: number) { return this.http.get<M.UserRef[]>(`${this.base}/users/assignable`, { params: { projectId } }); }
  userLookup() { return this.http.get<M.UserRef[]>(`${this.base}/users/lookup`); }
  createUser(u: any) { return this.http.post<M.UserView>(`${this.base}/users`, u); }
  updateUser(id: number, u: any) { return this.http.put<M.UserView>(`${this.base}/users/${id}`, u); }
  deleteUser(id: number) { return this.http.delete<void>(`${this.base}/users/${id}`); }

  // issues
  private buildIssueParams(q: M.IssueQuery): HttpParams {
    let p = new HttpParams();
    const set = (k: string, v: unknown) => { if (v !== null && v !== undefined && v !== '') p = p.append(k, String(v)); };
    set('projectId', q.projectId); set('handlerId', q.handlerId); set('reporterId', q.reporterId);
    set('priority', q.priority); set('severity', q.severity); set('categoryId', q.categoryId);
    set('q', q.q); set('tag', q.tag); set('hideClosed', q.hideClosed); set('sortBy', q.sortBy);
    set('dir', q.dir); set('advanced', q.advanced); set('issueType', q.issueType);
    if (q.page !== undefined) set('page', q.page);
    if (q.size !== undefined) set('size', q.size);
    (q.status ?? []).forEach(s => set('status', s));
    return p;
  }

  issues(q: M.IssueQuery): Observable<M.PageResult<M.IssueSummary>> {
    return this.http.get<M.PageResult<M.IssueSummary>>(`${this.base}/issues`, { params: this.buildIssueParams(q) });
  }

  exportCsv(q: M.IssueQuery): Observable<Blob> {
    return this.http.get(`${this.base}/issues/export/csv`, { params: this.buildIssueParams(q), responseType: 'blob' });
  }

  exportExcel(q: M.IssueQuery): Observable<Blob> {
    return this.http.get(`${this.base}/issues/export/excel`, { params: this.buildIssueParams(q), responseType: 'blob' });
  }

  // saved filters
  savedFilters(projectId?: number | null): Observable<M.SavedFilterView[]> {
    let p = new HttpParams();
    if (projectId) p = p.set('projectId', projectId);
    return this.http.get<M.SavedFilterView[]>(`${this.base}/filters`, { params: p });
  }
  createFilter(f: M.SavedFilterForm): Observable<M.SavedFilterView> { return this.http.post<M.SavedFilterView>(`${this.base}/filters`, f); }
  updateFilter(id: number, f: M.SavedFilterForm): Observable<M.SavedFilterView> { return this.http.put<M.SavedFilterView>(`${this.base}/filters/${id}`, f); }
  deleteFilter(id: number): Observable<void> { return this.http.delete<void>(`${this.base}/filters/${id}`); }
  issue(id: number) { return this.http.get<M.IssueView>(`${this.base}/issues/${id}`); }
  issueAging(id: number) { return this.http.get<M.IssueAgingView>(`${this.base}/issues/${id}/aging`); }
  createIssue(f: M.IssueForm) { return this.http.post<M.IssueView>(`${this.base}/issues`, f); }
  updateIssue(id: number, f: M.IssueForm) { return this.http.put<M.IssueView>(`${this.base}/issues/${id}`, f); }
  changeStatus(id: number, c: any) { return this.http.post<M.IssueView>(`${this.base}/issues/${id}/status`, c); }
  deleteIssue(id: number) { return this.http.delete<void>(`${this.base}/issues/${id}`); }
  summary(projectId: number | null) {
    return this.http.get<M.SummaryView>(`${this.base}/summary`, { params: projectId ? { projectId } : {} });
  }
  history(id: number) { return this.http.get<M.HistoryView[]>(`${this.base}/issues/${id}/history`); }
  notes(id: number) { return this.http.get<M.NoteView[]>(`${this.base}/issues/${id}/notes`); }
  addNote(id: number, text: string, viewState: number, timeMinutes?: number) { return this.http.post<M.NoteView>(`${this.base}/issues/${id}/notes`, { text, viewState, timeMinutes: timeMinutes || null }); }
  updateNote(noteId: number, text: string, viewState: number) { return this.http.put<M.NoteView>(`${this.base}/notes/${noteId}`, { text, viewState }); }
  deleteNote(noteId: number) { return this.http.delete<void>(`${this.base}/notes/${noteId}`); }
  attachments(id: number) { return this.http.get<M.AttachmentView[]>(`${this.base}/issues/${id}/attachments`); }
  upload(id: number, file: File) {
    const fd = new FormData(); fd.append('file', file);
    return this.http.post<M.AttachmentView>(`${this.base}/issues/${id}/attachments`, fd);
  }
  downloadAttachment(attId: number) { return this.http.get(`${this.base}/attachments/${attId}`, { responseType: 'blob' }); }
  deleteAttachment(attId: number) { return this.http.delete<void>(`${this.base}/attachments/${attId}`); }
  monitor(id: number) { return this.http.post<unknown>(`${this.base}/issues/${id}/monitors`, {}); }
  unmonitor(id: number) { return this.http.delete<unknown>(`${this.base}/issues/${id}/monitors`); }
  relationships(id: number) { return this.http.get<M.RelationshipView[]>(`${this.base}/issues/${id}/relationships`); }
  addRelationship(id: number, type: number, otherIssueId: number) { return this.http.post<M.RelationshipView>(`${this.base}/issues/${id}/relationships`, { type, otherIssueId }); }
  deleteRelationship(relId: number) { return this.http.delete<void>(`${this.base}/relationships/${relId}`); }

  // bulk project setup
  bulkCategories(pid: number, rows: { name: string; assignee: string }[]) { return this.http.post<M.ImportResult>(`${this.base}/projects/${pid}/categories/bulk`, { rows }); }
  bulkVersions(pid: number, rows: any[]) { return this.http.post<M.ImportResult>(`${this.base}/projects/${pid}/versions/bulk`, { rows }); }
  bulkMembers(pid: number, body: any) { return this.http.post<M.ImportResult>(`${this.base}/projects/${pid}/members/bulk`, body); }
  removeMembersBulk(pid: number, userIds: number[]) { return this.http.post<M.ImportResult>(`${this.base}/projects/${pid}/members/remove-bulk`, { userIds }); }
  copyFrom(pid: number, body: any) { return this.http.post<M.CopyResult>(`${this.base}/projects/${pid}/copy-from`, body); }

  // config / time tracking
  config() { return this.http.get<M.AppConfig>(`${this.base}/config`); }
  timeReport(projectId: number | null, from: string, to: string) {
    const params: any = { from, to }; if (projectId) params.projectId = projectId;
    return this.http.get<M.TimeReport>(`${this.base}/time-tracking`, { params });
  }

  // reports
  summaryReport(projectId: number | null) { return this.http.get<M.SummaryReport>(`${this.base}/reports/summary`, { params: projectId ? { projectId } : {} }); }

  // my view / roadmap / changelog
  myView(projectId: number | null) { return this.http.get<M.MyView>(`${this.base}/my-view`, { params: projectId ? { projectId } : {} }); }
  roadmap(projectId: number | null) { return this.http.get<M.ReleaseNotes>(`${this.base}/roadmap`, { params: projectId ? { projectId } : {} }); }
  changelog(projectId: number | null) { return this.http.get<M.ReleaseNotes>(`${this.base}/changelog`, { params: projectId ? { projectId } : {} }); }

  // bulk / move / copy
  bulk(req: any) { return this.http.post<M.BulkResult>(`${this.base}/issues/bulk`, req); }
  moveIssue(id: number, projectId: number) { return this.http.post<M.IssueView>(`${this.base}/issues/${id}/move`, { projectId }); }
  copyIssue(id: number, body: { projectId: number | null; copyNotes: boolean; copyAttachments: boolean; linkToOriginal: boolean }) {
    return this.http.post<M.IssueView>(`${this.base}/issues/${id}/copy`, body);
  }

  // custom fields
  customFields() { return this.http.get<M.CustomFieldView[]>(`${this.base}/custom-fields`); }
  createCustomField(f: any) { return this.http.post<M.CustomFieldView>(`${this.base}/custom-fields`, f); }
  updateCustomField(id: number, f: any) { return this.http.put<M.CustomFieldView>(`${this.base}/custom-fields/${id}`, f); }
  deleteCustomField(id: number) { return this.http.delete<void>(`${this.base}/custom-fields/${id}`); }
  linkedFields(pid: number) { return this.http.get<M.CustomFieldView[]>(`${this.base}/projects/${pid}/custom-field-links`); }
  availableFields(pid: number) { return this.http.get<M.CustomFieldView[]>(`${this.base}/projects/${pid}/custom-field-links/available`); }
  linkField(pid: number, fieldId: number) { return this.http.put<void>(`${this.base}/projects/${pid}/custom-field-links`, { fieldId }); }
  unlinkField(pid: number, fieldId: number) { return this.http.delete<void>(`${this.base}/projects/${pid}/custom-field-links/${fieldId}`); }
  reportFields(pid: number, issueType?: number | null) {
    const params: Record<string, number> = {};
    if (issueType !== null && issueType !== undefined) params['issueType'] = issueType;
    return this.http.get<M.IssueFieldValue[]>(`${this.base}/projects/${pid}/custom-fields`, { params });
  }

  // agile hierarchy (phase 7)
  agileCreate(kind: M.AgileKind, body: M.AgileIssueBody) {
    return this.http.post<M.IssueView>(`${this.base}/agile/${kind}`, body);
  }
  agileList(kind: M.AgileKind, projectId: number | null) {
    return this.http.get<M.IssueSummary[]>(`${this.base}/agile/${kind}`, { params: projectId ? { projectId } : {} });
  }
  agileChildren(id: number) { return this.http.get<M.IssueSummary[]>(`${this.base}/agile/issues/${id}/children`); }
  agileParent(id: number) { return this.http.get<M.ParentIssueView | null>(`${this.base}/agile/issues/${id}/parent`); }
  epicHierarchy(id: number) { return this.http.get<M.EpicHierarchy>(`${this.base}/agile/epics/${id}/hierarchy`); }
  updateHierarchy(id: number, body: { issueType: number; parentIssueId?: number | null; epicId?: number | null }) {
    return this.http.put<M.IssueView>(`${this.base}/agile/issues/${id}/hierarchy`, body);
  }
  updateStoryPoints(id: number, storyPoints: number | null) {
    return this.http.patch<M.IssueView>(`${this.base}/agile/issues/${id}/story-points`, { storyPoints });
  }
  updateAcceptanceCriteria(id: number, acceptanceCriteria: string | null) {
    return this.http.patch<M.IssueView>(`${this.base}/agile/issues/${id}/acceptance-criteria`, { acceptanceCriteria });
  }

  // product backlog & sprint management (phase 8)
  backlog(projectId: number, query: Record<string, string | number | boolean | null | undefined> = {}) {
    const params: Record<string, string> = {};
    for (const [k, v] of Object.entries(query)) {
      if (v !== null && v !== undefined && v !== '') params[k] = String(v);
    }
    return this.http.get<M.BacklogItemView[]>(`${this.base}/projects/${projectId}/backlog`, { params });
  }
  reorderBacklog(projectId: number, issueIds: number[]) {
    return this.http.put<M.BacklogItemView[]>(`${this.base}/projects/${projectId}/backlog/reorder`, { issueIds });
  }
  sprints(projectId: number, status?: M.SprintStatus) {
    return this.http.get<M.SprintSummaryView[]>(`${this.base}/projects/${projectId}/sprints`,
      { params: status ? { status } : {} });
  }
  createSprint(projectId: number, body: M.SprintForm) {
    return this.http.post<M.SprintSummaryView>(`${this.base}/projects/${projectId}/sprints`, body);
  }
  sprintDashboard(sprintId: number) {
    return this.http.get<M.SprintDashboardView>(`${this.base}/sprints/${sprintId}`);
  }
  updateSprint(sprintId: number, body: M.SprintForm) {
    return this.http.put<M.SprintSummaryView>(`${this.base}/sprints/${sprintId}`, body);
  }
  deleteSprint(sprintId: number) {
    return this.http.delete<void>(`${this.base}/sprints/${sprintId}`);
  }
  startSprint(sprintId: number) {
    return this.http.post<M.SprintSummaryView>(`${this.base}/sprints/${sprintId}/start`, {});
  }
  completeSprint(sprintId: number, body?: { unfinishedAction: 'BACKLOG' | 'SPRINT'; targetSprintId?: number | null }) {
    return this.http.post<M.SprintSummaryView>(`${this.base}/sprints/${sprintId}/complete`, body ?? {});
  }
  addSprintIssues(sprintId: number, issueIds: number[]) {
    return this.http.post<M.SprintDashboardView>(`${this.base}/sprints/${sprintId}/issues`, { issueIds });
  }
  removeSprintIssue(sprintId: number, issueId: number) {
    return this.http.delete<void>(`${this.base}/sprints/${sprintId}/issues/${issueId}`);
  }

  // scrum & kanban boards (phase 9)
  scrumBoard(projectId: number, query: { q?: string; issueType?: number | null; priority?: number | null; handlerId?: number | null } = {}) {
    const params: Record<string, string> = {};
    for (const [k, v] of Object.entries(query)) {
      if (v !== null && v !== undefined && v !== '') params[k] = String(v);
    }
    return this.http.get<M.ScrumBoardView>(`${this.base}/projects/${projectId}/scrum-board`, { params });
  }
  kanbanBoard(projectId: number, query: { q?: string; issueType?: number | null; priority?: number | null; handlerId?: number | null } = {}) {
    const params: Record<string, string> = {};
    for (const [k, v] of Object.entries(query)) {
      if (v !== null && v !== undefined && v !== '') params[k] = String(v);
    }
    return this.http.get<M.KanbanBoardView>(`${this.base}/projects/${projectId}/kanban-board`, { params });
  }
  updateKanbanWipLimits(projectId: number, limits: M.WipLimitEntry[]) {
    return this.http.put<M.KanbanBoardView>(`${this.base}/projects/${projectId}/kanban-board/wip-limits`, { limits });
  }

  // agile reports & analytics (phase 10)
  reportStatusCategories(projectId: number) {
    return this.http.get<M.StatusCategoryEntry[]>(`${this.base}/projects/${projectId}/reports/status-categories`);
  }
  reportsOverview(projectId: number) {
    return this.http.get<M.ReportsOverviewView>(`${this.base}/projects/${projectId}/reports/overview`);
  }
  burndown(projectId: number, sprintId?: number | null) {
    return this.http.get<M.SprintBurndownView>(`${this.base}/projects/${projectId}/reports/burndown`,
      { params: sprintId ? { sprintId } : {} });
  }
  velocity(projectId: number, count?: number) {
    return this.http.get<M.VelocityView>(`${this.base}/projects/${projectId}/reports/velocity`,
      { params: count ? { count } : {} });
  }
  reportSprints(projectId: number) {
    return this.http.get<M.SprintSummaryView[]>(`${this.base}/projects/${projectId}/reports/sprints`);
  }
  sprintReport(projectId: number, sprintId: number) {    return this.http.get<M.SprintReportView>(`${this.base}/projects/${projectId}/reports/sprints/${sprintId}`);
  }
  epicProgress(projectId: number) {
    return this.http.get<M.EpicProgressView[]>(`${this.base}/projects/${projectId}/reports/epics`);
  }
  releaseProgress(projectId: number) {
    return this.http.get<M.ReleaseProgressView[]>(`${this.base}/projects/${projectId}/reports/releases`);
  }
  workload(projectId: number, from?: string | null, to?: string | null) {
    const params: Record<string, string> = {};
    if (from) params['from'] = from;
    if (to) params['to'] = to;
    return this.http.get<M.DeveloperWorkloadView>(`${this.base}/projects/${projectId}/reports/workload`, { params });
  }
  sprintComparison(projectId: number, sprintIds: number[] = []) {
    let params = new HttpParams();
    sprintIds.forEach(id => params = params.append('sprintIds', String(id)));
    return this.http.get<M.SprintComparisonView>(`${this.base}/projects/${projectId}/reports/sprint-comparison`, { params });
  }
  agileHistory(projectId: number, from?: string | null, to?: string | null) {
    const params: Record<string, string> = {};
    if (from) params['from'] = from;
    if (to) params['to'] = to;
    return this.http.get<M.AgileHistoryView>(`${this.base}/projects/${projectId}/reports/history`, { params });
  }

  // tags / news
  tags() { return this.http.get<M.TagView[]>(`${this.base}/tags`); }
  news(projectId: number | null) { return this.http.get<M.NewsView[]>(`${this.base}/news`, { params: projectId ? { projectId } : {} }); }
  addNews(n: any) { return this.http.post<M.NewsView>(`${this.base}/news`, n); }
  deleteNews(id: number) { return this.http.delete<void>(`${this.base}/news/${id}`); }

  // ---- Phase 11: advanced filters / query engine
  executeFilter(criteria: M.FilterCriteria, page = 0, size = 50) {
    return this.http.post<M.PageResult<M.IssueSummary>>(`${this.base}/filters/execute`,
      criteria, { params: { page, size } });
  }

  // project configuration
  projectConfig(projectId: number) {
    return this.http.get<M.ProjectConfigView>(`${this.base}/projects/${projectId}/config`);
  }
  projectConfigSection(projectId: number, section: string) {
    return this.http.get<Record<string, any>>(`${this.base}/projects/${projectId}/config/${section}`);
  }
  updateProjectConfigSection(projectId: number, section: string, config: Record<string, any>) {
    return this.http.put<Record<string, any>>(`${this.base}/projects/${projectId}/config/${section}`, config);
  }
  projectConfigHistory(projectId: number) {
    return this.http.get<M.ProjectConfigHistoryView[]>(`${this.base}/projects/${projectId}/config/history`);
  }

  // board columns configuration
  boardConfig(projectId: number, boardType?: string, personal = false) {
    const params: Record<string, string | boolean> = { personal };
    if (boardType) params['boardType'] = boardType;
    return this.http.get<M.BoardConfigView>(`${this.base}/projects/${projectId}/board-config`, { params });
  }
  updateBoardConfig(projectId: number, form: M.BoardConfigForm, boardType?: string, personal = false) {
    const params: Record<string, string | boolean> = { personal };
    if (boardType) params['boardType'] = boardType;
    return this.http.put<M.BoardConfigView>(`${this.base}/projects/${projectId}/board-config`, form, { params });
  }

  // bug aging
  bugAgingConfig(projectId: number) {
    return this.http.get<M.BugAgingConfig>(`${this.base}/projects/${projectId}/bug-aging/config`);
  }
  updateBugAgingConfig(projectId: number, config: M.BugAgingConfig) {
    return this.http.put<M.BugAgingConfig>(`${this.base}/projects/${projectId}/bug-aging/config`, config);
  }
  bugAgingReport(projectId: number, query: { level?: string; issueType?: string; assignee?: string; page?: number; size?: number } = {}) {
    const params: Record<string, string | number> = {};
    for (const [k, v] of Object.entries(query)) {
      if (v !== null && v !== undefined && v !== '') params[k] = v as any;
    }
    return this.http.get<M.BugAgingReport>(`${this.base}/projects/${projectId}/bug-aging/report`, { params });
  }

  // issue audit trail
  issueAudit(issueId: number) {
    return this.http.get<M.IssueAuditView>(`${this.base}/issues/${issueId}/audit`);
  }

  // custom field rules / configuration
  customFieldRules(fieldId: number) {
    return this.http.get<M.CustomFieldRuleView[]>(`${this.base}/custom-fields/${fieldId}/rules`);
  }
  replaceCustomFieldRules(fieldId: number, forms: M.CustomFieldRuleForm[]) {
    return this.http.put<M.CustomFieldRuleView[]>(`${this.base}/custom-fields/${fieldId}/rules`, forms);
  }
  deleteCustomFieldRule(fieldId: number, ruleId: number) {
    return this.http.delete<void>(`${this.base}/custom-fields/${fieldId}/rules/${ruleId}`);
  }
  projectCustomFieldConfig(projectId: number) {
    return this.http.get<M.CustomFieldConfigView[]>(`${this.base}/projects/${projectId}/custom-field-config`);
  }

  // dashboards & widgets
  dashboards(projectId: number) {
    return this.http.get<M.DashboardView[]>(`${this.base}/projects/${projectId}/dashboards`);
  }
  dashboard(id: number) {
    return this.http.get<M.DashboardView>(`${this.base}/dashboards/${id}`);
  }
  createDashboard(projectId: number, form: M.DashboardForm) {
    return this.http.post<M.DashboardView>(`${this.base}/projects/${projectId}/dashboards`, form);
  }
  updateDashboard(id: number, form: M.DashboardForm) {
    return this.http.put<M.DashboardView>(`${this.base}/dashboards/${id}`, form);
  }
  deleteDashboard(id: number) {
    return this.http.delete<void>(`${this.base}/dashboards/${id}`);
  }
  duplicateDashboard(id: number, projectId?: number | null) {
    const params: Record<string, number> = {};
    if (projectId) params['projectId'] = projectId;
    return this.http.post<M.DashboardView>(`${this.base}/dashboards/${id}/duplicate`, {}, { params });
  }
  setDefaultDashboard(id: number, isDefault = true) {
    return this.http.put<M.DashboardView>(`${this.base}/dashboards/${id}/default`, { isDefault });
  }
  updateDashboardShares(id: number, shares: M.DashboardShareForm[]) {
    return this.http.put<M.DashboardView>(`${this.base}/dashboards/${id}/shares`, { shares });
  }
  updateDashboardLayout(id: number, items: M.DashboardLayoutItem[]) {
    return this.http.put<M.DashboardView>(`${this.base}/dashboards/${id}/layout`, { items });
  }
  dashboardTemplates(projectId: number) {
    return this.http.get<Record<string, any>[]>(`${this.base}/projects/${projectId}/dashboard-templates`);
  }
  dashboardWidgets(dashboardId: number) {
    return this.http.get<M.DashboardWidgetView[]>(`${this.base}/dashboards/${dashboardId}/widgets`);
  }
  createWidget(dashboardId: number, form: M.WidgetForm) {
    return this.http.post<M.DashboardWidgetView>(`${this.base}/dashboards/${dashboardId}/widgets`, form);
  }
  updateWidget(widgetId: number, form: M.WidgetForm) {
    return this.http.put<M.DashboardWidgetView>(`${this.base}/widgets/${widgetId}`, form);
  }
  deleteWidget(widgetId: number) {
    return this.http.delete<void>(`${this.base}/widgets/${widgetId}`);
  }
  widgetData(widgetId: number, req?: M.WidgetDataRequest) {
    return this.http.post<M.WidgetDataResponse>(`${this.base}/widgets/${widgetId}/data`, req ?? {});
  }
  dashboardWidgetData(dashboardId: number, widgetId: number, req?: M.WidgetDataRequest) {
    return this.http.post<M.WidgetDataResponse>(`${this.base}/dashboards/${dashboardId}/widgets/${widgetId}/data`, req ?? {});
  }
  widgetCatalog() {
    return this.http.get<M.WidgetCatalogItem[]>(`${this.base}/widgets/catalog`);
  }
  queryPreview(projectId: number, req: M.QueryPreviewRequest) {
    return this.http.post<M.QueryPreviewResponse>(`${this.base}/projects/${projectId}/query/preview`, req);
  }

  // Excel templates / export
  importTemplate(projectId: number, sample = false) {
    return this.http.get(`${this.base}/projects/${projectId}/import/template`,
      { params: { sample }, responseType: 'blob' });
  }
  exportProjectWorkbook(projectId: number, opts: {
    scope?: string; filterId?: number | null; sprintId?: number | null; epicId?: number | null;
    issueIds?: number[]; includeChildren?: boolean; includeAudit?: boolean | null;
  } = {}) {
    let params = new HttpParams();
    const set = (k: string, v: unknown) => { if (v !== null && v !== undefined && v !== '') params = params.set(k, String(v)); };
    set('scope', opts.scope ?? 'ALL'); set('filterId', opts.filterId);
    set('sprintId', opts.sprintId); set('epicId', opts.epicId);
    set('includeChildren', opts.includeChildren ?? false);
    set('includeAudit', opts.includeAudit);
    (opts.issueIds ?? []).forEach(id => params = params.append('issueIds', String(id)));
    return this.http.get(`${this.base}/projects/${projectId}/export/excel`, { params, responseType: 'blob' });
  }
  importPreview(projectId: number, file: File, mode: string) {
    const fd = new FormData();
    fd.append('file', file);
    return this.http.post<M.ImportResultView>(`${this.base}/projects/${projectId}/import/preview`, fd,
      { params: { mode } });
  }
  importExecute(projectId: number, file: File, mode: string, jobId?: number | null, idempotencyKey?: string | null) {
    const fd = new FormData();
    fd.append('file', file);
    const params: Record<string, string | number> = { mode };
    if (jobId) params['jobId'] = jobId;
    if (idempotencyKey) params['idempotencyKey'] = idempotencyKey;
    return this.http.post<M.ImportResultView>(`${this.base}/projects/${projectId}/import/execute`, fd, { params });
  }
  importJobs(projectId: number) {
    return this.http.get<M.ImportJobView[]>(`${this.base}/projects/${projectId}/import/jobs`);
  }
  importJob(projectId: number, jobId: number) {
    return this.http.get<M.ImportJobView>(`${this.base}/projects/${projectId}/import/jobs/${jobId}`);
  }
  importErrors(projectId: number, jobId: number) {
    return this.http.get(`${this.base}/projects/${projectId}/import/jobs/${jobId}/errors`, { responseType: 'blob' });
  }
}
