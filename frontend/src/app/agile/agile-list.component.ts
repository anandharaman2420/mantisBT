import { Component, OnInit, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { AgileKind, IssueSummary, IssueView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { AgileIssueFormComponent } from './agile-issue-form.component';
import { ISSUE_TYPE, statusClass, typeInfo } from './agile-ui';

/** One management page for Epics, User Stories or Tasks (selected by route data). */
@Component({
  selector: 'app-agile-list',
  standalone: true,
  imports: [RouterLink, IconComponent, AgileIssueFormComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          <span class="title-icon" [class]="info.className"><app-icon [name]="info.icon" size="18" /></span>
          {{ title }}
          @if (auth.currentProject()) { <span class="project-badge">{{ auth.currentProject()!.name }}</span> }
        </h1>
        <p class="page-subtitle">{{ subtitle }}</p>
      </div>
      <div class="header-actions">
        <button class="primary" (click)="openCreate()">
          <app-icon name="plus-circle" size="16" /> {{ newLabel }}
        </button>
      </div>
    </div>

    @if (error) {
      <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
    }

    <div class="panel table-panel">
      <div class="panel-header">
        <h2>{{ items.length }} {{ items.length === 1 ? info.label : info.label + 's' }}</h2>
        <span class="panel-meta">ID · type · status · assignee · story points</span>
      </div>

      @if (loading) {
        <div class="loading-row"><span class="spinner spinner-dark"></span> Loading…</div>
      } @else if (!items.length) {
        <div class="empty-state">
          <app-icon [name]="info.icon" size="28" />
          <div class="empty-title">No {{ info.label.toLowerCase() }}s yet</div>
          <div class="muted">Create the first one to start shaping the hierarchy.</div>
          <button class="primary" (click)="openCreate()"><app-icon name="plus-circle" size="16" /> {{ newLabel }}</button>
        </div>
      } @else {
        <div class="table-scroll">
          <table>
            <thead>
              <tr>
                <th>ID</th><th>Type</th><th>Summary</th><th>Parent / Epic</th><th>Status</th>
                <th>Assignee</th><th class="num">Points</th><th class="right">Actions</th>
              </tr>
            </thead>
            <tbody>
              @for (i of items; track i.id) {
                <tr class="clickable">
                  <td class="nowrap"><a [routerLink]="['/issues', i.id]">#{{ i.id }}</a></td>
                  <td><span class="type-pill" [class]="typeInfo(i.issueType).className">{{ typeInfo(i.issueType).short }}</span></td>
                  <td class="summary-cell">
                    <a [routerLink]="['/issues', i.id]" class="summary-link">{{ i.summary }}</a>
                  </td>
                  <td class="muted parent-cell">{{ parentLabel(i) }}</td>
                  <td><span class="chip" [class]="statusClass(i.status)">{{ auth.label('status', i.status) }}</span></td>
                  <td class="muted">{{ i.handler?.realname || i.handler?.username || 'Unassigned' }}</td>
                  <td class="num">{{ i.storyPoints ?? '—' }}</td>
                  <td class="right nowrap actions-cell">
                    @if (i.issueType === 40) {
                      <a [routerLink]="['/agile/hierarchy', i.id]" class="action-link">Hierarchy</a>
                    }
                    <button class="small" (click)="edit(i.id)"><app-icon name="sliders" size="14" /> Edit</button>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </div>

    @if (showForm) {
      <app-agile-issue-form [kind]="kind" [projectId]="auth.projectId()"
                            [parentId]="createParentId" [epicId]="createEpicId"
                            [editIssue]="editingIssue" (closed)="closeForm()" (saved)="onSaved()" />
    }
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 18px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; letter-spacing: -0.025em; margin: 0 0 4px;
      display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .title-icon { width: 34px; height: 34px; border-radius: var(--radius-sm); display: inline-flex;
      align-items: center; justify-content: center; }
    .table-panel { padding: 0; overflow: hidden; }
    .table-panel .panel-header { padding: 14px 18px; margin: 0; }
    .panel-meta { color: var(--text-subtle); font-size: 12px; }
    .table-scroll { overflow-x: auto; }
    table { min-width: 850px; }
    .summary-cell { max-width: 360px; }
    .summary-link { font-weight: 600; color: var(--text-main); }
    .summary-link:hover { color: var(--primary); }
    .parent-cell { white-space: nowrap; font-size: 12.5px; }
    .num { text-align: right; }
    .actions-cell { display: flex; gap: 6px; justify-content: flex-end; }
    .action-link { font-size: 12px; align-self: center; }
    .type-pill { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: var(--radius-full);
      font-size: 10.5px; font-weight: 700; letter-spacing: .04em; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .type-bug { background: rgba(239, 68, 68, .12); color: #b91c1c; }
    .type-subtask { background: rgba(100, 116, 139, .14); color: #475569; }
    .type-other { background: var(--bg-surface-alt); color: var(--text-muted); }
    .title-icon.type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .title-icon.type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .title-icon.type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px;
      color: var(--text-muted); text-align: center; }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; padding: 24px 18px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted);
      border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
    @media (max-width: 700px) { .actions-cell { flex-direction: column; align-items: flex-end; } }
  `]
})
export class AgileListComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);

  kind: AgileKind = 'epics';
  title = 'Agile Issues';
  subtitle = '';
  newLabel = 'New Issue';
  info = typeInfo(ISSUE_TYPE.EPIC);

  items: IssueSummary[] = [];
  epics: IssueSummary[] = [];
  loading = false;
  error = '';

  showForm = false;
  editingIssue: IssueView | null = null;
  createParentId: number | null = null;
  createEpicId: number | null = null;

  readonly typeInfo = typeInfo;
  readonly statusClass = statusClass;

  constructor() {
    const kind = (this.route.snapshot.data['kind'] || 'epics') as AgileKind;
    this.kind = kind;
    const meta: Record<AgileKind, { title: string; subtitle: string; newLabel: string; type: number }> = {
      epics: { title: 'Epic Management', newLabel: 'New Epic', type: ISSUE_TYPE.EPIC,
        subtitle: 'Plan large bodies of work and track the stories that deliver them.' },
      stories: { title: 'User Story Management', newLabel: 'New User Story', type: ISSUE_TYPE.STORY,
        subtitle: 'Break epics into user stories with acceptance criteria and story points.' },
      tasks: { title: 'Task Management', newLabel: 'New Task', type: ISSUE_TYPE.TASK,
        subtitle: 'Track the concrete tasks that implement stories and epics.' },
      subtasks: { title: 'Subtask Management', newLabel: 'New Subtask', type: ISSUE_TYPE.SUBTASK,
        subtitle: 'Small units of work below a story, task or bug.' }
    };
    const m = meta[kind];
    this.title = m.title;
    this.subtitle = m.subtitle;
    this.newLabel = m.newLabel;
    this.info = typeInfo(m.type);
  }

  ngOnInit() {
    const params = this.route.snapshot.queryParamMap;
    const p = params.get('parentId');
    const e = params.get('epicId');
    this.createParentId = p ? Number(p) : null;
    this.createEpicId = e ? Number(e) : null;
    this.showForm = this.createParentId != null || this.createEpicId != null;
    this.load();
  }

  load() {
    this.loading = true;
    this.error = '';
    const pid = this.auth.projectId();
    forkJoin({
      items: this.api.agileList(this.kind, pid).pipe(catchError(err => {
        this.error = err?.error?.message || 'Could not load the agile hierarchy.';
        return of([] as IssueSummary[]);
      })),
      epics: this.api.agileList('epics', pid).pipe(catchError(() => of([] as IssueSummary[])))
    }).subscribe(({ items, epics }) => {
      this.items = items;
      this.epics = epics;
      this.loading = false;
    });
  }

  openCreate() {
    this.editingIssue = null;
    this.showForm = true;
  }

  edit(id: number) {
    this.error = '';
    this.api.issue(id).subscribe({
      next: issue => { this.editingIssue = issue; this.showForm = true; },
      error: e => this.error = e?.error?.message || 'Could not load this issue.'
    });
  }

  onSaved() {
    this.showForm = false;
    this.editingIssue = null;
    this.load();
  }

  closeForm() {
    this.showForm = false;
    this.editingIssue = null;
  }

  parentLabel(i: IssueSummary): string {
    if (i.parentIssueId) {
      if (i.parentIssueId === i.epicId) {
        return 'Epic #' + i.parentIssueId;
      }
      return '#' + i.parentIssueId;
    }
    if (i.epicId) {
      const epic = this.epics.find(e => e.id === i.epicId);
      return epic ? 'Epic: ' + epic.summary : 'Epic #' + i.epicId;
    }
    return '—';
  }
}
