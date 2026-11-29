import { Component, Input, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { errMsg } from '../core/auth.interceptor';
import { ACCESS, CategoryView, IssueFieldValue, IssueForm, IssueView, TagView, UserRef, VersionView } from '../core/models';
import { CfInputComponent } from '../shared/cf-input.component';
import { IconComponent } from '../shared/icon.component';

/** Used for both "Report Issue" (/report) and "Edit Issue" (/issues/:id/edit). */
@Component({
  selector: 'app-issue-form',
  standalone: true,
  imports: [FormsModule, RouterLink, CfInputComponent, IconComponent],
  template: `
  <div class="issue-form-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">{{ editing ? 'Edit Issue #' + id : 'Report New Issue' }}</h1>
        <p class="page-subtitle">{{ editing ? 'Update existing issue details and workflow state.' : 'Create a new ticket or defect report for your team.' }}</p>
      </div>
      <div class="header-actions">
        <a [routerLink]="editing ? ['/issues', id] : ['/issues']" class="btn-cancel">Cancel</a>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    <div class="panel form-panel">
      <!-- Section 1: Classification & Assignment -->
      <div class="form-section">
        <h2 class="section-title">Classification & Target</h2>
        <div class="grid2">
          <div>
            <div class="form-group">
              <label>Project <span class="req">*</span></label>
              <select [(ngModel)]="m.projectId" (ngModelChange)="projectChanged()" [disabled]="editing">
                <option [ngValue]="null">– Select Project –</option>
                @for (o of auth.projectOptions(); track o.project.id) {
                  <option [ngValue]="o.project.id">{{ o.label }}</option>
                }
              </select>
            </div>

            <div class="form-group">
              <label>Category</label>
              <select [(ngModel)]="m.categoryId">
                <option [ngValue]="null">– None –</option>
                @for (c of categories; track c.id) {
                  <option [ngValue]="c.id">{{ c.name }}</option>
                }
              </select>
            </div>

            <div class="row">
              <div class="grow form-group">
                <label>Reproducibility</label>
                <select [(ngModel)]="m.reproducibility">
                  @for (o of auth.options('reproducibility'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
              </div>
              <div class="grow form-group">
                <label>Severity</label>
                <select [(ngModel)]="m.severity">
                  @for (o of auth.options('severity'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
              </div>
              <div class="grow form-group">
                <label>Priority</label>
                <select [(ngModel)]="m.priority">
                  @for (o of auth.options('priority'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
              </div>
            </div>

            @if (canAssign()) {
              <div class="form-group">
                <label>Assign to Developer</label>
                <select [(ngModel)]="m.handlerId">
                  <option [ngValue]="null">[Unassigned]</option>
                  @for (u of handlers; track u.id) {
                    <option [ngValue]="u.id">{{ u.username }}</option>
                  }
                </select>
              </div>
            }
          </div>

          <div>
            <div class="row">
              <div class="grow form-group">
                <label>Platform</label>
                <input [(ngModel)]="m.platform" placeholder="e.g. PC, Mac, Server">
              </div>
              <div class="grow form-group">
                <label>Operating System</label>
                <input [(ngModel)]="m.os" placeholder="e.g. Linux, Windows">
              </div>
              <div class="grow form-group">
                <label>OS Build / Version</label>
                <input [(ngModel)]="m.osBuild" placeholder="e.g. 11, Ubuntu 22.04">
              </div>
            </div>

            <div class="row">
              <div class="grow form-group">
                <label>Product Version</label>
                <input [(ngModel)]="m.version" list="vers" placeholder="e.g. 1.0.0">
              </div>
              <div class="grow form-group">
                <label>Product Build</label>
                <input [(ngModel)]="m.build" placeholder="e.g. 1042">
              </div>
            </div>
            <datalist id="vers">
              @for (v of versions; track v.id) { <option [value]="v.version"></option> }
            </datalist>

            <div class="form-group">
              <label>Tags (Comma-separated)</label>
              <input [(ngModel)]="tagsText" list="taglist" placeholder="e.g. backend, urgent, ui">
              <datalist id="taglist">
                @for (t of allTags; track t.id) { <option [value]="t.name"></option> }
              </datalist>
            </div>

            <div class="form-group">
              <label>Ticket Visibility</label>
              <select [(ngModel)]="m.viewState">
                @for (o of auth.options('viewState'); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
          </div>
        </div>
      </div>

      <!-- Section 2: Summary & Description -->
      <div class="form-section">
        <h2 class="section-title">Issue Summary & Description</h2>
        
        <div class="form-group">
          <label>Summary <span class="req">*</span> (Max 128 characters)</label>
          <input [(ngModel)]="m.summary" maxlength="128" placeholder="Short, descriptive overview of the problem">
        </div>

        <div class="form-group">
          <label>Description <span class="req">*</span></label>
          <textarea [(ngModel)]="m.description" rows="5" placeholder="Detailed explanation of the issue..."></textarea>
        </div>

        <div class="form-group">
          <label>Steps to Reproduce</label>
          <textarea [(ngModel)]="m.stepsToReproduce" rows="3" placeholder="1. Go to...&#10;2. Click on...&#10;3. Observe error..."></textarea>
        </div>

        <div class="form-group">
          <label>Additional Information</label>
          <textarea [(ngModel)]="m.additionalInformation" rows="2" placeholder="Any logs, stacktraces, or extra context..."></textarea>
        </div>
      </div>

      <!-- Section 3: Custom Fields -->
      @if (cfFields.length) {
        <div class="form-section">
          <h2 class="section-title">Project Custom Fields</h2>
          <div class="grid2">
            @for (f of cfFields; track f.fieldId) {
              <div class="form-group">
                <app-cf-input [field]="f" [values]="cf" />
              </div>
            }
          </div>
        </div>
      }

      <!-- Section 4: Workflow (Editing mode only) -->
      @if (editing && issue?.canChangeStatus) {
        <div class="form-section">
          <h2 class="section-title">Workflow & Resolution</h2>
          <div class="row">
            <div class="grow form-group">
              <label>Status</label>
              <select [(ngModel)]="m.status">
                @for (o of auth.options('status'); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
            <div class="grow form-group">
              <label>Resolution</label>
              <select [(ngModel)]="m.resolution">
                @for (o of auth.options('resolution'); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </div>
            <div class="grow form-group">
              <label>Fixed in Version</label>
              <input [(ngModel)]="m.fixedInVersion" list="vers">
            </div>
            <div class="grow form-group">
              <label>Target Version</label>
              <input [(ngModel)]="m.targetVersion" list="vers">
            </div>
          </div>
        </div>
      }

      <!-- Form Actions -->
      <div class="form-actions-bar">
        <button class="primary submit-btn" (click)="save()" [disabled]="busy">
          <app-icon [name]="editing ? 'sliders' : 'plus-circle'" size="16" />
          <span>{{ editing ? 'Update Issue' : 'Submit Issue' }}</span>
        </button>
        <a [routerLink]="editing ? ['/issues', id] : ['/issues']" class="btn-cancel">Cancel</a>
      </div>

    </div>
  </div>
  `,
  styles: [`
    .issue-form-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
      max-width: 1040px;
      margin: 0 auto;
    }

    .page-header {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      flex-wrap: wrap;
      gap: 12px;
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

    .btn-cancel {
      display: inline-flex;
      align-items: center;
      padding: 8px 14px;
      color: var(--text-muted);
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      font-size: 13px;
      font-weight: 500;
    }
    .btn-cancel:hover {
      background: var(--bg-hover);
      color: var(--text-main);
      text-decoration: none;
    }

    .form-panel {
      padding: 24px;
      display: flex;
      flex-direction: column;
      gap: 24px;
    }

    .form-section {
      display: flex;
      flex-direction: column;
      gap: 14px;
      padding-bottom: 20px;
      border-bottom: 1px solid var(--border-subtle);
    }
    .form-section:last-of-type {
      border-bottom: none;
      padding-bottom: 0;
    }

    .section-title {
      font-size: 14px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      margin: 0 0 4px;
      border-bottom: none !important;
      padding-bottom: 0 !important;
    }

    .form-group {
      margin-bottom: 12px;
    }

    .req {
      color: var(--danger);
    }

    .form-actions-bar {
      display: flex;
      align-items: center;
      gap: 12px;
      padding-top: 16px;
      border-top: 1px solid var(--border);
    }

    .submit-btn {
      padding: 9px 20px;
      font-size: 14px;
    }
  `]
})
export class IssueFormComponent implements OnInit {
  @Input() id?: string;
  auth = inject(AuthService);
  private api = inject(ApiService);
  private router = inject(Router);

  editing = false;
  busy = false;
  error = '';
  issue: IssueView | null = null;
  original: any = {};
  m: any = {
    projectId: null, categoryId: null, reproducibility: 10, severity: 50, priority: 30, handlerId: null, viewState: 10,
    summary: '', description: '', stepsToReproduce: '', additionalInformation: '', platform: '', os: '', osBuild: '',
    version: '', build: '', status: 10, resolution: 10, fixedInVersion: '', targetVersion: ''
  };
  tagsText = '';
  cfFields: IssueFieldValue[] = [];
  cf: Record<number, string> = {};
  cfOriginal: Record<number, string> = {};
  categories: CategoryView[] = [];
  versions: VersionView[] = [];
  handlers: UserRef[] = [];
  allTags: TagView[] = [];

  ngOnInit() {
    this.api.tags().subscribe(t => this.allTags = t);
    if (this.id) {
      this.editing = true;
      this.api.issue(Number(this.id)).subscribe({
        next: i => {
          this.issue = i;
          this.m = {
            projectId: i.projectId, categoryId: i.categoryId, reproducibility: i.reproducibility, severity: i.severity,
            priority: i.priority, handlerId: i.handler?.id ?? null, viewState: i.viewState, summary: i.summary,
            description: i.description, stepsToReproduce: i.stepsToReproduce, additionalInformation: i.additionalInformation,
            platform: i.platform, os: i.os, osBuild: i.osBuild, version: i.version, build: i.build, status: i.status,
            resolution: i.resolution, fixedInVersion: i.fixedInVersion, targetVersion: i.targetVersion
          };
          this.tagsText = i.tags.join(', ');
          this.original = { ...this.m, tags: [...i.tags] };
          this.cfFields = i.customFields.filter(f => f.canEdit);
          this.cfFields.forEach(f => this.cf[f.fieldId] = f.value);
          this.cfOriginal = { ...this.cf };
          this.loadProject();
        },
        error: e => this.error = errMsg(e)
      });
    } else {
      this.m.projectId = this.auth.projectId();
      if (!this.m.projectId && this.auth.projects().length) {
        this.m.projectId = this.auth.projects()[0].id;
      }
      this.loadProject();
      if (!this.m.projectId) {
        this.api.projects().subscribe(ps => {
          if (!this.m.projectId && ps.length) {
            this.m.projectId = ps[0].id;
            this.loadProject();
          }
        });
      }
    }
  }

  projectChanged() {
    this.m.categoryId = null;
    this.m.handlerId = null;
    this.loadProject();
  }

  private loadProject() {
    const pid = this.m.projectId;
    this.categories = [];
    this.versions = [];
    this.handlers = [];
    if (!this.editing) { this.cfFields = []; this.cf = {}; }
    if (!pid) return;
    this.api.categories(pid).subscribe(c => {
      this.categories = c;
      if (!this.editing && this.m.categoryId === null && c.length) this.m.categoryId = c[0].id;
    });
    this.api.versions(pid).subscribe(v => this.versions = v);
    if (!this.editing) this.api.reportFields(pid).subscribe(fs => {
      this.cfFields = fs;
      fs.forEach(f => this.cf[f.fieldId] = f.value);
    });
    if (this.canAssign()) this.api.assignable(pid).subscribe(u => this.handlers = u);
  }

  canAssign(): boolean {
    const p = this.auth.projects().find(x => x.id === this.m.projectId);
    return !!p && p.myAccess >= ACCESS.DEVELOPER;
  }

  save() {
    this.error = '';
    if (!this.m.projectId) { this.error = 'Select a project'; return; }
    if (!this.m.summary?.trim() || !this.m.description?.trim()) {
      this.error = 'Summary and description are required';
      return;
    }
    const tags = this.tagsText.split(',').map(s => s.trim()).filter(Boolean);
    this.busy = true;
    if (!this.editing) {
      const body: IssueForm = { ...this.m, tags, customFields: this.cf };
      if (!this.canAssign() || body.handlerId === null) delete body.handlerId;
      this.api.createIssue(body).subscribe({
        next: i => this.router.navigate(['/issues', i.id]),
        error: e => { this.error = errMsg(e); this.busy = false; }
      });
      return;
    }
    const diff: any = {};
    for (const k of Object.keys(this.m)) if (this.m[k] !== this.original[k] && k !== 'projectId') diff[k] = this.m[k];
    if ('handlerId' in diff && diff.handlerId === null) { diff.clearHandler = true; delete diff.handlerId; }
    if (JSON.stringify(tags) !== JSON.stringify(this.original.tags)) diff.tags = tags;
    const cfDiff: Record<number, string> = {};
    for (const k of Object.keys(this.cf)) if (this.cf[+k] !== this.cfOriginal[+k]) cfDiff[+k] = this.cf[+k];
    if (Object.keys(cfDiff).length) diff.customFields = cfDiff;
    this.api.updateIssue(Number(this.id), diff).subscribe({
      next: i => this.router.navigate(['/issues', i.id]),
      error: e => { this.error = errMsg(e); this.busy = false; }
    });
  }
}
