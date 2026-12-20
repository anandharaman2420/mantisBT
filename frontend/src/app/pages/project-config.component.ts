import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { FeatureService } from '../core/feature.service';
import { errMsg } from '../core/auth.interceptor';
import { ProjectConfigHistoryView, ProjectConfigView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { CollapsiblePanelComponent } from '../shared/collapsible-panel.component';
import { ConfigField, collectConfigFields, configFields, prettyJson } from './project-features.logic';

interface SectionDef { key: string; label: string; hint: string; }

/** Phase 11: project-level configuration with validation, safe defaults, history and isolation. */
@Component({
  selector: 'app-project-config',
  standalone: true,
  imports: [FormsModule, DatePipe, RouterLink, IconComponent, CollapsiblePanelComponent],
  template: `
  <div class="project-config-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Project Settings
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">Manage settings for this project. Select a different project from the project switcher.</p>
      </div>
    </div>

    @if (projectId) {
      <nav class="settings-nav" aria-label="Project settings navigation">
        <span class="settings-nav-label">Related settings</span>
        <div class="settings-nav-links">
          <a routerLink="/projects" class="settings-link">
            <app-icon name="folder-kanban" size="15" /> Manage projects
          </a>
          @if (features.isAgileProject(projectId)) {
            <a routerLink="/board-config" class="settings-link">
              <app-icon name="folder-kanban" size="15" /> Board columns
            </a>
          }
          @if (auth.isAdmin()) {
            <a routerLink="/custom-fields" class="settings-link">
              <app-icon name="sliders" size="15" /> Custom field rules &amp; definitions
            </a>
          } @else if (canEdit()) {
            <a routerLink="/custom-field-rules" class="settings-link">
              <app-icon name="sliders" size="15" /> Custom field rules
            </a>
          }
          <button class="settings-link" type="button" [disabled]="loading" (click)="load()">
            <app-icon name="refresh-cw" size="15" /> Refresh
          </button>
        </div>
      </nav>
    }

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="settings" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Project configuration is isolated per project. Pick one in the top project switcher.</div>
      </div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }
      @if (!canEdit()) {
        <div class="warn-box">You can view this configuration, but only project managers and administrators can change it.</div>
      }

      <div class="mobile-section-bar">
        <label>Settings section
          <select [(ngModel)]="activeSection" aria-label="Settings section">
            @for (s of visibleSections(); track s.key) {
              <option [value]="s.key">{{ s.label }}</option>
            }
          </select>
        </label>
      </div>

      <div class="config-layout">
        <aside class="panel section-list">
          <div class="panel-header"><h2>Sections</h2></div>
          @for (s of sections; track s.key) {
            <button class="section-item" [class.active]="activeSection === s.key" (click)="activeSection = s.key">
              <span>{{ s.label }}</span>
            </button>
          }
          @if (view?.updatedAt) {
            <div class="updated-meta">
              Updated {{ view!.updatedAt | date:'medium' }}
              @if (view!.updatedBy) { by {{ view!.updatedBy!.username }} }
            </div>
          }
        </aside>

        <section class="config-main">
          <div class="panel">
            <div class="panel-header">
              <h2>{{ activeDef().label }}</h2>
              <button class="small" (click)="resetToDefaults()">Reload current values</button>
            </div>
            <p class="muted">{{ activeDef().hint }}</p>

            @if (loading) {
              <div class="loading-row"><span class="spinner spinner-dark"></span> Loading configuration.</div>
            } @else if (!activeFields().length) {
              <div class="empty-state small-empty">This section has no editable fields. Use the raw JSON editor below if needed.</div>
            } @else {
              <div class="field-grid">
                @for (f of activeFields(); track f.key) {
                  <label class="config-field" [class.wide]="f.kind === 'json'">
                    <span class="field-name">{{ f.key }}</span>
                    @if (f.kind === 'boolean') {
                      <span class="check-line">
                        <input type="checkbox" [(ngModel)]="f.value" [disabled]="!canEdit()" /> Enabled
                      </span>
                    } @else if (f.kind === 'number') {
                      <input type="number" [(ngModel)]="f.value" [disabled]="!canEdit()" />
                    } @else if (f.kind === 'json') {
                      <textarea rows="4" [(ngModel)]="f.value" [disabled]="!canEdit()"></textarea>
                    } @else {
                      <input type="text" [(ngModel)]="f.value" [disabled]="!canEdit()" />
                    }
                  </label>
                }
              </div>
            }

            <div class="button-row">
              <button class="primary" [disabled]="!canEdit() || busy || loading" (click)="saveSection()">Save section</button>
              <button [disabled]="busy || loading" (click)="load()">Discard changes</button>
            </div>
          </div>

          <app-collapsible-panel
            [title]="'Raw JSON (' + activeSection + ')'"
            hint="Read-only preview of stored configuration"
            [(expanded)]="showRaw">
            <pre class="json-view">{{ rawJson() }}</pre>
          </app-collapsible-panel>

          <app-collapsible-panel
            title="Configuration history"
            [badge]="history.length ? history.length + ' entries' : ''"
            hint="Recent section updates"
            [expanded]="false">
            @if (!canEdit()) {
              <div class="muted">History is available to managers and administrators.</div>
            } @else if (!history.length) {
              <div class="muted">No configuration changes recorded yet.</div>
            } @else {
              <div class="table-wrap">
                <table class="data-table">
                  <thead><tr><th>When</th><th>Section</th><th>By</th><th>Old value</th><th>New value</th></tr></thead>
                  <tbody>
                    @for (h of history; track h.id) {
                      <tr>
                        <td class="nowrap">{{ h.changedAt | date:'short' }}</td>
                        <td>{{ h.section }}</td>
                        <td>{{ h.changedBy?.username || '-' }}</td>
                        <td><code class="value-snippet">{{ shorten(h.oldValue) }}</code></td>
                        <td><code class="value-snippet">{{ shorten(h.newValue) }}</code></td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
          </app-collapsible-panel>
        </section>
      </div>
    }
  </div>
  `,
  styles: [`
    .project-config-page { display: flex; flex-direction: column; gap: 6px; }
    .settings-nav {
      display: flex;
      align-items: center;
      gap: 10px 16px;
      flex-wrap: wrap;
      padding: 10px 14px;
      margin-bottom: 12px;
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-md);
      box-shadow: var(--shadow-xs);
    }
    .settings-nav-label {
      font-size: 11px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      white-space: nowrap;
    }
    .settings-nav-links {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }
    .settings-link {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 6px;
      padding: 6px 10px;
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      background: var(--bg-surface);
      color: var(--text-main);
      font: inherit;
      font-size: 12.5px;
      font-weight: 500;
      text-decoration: none;
      cursor: pointer;
    }
    .settings-link:hover:not(:disabled) {
      background: var(--bg-hover);
      color: var(--primary);
      text-decoration: none;
    }
    .settings-link:focus-visible {
      outline: 2px solid var(--primary);
      outline-offset: 2px;
    }
    .mobile-section-bar { display: none; margin-bottom: 10px; }
    .config-layout { display: grid; grid-template-columns: 220px minmax(0, 1fr); gap: 16px; align-items: start; }
    @media (max-width: 900px) {
      .mobile-section-bar { display: block; }
      .config-layout { grid-template-columns: 1fr; }
      .section-list { display: none !important; }
    }
    .section-list { display: flex; flex-direction: column; gap: 4px; position: sticky; top: calc(var(--header-height) + 12px); }
    .json-view { max-height: 300px; overflow: auto; white-space: pre-wrap; word-break: break-word; font-size: 12px; background: var(--bg-surface-alt); padding: 10px 12px; border-radius: var(--radius-sm); margin: 0; }
    .value-snippet { display: inline-block; max-width: 220px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
    .section-item { text-align: left; padding: 8px 10px; border: 1px solid transparent; border-radius: var(--radius-sm); background: transparent; color: var(--text-main); cursor: pointer; font: inherit; font-size: 13px; }
    .section-item:hover { background: var(--bg-hover); }
    .section-item.active { background: var(--primary-light); color: var(--primary-text); border-color: var(--primary); font-weight: 600; }
    .updated-meta { padding: 10px 8px 2px; font-size: 11px; color: var(--text-muted); }
    .config-main { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
    .field-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 12px; margin-top: 12px; }
    .config-field { display: flex; flex-direction: column; gap: 5px; font-size: 12px; color: var(--text-muted); }
    .config-field.wide { grid-column: 1 / -1; }
    .field-name { font-weight: 600; color: var(--text-main); }
    .config-field input[type="text"], .config-field input[type="number"], .config-field textarea { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 13px; }
    .check-line { display: inline-flex; align-items: center; gap: 6px; color: var(--text-main); }
    .button-row { display: flex; gap: 8px; margin-top: 16px; flex-wrap: wrap; }
    .json-view { background: var(--bg-surface-alt); border: 1px solid var(--border); border-radius: var(--radius-sm); padding: 12px; overflow: auto; max-height: 360px; font-size: 12px; color: var(--text-main); }
    .table-wrap { overflow-x: auto; }
    .data-table { width: 100%; border-collapse: collapse; font-size: 12px; }
    .data-table th, .data-table td { padding: 8px; border-bottom: 1px solid var(--border-subtle); text-align: left; vertical-align: top; }
    .data-table th { color: var(--text-muted); font-weight: 600; white-space: nowrap; }
    .nowrap { white-space: nowrap; }
    .value-snippet { display: inline-block; max-width: 280px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 11px; color: var(--text-muted); }
    .warn-box { padding: 10px 14px; border: 1px solid var(--warning-border); background: var(--warning-bg); color: var(--warning-text); border-radius: var(--radius-sm); margin-bottom: 12px; font-size: 13px; }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .small-empty { padding: 16px; font-size: 12px; }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
    @media (max-width: 640px) {
      .settings-nav { align-items: stretch; }
      .settings-nav-label { width: 100%; }
      .settings-nav-links { width: 100%; }
      .settings-link { flex: 1 1 180px; }
    }
  `]
})
export class ProjectConfigComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);
  readonly features = inject(FeatureService);

  readonly sections: SectionDef[] = [
    { key: 'board', label: 'Board', hint: 'Default board behavior and card fields. Column layout is edited on the Board Configuration page.' },
    { key: 'filter', label: 'Filters', hint: 'Defaults and limits for saved advanced filters.' },
    { key: 'customFields', label: 'Custom Fields', hint: 'Project-level custom field enforcement switches.' },
    { key: 'bugAging', label: 'Bug Aging', hint: 'Thresholds and reference date used by bug aging reports and filters.' },
    { key: 'audit', label: 'Audit', hint: 'Audit columns exposed by the project and included in exports.' },
    { key: 'dashboardDefaults', label: 'Dashboard Defaults', hint: 'Default visibility, refresh interval and widget count limits.' },
    { key: 'importExport', label: 'Import / Export', hint: 'Safety limits and audit column export policy.' },
    { key: 'statusCategories', label: 'Status Categories', hint: 'Project overrides for status category classification (JSON object of status id -> category).' },
    { key: 'reportVisibility', label: 'Report Visibility', hint: 'Minimum role and export permissions for reports.' }
  ];

  projectId: number | null = null;
  view: ProjectConfigView | null = null;
  history: ProjectConfigHistoryView[] = [];
  fields: Record<string, ConfigField[]> = {};
  activeSection = 'board';
  showRaw = false;
  loading = false;
  busy = false;
  error = '';
  message = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      if (pid !== this.projectId) {
        this.projectId = pid;
        this.view = null; this.history = []; this.fields = {}; this.message = ''; this.error = '';
        this.activeSection = this.features.isAgileProject(pid) ? 'board' : 'filter';
        if (pid) this.load();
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

  activeDef(): SectionDef {
    return this.visibleSections().find(s => s.key === this.activeSection) ?? this.visibleSections()[0];
  }

  visibleSections(): SectionDef[] {
    const agile = this.features.isAgileProject(this.projectId);
    return this.sections.filter(s => agile || (s.key !== 'board' && s.key !== 'dashboardDefaults'));
  }

  activeFields(): ConfigField[] {
    return this.fields[this.activeSection] ?? [];
  }

  rawJson(): string {
    return prettyJson(this.sectionValue(this.activeSection));
  }

  private sectionValue(key: string): Record<string, any> {
    const v = this.view as any;
    return (v ? v[key] : null) ?? {};
  }

  load(): void {
    if (!this.projectId) return;
    this.loading = true; this.error = ''; this.message = '';
    this.api.projectConfig(this.projectId).subscribe({
      next: v => {
        this.view = v;
        this.fields = {};
        for (const s of this.sections) this.fields[s.key] = configFields(this.sectionValue(s.key));
        this.loading = false;
        this.loadHistory();
      },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  private loadHistory(): void {
    if (!this.projectId || !this.canEdit()) { this.history = []; return; }
    this.api.projectConfigHistory(this.projectId).subscribe({
      next: h => this.history = h,
      error: () => { this.history = []; }
    });
  }

  resetToDefaults(): void {
    const original = this.sectionValue(this.activeSection);
    this.fields[this.activeSection] = configFields(original);
    this.message = 'Unsaved changes discarded.';
  }

  toggleRaw(): void { this.showRaw = !this.showRaw; }

  saveSection(): void {
    if (!this.projectId || !this.canEdit()) return;
    const collected = collectConfigFields(this.activeFields());
    if (collected.error) { this.error = collected.error; return; }
    this.busy = true; this.error = ''; this.message = '';
    this.api.updateProjectConfigSection(this.projectId, this.activeSection, collected.payload).subscribe({
      next: saved => {
        this.busy = false;
        this.fields[this.activeSection] = configFields(saved);
        if (this.view) (this.view as any)[this.activeSection] = saved;
        this.message = 'Configuration section saved.';
        this.loadHistory();
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  shorten(value: string | null): string {
    if (!value) return '(empty)';
    return value.length > 120 ? value.slice(0, 117) + '...' : value;
  }
}
