import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { catchError, map, of, switchMap } from 'rxjs';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { CF_TYPES, CustomFieldRuleForm, CustomFieldView, ProjectView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { moveItem } from './project-features.logic';
import {
  ALL_ISSUE_TYPES, nextAvailableIssueType, normalizeRuleSequence, ruleToForm, validateRuleDrafts
} from './custom-field.logic';

@Component({
  selector: 'app-custom-fields',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="custom-fields-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Field Definitions</h1>
        <p class="page-subtitle">Define custom fields, configure issue-type rules, and link fields to projects in one workspace.</p>
      </div>
    </div>

    @if (error) {
      <div class="err" role="alert">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }
    @if (message) {
      <div class="info-banner" role="status">
        <app-icon name="check-circle" size="16" />
        <span>{{ message }}</span>
      </div>
    }

    <!-- Create or Edit Field Card -->
    @if (auth.isAdmin()) {
      <div class="panel form-panel">
        <div class="panel-header">
          <h2>{{ f.id ? 'Edit Custom Field: ' + f.name : 'Create New Custom Field' }}</h2>
          @if (f.id) {
            <span class="editing-badge">Field #{{ f.id }}</span>
          }
        </div>

        <div class="form-content">
          <div class="row">
            <div class="grow form-group">
              <label for="cf-name">Field Name <span class="req">*</span></label>
              <input id="cf-name" [(ngModel)]="f.name" maxlength="64" placeholder="e.g. Customer ID, Environment"
                     [class.invalid]="!!nameError" [attr.aria-invalid]="nameError ? 'true' : null"
                     [attr.aria-describedby]="nameError ? 'cf-name-err' : null"
                     (input)="nameError = ''">
              @if (nameError) {
                <div class="field-error" id="cf-name-err" role="alert">{{ nameError }}</div>
              }
            </div>
            <div class="form-group">
              <label for="cf-type">Data Type</label>
              <select id="cf-type" [(ngModel)]="f.type">
                @for (t of types; track t.value) {
                  <option [ngValue]="t.value">{{ t.label }}</option>
                }
              </select>
            </div>
            <div class="form-group">
              <label for="cf-read">Read Access (Min Level)</label>
              <select id="cf-read" [(ngModel)]="f.accessLevelR">
                @for (o of levels(); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
            <div class="form-group">
              <label for="cf-write">Write Access (Min Level)</label>
              <select id="cf-write" [(ngModel)]="f.accessLevelRw">
                @for (o of levels(); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
          </div>

          @if (needsOptions()) {
            <div class="form-group">
              <label for="cf-options">Possible Values (Pipe-separated |)</label>
              <input id="cf-options" [(ngModel)]="f.possibleValues" placeholder="Production|Staging|Development|QA">
            </div>
          }

          <div class="row">
            <div class="grow form-group">
              <label for="cf-default">Default Value</label>
              <input id="cf-default" [(ngModel)]="f.defaultValue" placeholder="Default value if none selected">
            </div>
            @if (f.type === 0 || f.type === 10) {
              <div class="grow form-group">
                <label for="cf-regex">Validation Regex</label>
                <input id="cf-regex" [(ngModel)]="f.validRegexp" placeholder="e.g. ^[A-Z]{3}-\\d+$">
              </div>
            }
            <div class="form-group">
              <label for="cf-min">{{ f.type === 1 || f.type === 2 ? 'Min Value' : 'Min Length' }}</label>
              <input id="cf-min" type="number" [(ngModel)]="f.lengthMin" style="width:110px">
            </div>
            <div class="form-group">
              <label for="cf-max">{{ f.type === 1 || f.type === 2 ? 'Max Value' : 'Max Length' }}</label>
              <input id="cf-max" type="number" [(ngModel)]="f.lengthMax" style="width:110px">
            </div>
          </div>

          <!-- Behavior Flags -->
          <div class="flags-group">
            <label class="section-label">Display & Validation Behaviors</label>
            <div class="flags-grid">
              @for (o of flags; track o.key) {
                <label class="checkbox-label">
                  <input type="checkbox" [(ngModel)]="f[o.key]">
                  <span>{{ o.label }}</span>
                </label>
              }
            </div>
          </div>

          <!-- Issue-type rules -->
          <div class="rules-card">
            <div class="rules-card-header">
              <div>
                <label class="section-label">Issue-type rules</label>
                <p class="rules-hint">
                  Control visibility, required state, editability, order and defaults per issue type.
                  “All issue types” is the fallback; a specific rule takes precedence. If rules exist and none matches
                  an issue type, the field is hidden on that type.
                </p>
              </div>
              <button class="small" type="button" (click)="addRule()" [disabled]="busy || rulesLoading || !!rulesError">
                <app-icon name="plus-circle" size="13" /> Add rule
              </button>
            </div>

            @if (rulesLoading) {
              <div class="loading-row" role="status"><span class="spinner spinner-dark"></span> Loading rules…</div>
            } @else if (rulesError) {
              <div class="rules-error" role="alert">
                <span>{{ rulesError }}</span>
                @if (f.id) {
                  <button class="small" type="button" (click)="loadRules(f.id)">Retry</button>
                }
              </div>
            } @else if (!rules.length) {
              <div class="rules-empty">
                No issue-type rules configured. This field uses its global display and required settings on every issue type.
              </div>
            } @else {
              <div class="rule-list">
                @for (r of rules; track r; let idx = $index) {
                  <div class="rule-card">
                    <div class="rule-card-head">
                      <div class="rule-type-field">
                        <label [attr.for]="'rule-type-' + idx">Issue type</label>
                        <select [id]="'rule-type-' + idx" [ngModel]="r.issueType"
                                (ngModelChange)="setRuleIssueType(r, $event)" [disabled]="busy">
                          <option [ngValue]="ALL_ISSUE_TYPES">All issue types</option>
                          @for (o of auth.options('issueType'); track o.value) {
                            <option [ngValue]="o.value">{{ issueTypeLabel(o.value) }}</option>
                          }
                        </select>
                      </div>
                      <div class="rule-actions">
                        <button class="icon-small" type="button" title="Move rule up" aria-label="Move rule up"
                                [disabled]="busy || idx === 0" (click)="moveRule(idx, -1)">↑</button>
                        <button class="icon-small" type="button" title="Move rule down" aria-label="Move rule down"
                                [disabled]="busy || idx === rules.length - 1" (click)="moveRule(idx, 1)">↓</button>
                        <button class="small danger" type="button" [disabled]="busy"
                                (click)="removeRule(idx)">Remove</button>
                      </div>
                    </div>

                    <div class="rule-grid">
                      <label class="checkbox-label rule-check">
                        <input type="checkbox" [(ngModel)]="r.required" [disabled]="busy">
                        <span>Required</span>
                      </label>
                      <label class="checkbox-label rule-check">
                        <input type="checkbox" [(ngModel)]="r.visible" [disabled]="busy">
                        <span>Visible on form</span>
                      </label>
                      <label class="checkbox-label rule-check">
                        <input type="checkbox" [(ngModel)]="r.editable" [disabled]="busy">
                        <span>Editable</span>
                      </label>
                      <label class="rule-field">
                        <span>Min edit role</span>
                        <select [(ngModel)]="r.editAccessLevel" [disabled]="busy">
                          <option [ngValue]="0">No minimum</option>
                          @for (o of accessOptions(); track o.value) {
                            <option [ngValue]="o.value">{{ o.label }}</option>
                          }
                        </select>
                      </label>
                      <label class="rule-field rule-order">
                        <span>Order</span>
                        <input type="number" min="0" [(ngModel)]="r.sequence" [disabled]="busy">
                      </label>
                      <label class="rule-field rule-default">
                        <span>Default value</span>
                        <input type="text" [(ngModel)]="r.defaultValue" placeholder="(field default)" [disabled]="busy">
                      </label>
                    </div>
                  </div>
                }
              </div>
            }
          </div>

          <!-- Link to Projects -->
          <div class="projects-link-card">
            <div class="link-card-header">
              <label class="section-label">Link to Projects</label>
              <div class="link-actions">
                <button class="small" type="button" (click)="selectAllProjects()">Select All</button>
                <button class="small" type="button" (click)="clearProjects()">Clear</button>
              </div>
            </div>
            <div class="projects-checkbox-grid">
              @for (p of allProjects; track p.id) {
                <label class="checkbox-label">
                  <input type="checkbox" [checked]="isProjectSelected(p.id)" (change)="toggleProject(p.id)">
                  <span>{{ p.name }}</span>
                </label>
              } @empty {
                <span class="muted">No projects found.</span>
              }
            </div>
          </div>

          <!-- Actions -->
          <div class="form-actions-row">
            <button class="primary" type="button" (click)="save()"
                    [disabled]="busy || rulesLoading">
              @if (busy) { <span class="spinner"></span> }
              <span>{{ busy ? 'Saving…' : (f.id ? 'Update Field & Rules' : 'Save Field & Rules') }}</span>
            </button>
            @if (f.id) {
              <button type="button" (click)="reset()" [disabled]="busy">Cancel</button>
            }
            @if (!f.name.trim()) {
              <span class="action-hint muted">Enter a field name to save the field and its rules.</span>
            }
          </div>
        </div>
      </div>
    }

    <!-- Table of Fields -->
    <div class="panel table-panel">
      <div class="panel-header" style="padding: 16px 20px 12px; margin-bottom:0">
        <h2>Available field definitions ({{ list.length }})</h2>
        @if (auth.isAdmin()) {
          <span class="muted table-hint">Select Edit &amp; rules to update a definition and its issue-type behavior.</span>
        }
      </div>

      <div class="table-responsive">
        <table>
          <thead>
            <tr>
              <th>Field Name</th>
              <th>Type</th>
              <th>Visibility</th>
              <th>Editable</th>
              <th>Required</th>
              <th>Linked Projects</th>
              @if (auth.isAdmin()) {
                <th class="right">Action</th>
              }
            </tr>
          </thead>
          <tbody>
            @if (loading) {
              <tr>
                <td [attr.colspan]="auth.isAdmin() ? 7 : 6" class="muted text-center" style="padding: 30px;">
                  <span class="spinner spinner-dark"></span> Loading field definitions…
                </td>
              </tr>
            } @else {
              @for (c of list; track c.id) {
                <tr [class.selected-row]="f.id === c.id">
                  <td><strong>{{ c.name }}</strong></td>
                  <td><span class="type-pill">{{ typeLabel(c.type) }}</span></td>
                  <td>{{ auth.label('access', c.accessLevelR) }}</td>
                  <td>{{ auth.label('access', c.accessLevelRw) }}</td>
                  <td>
                    <span class="req-badge" [class.active]="c.requireReport || c.requireUpdate">
                      {{ c.requireReport ? 'Report' : '' }}{{ c.requireReport && c.requireUpdate ? ' / ' : '' }}{{ c.requireUpdate ? 'Update' : '' }}{{ !c.requireReport && !c.requireUpdate ? 'Optional' : '' }}
                    </span>
                  </td>
                  <td>
                    <span class="linked-text">{{ linkedProjectsText(c) }}</span>
                  </td>
                  @if (auth.isAdmin()) {
                    <td class="right nowrap">
                      <button class="small" (click)="edit(c)">Edit &amp; rules</button>
                      <button class="small danger" (click)="remove(c)">Delete</button>
                    </td>
                  }
                </tr>
              } @empty {
                <tr>
                  <td [attr.colspan]="auth.isAdmin() ? 7 : 6" class="muted text-center" style="padding: 30px;">
                    No custom fields configured yet. Use the form above to create one and configure its rules.
                  </td>
                </tr>
              }
            }
          </tbody>
        </table>
      </div>
    </div>

  </div>
  `,
  styles: [`
    .custom-fields-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .page-title {
      font-size: 24px;
      font-weight: 700;
      letter-spacing: -0.025em;
      margin: 0 0 4px;
    }

    .page-subtitle {
      color: var(--text-muted);
      font-size: 13.5px;
      margin: 0;
    }

    .form-panel {
      margin-bottom: 0;
    }

    .form-content {
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .form-group {
      margin-bottom: 6px;
    }

    .req { color: var(--danger); }
    input.invalid { border-color: var(--danger); }
    .field-error {
      color: var(--danger);
      font-size: 12px;
      margin-top: 5px;
    }
    .action-hint {
      font-size: 12px;
      align-self: center;
    }

    .editing-badge {
      font-size: 11px;
      font-weight: 600;
      color: var(--primary-text);
      background: var(--primary-light);
      border: 1px solid var(--primary-border);
      border-radius: var(--radius-full);
      padding: 2px 8px;
    }

    .section-label {
      display: block;
      font-size: 12px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      margin: 0 0 8px;
    }

    .flags-group,
    .projects-link-card,
    .rules-card {
      padding: 12px 14px;
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
    }

    .flags-grid {
      display: flex;
      flex-wrap: wrap;
      gap: 12px 20px;
    }

    .checkbox-label {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 400;
      font-size: 13px;
      cursor: pointer;
      margin: 0;
    }

    .link-card-header,
    .rules-card-header {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
      margin-bottom: 10px;
    }

    .link-title { margin: 0; }

    .link-actions {
      display: flex;
      gap: 6px;
      flex-shrink: 0;
    }

    .projects-checkbox-grid {
      display: flex;
      flex-wrap: wrap;
      gap: 10px 18px;
    }

    .rules-card-header .section-label { margin-bottom: 4px; }

    .rules-hint {
      margin: 0;
      font-size: 12px;
      color: var(--text-muted);
      line-height: 1.45;
    }

    .rules-empty {
      padding: 12px;
      border: 1px dashed var(--border);
      border-radius: var(--radius-sm);
      background: var(--bg-surface);
      color: var(--text-muted);
      font-size: 12.5px;
    }

    .rules-error {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 8px;
      padding: 10px 12px;
      border: 1px solid var(--danger-border);
      background: var(--danger-bg);
      color: var(--danger-text);
      border-radius: var(--radius-sm);
      font-size: 12.5px;
    }

    .rule-list {
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .rule-card {
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      padding: 10px 12px;
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .rule-card-head {
      display: flex;
      align-items: flex-end;
      justify-content: space-between;
      gap: 10px;
      flex-wrap: wrap;
    }

    .rule-type-field {
      flex: 1 1 220px;
      min-width: 180px;
    }

    .rule-type-field label,
    .rule-field span {
      display: block;
      font-size: 11px;
      font-weight: 600;
      color: var(--text-muted);
      margin-bottom: 4px;
    }

    .rule-actions {
      display: flex;
      align-items: center;
      gap: 4px;
      flex-wrap: wrap;
    }

    .icon-small {
      width: 26px;
      height: 26px;
      padding: 0;
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      background: var(--bg-surface);
      color: var(--text-main);
      cursor: pointer;
    }

    .icon-small:disabled { opacity: .4; cursor: default; }

    .rule-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
      gap: 10px 12px;
      align-items: end;
    }

    .rule-check {
      padding-bottom: 8px;
    }

    .rule-order { max-width: 110px; }

    .form-actions-row {
      display: flex;
      gap: 8px;
      margin-top: 6px;
      flex-wrap: wrap;
    }

    .table-panel {
      padding: 0;
      margin-bottom: 0;
      overflow: hidden;
    }

    .table-hint {
      font-size: 12px;
      text-align: right;
    }

    .type-pill {
      font-size: 12px;
      padding: 2px 7px;
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      color: var(--text-muted);
    }

    .req-badge {
      font-size: 11.5px;
      color: var(--text-muted);
    }
    .req-badge.active {
      color: var(--warning-text);
      font-weight: 600;
    }

    .linked-text {
      font-size: 12.5px;
      color: var(--text-muted);
    }

    .selected-row td {
      background-color: var(--primary-light) !important;
    }

    .text-center {
      text-align: center;
    }

    @media (max-width: 640px) {
      .rules-card-header,
      .link-card-header {
        flex-direction: column;
      }
      .table-hint { text-align: left; }
    }
  `]
})
export class CustomFieldsComponent {
  private api = inject(ApiService);
  auth = inject(AuthService);
  types = CF_TYPES;
  ALL_ISSUE_TYPES = ALL_ISSUE_TYPES;
  list: CustomFieldView[] = [];
  error = '';
  message = '';
  loading = false;
  busy = false;
  allProjects: ProjectView[] = [];
  f: any = this.blank();
  rules: CustomFieldRuleForm[] = [];
  rulesLoading = false;
  rulesLoaded = false;
  rulesTouched = false;
  rulesError = '';
  nameError = '';
  private rulesRequestFieldId: number | null = null;
  flags = [
    { key: 'requireReport', label: 'Required when reporting' },
    { key: 'requireUpdate', label: 'Required when updating' },
    { key: 'displayReport', label: 'Show on report form' },
    { key: 'displayUpdate', label: 'Show on update form' },
    { key: 'displayResolved', label: 'Show when resolving' },
    { key: 'displayClosed', label: 'Show when closing' }
  ];

  constructor() {
    this.load();
    this.api.projects().subscribe({
      next: p => {
        this.allProjects = p;
        if (!this.f.id && (!this.f.projectIds || !this.f.projectIds.length)) {
          this.f.projectIds = p.map(x => x.id);
        }
      },
      error: e => this.error = errMsg(e)
    });
  }

  blank() {
    return {
      id: null, name: '', type: 0, possibleValues: '', defaultValue: '', validRegexp: '', accessLevelR: 10, accessLevelRw: 25,
      lengthMin: 0, lengthMax: 0, requireReport: false, requireUpdate: false, displayReport: true, displayUpdate: true,
      displayResolved: false, displayClosed: false, filterBy: true, projectIds: this.allProjects.map(p => p.id)
    };
  }

  levels() { return this.auth.options('access').filter(o => o.value >= 10); }
  accessOptions() { return this.levels(); }
  needsOptions() { return [3, 5, 6, 7, 9].includes(this.f.type); }
  typeLabel(t: number) { return this.types.find(x => x.value === t)?.label ?? String(t); }
  issueTypeLabel(type: number): string {
    if (type === ALL_ISSUE_TYPES) return 'All issue types';
    const label = this.auth.label('issueType', type) || String(type);
    return label.charAt(0).toUpperCase() + label.slice(1);
  }

  load() {
    this.loading = true;
    this.api.customFields().subscribe({
      next: l => { this.list = l; this.loading = false; },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  reset() {
    this.f = this.blank();
    this.rules = [];
    this.rulesError = '';
    this.rulesLoading = false;
    this.rulesLoaded = false;
    this.rulesTouched = false;
    this.rulesRequestFieldId = null;
    this.nameError = '';
    this.error = '';
    this.message = '';
  }

  edit(c: CustomFieldView) {
    this.error = '';
    this.message = '';
    this.nameError = '';
    this.f = { ...c, projectIds: c.projectIds ? [...c.projectIds] : [] };
    this.rules = [];
    this.rulesTouched = false;
    this.rulesLoaded = false;
    this.rulesError = '';
    if (c.id) this.loadRules(c.id);
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  loadRules(fieldId: number) {
    this.rulesLoading = true;
    this.rulesError = '';
    this.rulesRequestFieldId = fieldId;
    this.api.customFieldRules(fieldId).subscribe({
      next: rules => {
        if (this.rulesRequestFieldId !== fieldId || this.f.id !== fieldId) return;
        this.rules = rules.map(ruleToForm);
        this.rulesLoaded = true;
        this.rulesTouched = false;
        this.rulesLoading = false;
      },
      error: e => {
        if (this.rulesRequestFieldId !== fieldId) return;
        this.rulesLoading = false;
        this.rulesLoaded = false;
        this.rulesError = errMsg(e);
      }
    });
  }

  isProjectSelected(id: number): boolean { return (this.f.projectIds || []).includes(id); }
  toggleProject(id: number) {
    const pids: number[] = this.f.projectIds || [];
    this.f.projectIds = pids.includes(id) ? pids.filter(x => x !== id) : [...pids, id];
  }
  selectAllProjects() { this.f.projectIds = this.allProjects.map(p => p.id); }
  clearProjects() { this.f.projectIds = []; }

  addRule() {
    if (this.rulesError) return;
    const type = nextAvailableIssueType(
      this.rules.map(r => r.issueType),
      this.auth.options('issueType').map(o => o.value)
    );
    if (type === null) {
      this.error = 'Every issue type already has a rule.';
      return;
    }
    const sequence = this.rules.reduce((max, r) => Math.max(max, Number(r.sequence) || 0), -1) + 1;
    this.rules = [...this.rules, {
      id: null, issueType: type, required: false, visible: true, editable: true,
      editAccessLevel: 0, sequence, defaultValue: null
    }];
    this.markRulesTouched();
  }

  removeRule(index: number) {
    this.rules = this.rules.filter((_, i) => i !== index);
    this.markRulesTouched();
  }

  moveRule(index: number, delta: number) {
    this.rules = moveItem(this.rules, index, delta);
    this.rules.forEach((r, i) => r.sequence = i);
    this.markRulesTouched();
  }

  setRuleIssueType(rule: CustomFieldRuleForm, value: number | string) {
    rule.issueType = Number(value);
    this.markRulesTouched();
  }

  private markRulesTouched() {
    this.rulesTouched = true;
    this.error = '';
    this.message = '';
  }

  private shouldSaveRules(): boolean {
    return this.rulesLoaded || this.rulesTouched || this.rules.length > 0;
  }

  save() {
    this.error = '';
    this.message = '';
    this.nameError = '';
    const name = String(this.f.name ?? '').trim();
    if (!name) {
      this.nameError = 'Field name is required.';
      const input = document.getElementById('cf-name') as HTMLInputElement | null;
      input?.focus();
      input?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      return;
    }
    const ruleError = validateRuleDrafts(
      this.rules,
      this.auth.options('issueType').map(o => o.value)
    );
    if (ruleError) {
      this.error = ruleError;
      return;
    }
    const editing = !!this.f.id;
    const payload = { ...this.f, name };
    const rulesSkippedBecauseLoadFailed = editing && !this.rulesLoaded && !this.rulesTouched;
    this.busy = true;
    const fieldRequest = editing
      ? this.api.updateCustomField(this.f.id, payload)
      : this.api.createCustomField(payload);
    fieldRequest.pipe(
      switchMap(saved => {
        if (!this.shouldSaveRules()) {
          return of({ saved, rules: null as CustomFieldRuleForm[] | null, rulesError: '' });
        }
        const forms = normalizeRuleSequence(this.rules);
        return this.api.replaceCustomFieldRules(saved.id, forms).pipe(
          map(rules => ({ saved, rules: rules.map(ruleToForm), rulesError: '' })),
          // Keep the saved field so retrying updates it instead of creating a duplicate.
          catchError(e => of({ saved, rules: null as CustomFieldRuleForm[] | null, rulesError: errMsg(e) }))
        );
      })
    ).subscribe({
      next: ({ saved, rules, rulesError }) => {
        this.busy = false;
        this.f = { ...saved, projectIds: saved.projectIds ? [...saved.projectIds] : [] };
        if (rules) {
          this.rules = rules;
          this.rulesLoaded = true;
          this.rulesTouched = false;
          this.rulesError = '';
          this.message = editing ? 'Custom field and issue-type rules saved.' : 'Custom field created with its issue-type rules.';
        } else if (rulesError) {
          this.rulesLoaded = false;
          this.rulesTouched = true;
          this.rulesError = rulesError;
          this.error = 'The field was saved, but its issue-type rules could not be saved: ' + rulesError + ' Retry saving to update the rules.';
        } else if (rulesSkippedBecauseLoadFailed) {
          this.message = 'Custom field saved. Issue-type rules were not changed.';
        } else {
          this.message = editing ? 'Custom field saved.' : 'Custom field created.';
        }
        this.load();
      },
      error: e => {
        this.busy = false;
        this.error = errMsg(e);
      }
    });
  }

  remove(c: CustomFieldView) {
    if (!confirm('Delete custom field "' + c.name + '" and all stored values?')) return;
    this.api.deleteCustomField(c.id).subscribe({
      next: () => {
        if (this.f.id === c.id) this.reset();
        this.message = 'Custom field deleted.';
        this.load();
      },
      error: e => this.error = errMsg(e)
    });
  }

  linkedProjectsText(c: CustomFieldView): string {
    if (!c.projectIds || !c.projectIds.length) return 'None';
    if (this.allProjects.length && c.projectIds.length === this.allProjects.length) return 'All projects';
    const names = this.allProjects.filter(p => c.projectIds?.includes(p.id)).map(p => p.name);
    return names.join(', ') || `${c.projectIds.length} projects`;
  }
}
