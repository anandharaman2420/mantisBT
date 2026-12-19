import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { CF_TYPES, CustomFieldView, ProjectView } from '../core/models';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-custom-fields',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="custom-fields-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Field Definitions</h1>
        <p class="page-subtitle">Configure custom metadata, input validation rules, and associate fields with projects.</p>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    <!-- Create or Edit Field Card -->
    @if (auth.isAdmin()) {
      <div class="panel form-panel">
        <div class="panel-header">
          <h2>{{ f.id ? 'Edit Custom Field: ' + f.name : 'Create New Custom Field' }}</h2>
        </div>

        <div class="form-content">
          <div class="row">
            <div class="grow form-group">
              <label>Field Name <span class="req">*</span></label>
              <input [(ngModel)]="f.name" maxlength="64" placeholder="e.g. Customer ID, Environment">
            </div>
            <div class="form-group">
              <label>Data Type</label>
              <select [(ngModel)]="f.type">
                @for (t of types; track t.value) {
                  <option [ngValue]="t.value">{{ t.label }}</option>
                }
              </select>
            </div>
            <div class="form-group">
              <label>Read Access (Min Level)</label>
              <select [(ngModel)]="f.accessLevelR">
                @for (o of levels(); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
            <div class="form-group">
              <label>Write Access (Min Level)</label>
              <select [(ngModel)]="f.accessLevelRw">
                @for (o of levels(); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
          </div>

          @if (needsOptions()) {
            <div class="form-group">
              <label>Possible Values (Pipe-separated |)</label>
              <input [(ngModel)]="f.possibleValues" placeholder="Production|Staging|Development|QA">
            </div>
          }

          <div class="row">
            <div class="grow form-group">
              <label>Default Value</label>
              <input [(ngModel)]="f.defaultValue" placeholder="Default value if none selected">
            </div>
            @if (f.type === 0 || f.type === 10) {
              <div class="grow form-group">
                <label>Validation Regex</label>
                <input [(ngModel)]="f.validRegexp" placeholder="e.g. ^[A-Z]{3}-\\d+$">
              </div>
            }
            <div class="form-group">
              <label>{{ f.type === 1 || f.type === 2 ? 'Min Value' : 'Min Length' }}</label>
              <input type="number" [(ngModel)]="f.lengthMin" style="width:110px">
            </div>
            <div class="form-group">
              <label>{{ f.type === 1 || f.type === 2 ? 'Max Value' : 'Max Length' }}</label>
              <input type="number" [(ngModel)]="f.lengthMax" style="width:110px">
            </div>
          </div>

          <!-- Behavior Flags -->
          <div class="flags-group">
            <label class="flags-title">Display & Validation Behaviors</label>
            <div class="flags-grid">
              @for (o of flags; track o.key) {
                <label class="checkbox-label">
                  <input type="checkbox" [(ngModel)]="f[o.key]">
                  <span>{{ o.label }}</span>
                </label>
              }
            </div>
          </div>

          <!-- Link to Projects -->
          <div class="projects-link-card">
            <div class="link-card-header">
              <label class="link-title">Link to Projects</label>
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
            <button class="primary" (click)="save()" [disabled]="!f.name.trim()">
              {{ f.id ? 'Update Field' : 'Create Field' }}
            </button>
            @if (f.id) {
              <button (click)="reset()">Cancel</button>
            }
          </div>
        </div>
      </div>
    }

    <!-- Table of Fields -->
    <div class="panel table-panel">
      <div class="panel-header" style="padding: 16px 20px 12px; margin-bottom:0">
        <h2>Available field definitions ({{ list.length }})</h2>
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
            @for (c of list; track c.id) {
              <tr>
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
                    <button class="small" (click)="edit(c)">Edit</button>
                    <button class="small danger" (click)="remove(c)">Delete</button>
                  </td>
                }
              </tr>
            } @empty {
              <tr>
                <td [attr.colspan]="auth.isAdmin() ? 7 : 6" class="muted text-center" style="padding: 30px;">
                  No custom fields configured yet.
                </td>
              </tr>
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

    .flags-group {
      padding: 12px 14px;
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
    }

    .flags-title {
      font-size: 12px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      margin-bottom: 8px;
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
    }

    .projects-link-card {
      padding: 12px 14px;
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
    }

    .link-card-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 10px;
    }

    .link-title {
      font-size: 12px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      margin: 0;
    }

    .link-actions {
      display: flex;
      gap: 6px;
    }

    .projects-checkbox-grid {
      display: flex;
      flex-wrap: wrap;
      gap: 10px 18px;
    }

    .form-actions-row {
      display: flex;
      gap: 8px;
      margin-top: 6px;
    }

    .table-panel {
      padding: 0;
      margin-bottom: 0;
      overflow: hidden;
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

    .text-center {
      text-align: center;
    }
  `]
})
export class CustomFieldsComponent {
  private api = inject(ApiService);
  auth = inject(AuthService);
  types = CF_TYPES;
  list: CustomFieldView[] = [];
  error = '';
  allProjects: ProjectView[] = [];
  f: any = this.blank();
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
    this.api.projects().subscribe(p => {
      this.allProjects = p;
      if (!this.f.id && (!this.f.projectIds || !this.f.projectIds.length)) {
        this.f.projectIds = p.map(x => x.id);
      }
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
  needsOptions() { return [3, 5, 6, 7, 9].includes(this.f.type); }
  typeLabel(t: number) { return this.types.find(x => x.value === t)?.label ?? String(t); }
  load() { this.api.customFields().subscribe(l => this.list = l); }
  reset() { this.f = this.blank(); }

  edit(c: CustomFieldView) {
    this.f = { ...c, projectIds: c.projectIds ? [...c.projectIds] : [] };
    window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  isProjectSelected(id: number): boolean { return (this.f.projectIds || []).includes(id); }
  toggleProject(id: number) {
    const pids: number[] = this.f.projectIds || [];
    this.f.projectIds = pids.includes(id) ? pids.filter(x => x !== id) : [...pids, id];
  }
  selectAllProjects() { this.f.projectIds = this.allProjects.map(p => p.id); }
  clearProjects() { this.f.projectIds = []; }

  save() {
    this.error = '';
    const call = this.f.id ? this.api.updateCustomField(this.f.id, this.f) : this.api.createCustomField(this.f);
    call.subscribe({ next: () => { this.reset(); this.load(); }, error: e => this.error = errMsg(e) });
  }

  remove(c: CustomFieldView) {
    if (!confirm('Delete custom field "' + c.name + '" and all stored values?')) return;
    this.api.deleteCustomField(c.id).subscribe({ next: () => this.load(), error: e => this.error = errMsg(e) });
  }

  linkedProjectsText(c: CustomFieldView): string {
    if (!c.projectIds || !c.projectIds.length) return 'None';
    if (this.allProjects.length && c.projectIds.length === this.allProjects.length) return 'All projects';
    const names = this.allProjects.filter(p => c.projectIds?.includes(p.id)).map(p => p.name);
    return names.join(', ') || `${c.projectIds.length} projects`;
  }
}
