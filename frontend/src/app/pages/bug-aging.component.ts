import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { BugAgingConfig, BugAgingReport } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { agingLevelClass } from './project-features.logic';

/** Phase 11: configurable bug aging thresholds, reference date, filtered report and widgets source. */
@Component({
  selector: 'app-bug-aging',
  standalone: true,
  imports: [FormsModule, DatePipe, RouterLink, IconComponent],
  template: `
  <div class="bug-aging-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Bug Aging
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">Configurable aging thresholds and reference date, with a database-filtered aging report.</p>
      </div>
      @if (projectId) {
        <button class="small" [disabled]="loading" (click)="reload()">
          <app-icon name="refresh-cw" size="14" /> Refresh
        </button>
      }
    </div>

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="clock" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Bug aging thresholds are project-scoped. Pick one in the top project switcher.</div>
      </div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }

      <div class="panel config-panel">
        <div class="panel-header">
          <h2>Aging thresholds</h2>
          @if (!canEdit()) { <span class="badge">read-only</span> }
        </div>
        @if (config) {
          <div class="form-grid">
            <label>Warning at (days)
              <input type="number" min="1" [(ngModel)]="config.warningDays" [disabled]="!canEdit()" />
            </label>
            <label>High at (days)
              <input type="number" min="2" [(ngModel)]="config.highDays" [disabled]="!canEdit()" />
            </label>
            <label>Critical at (days)
              <input type="number" min="3" [(ngModel)]="config.criticalDays" [disabled]="!canEdit()" />
            </label>
            <label>Reference date
              <select [(ngModel)]="config.reference" [disabled]="!canEdit()">
                <option value="CREATED">Created date</option>
                <option value="LAST_STATUS_CHANGE">Last status change</option>
                <option value="LAST_UPDATED">Last updated</option>
                <option value="DUE_DATE">Due date</option>
              </select>
            </label>
            <label class="check-line">
              <input type="checkbox" [(ngModel)]="config.includeReopened" [disabled]="!canEdit()" /> Include reopened issues
            </label>
          </div>

          <div class="multi-field">
            <span class="field-label">Eligible issue types</span>
            <div class="chip-checks">
              @for (o of auth.options('issue_type'); track o.value) {
                <label class="check-chip">
                  <input type="checkbox" [checked]="config.issueTypes.includes(o.value)"
                         [disabled]="!canEdit()" (change)="toggleNumber(config.issueTypes, o.value)" /> {{ o.label }}
                </label>
              }
            </div>
          </div>
          <div class="multi-field">
            <span class="field-label">Eligible priorities</span>
            <div class="chip-checks">
              @for (o of auth.options('priority'); track o.value) {
                <label class="check-chip">
                  <input type="checkbox" [checked]="config.priorities.includes(o.value)"
                         [disabled]="!canEdit()" (change)="toggleNumber(config.priorities, o.value)" /> {{ o.label }}
                </label>
              }
            </div>
          </div>
          <div class="multi-field">
            <span class="field-label">Status categories</span>
            <div class="chip-checks">
              @for (c of categories; track c) {
                <label class="check-chip">
                  <input type="checkbox" [checked]="config.statusCategories.includes(c)"
                         [disabled]="!canEdit()" (change)="toggleString(config.statusCategories, c)" /> {{ c }}
                </label>
              }
            </div>
          </div>
          <div class="button-row">
            <button class="primary" [disabled]="!canEdit() || saving" (click)="saveConfig()">
              {{ saving ? 'Saving...' : 'Save thresholds' }}
            </button>
            <button [disabled]="loading" (click)="reload()">Reload</button>
          </div>
        } @else if (loading) {
          <div class="loading-row"><span class="spinner spinner-dark"></span> Loading.</div>
        }
      </div>

      @if (report) {
        <div class="level-cards">
          @for (lvl of levels; track lvl) {
            <button class="panel level-card" [class.active]="filterLevel === lvl" (click)="setLevel(lvl)">
              <span class="level-label" [class]="levelClass(lvl) + ' ' + levelClass(lvl)">{{ lvl }}</span>
              <strong class="level-count">{{ report.byLevel[lvl] ?? 0 }}</strong>
            </button>
          }
          <button class="panel level-card" [class.active]="!filterLevel" (click)="setLevel('')">
            <span class="level-label">ALL</span>
            <strong class="level-count">{{ report.total }}</strong>
          </button>
        </div>

        <div class="panel">
          <div class="panel-header">
            <h2>Aging items ({{ report.total }})</h2>
          </div>
          <div class="filter-row">
            <label>Level
              <select [(ngModel)]="filterLevel" (ngModelChange)="applyFilters()">
                <option value="">All levels</option>
                @for (l of levels; track l) { <option [ngValue]="l">{{ l }}</option> }
              </select>
            </label>
            <label>Issue type
              <select [(ngModel)]="filterIssueType" (ngModelChange)="applyFilters()">
                <option value="">All types</option>
                @for (o of auth.options('issue_type'); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </label>
            <label>Assignee
              <select [(ngModel)]="filterAssignee" (ngModelChange)="applyFilters()">
                <option value="">All assignees</option>
                @for (u of assignable; track u.id) {
                  <option [ngValue]="u.id">{{ u.realname || u.username }}</option>
                }
              </select>
            </label>
          </div>

          @if (loading) {
            <div class="loading-row"><span class="spinner spinner-dark"></span> Loading report.</div>
          } @else if (!report.items.length) {
            <div class="empty-state small-empty">No issues match the aging configuration and filters.</div>
          } @else {
            <div class="table-wrap">
              <table class="data-table">
                <thead>
                  <tr><th>ID</th><th>Summary</th><th>Type</th><th>Status</th><th>Priority</th><th>Assignee</th><th>Age (days)</th><th>Level</th><th>Reference</th><th>Due</th></tr>
                </thead>
                <tbody>
                  @for (row of report.items; track row.issueId) {
                    <tr>
                      <td><a [routerLink]="['/issues', row.issueId]">#{{ row.issueId }}</a></td>
                      <td>{{ row.summary }}</td>
                      <td>{{ row.typeLabel }}</td>
                      <td>{{ row.statusLabel }}</td>
                      <td>{{ row.priorityLabel }}</td>
                      <td>{{ row.assignee || 'Unassigned' }}</td>
                      <td><strong>{{ row.ageDays }}</strong></td>
                      <td><span class="level-badge" [class]="levelClass(row.level)">{{ row.level }}</span></td>
                      <td class="nowrap">{{ row.referenceDate ? (row.referenceDate | date:'yyyy-MM-dd') : '-' }}</td>
                      <td class="nowrap">{{ row.dueDate || '-' }}</td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
            <div class="pager">
              <button class="small" [disabled]="report.page === 0 || loading" (click)="changePage(-1)">Previous</button>
              <span class="muted">Page {{ report.page + 1 }}</span>
              <button class="small" [disabled]="(report.page + 1) * report.size >= report.total || loading" (click)="changePage(1)">Next</button>
            </div>
          }
        </div>
      }
    }
  </div>
  `,
  styles: [`
    .bug-aging-page { display: flex; flex-direction: column; gap: 6px; }
    .form-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(170px, 1fr)); gap: 12px; align-items: end; }
    .form-grid label, .filter-row label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    input, select { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 13px; }
    .check-line { flex-direction: row !important; align-items: center; gap: 6px !important; color: var(--text-main) !important; }
    .check-line input { padding: 0; }
    .multi-field { margin-top: 12px; }
    .field-label { font-size: 12px; color: var(--text-muted); display: block; margin-bottom: 5px; font-weight: 600; }
    .chip-checks { display: flex; flex-wrap: wrap; gap: 6px; }
    .check-chip { display: inline-flex; align-items: center; gap: 4px; padding: 4px 9px; border: 1px solid var(--border); border-radius: 999px; font-size: 12px; background: var(--bg-surface-alt); cursor: pointer; }
    .check-chip input { padding: 0; }
    .button-row { display: flex; gap: 8px; margin-top: 14px; flex-wrap: wrap; }
    .level-cards { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 10px; margin-bottom: 12px; }
    .level-card { margin-bottom: 0; display: flex; flex-direction: column; align-items: flex-start; gap: 4px; cursor: pointer; text-align: left; background: var(--bg-surface); border: 1px solid var(--border); color: var(--text-main); }
    .level-card.active { border-color: var(--primary); box-shadow: 0 0 0 1px var(--primary); }
    .level-label { font-size: 11px; font-weight: 700; letter-spacing: .04em; padding: 2px 7px; border-radius: 999px; background: var(--bg-surface-alt); color: var(--text-muted); }
    .level-label.warning, .level-badge.warning { background: var(--warning-bg); color: var(--warning-text); }
    .level-label.high, .level-badge.high { background: var(--warning-bg); color: var(--danger-text); }
    .level-label.critical, .level-badge.critical { background: var(--danger-bg); color: var(--danger-text); }
    .level-label.normal, .level-badge.normal { background: var(--success-bg); color: var(--success-text); }
    .level-count { font-size: 24px; }
    .filter-row { display: flex; gap: 12px; flex-wrap: wrap; margin-bottom: 10px; }
    .table-wrap { overflow-x: auto; }
    .data-table { width: 100%; border-collapse: collapse; font-size: 12px; }
    .data-table th, .data-table td { padding: 8px; border-bottom: 1px solid var(--border-subtle); text-align: left; }
    .data-table th { color: var(--text-muted); font-weight: 600; white-space: nowrap; }
    .nowrap { white-space: nowrap; }
    .level-badge { display: inline-block; padding: 2px 8px; border-radius: 999px; font-size: 11px; font-weight: 600; background: var(--bg-surface-alt); color: var(--text-muted); }
    .pager { display: flex; gap: 10px; align-items: center; margin-top: 12px; }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .small-empty { padding: 16px; font-size: 12px; }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
    .badge { display: inline-block; padding: 1px 7px; border-radius: 999px; background: var(--bg-surface-alt); border: 1px solid var(--border); font-size: 11px; color: var(--text-muted); }
  `]
})
export class BugAgingComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  readonly levels = ['NORMAL', 'WARNING', 'HIGH', 'CRITICAL'];
  readonly categories = ['TO_DO', 'IN_PROGRESS', 'DONE'];

  projectId: number | null = null;
  config: BugAgingConfig | null = null;
  report: BugAgingReport | null = null;
  assignable: { id: number; username: string; realname?: string }[] = [];
  loading = false;
  saving = false;
  error = '';
  message = '';

  filterLevel = '';
  filterIssueType: number | string = '';
  filterAssignee: number | string = '';
  page = 0;

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      if (pid !== this.projectId) {
        this.projectId = pid;
        this.config = null; this.report = null; this.message = ''; this.error = '';
        this.filterLevel = ''; this.filterIssueType = ''; this.filterAssignee = ''; this.page = 0;
        if (pid) this.reload();
      }
    });
  }

  canEdit(): boolean {
    const u = this.auth.user();
    if (!u) return false;
    if (u.accessLevel >= 90) return true;
    const project = this.auth.currentProject();
    return (project?.myAccess ?? 0) >= 70;
  }

  levelClass(level: string | null | undefined): string { return agingLevelClass(level); }

  reload(): void {
    if (!this.projectId) return;
    this.loading = true; this.error = '';
    this.api.bugAgingConfig(this.projectId).subscribe({
      next: cfg => {
        this.config = {
          ...cfg,
          issueTypes: [...(cfg.issueTypes ?? [])],
          priorities: [...(cfg.priorities ?? [])],
          statusCategories: [...(cfg.statusCategories ?? [])]
        };
        this.loadReport();
      },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
    this.api.assignable(this.projectId).subscribe({
      next: u => this.assignable = u,
      error: () => { this.assignable = []; }
    });
  }

  private loadReport(): void {
    if (!this.projectId) return;
    this.loading = true;
    const query: any = { page: this.page, size: 50 };
    if (this.filterLevel) query.level = this.filterLevel;
    if (this.filterIssueType !== '' && this.filterIssueType !== null) query.issueType = String(this.filterIssueType);
    if (this.filterAssignee !== '' && this.filterAssignee !== null) query.assignee = String(this.filterAssignee);
    this.api.bugAgingReport(this.projectId, query).subscribe({
      next: r => { this.report = r; this.loading = false; },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  saveConfig(): void {
    if (!this.projectId || !this.config || !this.canEdit()) return;
    this.saving = true; this.error = ''; this.message = '';
    this.api.updateBugAgingConfig(this.projectId, this.config).subscribe({
      next: cfg => {
        this.saving = false;
        this.config = { ...cfg, issueTypes: [...(cfg.issueTypes ?? [])], priorities: [...(cfg.priorities ?? [])], statusCategories: [...(cfg.statusCategories ?? [])] };
        this.message = 'Bug aging thresholds saved.';
        this.page = 0;
        this.loadReport();
      },
      error: e => { this.saving = false; this.error = errMsg(e); }
    });
  }

  toggleNumber(list: number[], value: number): void {
    const i = list.indexOf(value);
    if (i >= 0) list.splice(i, 1); else list.push(value);
  }

  toggleString(list: string[], value: string): void {
    const i = list.indexOf(value);
    if (i >= 0) list.splice(i, 1); else list.push(value);
  }

  applyFilters(): void {
    this.page = 0;
    this.loadReport();
  }

  setLevel(level: string): void {
    this.filterLevel = this.filterLevel === level ? '' : level;
    this.applyFilters();
  }

  changePage(delta: number): void {
    const next = this.page + delta;
    if (next < 0) return;
    this.page = next;
    this.loadReport();
  }
}
