import { Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { FeatureService } from '../core/feature.service';
import { ACCESS, BacklogItemView, IssueSummary, MemberView, SprintSummaryView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { FilterBarComponent } from '../shared/filter-bar.component';
import { AgileIssueFormComponent } from './agile-issue-form.component';
import { statusClass, typeInfo } from './agile-ui';
import { resolveScrumProjectId, swapOrder } from './scrum.logic';

/** Phase 8: Product Backlog page for Scrum projects. */
@Component({
  selector: 'app-backlog',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent, FilterBarComponent, AgileIssueFormComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Product Backlog
          @if (activeProjectName()) {
            <span class="project-badge">{{ activeProjectName() }}</span>
          }
        </h1>
        <p class="page-subtitle">Prioritize epics, user stories, tasks and bugs, and assign items to sprints.</p>
      </div>
      <div class="header-actions">
        @if (!auth.currentProject() && features.scrumProjects().length > 1) {
          <select [ngModel]="selectedProjectId()" (ngModelChange)="onPickProject($event)" class="project-picker" aria-label="Scrum project">
            @for (o of features.scrumProjectOptions(); track o.project.id) {
              <option [ngValue]="o.project.id">{{ o.project.name }}</option>
            }
          </select>
        }
        @if (activeProjectId() && canManage()) {
          <button class="secondary" (click)="openCreate('stories')"><app-icon name="plus-circle" size="15" /> New Story</button>
          <button class="primary" (click)="openCreate('tasks')"><app-icon name="plus-circle" size="15" /> New Task</button>
        }
        @if (activeProjectId()) {
          <a routerLink="/agile/sprints" class="btn-link">Manage Sprints →</a>
        }
      </div>
    </div>

    @if (!activeProjectId()) {
      <div class="panel empty-state">
        <app-icon name="folder-kanban" size="28" />
        <div class="empty-title">No Scrum project selected</div>
        <div class="muted">Select a Scrum project from the top project switcher to view its Product Backlog.</div>
      </div>
    } @else {
      <!-- Collapsible Filter & Sort Bar -->
      <app-filter-bar
        [activeCount]="activeFilterCount()"
        [(expanded)]="filtersExpanded"
        (cleared)="clearFilters()">
        <div filter-primary class="backlog-primary-filters">
          <input [(ngModel)]="q" (ngModelChange)="loadBacklog()" placeholder="Search ID or summary…" class="search-input" />
        </div>
        <div filter-actions class="sort-group">
          <select [(ngModel)]="sortBy" (ngModelChange)="loadBacklog()" aria-label="Sort by">
            <option value="rank">Backlog Order</option>
            <option value="priority">Priority</option>
            <option value="storyPoints">Story Points</option>
            <option value="created">Created Date</option>
          </select>
          <select [(ngModel)]="dir" (ngModelChange)="loadBacklog()" aria-label="Sort direction">
            <option value="asc">Asc</option>
            <option value="desc">Desc</option>
          </select>
        </div>
        <div filter-body class="backlog-filter-grid">
          <label>Type
            <select [(ngModel)]="issueType" (ngModelChange)="loadBacklog()" aria-label="Issue type">
              <option [ngValue]="null">All Types</option>
              <option [ngValue]="40">Epic</option>
              <option [ngValue]="30">User Story</option>
              <option [ngValue]="20">Task</option>
              <option [ngValue]="10">Bug</option>
              <option [ngValue]="50">Subtask</option>
            </select>
          </label>
          <label>Epic
            <select [(ngModel)]="epicId" (ngModelChange)="loadBacklog()" aria-label="Epic">
              <option [ngValue]="null">All Epics</option>
              @for (e of epics; track e.id) {
                <option [ngValue]="e.id">#{{ e.id }} {{ e.summary }}</option>
              }
            </select>
          </label>
          <label>Priority
            <select [(ngModel)]="priority" (ngModelChange)="loadBacklog()" aria-label="Priority">
              <option [ngValue]="null">All Priorities</option>
              @for (o of auth.options('priority'); track o.value) {
                <option [ngValue]="o.value">{{ o.label }}</option>
              }
            </select>
          </label>
          <label>Status
            <select [(ngModel)]="status" (ngModelChange)="loadBacklog()" aria-label="Status">
              <option [ngValue]="null">All Statuses</option>
              @for (o of auth.options('status'); track o.value) {
                <option [ngValue]="o.value">{{ o.label }}</option>
              }
            </select>
          </label>
          <label>Assignee
            <select [(ngModel)]="handlerId" (ngModelChange)="loadBacklog()" aria-label="Assignee">
              <option [ngValue]="null">All Assignees</option>
              <option [ngValue]="0">Unassigned</option>
              @for (m of members; track m.userId) {
                <option [ngValue]="m.userId">{{ m.realname || m.username }}</option>
              }
            </select>
          </label>
        </div>
      </app-filter-bar>

      @if (error) {
        <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
      }

      <div class="panel table-panel">
        <div class="panel-header">
          <h2>{{ items.length }} Backlog {{ items.length === 1 ? 'Item' : 'Items' }}</h2>
          <span class="panel-meta">
            {{ totalPoints() }} total pts ·
            @if (canReorder()) { Use ↑ / ↓ to prioritize backlog } @else { Switch sort to Backlog Order to reorder }
          </span>
        </div>

        @if (loading) {
          <div class="loading-row"><span class="spinner spinner-dark"></span> Loading backlog…</div>
        } @else if (!items.length) {
          <div class="empty-state">
            <app-icon name="tag" size="28" />
            <div class="empty-title">No matching backlog items</div>
            <div class="muted">Create a story, task, or bug, or clear your active filters.</div>
          </div>
        } @else {
          <div class="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>ID</th>
                  <th>Type</th>
                  <th>Title</th>
                  <th>Epic / Parent</th>
                  <th>Priority</th>
                  <th>Status</th>
                  <th>Assignee</th>
                  <th class="num">Pts</th>
                  <th>Sprint</th>
                  <th class="right">Actions</th>
                </tr>
              </thead>
              <tbody>
                @for (item of items; track item.id; let idx = $index) {
                  <tr>
                    <td class="nowrap"><a [routerLink]="['/issues', item.id]">#{{ item.id }}</a></td>
                    <td><span class="type-pill" [class]="typeInfo(item.issueType).className">{{ typeInfo(item.issueType).short }}</span></td>
                    <td class="summary-cell">
                      <a [routerLink]="['/issues', item.id]" class="summary-link">{{ item.summary }}</a>
                    </td>
                    <td class="muted parent-cell">
                      @if (item.epicSummary) {
                        <span class="epic-tag">{{ item.epicSummary }}</span>
                      } @else if (item.parentSummary) {
                        <span>#{{ item.parentIssueId }} {{ item.parentSummary }}</span>
                      } @else {
                        <span>—</span>
                      }
                    </td>
                    <td>{{ item.priorityLabel }}</td>
                    <td><span class="chip" [class]="statusClass(item.status)">{{ item.statusLabel }}</span></td>
                    <td class="muted">{{ item.handler?.realname || item.handler?.username || 'Unassigned' }}</td>
                    <td class="num">{{ item.storyPoints ?? '—' }}</td>
                    <td>
                      @if (item.sprint) {
                        <a [routerLink]="['/agile/sprints', item.sprint.id]" class="sprint-pill" [class.active]="item.sprint.status === 'ACTIVE'">
                          {{ item.sprint.name }}
                        </a>
                      } @else {
                        <span class="muted">Backlog</span>
                      }
                    </td>
                    <td class="right nowrap actions-cell">
                      @if (canReorder()) {
                        <button class="small icon-only" [disabled]="idx === 0 || saving" (click)="move(idx, -1)" title="Move up">↑</button>
                        <button class="small icon-only" [disabled]="idx === items.length - 1 || saving" (click)="move(idx, 1)" title="Move down">↓</button>
                      }
                      @if (canManage() && item.issueType !== 40 && openSprints.length > 0) {
                        <select class="sprint-assign" [ngModel]="item.sprint?.id ?? null"
                                (ngModelChange)="assignSprint(item, $event)" [disabled]="saving" aria-label="Assign to sprint">
                          <option [ngValue]="null">Backlog</option>
                          @for (s of openSprints; track s.id) {
                            <option [ngValue]="s.id">{{ s.name }} ({{ s.status }})</option>
                          }
                        </select>
                      }
                      <a [routerLink]="['/issues', item.id, 'edit']" class="action-link">Edit</a>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </div>
    }

    @if (showCreate) {
      <app-agile-issue-form [kind]="createKind" [projectId]="activeProjectId()"
                            (closed)="showCreate = false" (saved)="onCreated()" />
    }
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 16px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; margin: 0 0 4px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .header-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
    .btn-link { font-size: 13px; font-weight: 600; padding: 7px 12px; border-radius: var(--radius-sm);
      border: 1px solid var(--border-color); background: var(--bg-surface); }
    .backlog-primary-filters { display: flex; flex: 1; min-width: 0; }
    .backlog-primary-filters .search-input { width: 100%; max-width: 340px; }
    .backlog-filter-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(165px, 1fr)); gap: 10px; }
    .sort-group { display: flex; gap: 6px; }
    .sort-group select { width: auto; }
    @media (max-width: 640px) {
      .backlog-primary-filters .search-input { max-width: none; }
      .sort-group { width: 100%; }
      .sort-group select { flex: 1; }
    }
    .table-panel { padding: 0; overflow: hidden; }
    .table-panel .panel-header { padding: 14px 18px; margin: 0; }
    .panel-meta { color: var(--text-subtle); font-size: 12px; }
    .table-scroll { overflow-x: auto; }
    table { min-width: 960px; }
    .summary-cell { max-width: 300px; }
    .summary-link { font-weight: 600; color: var(--text-main); }
    .summary-link:hover { color: var(--primary); }
    .parent-cell { max-width: 180px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 12px; }
    .epic-tag { padding: 2px 7px; border-radius: var(--radius-sm); background: rgba(124, 58, 237, .1); color: #6d28d9; font-weight: 500; }
    .num { text-align: right; }
    .actions-cell { display: flex; gap: 6px; justify-content: flex-end; align-items: center; }
    .icon-only { padding: 4px 8px; min-width: 28px; }
    .sprint-assign { font-size: 12px; padding: 3px 6px; max-width: 150px; }
    .sprint-pill { display: inline-flex; padding: 2px 8px; border-radius: var(--radius-full); font-size: 11.5px;
      font-weight: 600; background: var(--bg-surface-alt); border: 1px solid var(--border-color); color: var(--text-main); }
    .sprint-pill.active { background: rgba(16, 185, 129, .12); color: #047857; border-color: rgba(16, 185, 129, .35); }
    .type-pill { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: var(--radius-full);
      font-size: 10.5px; font-weight: 700; letter-spacing: .04em; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .type-bug { background: rgba(239, 68, 68, .12); color: #b91c1c; }
    .type-subtask { background: rgba(100, 116, 139, .14); color: #475569; }
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; color: var(--text-muted); }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; padding: 24px 18px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted); border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
  `]
})
export class BacklogComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  selectedProjectId = signal<number | null>(null);
  activeProjectId = computed(() =>
    resolveScrumProjectId(this.auth.currentProject(), this.features.scrumProjects(), this.selectedProjectId())
  );
  activeProject = computed(() => this.auth.projects().find(p => p.id === this.activeProjectId()) ?? null);
  activeProjectName = computed(() => this.activeProject()?.name ?? '');

  items: BacklogItemView[] = [];
  epics: IssueSummary[] = [];
  members: MemberView[] = [];
  sprints: SprintSummaryView[] = [];
  openSprints: SprintSummaryView[] = [];

  q = '';
  issueType: number | null = null;
  epicId: number | null = null;
  priority: number | null = null;
  status: number | null = null;
  handlerId: number | null = null;
  sortBy = 'rank';
  dir = 'asc';
  filtersExpanded = false;

  loading = false;
  saving = false;
  error = '';
  showCreate = false;
  createKind: 'stories' | 'tasks' = 'stories';

  typeInfo = typeInfo;
  statusClass = statusClass;

  constructor() {
    effect(() => {
      const pid = this.activeProjectId();
      if (pid) {
        this.loadProjectContext(pid);
      } else {
        this.items = [];
        this.epics = [];
        this.members = [];
        this.sprints = [];
        this.openSprints = [];
      }
    });
  }

  onPickProject(id: number) {
    this.selectedProjectId.set(id);
  }

  canManage(): boolean {
    const p = this.activeProject();
    return !!p && (this.auth.isAdmin() || p.myAccess >= ACCESS.DEVELOPER);
  }

  canReorder(): boolean {
    return this.canManage() && this.sortBy === 'rank' && !this.q && !this.issueType && !this.epicId
      && !this.priority && !this.status && this.handlerId === null;
  }

  activeFilterCount(): number {
    let n = 0;
    if (this.issueType !== null) n++;
    if (this.epicId !== null) n++;
    if (this.priority !== null) n++;
    if (this.status !== null) n++;
    if (this.handlerId !== null) n++;
    return n;
  }

  clearFilters() {
    this.q = '';
    this.issueType = null;
    this.epicId = null;
    this.priority = null;
    this.status = null;
    this.handlerId = null;
    this.loadBacklog();
  }

  totalPoints(): number {
    return this.items.reduce((sum, i) => sum + (i.storyPoints ?? 0), 0);
  }

  loadProjectContext(pid: number) {
    this.loading = true;
    this.error = '';
    forkJoin({
      epics: this.api.agileList('epics', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      members: this.api.members(pid).pipe(catchError(() => of([] as MemberView[]))),
      sprints: this.api.sprints(pid).pipe(catchError(() => of([] as SprintSummaryView[])))
    }).subscribe({
      next: res => {
        this.epics = res.epics;
        this.members = res.members;
        this.sprints = res.sprints;
        this.openSprints = res.sprints.filter(s => s.status !== 'COMPLETED');
        this.loadBacklog();
      },
      error: e => {
        this.loading = false;
        this.error = errMsg(e);
      }
    });
  }

  loadBacklog() {
    const pid = this.activeProjectId();
    if (!pid) return;
    this.loading = true;
    this.error = '';
    this.api.backlog(pid, {
      q: this.q.trim() || null,
      issueType: this.issueType,
      epicId: this.epicId,
      priority: this.priority,
      status: this.status,
      handlerId: this.handlerId,
      sortBy: this.sortBy,
      dir: this.dir
    }).subscribe({
      next: list => {
        this.items = list;
        this.loading = false;
      },
      error: e => {
        this.loading = false;
        this.error = errMsg(e);
      }
    });
  }

  move(index: number, delta: -1 | 1) {
    const pid = this.activeProjectId();
    if (!pid) return;
    const nextOrder = swapOrder(this.items, index, delta);
    if (!nextOrder) return;
    this.saving = true;
    this.api.reorderBacklog(pid, nextOrder).subscribe({
      next: updated => {
        this.items = updated;
        this.saving = false;
      },
      error: e => {
        this.saving = false;
        this.error = errMsg(e);
      }
    });
  }

  assignSprint(item: BacklogItemView, targetSprintId: number | null) {
    this.saving = true;
    this.error = '';
    if (targetSprintId === null) {
      if (!item.sprint) { this.saving = false; return; }
      this.api.removeSprintIssue(item.sprint.id, item.id).subscribe({
        next: () => { this.saving = false; this.loadBacklog(); },
        error: e => { this.saving = false; this.error = errMsg(e); }
      });
    } else {
      this.api.addSprintIssues(targetSprintId, [item.id]).subscribe({
        next: () => { this.saving = false; this.loadBacklog(); },
        error: e => { this.saving = false; this.error = errMsg(e); }
      });
    }
  }

  openCreate(kind: 'stories' | 'tasks') {
    this.createKind = kind;
    this.showCreate = true;
  }

  onCreated() {
    this.showCreate = false;
    const pid = this.activeProjectId();
    if (pid) this.loadProjectContext(pid);
  }
}
