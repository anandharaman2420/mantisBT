import { Component, effect, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { CustomFieldConfigView, CustomFieldRuleForm, CustomFieldRuleView } from '../core/models';
import { ACCESS, hasProjectRole } from '../core/project-access.logic';
import { IconComponent } from '../shared/icon.component';
import { moveItem } from './project-features.logic';

/** Phase 11: per-issue-type custom field rules (required/visible/editable/order/role/default). */
@Component({
  selector: 'app-custom-field-rules',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent],
  template: `
  <div class="cf-rules-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Custom Field Rules
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">Extend existing custom fields with per-issue-type rules for required, visibility, editability, role and display order.</p>
      </div>
      <div class="header-actions">
        @if (auth.isAdmin()) {
          <a routerLink="/custom-fields" class="header-link">
            <app-icon name="sliders" size="14" /> Edit definitions &amp; rules
          </a>
        }
        @if (projectId) {
          <button class="small" [disabled]="loading" (click)="load()">
            <app-icon name="refresh-cw" size="14" /> Refresh
          </button>
        }
      </div>
    </div>

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="sliders" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Choose a project to view its linked custom fields and issue-type rules.</div>
      </div>
    } @else if (!canViewProjectRules()) {
      <div class="warn-box" role="alert">Manager access to the selected project is required to view its custom field rules.</div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }
      @if (!auth.isAdmin()) {
        <div class="warn-box">Only administrators can change custom field rules. You can view existing rules.</div>
      }

      <div class="rules-layout">
        <aside class="panel field-list">
          <div class="panel-header"><h2>Project fields</h2></div>
          @if (loading) {
            <div class="loading-row"><span class="spinner spinner-dark"></span> Loading.</div>
          } @else if (!fields.length) {
            <div class="muted pad">No fields are linked to this project yet. Link definitions from the Field Definitions workspace under Management.</div>
          } @else {
            @for (f of fields; track f.fieldId) {
              <button class="field-item" [class.active]="selectedId === f.fieldId" (click)="select(f)">
                <span class="field-name">{{ f.name }}</span>
                <span class="field-meta">{{ f.rules.length }} rule(s)</span>
              </button>
            }
          }
        </aside>

        <section class="rules-main">
          @if (selected) {
            <div class="panel">
              <div class="panel-header">
                <h2>{{ selected.name }}</h2>
                <span class="badge">{{ typeLabel(selected.type) }}</span>
              </div>
              <p class="muted">{{ selected.description || 'No description' }}</p>
              <div class="meta-grid">
                <div><span class="meta-label">Default value</span><span>{{ selected.defaultValue || '-' }}</span></div>
                <div><span class="meta-label">Options</span><span>{{ selected.possibleValues || '-' }}</span></div>
                <div><span class="meta-label">Read access</span><span>{{ auth.label('access', selected.accessLevelR) }} ({{ selected.accessLevelR }})</span></div>
                <div><span class="meta-label">Write access</span><span>{{ auth.label('access', selected.accessLevelRw) }} ({{ selected.accessLevelRw }})</span></div>
                <div><span class="meta-label">Filterable</span><span>{{ selected.filterBy ? 'Yes' : 'No' }}</span></div>
              </div>
            </div>

            <div class="panel">
              <div class="panel-header">
                <h2>Issue-type rules</h2>
                <div class="header-actions">
                  <button class="small" [disabled]="!canEdit() || busy" (click)="addRule()">+ Add rule</button>
                  <button class="small primary" [disabled]="!canEdit() || busy" (click)="saveRules()">
                    {{ busy ? 'Saving...' : 'Save rules' }}
                  </button>
                </div>
              </div>
              <p class="muted small">Use "All issue types" for the fallback rule. A specific issue-type rule takes precedence over the fallback; if rules exist and none matches an issue type, the field is hidden there. Definitions and rules can be edited together on the Field Definitions page.</p>

              @if (!rules.length) {
                <div class="empty-state small-empty">No issue-type rules configured; the field uses its global defaults.</div>
              } @else {
                <div class="table-wrap">
                  <table class="data-table">
                    <thead>
                      <tr>
                        <th>Issue type</th><th>Required</th><th>Visible</th><th>Editable</th>
                        <th>Min edit role</th><th>Order</th><th>Default value</th><th>Actions</th>
                      </tr>
                    </thead>
                    <tbody>
                      @for (r of rules; track r; let idx = $index) {
                        <tr>
                          <td>
                            <select [ngModel]="r.issueType" (ngModelChange)="r.issueType = +$event" [disabled]="!canEdit()">
                              <option [ngValue]="0">All issue types</option>
                              @for (o of auth.options('issueType'); track o.value) {
                                <option [ngValue]="o.value">{{ o.label }}</option>
                              }
                            </select>
                          </td>
                          <td><input type="checkbox" [(ngModel)]="r.required" [disabled]="!canEdit()" /></td>
                          <td><input type="checkbox" [(ngModel)]="r.visible" [disabled]="!canEdit()" /></td>
                          <td><input type="checkbox" [(ngModel)]="r.editable" [disabled]="!canEdit()" /></td>
                          <td>
                            <select [(ngModel)]="r.editAccessLevel" [disabled]="!canEdit()">
                              <option [ngValue]="0">No minimum</option>
                              @for (o of accessOptions(); track o.value) {
                                <option [ngValue]="o.value">{{ o.label }}</option>
                              }
                            </select>
                          </td>
                          <td><input type="number" min="0" class="num-input" [(ngModel)]="r.sequence" [disabled]="!canEdit()" /></td>
                          <td><input type="text" [(ngModel)]="r.defaultValue" placeholder="(field default)" [disabled]="!canEdit()" /></td>
                          <td class="actions">
                            <button class="icon-small" title="Move up" [disabled]="!canEdit() || idx === 0" (click)="moveRule(idx, -1)">↑</button>
                            <button class="icon-small" title="Move down" [disabled]="!canEdit() || idx === rules.length - 1" (click)="moveRule(idx, 1)">↓</button>
                            <button class="small danger" [disabled]="!canEdit()" (click)="removeRule(idx)">Remove</button>
                          </td>
                        </tr>
                      }
                    </tbody>
                  </table>
                </div>
              }
            </div>
          } @else if (!loading) {
            <div class="panel empty-state">
              <app-icon name="sliders" size="30" />
              <div class="empty-title">No field selected</div>
              <div class="muted">Select a custom field on the left to view or edit its rules.</div>
            </div>
          }
        </section>
      </div>
    }
  </div>
  `,
  styles: [`
    .cf-rules-page { display: flex; flex-direction: column; gap: 6px; }
    .rules-layout { display: grid; grid-template-columns: 260px minmax(0, 1fr); gap: 16px; align-items: start; }
    @media (max-width: 900px) { .rules-layout { grid-template-columns: 1fr; } }
    .field-list { display: flex; flex-direction: column; gap: 4px; position: sticky; top: 12px; }
    .field-item { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; padding: 9px 10px; border: 1px solid transparent; border-radius: var(--radius-sm); background: transparent; color: var(--text-main); cursor: pointer; text-align: left; font: inherit; }
    .field-item:hover { background: var(--bg-hover); }
    .field-item.active { background: var(--primary-light); color: var(--primary-text); border-color: var(--primary); }
    .field-name { font-weight: 600; font-size: 13px; }
    .field-meta { font-size: 11px; color: var(--text-muted); }
    .pad { padding: 10px; font-size: 12px; }
    .rules-main { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
    .badge { display: inline-block; padding: 1px 8px; border-radius: 999px; background: var(--bg-surface-alt); border: 1px solid var(--border); font-size: 11px; color: var(--text-muted); }
    .meta-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(170px, 1fr)); gap: 10px; }
    .meta-grid > div { display: flex; flex-direction: column; gap: 3px; font-size: 13px; }
    .meta-label { font-size: 11px; color: var(--text-muted); text-transform: uppercase; letter-spacing: .03em; }
    .header-actions { display: flex; gap: 6px; flex-wrap: wrap; align-items: center; }
    .header-link { display: inline-flex; align-items: center; gap: 6px; padding: 4px 10px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font-size: 12px; font-weight: 500; text-decoration: none; }
    .header-link:hover { background: var(--bg-hover); color: var(--primary); text-decoration: none; }
    .muted.small { font-size: 12px; }
    input, select { padding: 6px 8px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 12px; }
    input[type="checkbox"] { padding: 0; }
    .num-input { width: 68px; }
    .table-wrap { overflow-x: auto; }
    .data-table { width: 100%; border-collapse: collapse; font-size: 12px; }
    .data-table th, .data-table td { padding: 7px 6px; border-bottom: 1px solid var(--border-subtle); text-align: left; vertical-align: middle; }
    .data-table th { color: var(--text-muted); font-weight: 600; white-space: nowrap; }
    .data-table td input[type="text"] { min-width: 140px; width: 100%; }
    .actions { display: flex; gap: 4px; align-items: center; white-space: nowrap; }
    .icon-small { width: 26px; height: 26px; padding: 0; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); cursor: pointer; }
    .icon-small:disabled { opacity: .4; cursor: default; }
    .danger { color: var(--danger); }
    .small-empty { padding: 16px; font-size: 12px; }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .warn-box { padding: 10px 14px; border: 1px solid var(--warning-border); background: var(--warning-bg); color: var(--warning-text); border-radius: var(--radius-sm); margin-bottom: 12px; font-size: 13px; }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
  `]
})
export class CustomFieldRulesComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  projectId: number | null = null;
  fields: CustomFieldConfigView[] = [];
  selectedId: number | null = null;
  selected: CustomFieldConfigView | null = null;
  rules: CustomFieldRuleForm[] = [];
  loading = false;
  busy = false;
  error = '';
  message = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      if (pid !== this.projectId) {
        this.projectId = pid;
        this.fields = []; this.selected = null; this.selectedId = null; this.rules = [];
        this.message = ''; this.error = '';
        if (pid && this.canViewProjectRules()) this.load();
      }
    });
  }

  canViewProjectRules(): boolean {
    return this.auth.isAdmin() || hasProjectRole(this.auth.currentProject()?.myAccess, ACCESS.MANAGER);
  }

  canEdit(): boolean { return this.auth.isAdmin(); }

  accessOptions(): { value: number; label: string }[] {
    return this.auth.options('access').filter(o => o.value >= 10);
  }

  typeLabel(type: number): string {
    const map: Record<number, string> = { 0: 'String', 1: 'Numeric', 2: 'Float', 3: 'Enum', 4: 'Email', 5: 'Checkbox', 6: 'List', 7: 'Multi-selection list', 8: 'Date' };
    return map[type] ?? `Type ${type}`;
  }

  load(): void {
    if (!this.projectId) return;
    this.loading = true; this.error = ''; this.message = '';
    this.api.projectCustomFieldConfig(this.projectId).subscribe({
      next: list => {
        this.fields = list;
        this.loading = false;
        const keep = list.find(f => f.fieldId === this.selectedId) ?? list[0];
        if (keep) this.select(keep); else { this.selected = null; this.selectedId = null; this.rules = []; }
      },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  select(f: CustomFieldConfigView): void {
    this.selected = f;
    this.selectedId = f.fieldId;
    this.rules = f.rules.map(r => this.toForm(r));
  }

  private toForm(r: CustomFieldRuleView): CustomFieldRuleForm {
    return {
      id: r.id, issueType: r.issueType, required: r.required, visible: r.visible,
      editable: r.editable, editAccessLevel: r.editAccessLevel, sequence: r.sequence,
      defaultValue: r.defaultValue
    };
  }

  addRule(): void {
    if (!this.selected || !this.canEdit()) return;
    const used = new Set(this.rules.map(r => r.issueType));
    const candidates = [0, ...this.auth.options('issueType').map(o => o.value)];
    const nextType = candidates.find(t => !used.has(t));
    if (nextType === undefined) { this.error = 'Every issue type already has a rule.'; return; }
    this.error = '';
    const seq = this.rules.reduce((m, r) => Math.max(m, r.sequence ?? 0), 0) + 1;
    this.rules = [...this.rules, {
      id: null, issueType: nextType, required: false, visible: true, editable: true,
      editAccessLevel: 0, sequence: seq, defaultValue: null
    }];
  }

  removeRule(index: number): void {
    this.rules = this.rules.filter((_, i) => i !== index);
  }

  moveRule(index: number, delta: number): void {
    this.rules = moveItem(this.rules, index, delta);
    this.rules.forEach((r, i) => r.sequence = i);
  }

  saveRules(): void {
    if (!this.selected || !this.canEdit()) return;
    const seen = new Set<number>();
    for (const r of this.rules) {
      if (seen.has(r.issueType)) { this.error = 'Duplicate rule for issue type ' + r.issueType; return; }
      seen.add(r.issueType);
    }
    this.busy = true; this.error = ''; this.message = '';
    this.api.replaceCustomFieldRules(this.selected.fieldId, this.rules).subscribe({
      next: saved => {
        this.busy = false;
        this.message = 'Custom field rules saved.';
        if (this.selected) {
          this.selected.rules = saved;
          this.fields = this.fields.map(f => f.fieldId === this.selected!.fieldId ? { ...f, rules: saved } : f);
          this.select({ ...this.selected, rules: saved });
        }
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }
}
