import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { canImportProjectData, canViewProjectImportHistory, METHODOLOGY } from '../core/project-access.logic';
import { errMsg } from '../core/auth.interceptor';
import {
  ImportJobView, ImportReport, ImportResultView, IssueSummary, SavedFilterView, SprintSummaryView
} from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { BulkCategoriesComponent } from '../shared/bulk-categories.component';
import { BulkMembersComponent } from '../shared/bulk-members.component';
import {
  ExportScope, ImportSection, exportScopesForMethodology, importActionLabel,
  importSectionsForMethodology, summarizeImportReport
} from './project-features.logic';

/** Phase 11: editable Excel templates, scoped export, preview/execute import with job tracking. */
@Component({
  selector: 'app-import-export',
  standalone: true,
  imports: [FormsModule, DatePipe, IconComponent, BulkCategoriesComponent, BulkMembersComponent],
  template: `
  <div class="import-export-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Excel Import &amp; Export
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">
          @if (isAgileProject()) {
            Import and export project work items, including Agile hierarchy and sprint data.
          } @else {
            Import and export MantisBT bugs, categories, and project members.
          }
        </p>
      </div>
    </div>

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="upload" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Import and export are scoped to one project. Pick one in the top project switcher.</div>
      </div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }

      <div class="tabs">
        <button [class.active]="tab === 'export'" (click)="tab = 'export'">Export &amp; Templates</button>
        @if (canImport()) {
          <button [class.active]="tab === 'import'" (click)="tab = 'import'">Import</button>
        }
        @if (canViewImportHistory()) {
          <button [class.active]="tab === 'jobs'" (click)="tab = 'jobs'; loadJobs()">Import history</button>
        }
      </div>

      @if (tab === 'export') {
        <div class="grid2">
          <div class="panel">
            <div class="panel-header"><h2>Templates</h2></div>
            <p class="muted">
              @if (isAgileProject()) {
                Agile workbooks include Bugs, Epics, Stories, Tasks, Subtasks, Sprints, Releases, custom fields and issue links.
              } @else {
                Basic workbooks contain MantisBT bug fields, Releases, custom fields and issue links. Category and member lists have separate import tools.
              }
            </p>
            <div class="button-row">
              <button class="primary" (click)="downloadTemplate(false)" [disabled]="busy">
                <app-icon name="download" size="14" /> Blank template
              </button>
              <button (click)="downloadTemplate(true)" [disabled]="busy">
                <app-icon name="download" size="14" /> Sample template
              </button>
            </div>
            <p class="muted small">
              @if (isAgileProject()) {
                The sample workbook contains Agile work items, a sprint, release, custom field and link.
              } @else {
                The sample workbook contains one MantisBT bug and a release.
              }
            </p>
          </div>

          <div class="panel">
            <div class="panel-header"><h2>Export</h2></div>
            <div class="form-grid">
              <label>Scope
                <select [(ngModel)]="exportScope" (ngModelChange)="onScopeChange()">
                  @for (scope of scopeOptions(); track scope.value) {
                    <option [value]="scope.value">{{ scope.label }}</option>
                  }
                </select>
              </label>
              @if (exportScope === 'FILTER') {
                <label>Saved filter
                  <select [(ngModel)]="exportFilterId">
                    <option [ngValue]="null">Select filter</option>
                    @for (f of filters; track f.id) {
                      <option [ngValue]="f.id">{{ f.name }}</option>
                    }
                  </select>
                </label>
              }
              @if (exportScope === 'SPRINT') {
                <label>Sprint
                  <select [(ngModel)]="exportSprintId">
                    <option [ngValue]="null">Select sprint</option>
                    @for (s of sprints; track s.id) {
                      <option [ngValue]="s.id">{{ s.name }} ({{ s.status }})</option>
                    }
                  </select>
                </label>
              }
              @if (exportScope === 'EPIC') {
                <label>Epic
                  <select [(ngModel)]="exportEpicId">
                    <option [ngValue]="null">Select epic</option>
                    @for (e of epics; track e.id) {
                      <option [ngValue]="e.id">#{{ e.id }} - {{ e.summary }}</option>
                    }
                  </select>
                </label>
              }
              <label>Audit columns
                <select [(ngModel)]="includeAudit">
                  <option [ngValue]="null">Project default</option>
                  <option [ngValue]="true">Include (export-only)</option>
                  <option [ngValue]="false">Exclude</option>
                </select>
              </label>
            </div>
            @if (exportScope === 'SELECTIVE') {
              <label class="check-line"><input type="checkbox" [(ngModel)]="includeChildren" /> Include child issues of selected items</label>
              <div class="issue-picker">
                @for (i of projectIssues; track i.id) {
                  <label class="issue-check">
                    <input type="checkbox" [checked]="selectedIssueIds.includes(i.id)" (change)="toggleIssue(i.id)" />
                    #{{ i.id }} {{ i.summary }}
                  </label>
                } @empty {
                  <div class="muted">No issues loaded for this project.</div>
                }
              </div>
            }
            <div class="button-row">
              <button class="primary" [disabled]="busy || !exportValid()" (click)="exportWorkbook()">
                <app-icon name="download" size="14" /> Download export
              </button>
            </div>
            <p class="muted small">Exports never contain passwords, tokens, authentication logs or secrets. Audit columns are exported as read-only values and are never fabricated.</p>
          </div>
        </div>
      }

      @if (tab === 'import') {
        <div class="tabs import-tabs">
          @for (section of importSections(); track section) {
            <button [class.active]="importSection === section" (click)="selectImportSection(section)">
              {{ importSectionLabel(section) }}
            </button>
          }
        </div>
        @if (importSection === 'issues') {
        <div class="panel">
          <div class="panel-header"><h2>Upload workbook</h2></div>
          <div class="form-grid">
            <label>File (.xlsx)
              <input type="file" accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" (change)="onFileSelected($event)" />
            </label>
            <label>Mode
              <select [(ngModel)]="mode">
                <option value="CREATE_OR_UPDATE">Create or update (safe re-import)</option>
                <option value="CREATE_NEW">Create new only (reject existing keys)</option>
                <option value="UPDATE_EXISTING">Update existing only</option>
              </select>
            </label>
          </div>
          <div class="button-row">
            <button [disabled]="!file || busy" (click)="preview()">
              <app-icon name="search" size="14" /> Preview &amp; validate
            </button>
            <button class="primary" [disabled]="!file || busy || (result && result.report.reject > 0 && result.report.valid === 0)" (click)="execute()">
              <app-icon name="upload" size="14" /> Execute import
            </button>
            @if (file) { <span class="muted small">Selected: {{ file.name }} ({{ file.size }} bytes)</span> }
          </div>
          @if (busy) { <div class="loading-row"><span class="spinner spinner-dark"></span> Working.</div> }
          @if (result) {
            <div class="result-card">
              <div class="result-summary">
                <h3>{{ result.job.status }} · job #{{ result.job.id }}</h3>
                <p>{{ summarize(result.report) }}</p>
                @if (result.report.byType && objectKeys(result.report.byType).length) {
                  <div class="chip-row">
                    @for (k of objectKeys(result.report.byType); track k) {
                      <span class="badge">{{ k }}: {{ result.report.byType[k] }}</span>
                    }
                  </div>
                }
              </div>
              @if (result.report.duplicateKeys.length) {
                <div class="warn-box">Duplicate external keys: {{ result.report.duplicateKeys.join(', ') }}</div>
              }
              @if (result.report.missingParents.length) {
                <div class="warn-box">Missing parent keys: {{ result.report.missingParents.join(', ') }}</div>
              }
              @if (result.report.assigneeMappings.length) {
                <div class="warn-box">
                  Assignee mapping warnings:
                  <ul>@for (m of result.report.assigneeMappings; track m) { <li>{{ m }}</li> }</ul>
                </div>
              }

              @if (result.report.errors.length) {
                <h4>Errors ({{ result.report.errors.length }})</h4>
                <div class="table-wrap error-table">
                  <table class="data-table">
                    <thead><tr><th>Sheet</th><th>Row</th><th>Key</th><th>Field</th><th>Message</th></tr></thead>
                    <tbody>
                      @for (e of result.report.errors; track e.sheet + e.row + e.field + e.message) {
                        <tr>
                          <td>{{ e.sheet }}</td><td>{{ e.row }}</td><td>{{ e.externalKey || '' }}</td>
                          <td>{{ e.field }}</td><td>{{ e.message }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              @if (result.report.warnings.length) {
                <h4>Warnings ({{ result.report.warnings.length }})</h4>
                <div class="table-wrap">
                  <table class="data-table">
                    <thead><tr><th>Sheet</th><th>Row</th><th>Key</th><th>Field</th><th>Message</th></tr></thead>
                    <tbody>
                      @for (w of result.report.warnings; track w.sheet + w.row + w.field + w.message) {
                        <tr>
                          <td>{{ w.sheet }}</td><td>{{ w.row }}</td><td>{{ w.externalKey || '' }}</td>
                          <td>{{ w.field }}</td><td>{{ w.message }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              @if (result.report.records.length) {
                <h4>Rows ({{ result.report.records.length }})</h4>
                <div class="table-wrap">
                  <table class="data-table">
                    <thead><tr><th>Sheet</th><th>Row</th><th>ExternalKey</th><th>Action</th><th>Type</th><th>Summary</th><th>Messages</th></tr></thead>
                    <tbody>
                      @for (r of result.report.records; track r.sheet + r.row) {
                        <tr>
                          <td>{{ r.sheet }}</td><td>{{ r.row }}</td><td>{{ r.externalKey }}</td>
                          <td><span class="action-badge" [class]="r.action.toLowerCase()">{{ actionLabel(r.action) }}</span></td>
                          <td>{{ r.issueType }}</td><td>{{ r.title }}</td>
                          <td>{{ r.messages.join('; ') }}</td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
              <div class="button-row">
                <button class="small" (click)="downloadErrors(result.job)" [disabled]="!result.job.id">
                  <app-icon name="download" size="14" /> Download error report (.xlsx)
                </button>
              </div>
            </div>
          }
        </div>
        }
        @if (importSection === 'categories' && !isAgileProject()) {
          <app-bulk-categories [projectId]="projectId!" (done)="onBulkImportDone('categories')" />
        }
        @if (importSection === 'members') {
          <app-bulk-members [projectId]="projectId!" [myAccess]="auth.currentProject()?.myAccess ?? 0"
            (done)="onBulkImportDone('members')" />
        }
      }

      @if (tab === 'jobs') {
        <div class="panel">
          <div class="panel-header">
            <h2>Import jobs</h2>
            <button class="small" (click)="loadJobs()">Refresh</button>
          </div>
          @if (jobsLoading) {
            <div class="loading-row"><span class="spinner spinner-dark"></span> Loading.</div>
          } @else if (!jobs.length) {
            <div class="empty-state">No import jobs yet.</div>
          } @else {
            <div class="table-wrap">
              <table class="data-table">
                <thead>
                  <tr><th>ID</th><th>File</th><th>Mode</th><th>Status</th><th>Rows</th><th>New</th><th>Updated</th><th>Failed</th><th>Created</th><th>Finished</th><th></th></tr>
                </thead>
                <tbody>
                  @for (j of jobs; track j.id) {
                    <tr>
                      <td>#{{ j.id }}</td><td>{{ j.filename || '-' }}</td><td>{{ j.mode }}</td>
                      <td><span class="status-badge" [class]="j.status.toLowerCase()">{{ j.status }}</span></td>
                      <td>{{ j.totalRows }}</td><td>{{ j.newCount }}</td><td>{{ j.updatedCount }}</td><td>{{ j.failedCount }}</td>
                      <td>{{ j.createdAt | date:'short' }}</td><td>{{ j.finishedAt | date:'short' }}</td>
                      <td>
                        <button class="small" (click)="viewJob(j)">Open</button>
                        <button class="small" (click)="downloadErrors(j)" [disabled]="!j.id">Errors</button>
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </div>
      }
    }
  </div>
  `,
  styles: [`
    .import-export-page { display: flex; flex-direction: column; gap: 6px; }
    .tabs { display: flex; gap: 6px; margin-bottom: 12px; flex-wrap: wrap; }
    .tabs button { padding: 8px 14px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); cursor: pointer; }
    .tabs button.active { background: var(--primary); color: #fff; border-color: var(--primary); }
    .import-tabs { margin: 0 0 8px; }
    .grid2 { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 16px; align-items: start; }
    .form-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 12px; margin-bottom: 12px; }
    .form-grid label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    input, select, textarea { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 13px; }
    .button-row { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; margin-top: 10px; }
    .result-card { margin-top: 18px; border-top: 1px solid var(--border); padding-top: 16px; }
    .result-summary h3 { margin-bottom: 6px; }
    .chip-row { display: flex; flex-wrap: wrap; gap: 6px; margin: 8px 0; }
    .badge { display: inline-block; padding: 2px 8px; border-radius: 999px; background: var(--bg-surface-alt); border: 1px solid var(--border); font-size: 11px; color: var(--text-muted); }
    .warn-box { margin: 10px 0; padding: 10px 12px; border: 1px solid var(--warning-border); background: var(--warning-bg); color: var(--warning-text); border-radius: var(--radius-sm); font-size: 12px; }
    .warn-box ul { margin: 4px 0 0 18px; padding: 0; }
    .table-wrap { overflow-x: auto; margin-top: 8px; }
    .data-table { width: 100%; border-collapse: collapse; font-size: 12px; }
    .data-table th, .data-table td { text-align: left; padding: 7px 8px; border-bottom: 1px solid var(--border-subtle); vertical-align: top; }
    .data-table th { color: var(--text-muted); font-weight: 600; white-space: nowrap; }
    .error-table { max-height: 320px; overflow: auto; border: 1px solid var(--border); border-radius: var(--radius-sm); }
    .action-badge, .status-badge { display: inline-block; padding: 1px 7px; border-radius: 999px; font-size: 11px; font-weight: 600; }
    .action-badge.create { background: var(--success-bg); color: var(--success-text); }
    .action-badge.update { background: var(--info-bg); color: var(--info-text); }
    .action-badge.reject, .action-badge.failed, .status-badge.failed { background: var(--danger-bg); color: var(--danger-text); }
    .action-badge.skip { background: var(--bg-surface-alt); color: var(--text-muted); }
    .status-badge.completed { background: var(--success-bg); color: var(--success-text); }
    .status-badge.partial, .status-badge.validated { background: var(--warning-bg); color: var(--warning-text); }
    .status-badge.running { background: var(--info-bg); color: var(--info-text); }
    .issue-picker { max-height: 220px; overflow: auto; border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 8px; display: flex; flex-direction: column; gap: 4px; margin-top: 8px; }
    .issue-check { display: flex; flex-direction: row; align-items: center; gap: 6px; font-size: 12px; color: var(--text-main); }
    .check-line { display: flex; gap: 6px; align-items: center; font-size: 12px; color: var(--text-main); margin-top: 8px; }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .muted.small { font-size: 12px; }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
  `]
})
export class ImportExportComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  projectId: number | null = null;
  methodology: number | null = null;
  tab: 'export' | 'import' | 'jobs' = 'export';
  importSection: ImportSection = 'issues';
  error = '';
  message = '';
  busy = false;

  filters: SavedFilterView[] = [];
  sprints: SprintSummaryView[] = [];
  projectIssues: IssueSummary[] = [];
  epics: IssueSummary[] = [];

  exportScope = 'ALL';
  exportFilterId: number | null = null;
  exportSprintId: number | null = null;
  exportEpicId: number | null = null;
  includeAudit: boolean | null = null;
  includeChildren = false;
  selectedIssueIds: number[] = [];

  mode = 'CREATE_OR_UPDATE';
  file: File | null = null;
  result: ImportResultView | null = null;
  idempotencyKey: string | null = null;

  jobs: ImportJobView[] = [];
  jobsLoading = false;

  constructor() {
    effect(() => {
      const project = this.auth.currentProject();
      const pid = project?.id ?? null;
      const methodology = project?.methodology ?? null;
      if (pid !== this.projectId || methodology !== this.methodology) {
        this.projectId = pid;
        this.methodology = methodology;
        this.tab = 'export';
        this.importSection = 'issues';
        this.result = null;
        if (!exportScopesForMethodology(methodology).includes(this.exportScope as ExportScope))
          this.exportScope = 'ALL';
        if (pid) this.loadProject(pid);
        else {
          this.filters = [];
          this.sprints = [];
          this.projectIssues = [];
          this.epics = [];
          this.jobs = [];
        }
      }
    });
  }

  private loadProject(pid: number): void {
    this.error = '';
    this.api.savedFilters(pid).subscribe({ next: f => this.filters = f.filter(x => x.projectId === pid), error: () => {} });
    this.sprints = [];
    if (this.isAgileProject()) this.api.sprints(pid).subscribe({ next: s => this.sprints = s, error: () => {} });
    this.api.issues({ projectId: pid, page: 0, size: 200 }).subscribe({
      next: page => {
        this.projectIssues = page.items;
        this.epics = page.items.filter(i => i.issueType === 40);
      },
      error: () => {}
    });
  }

  canImport(): boolean {
    return this.auth.isAdmin() || canImportProjectData(this.auth.currentProject()?.myAccess);
  }

  canViewImportHistory(): boolean {
    return this.auth.isAdmin() || canViewProjectImportHistory(this.auth.currentProject()?.myAccess);
  }

  isAgileProject(): boolean {
    return this.methodology !== METHODOLOGY.BASIC;
  }

  importSections(): ImportSection[] {
    return importSectionsForMethodology(this.methodology);
  }

  importSectionLabel(section: ImportSection): string {
    switch (section) {
      case 'issues': return this.isAgileProject() ? 'Work items' : 'Bugs';
      case 'categories': return 'Categories';
      case 'members': return 'Project members';
    }
  }

  selectImportSection(section: ImportSection): void {
    this.importSection = section;
  }

  scopeOptions(): { value: ExportScope; label: string }[] {
    const labels: Record<ExportScope, string> = {
      ALL: 'Whole project',
      BUGS: 'Bugs only',
      SELECTIVE: 'Selected issues',
      SPRINT: 'Sprint',
      EPIC: 'Epic hierarchy',
      FILTER: 'Saved filter'
    };
    return exportScopesForMethodology(this.methodology).map(value => ({ value, label: labels[value] }));
  }

  onBulkImportDone(kind: 'categories' | 'members'): void {
    this.message = kind === 'categories'
      ? 'Category import completed.'
      : 'Project member import completed.';
  }

  downloadTemplate(sample: boolean): void {
    if (!this.projectId) return;
    this.busy = true; this.error = '';
    this.api.importTemplate(this.projectId, sample).subscribe({
      next: blob => {
        this.busy = false;
        this.saveBlob(blob, sample ? 'mantis-import-sample.xlsx' : 'mantis-import-template.xlsx');
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  onScopeChange(): void {
    this.error = '';
  }

  toggleIssue(id: number): void {
    const i = this.selectedIssueIds.indexOf(id);
    if (i >= 0) this.selectedIssueIds.splice(i, 1); else this.selectedIssueIds.push(id);
  }

  exportValid(): boolean {
    if (this.exportScope === 'FILTER') return !!this.exportFilterId;
    if (this.exportScope === 'SPRINT') return !!this.exportSprintId;
    if (this.exportScope === 'EPIC') return !!this.exportEpicId;
    if (this.exportScope === 'SELECTIVE') return this.selectedIssueIds.length > 0;
    return true;
  }

  exportWorkbook(): void {
    if (!this.projectId || !this.exportValid()) return;
    this.busy = true; this.error = '';
    this.api.exportProjectWorkbook(this.projectId, {
      scope: this.exportScope,
      filterId: this.exportFilterId,
      sprintId: this.exportSprintId,
      epicId: this.exportEpicId,
      issueIds: this.selectedIssueIds,
      includeChildren: this.includeChildren,
      includeAudit: this.includeAudit
    }).subscribe({
      next: blob => {
        this.busy = false;
        this.saveBlob(blob, `mantis-export-project-${this.projectId}.xlsx`);
        this.message = 'Export downloaded.';
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.file = input.files && input.files.length ? input.files[0] : null;
    this.result = null;
    this.message = '';
    this.idempotencyKey = this.file ? `ui-${Date.now()}-${Math.random().toString(36).slice(2, 10)}` : null;
  }

  preview(): void {
    if (!this.projectId || !this.file || !this.canImport()) return;
    this.busy = true; this.error = ''; this.message = '';
    this.api.importPreview(this.projectId, this.file, this.mode).subscribe({
      next: r => {
        this.busy = false; this.result = r;
        this.message = 'Preview complete. Review errors before executing.';
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  execute(): void {
    if (!this.projectId || !this.file || !this.canImport()) return;
    this.busy = true; this.error = ''; this.message = '';
    const jobId = this.result?.job?.status === 'VALIDATED' ? this.result.job.id : null;
    this.api.importExecute(this.projectId, this.file, this.mode, jobId, this.idempotencyKey).subscribe({
      next: r => {
        this.busy = false; this.result = r;
        const j = r.job;
        this.message = `Import ${j.status.toLowerCase()}: ${j.newCount} created, ${j.updatedCount} updated, ${j.failedCount} failed.`;
        this.loadJobs();
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  loadJobs(): void {
    if (!this.projectId || !this.canViewImportHistory()) return;
    this.jobsLoading = true;
    this.api.importJobs(this.projectId).subscribe({
      next: list => { this.jobs = list; this.jobsLoading = false; },
      error: e => { this.jobsLoading = false; this.error = errMsg(e); }
    });
  }

  viewJob(j: ImportJobView): void {
    if (!this.projectId || !this.canViewImportHistory()) return;
    this.api.importJob(this.projectId, j.id).subscribe({
      next: full => {
        this.result = { job: full, report: full.report ?? {
          totalRows: 0, valid: 0, create: 0, update: 0, skip: 0, reject: 0, byType: {},
          errors: [], warnings: [], records: [], duplicateKeys: [], missingParents: [],
          assigneeMappings: [], templateVersion: ''
        } };
        this.tab = 'import';
      },
      error: e => this.error = errMsg(e)
    });
  }

  downloadErrors(j: ImportJobView): void {
    if (!this.projectId || !this.canViewImportHistory()) return;
    this.api.importErrors(this.projectId, j.id).subscribe({
      next: blob => this.saveBlob(blob, `mantis-import-errors-${j.id}.xlsx`),
      error: e => this.error = errMsg(e)
    });
  }

  private saveBlob(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url; a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

  objectKeys(o: Record<string, any> | null | undefined): string[] { return Object.keys(o ?? {}); }
  summarize(r: ImportReport | null | undefined): string { return summarizeImportReport(r); }
  actionLabel(action: string): string { return importActionLabel(action); }
}
