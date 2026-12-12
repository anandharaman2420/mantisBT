import { DatePipe } from '@angular/common';
import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { ACCESS, BacklogItemView, SprintDashboardView, SprintSummaryView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { statusClass, typeInfo } from './agile-ui';
import { canAddIssueToSprint, eligibleTargetSprints, validateSprintDates } from './scrum.logic';

/** Phase 8: Sprint Dashboard, Sprint Planning, and Sprint History. */
@Component({
  selector: 'app-sprint-dashboard',
  standalone: true,
  imports: [FormsModule, RouterLink, DatePipe, IconComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <div class="breadcrumb"><a routerLink="/agile/sprints">← All Sprints</a></div>
        @if (dashboard) {
          <h1 class="page-title">
            {{ dashboard.sprint.name }}
            <span class="status-pill" [class]="dashboard.sprint.status.toLowerCase()">{{ dashboard.sprint.status }}</span>
            <span class="project-badge">{{ dashboard.sprint.projectName }}</span>
          </h1>
          @if (dashboard.sprint.goal) {
            <p class="page-subtitle">{{ dashboard.sprint.goal }}</p>
          }
          <p class="muted dates-line">
            @if (dashboard.sprint.startDate && dashboard.sprint.endDate) {
              {{ dashboard.sprint.startDate }} → {{ dashboard.sprint.endDate }}
            } @else {
              Dates not set
            }
          </p>
        } @else {
          <h1 class="page-title">Sprint Dashboard</h1>
        }
      </div>

      @if (dashboard && canManage()) {
        <div class="header-actions">
          @if (dashboard.sprint.status === 'FUTURE') {
            <button class="primary" [disabled]="saving" (click)="start()">Start Sprint</button>
          }
          @if (dashboard.sprint.status === 'ACTIVE') {
            <button class="primary" [disabled]="saving" (click)="openComplete()">Complete Sprint</button>
          }
          <a routerLink="/agile/backlog" class="btn-link">Product Backlog</a>
        </div>
      }
    </div>

    @if (error) {
      <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
    }

    @if (loading) {
      <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading sprint dashboard…</div>
    } @else if (dashboard) {
      <!-- KPI Cards -->
      <div class="kpi-grid">
        <div class="panel kpi">
          <div class="kpi-lbl">Total Items</div>
          <div class="kpi-val">{{ dashboard.totalItems }}</div>
          <div class="kpi-sub">{{ dashboard.unassignedItems }} unassigned</div>
        </div>
        <div class="panel kpi">
          <div class="kpi-lbl">Total Story Points</div>
          <div class="kpi-val">{{ dashboard.totalStoryPoints }}</div>
          <div class="kpi-sub">Planned scope</div>
        </div>
        <div class="panel kpi">
          <div class="kpi-lbl">Completed</div>
          <div class="kpi-val ok">{{ dashboard.completedItems }} items</div>
          <div class="kpi-sub">{{ dashboard.completedStoryPoints }} pts done</div>
        </div>
        <div class="panel kpi">
          <div class="kpi-lbl">Remaining</div>
          <div class="kpi-val">{{ dashboard.remainingItems }} items</div>
          <div class="kpi-sub">{{ dashboard.remainingStoryPoints }} pts left</div>
        </div>
      </div>

      <!-- Breakdown Panels -->
      <div class="breakdown-grid">
        <div class="panel">
          <div class="panel-header"><h2>By Status</h2></div>
          @for (g of dashboard.byStatus; track g.key) {
            <div class="group-row">
              <span class="chip" [class]="statusClass(+g.key)">{{ g.label }}</span>
              <span>{{ g.count }} items · {{ g.storyPoints }} pts</span>
            </div>
          } @empty {
            <div class="muted">No items in sprint.</div>
          }
        </div>

        <div class="panel">
          <div class="panel-header"><h2>By Type</h2></div>
          @for (g of dashboard.byType; track g.key) {
            <div class="group-row">
              <span class="type-pill" [class]="typeInfo(+g.key).className">{{ typeInfo(+g.key).short }}</span>
              <span>{{ g.count }} items · {{ g.storyPoints }} pts</span>
            </div>
          } @empty {
            <div class="muted">No items in sprint.</div>
          }
        </div>

        <div class="panel">
          <div class="panel-header"><h2>By Assignee</h2></div>
          @for (a of dashboard.byAssignee; track a.userId) {
            <div class="group-row">
              <strong>{{ a.name }}</strong>
              <span>{{ a.completedCount }}/{{ a.totalCount }} done · {{ a.totalStoryPoints }} pts</span>
            </div>
          } @empty {
            <div class="muted">No items in sprint.</div>
          }
        </div>
      </div>

      <!-- Sprint Items -->
      <div class="panel table-panel">
        <div class="panel-header">
          <h2>Sprint Work Items ({{ dashboard.items.length }})</h2>
        </div>
        @if (!dashboard.items.length) {
          <div class="empty-state">
            <app-icon name="tag" size="26" />
            <div class="empty-title">Sprint is empty</div>
            <div class="muted">Add stories, tasks, or bugs from the backlog below.</div>
          </div>
        } @else {
          <div class="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>ID</th><th>Type</th><th>Summary</th><th>Status</th><th>Assignee</th>
                  <th class="num">Pts</th><th class="right">Actions</th>
                </tr>
              </thead>
              <tbody>
                @for (item of dashboard.items; track item.id) {
                  <tr>
                    <td><a [routerLink]="['/issues', item.id]">#{{ item.id }}</a></td>
                    <td><span class="type-pill" [class]="typeInfo(item.issueType).className">{{ typeInfo(item.issueType).short }}</span></td>
                    <td><a [routerLink]="['/issues', item.id]" class="summary-link">{{ item.summary }}</a></td>
                    <td><span class="chip" [class]="statusClass(item.status)">{{ item.statusLabel }}</span></td>
                    <td class="muted">{{ item.handler?.realname || item.handler?.username || 'Unassigned' }}</td>
                    <td class="num">{{ item.storyPoints ?? '—' }}</td>
                    <td class="right nowrap">
                      @if (canManage() && dashboard.sprint.status !== 'COMPLETED') {
                        <button class="small" [disabled]="saving" (click)="removeFromSprint(item.id)">Remove</button>
                      }
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </div>

      <!-- Sprint Planning: Add Backlog Items -->
      @if (canManage() && dashboard.sprint.status !== 'COMPLETED') {
        <div class="panel table-panel">
          <div class="panel-header">
            <h2>Add from Product Backlog</h2>
            <span class="panel-meta">Stories, tasks, bugs & subtasks not yet in this sprint</span>
          </div>
          @if (!availableBacklog.length) {
            <div class="empty-state">
              <div class="muted">No eligible backlog items available to add.</div>
            </div>
          } @else {
            <div class="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>ID</th><th>Type</th><th>Summary</th><th>Priority</th><th>Current Sprint</th>
                    <th class="num">Pts</th><th class="right">Add</th>
                  </tr>
                </thead>
                <tbody>
                  @for (b of availableBacklog; track b.id) {
                    <tr>
                      <td><a [routerLink]="['/issues', b.id]">#{{ b.id }}</a></td>
                      <td><span class="type-pill" [class]="typeInfo(b.issueType).className">{{ typeInfo(b.issueType).short }}</span></td>
                      <td>{{ b.summary }}</td>
                      <td>{{ b.priorityLabel }}</td>
                      <td class="muted">{{ b.sprint ? b.sprint.name : 'Backlog' }}</td>
                      <td class="num">{{ b.storyPoints ?? '—' }}</td>
                      <td class="right">
                        <button class="primary small" [disabled]="saving" (click)="addToSprint(b.id)">
                          {{ b.sprint ? 'Move Here' : '+ Add' }}
                        </button>
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      }

      <!-- Sprint History -->
      <div class="panel">
        <div class="panel-header"><h2>Sprint History</h2></div>
        @for (h of dashboard.history; track h.id) {
          <div class="hist-row">
            <span class="hist-type">{{ h.eventType }}</span>
            <span>{{ h.details }}</span>
            <span class="muted hist-meta">
              {{ h.user?.realname || h.user?.username || 'System' }} · {{ h.createdAt | date:'short' }}
            </span>
          </div>
        } @empty {
          <div class="muted">No history events recorded yet.</div>
        }
      </div>
    }

    <!-- Complete Sprint Modal -->
    @if (showComplete && dashboard) {
      <div class="modal-backdrop" (click)="showComplete = false">
        <div class="modal-card panel" (click)="$event.stopPropagation()">
          <div class="panel-header">
            <h2>Complete {{ dashboard.sprint.name }}</h2>
            <button class="small" (click)="showComplete = false">✕</button>
          </div>
          <p class="muted">
            Completed: <strong>{{ dashboard.completedItems }}</strong> ·
            Unfinished: <strong>{{ dashboard.remainingItems }}</strong>
          </p>
          @if (dashboard.remainingItems > 0) {
            <div class="form-stack">
              <label>Move unfinished items to:
                <select [(ngModel)]="unfinishedAction">
                  <option value="BACKLOG">Product Backlog</option>
                  @if (targetSprints().length > 0) {
                    <option value="SPRINT">Another Future Sprint</option>
                  }
                </select>
              </label>
              @if (unfinishedAction === 'SPRINT') {
                <label>Target Sprint
                  <select [(ngModel)]="targetSprintId">
                    @for (ts of targetSprints(); track ts.id) {
                      <option [ngValue]="ts.id">{{ ts.name }}</option>
                    }
                  </select>
                </label>
              }
            </div>
          }
          <div class="modal-actions">
            <button (click)="showComplete = false">Cancel</button>
            <button class="primary" [disabled]="saving" (click)="confirmComplete()">Complete Sprint</button>
          </div>
        </div>
      </div>
    }
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 16px; }
    .breadcrumb { font-size: 13px; margin-bottom: 4px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; margin: 0 0 4px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0 0 4px; }
    .dates-line { font-size: 12.5px; margin: 0; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .header-actions { display: flex; gap: 8px; align-items: center; }
    .btn-link { font-size: 13px; font-weight: 600; padding: 7px 12px; border-radius: var(--radius-sm);
      border: 1px solid var(--border-color); background: var(--bg-surface); }
    .status-pill { font-size: 11px; font-weight: 700; padding: 2px 9px; border-radius: var(--radius-full); }
    .status-pill.future { background: rgba(59, 130, 246, .12); color: #1d4ed8; }
    .status-pill.active { background: rgba(16, 185, 129, .14); color: #047857; }
    .status-pill.completed { background: rgba(100, 116, 139, .15); color: #475569; }
    .kpi-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); gap: 12px; }
    .kpi { padding: 14px 16px; display: flex; flex-direction: column; gap: 4px; }
    .kpi-lbl { font-size: 12px; font-weight: 600; color: var(--text-muted); text-transform: uppercase; }
    .kpi-val { font-size: 24px; font-weight: 700; }
    .kpi-val.ok { color: #047857; }
    .kpi-sub { font-size: 12px; color: var(--text-muted); }
    .breakdown-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 12px; }
    .group-row { display: flex; justify-content: space-between; align-items: center; padding: 6px 0; border-bottom: 1px solid var(--border-color); font-size: 13px; }
    .group-row:last-child { border-bottom: none; }
    .table-panel { padding: 0; overflow: hidden; }
    .table-panel .panel-header { padding: 14px 18px; margin: 0; }
    .panel-meta { color: var(--text-subtle); font-size: 12px; }
    .table-scroll { overflow-x: auto; }
    .summary-link { font-weight: 600; color: var(--text-main); }
    .num { text-align: right; }
    .type-pill { display: inline-flex; padding: 2px 8px; border-radius: var(--radius-full); font-size: 10.5px; font-weight: 700; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .type-bug { background: rgba(239, 68, 68, .12); color: #b91c1c; }
    .type-subtask { background: rgba(100, 116, 139, .14); color: #475569; }
    .hist-row { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; padding: 7px 0; border-bottom: 1px solid var(--border-color); font-size: 13px; }
    .hist-row:last-child { border-bottom: none; }
    .hist-type { font-size: 11px; font-weight: 700; padding: 2px 7px; border-radius: var(--radius-sm); background: var(--bg-surface-alt); }
    .hist-meta { margin-left: auto; font-size: 12px; }
    .modal-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, .45); display: flex; align-items: center; justify-content: center; z-index: 50; padding: 16px; }
    .modal-card { width: 100%; max-width: 460px; display: flex; flex-direction: column; gap: 14px; }
    .form-stack { display: flex; flex-direction: column; gap: 10px; }
    .form-stack label { display: flex; flex-direction: column; gap: 4px; font-size: 13px; font-weight: 600; }
    .modal-actions { display: flex; justify-content: flex-end; gap: 8px; }
    .empty-state { padding: 30px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; color: var(--text-muted); }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; padding: 24px 18px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted); border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
  `]
})
export class SprintDashboardComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);

  sprintId = 0;
  dashboard: SprintDashboardView | null = null;
  availableBacklog: BacklogItemView[] = [];
  projectSprints: SprintSummaryView[] = [];

  loading = false;
  saving = false;
  error = '';

  showComplete = false;
  unfinishedAction: 'BACKLOG' | 'SPRINT' = 'BACKLOG';
  targetSprintId: number | null = null;

  typeInfo = typeInfo;
  statusClass = statusClass;

  ngOnInit() {
    this.route.paramMap.subscribe(params => {
      this.sprintId = Number(params.get('id'));
      if (this.sprintId) this.load();
    });
  }

  canManage(): boolean {
    if (!this.dashboard) return false;
    const p = this.auth.projects().find(x => x.id === this.dashboard!.sprint.projectId);
    return !!p && (this.auth.isAdmin() || p.myAccess >= ACCESS.DEVELOPER);
  }

  targetSprints(): SprintSummaryView[] {
    return this.dashboard ? eligibleTargetSprints(this.projectSprints, this.dashboard.sprint.id) : [];
  }

  load() {
    this.loading = true;
    this.error = '';
    this.api.sprintDashboard(this.sprintId).subscribe({
      next: d => {
        this.dashboard = d;
        this.loading = false;
        const pid = d.sprint.projectId;
        forkJoin({
          backlog: this.api.backlog(pid, { includeSubtasks: true }).pipe(catchError(() => of([] as BacklogItemView[]))),
          sprints: this.api.sprints(pid).pipe(catchError(() => of([] as SprintSummaryView[])))
        }).subscribe(res => {
          this.availableBacklog = res.backlog.filter(item =>
            canAddIssueToSprint(item, d.sprint.id, d.sprint.status)
          );
          this.projectSprints = res.sprints;
        });
      },
      error: e => {
        this.loading = false;
        this.error = errMsg(e);
      }
    });
  }

  addToSprint(issueId: number) {
    this.saving = true;
    this.error = '';
    this.api.addSprintIssues(this.sprintId, [issueId]).subscribe({
      next: () => { this.saving = false; this.load(); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }

  removeFromSprint(issueId: number) {
    this.saving = true;
    this.error = '';
    this.api.removeSprintIssue(this.sprintId, issueId).subscribe({
      next: () => { this.saving = false; this.load(); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }

  start() {
    if (!this.dashboard) return;
    const dateErr = validateSprintDates(this.dashboard.sprint.startDate, this.dashboard.sprint.endDate, true);
    if (dateErr) { this.error = dateErr; return; }
    this.saving = true;
    this.error = '';
    this.api.startSprint(this.sprintId).subscribe({
      next: () => { this.saving = false; this.load(); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }

  openComplete() {
    this.unfinishedAction = 'BACKLOG';
    const targets = this.targetSprints();
    this.targetSprintId = targets.length ? targets[0].id : null;
    this.showComplete = true;
  }

  confirmComplete() {
    this.saving = true;
    this.error = '';
    this.api.completeSprint(this.sprintId, {
      unfinishedAction: this.unfinishedAction,
      targetSprintId: this.unfinishedAction === 'SPRINT' ? this.targetSprintId : null
    }).subscribe({
      next: () => { this.saving = false; this.showComplete = false; this.load(); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }
}
