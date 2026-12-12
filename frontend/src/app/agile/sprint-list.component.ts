import { Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { FeatureService } from '../core/feature.service';
import { ACCESS, SprintForm, SprintSummaryView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { eligibleTargetSprints, resolveScrumProjectId, validateSprintDates } from './scrum.logic';

/** Phase 8: Sprint management (list, create, edit, start, complete, delete) for Scrum projects. */
@Component({
  selector: 'app-sprint-list',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Sprints
          @if (activeProjectName()) {
            <span class="project-badge">{{ activeProjectName() }}</span>
          }
        </h1>
        <p class="page-subtitle">Plan, start, track, and complete Scrum sprints.</p>
      </div>
      <div class="header-actions">
        @if (!auth.currentProject() && features.scrumProjects().length > 1) {
          <select [ngModel]="selectedProjectId()" (ngModelChange)="selectedProjectId.set($event)" aria-label="Scrum project">
            @for (o of features.scrumProjectOptions(); track o.project.id) {
              <option [ngValue]="o.project.id">{{ o.project.name }}</option>
            }
          </select>
        }
        <a routerLink="/agile/backlog" class="btn-link">← Product Backlog</a>
        @if (activeProjectId() && canManage()) {
          <button class="primary" (click)="openCreate()"><app-icon name="plus-circle" size="15" /> New Sprint</button>
        }
      </div>
    </div>

    @if (!activeProjectId()) {
      <div class="panel empty-state">
        <app-icon name="folder-kanban" size="28" />
        <div class="empty-title">No Scrum project selected</div>
        <div class="muted">Select a Scrum project from the top project switcher to manage its sprints.</div>
      </div>
    } @else {
      @if (error) {
        <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
      }

      @if (loading) {
        <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading sprints…</div>
      } @else if (!sprints.length) {
        <div class="panel empty-state">
          <app-icon name="clock" size="28" />
          <div class="empty-title">No sprints yet</div>
          <div class="muted">Create your first sprint and plan items from the Product Backlog.</div>
          @if (canManage()) {
            <button class="primary" (click)="openCreate()"><app-icon name="plus-circle" size="15" /> Create Sprint</button>
          }
        </div>
      } @else {
        <div class="sprint-grid">
          @for (s of sprints; track s.id) {
            <div class="panel sprint-card" [class.active-card]="s.status === 'ACTIVE'">
              <div class="sprint-top">
                <div>
                  <div class="sprint-title-row">
                    <a [routerLink]="['/agile/sprints', s.id]" class="sprint-name">{{ s.name }}</a>
                    <span class="status-pill" [class]="s.status.toLowerCase()">{{ s.status }}</span>
                  </div>
                  @if (s.goal) {
                    <p class="sprint-goal">{{ s.goal }}</p>
                  }
                </div>
                <div class="sprint-dates muted">
                  @if (s.startDate && s.endDate) {
                    {{ s.startDate }} → {{ s.endDate }}
                  } @else {
                    Dates not set
                  }
                </div>
              </div>

              <div class="sprint-stats">
                <div class="stat"><span class="stat-val">{{ s.itemCount }}</span><span class="stat-lbl">Items</span></div>
                <div class="stat"><span class="stat-val">{{ s.totalStoryPoints }}</span><span class="stat-lbl">Story Pts</span></div>
                <div class="stat"><span class="stat-val">{{ s.completedItemCount }}</span><span class="stat-lbl">Completed</span></div>
                <div class="stat"><span class="stat-val">{{ s.completedStoryPoints }}</span><span class="stat-lbl">Done Pts</span></div>
              </div>

              <div class="sprint-actions">
                <a [routerLink]="['/agile/sprints', s.id]" class="btn-link">Open Dashboard & Planning</a>
                @if (canManage()) {
                  @if (s.status !== 'COMPLETED') {
                    <button class="small" (click)="openEdit(s)">Edit</button>
                  }
                  @if (s.status === 'FUTURE') {
                    <button class="primary small" [disabled]="saving || hasActiveSprint()"
                            [title]="hasActiveSprint() ? 'Complete the active sprint first' : 'Start sprint'"
                            (click)="start(s)">Start Sprint</button>
                    <button class="danger small" [disabled]="saving" (click)="remove(s)">Delete</button>
                  }
                  @if (s.status === 'ACTIVE') {
                    <button class="primary small" [disabled]="saving" (click)="openComplete(s)">Complete Sprint</button>
                  }
                }
              </div>
            </div>
          }
        </div>
      }
    }

    <!-- Create / Edit Sprint Modal -->
    @if (showForm) {
      <div class="modal-backdrop" (click)="closeForm()">
        <div class="modal-card panel" (click)="$event.stopPropagation()">
          <div class="panel-header">
            <h2>{{ editingSprint ? 'Edit Sprint' : 'Create Sprint' }}</h2>
            <button class="small" (click)="closeForm()">✕</button>
          </div>
          @if (formError) {
            <div class="err">{{ formError }}</div>
          }
          <div class="form-stack">
            <label>Sprint Name *
              <input [(ngModel)]="form.name" maxlength="128" placeholder="e.g. Sprint 1" />
            </label>
            <label>Sprint Goal
              <textarea [(ngModel)]="form.goal" rows="3" placeholder="What does the team aim to achieve?"></textarea>
            </label>
            <div class="date-row">
              <label>Start Date
                <input type="date" [(ngModel)]="form.startDate" />
              </label>
              <label>End Date
                <input type="date" [(ngModel)]="form.endDate" />
              </label>
            </div>
          </div>
          <div class="modal-actions">
            <button (click)="closeForm()">Cancel</button>
            <button class="primary" [disabled]="saving" (click)="saveForm()">
              {{ saving ? 'Saving…' : (editingSprint ? 'Save Changes' : 'Create Sprint') }}
            </button>
          </div>
        </div>
      </div>
    }

    <!-- Complete Sprint Modal -->
    @if (completingSprint) {
      <div class="modal-backdrop" (click)="completingSprint = null">
        <div class="modal-card panel" (click)="$event.stopPropagation()">
          <div class="panel-header">
            <h2>Complete {{ completingSprint.name }}</h2>
            <button class="small" (click)="completingSprint = null">✕</button>
          </div>
          <p class="muted">
            Completed items: <strong>{{ completingSprint.completedItemCount }}</strong> ·
            Unfinished items: <strong>{{ completingSprint.itemCount - completingSprint.completedItemCount }}</strong>
          </p>
          @if (completingSprint.itemCount - completingSprint.completedItemCount > 0) {
            <div class="form-stack">
              <label>Move unfinished items to:
                <select [(ngModel)]="unfinishedAction">
                  <option value="BACKLOG">Product Backlog</option>
                  @if (targetSprintsForComplete().length > 0) {
                    <option value="SPRINT">Another Future Sprint</option>
                  }
                </select>
              </label>
              @if (unfinishedAction === 'SPRINT') {
                <label>Target Sprint
                  <select [(ngModel)]="targetSprintId">
                    @for (ts of targetSprintsForComplete(); track ts.id) {
                      <option [ngValue]="ts.id">{{ ts.name }}</option>
                    }
                  </select>
                </label>
              }
            </div>
          }
          <div class="modal-actions">
            <button (click)="completingSprint = null">Cancel</button>
            <button class="primary" [disabled]="saving" (click)="confirmComplete()">
              {{ saving ? 'Completing…' : 'Complete Sprint' }}
            </button>
          </div>
        </div>
      </div>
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
    .btn-link { font-size: 13px; font-weight: 600; padding: 6px 12px; border-radius: var(--radius-sm);
      border: 1px solid var(--border-color); background: var(--bg-surface); }
    .sprint-grid { display: flex; flex-direction: column; gap: 12px; }
    .sprint-card { display: flex; flex-direction: column; gap: 12px; padding: 16px 18px; }
    .sprint-card.active-card { border-color: rgba(16, 185, 129, .45); }
    .sprint-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
    .sprint-title-row { display: flex; align-items: center; gap: 10px; }
    .sprint-name { font-size: 17px; font-weight: 700; color: var(--text-main); }
    .sprint-name:hover { color: var(--primary); }
    .sprint-goal { margin: 4px 0 0; color: var(--text-muted); font-size: 13px; }
    .sprint-dates { font-size: 12.5px; white-space: nowrap; }
    .status-pill { font-size: 11px; font-weight: 700; padding: 2px 9px; border-radius: var(--radius-full); letter-spacing: .04em; }
    .status-pill.future { background: rgba(59, 130, 246, .12); color: #1d4ed8; }
    .status-pill.active { background: rgba(16, 185, 129, .14); color: #047857; }
    .status-pill.completed { background: rgba(100, 116, 139, .15); color: #475569; }
    .sprint-stats { display: flex; gap: 20px; flex-wrap: wrap; padding: 10px 12px; border-radius: var(--radius-sm); background: var(--bg-surface-alt); }
    .stat { display: flex; flex-direction: column; }
    .stat-val { font-size: 16px; font-weight: 700; }
    .stat-lbl { font-size: 11px; color: var(--text-muted); text-transform: uppercase; }
    .sprint-actions { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
    .modal-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, .45); display: flex; align-items: center; justify-content: center; z-index: 50; padding: 16px; }
    .modal-card { width: 100%; max-width: 480px; display: flex; flex-direction: column; gap: 14px; }
    .form-stack { display: flex; flex-direction: column; gap: 10px; }
    .form-stack label { display: flex; flex-direction: column; gap: 4px; font-size: 13px; font-weight: 600; }
    .date-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
    .modal-actions { display: flex; justify-content: flex-end; gap: 8px; }
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; color: var(--text-muted); }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; padding: 24px 18px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted); border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
  `]
})
export class SprintListComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  selectedProjectId = signal<number | null>(null);
  activeProjectId = computed(() =>
    resolveScrumProjectId(this.auth.currentProject(), this.features.scrumProjects(), this.selectedProjectId())
  );
  activeProject = computed(() => this.auth.projects().find(p => p.id === this.activeProjectId()) ?? null);
  activeProjectName = computed(() => this.activeProject()?.name ?? '');

  sprints: SprintSummaryView[] = [];
  loading = false;
  saving = false;
  error = '';

  showForm = false;
  editingSprint: SprintSummaryView | null = null;
  form: SprintForm = { name: '', goal: '', startDate: null, endDate: null };
  formError = '';

  completingSprint: SprintSummaryView | null = null;
  unfinishedAction: 'BACKLOG' | 'SPRINT' = 'BACKLOG';
  targetSprintId: number | null = null;

  constructor() {
    effect(() => {
      const pid = this.activeProjectId();
      if (pid) this.load(pid);
      else this.sprints = [];
    });
  }

  canManage(): boolean {
    const p = this.activeProject();
    return !!p && (this.auth.isAdmin() || p.myAccess >= ACCESS.DEVELOPER);
  }

  hasActiveSprint(): boolean {
    return this.sprints.some(s => s.status === 'ACTIVE');
  }

  targetSprintsForComplete(): SprintSummaryView[] {
    return this.completingSprint ? eligibleTargetSprints(this.sprints, this.completingSprint.id) : [];
  }

  load(pid: number) {
    this.loading = true;
    this.error = '';
    this.api.sprints(pid).subscribe({
      next: list => { this.sprints = list; this.loading = false; },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  openCreate() {
    this.editingSprint = null;
    this.form = { name: '', goal: '', startDate: null, endDate: null };
    this.formError = '';
    this.showForm = true;
  }

  openEdit(s: SprintSummaryView) {
    this.editingSprint = s;
    this.form = { name: s.name, goal: s.goal, startDate: s.startDate, endDate: s.endDate };
    this.formError = '';
    this.showForm = true;
  }

  closeForm() {
    this.showForm = false;
    this.editingSprint = null;
  }

  saveForm() {
    const pid = this.activeProjectId();
    if (!pid) return;
    if (!this.form.name?.trim()) { this.formError = 'Sprint name is required.'; return; }
    const dateErr = validateSprintDates(this.form.startDate, this.form.endDate, this.editingSprint?.status === 'ACTIVE');
    if (dateErr) { this.formError = dateErr; return; }

    this.saving = true;
    this.formError = '';
    const req$ = this.editingSprint
      ? this.api.updateSprint(this.editingSprint.id, this.form)
      : this.api.createSprint(pid, this.form);
    req$.subscribe({
      next: () => {
        this.saving = false;
        this.closeForm();
        this.load(pid);
      },
      error: e => {
        this.saving = false;
        this.formError = errMsg(e);
      }
    });
  }

  start(s: SprintSummaryView) {
    const dateErr = validateSprintDates(s.startDate, s.endDate, true);
    if (dateErr) { this.error = dateErr; return; }
    this.saving = true;
    this.error = '';
    this.api.startSprint(s.id).subscribe({
      next: () => { this.saving = false; if (this.activeProjectId()) this.load(this.activeProjectId()!); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }

  openComplete(s: SprintSummaryView) {
    this.completingSprint = s;
    this.unfinishedAction = 'BACKLOG';
    const targets = eligibleTargetSprints(this.sprints, s.id);
    this.targetSprintId = targets.length ? targets[0].id : null;
  }

  confirmComplete() {
    if (!this.completingSprint) return;
    this.saving = true;
    this.error = '';
    this.api.completeSprint(this.completingSprint.id, {
      unfinishedAction: this.unfinishedAction,
      targetSprintId: this.unfinishedAction === 'SPRINT' ? this.targetSprintId : null
    }).subscribe({
      next: () => {
        this.saving = false;
        this.completingSprint = null;
        if (this.activeProjectId()) this.load(this.activeProjectId()!);
      },
      error: e => {
        this.saving = false;
        this.error = errMsg(e);
      }
    });
  }

  remove(s: SprintSummaryView) {
    if (!confirm(`Delete future sprint "${s.name}"? Items in it will return to the backlog.`)) return;
    this.saving = true;
    this.error = '';
    this.api.deleteSprint(s.id).subscribe({
      next: () => { this.saving = false; if (this.activeProjectId()) this.load(this.activeProjectId()!); },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }
}
