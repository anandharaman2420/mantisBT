import { Component, EventEmitter, Input, OnInit, Output, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { FeatureService } from '../core/feature.service';
import { AgileKind, IssueSummary, IssueView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { EDITABLE_TYPES, ISSUE_TYPE, typeInfo } from './agile-ui';

/** Shared create/edit dialog for Epics, User Stories, Tasks and Subtasks. */
@Component({
  selector: 'app-agile-issue-form',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="modal-backdrop" (click)="cancel()">
    <div class="modal" (click)="$event.stopPropagation()" role="dialog" aria-modal="true">
      <div class="modal-header">
        <div>
          <h2>{{ editIssue ? 'Edit ' : 'New ' }}{{ typeInfo(model.issueType).label }}</h2>
          <p class="muted modal-sub">{{ editIssue ? 'Issue #' + editIssue.id : 'Add an item to the agile hierarchy.' }}</p>
        </div>
        <button type="button" class="icon-close" (click)="cancel()" aria-label="Close">
          <app-icon name="x" size="18" />
        </button>
      </div>

      <form (ngSubmit)="save()" novalidate class="modal-body">
        @if (error) {
          <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> <span>{{ error }}</span></div>
        }

        <div class="grid2">
          <div class="form-group">
            <label for="agile-summary">Summary <span class="req">*</span></label>
            <input id="agile-summary" name="summary" [(ngModel)]="model.summary" maxlength="128"
                   placeholder="Short, descriptive title" required>
          </div>
          <div class="form-group">
            <label for="agile-project">Project <span class="req">*</span></label>
            <select id="agile-project" name="projectId" [(ngModel)]="model.projectId"
                    (ngModelChange)="onProjectChange()" [disabled]="!!editIssue">
              <option [ngValue]="null">– Select Project –</option>
              @for (o of features.agileProjectOptions(); track o.project.id) {
                <option [ngValue]="o.project.id">{{ o.label }}</option>
              }
            </select>
          </div>
        </div>

        <div class="grid2">
          @if (editIssue) {
            <div class="form-group">
              <label for="agile-type">Issue type</label>
              <select id="agile-type" name="issueType" [(ngModel)]="model.issueType" (ngModelChange)="onTypeChange()">
                @for (t of editableTypes; track t) {
                  <option [ngValue]="t">{{ typeInfo(t).label }}</option>
                }
              </select>
            </div>
          }
          @if (model.issueType !== 40) {
            <div class="form-group">
              <label for="agile-parent">Parent issue</label>
              <select id="agile-parent" name="parentIssueId" [(ngModel)]="model.parentIssueId">
                <option [ngValue]="null">– None –</option>
                @for (p of parentOptions(); track p.id) {
                  <option [ngValue]="p.id">#{{ p.id }} · {{ p.summary }}</option>
                }
              </select>
            </div>
          }
          @if (model.issueType === 30 || model.issueType === 20 || model.issueType === 10) {
            <div class="form-group">
              <label for="agile-epic">Epic</label>
              <select id="agile-epic" name="epicId" [(ngModel)]="model.epicId">
                <option [ngValue]="null">– None (derived from parent) –</option>
                @for (e of epics; track e.id) {
                  <option [ngValue]="e.id">#{{ e.id }} · {{ e.summary }}</option>
                }
              </select>
            </div>
          }
        </div>

        <div class="form-group">
          <label for="agile-description">Description <span class="req">*</span></label>
          <textarea id="agile-description" name="description" [(ngModel)]="model.description" rows="4"
                    placeholder="What is this item about?" required></textarea>
        </div>

        <div class="form-group">
          <label for="agile-criteria">Acceptance criteria</label>
          <textarea id="agile-criteria" name="acceptanceCriteria" [(ngModel)]="model.acceptanceCriteria" rows="3"
                    placeholder="Given / When / Then, checklist, or definition of done…"></textarea>
        </div>

        <div class="grid3">
          <div class="form-group">
            <label for="agile-points">Story points</label>
            <input id="agile-points" name="storyPoints" type="number" min="0" max="1000"
                   [(ngModel)]="model.storyPoints" placeholder="e.g. 3">
          </div>
          <div class="form-group">
            <label for="agile-start">Start date</label>
            <input id="agile-start" name="startDate" type="date" [(ngModel)]="model.startDate">
          </div>
          <div class="form-group">
            <label for="agile-due">Due date</label>
            <input id="agile-due" name="dueDate" type="date" [(ngModel)]="model.dueDate">
          </div>
        </div>

        <div class="grid2">
          <div class="form-group">
            <label for="agile-priority">Priority</label>
            <select id="agile-priority" name="priority" [(ngModel)]="model.priority">
              @for (o of auth.options('priority'); track o.value) {
                <option [ngValue]="o.value">{{ o.label }}</option>
              }
            </select>
          </div>
          <div class="form-group">
            <label for="agile-severity">Severity</label>
            <select id="agile-severity" name="severity" [(ngModel)]="model.severity">
              @for (o of auth.options('severity'); track o.value) {
                <option [ngValue]="o.value">{{ o.label }}</option>
              }
            </select>
          </div>
        </div>

        <div class="modal-actions">
          <button type="submit" class="primary" [disabled]="saving">
            @if (saving) { <span class="spinner"></span> }
            <app-icon [name]="editIssue ? 'sliders' : 'plus-circle'" size="16" />
            <span>{{ saving ? 'Saving…' : (editIssue ? 'Save changes' : 'Create ' + typeInfo(model.issueType).label) }}</span>
          </button>
          <button type="button" (click)="cancel()" [disabled]="saving">Cancel</button>
        </div>
      </form>
    </div>
  </div>
  `,
  styles: [`
    .modal-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.45); z-index: 200;
      display: flex; align-items: flex-start; justify-content: center; padding: 40px 16px; overflow-y: auto; }
    .modal { width: 100%; max-width: 760px; background: var(--bg-surface); border: 1px solid var(--border);
      border-radius: var(--radius-lg); box-shadow: var(--shadow-lg); }
    .modal-header { display: flex; align-items: flex-start; justify-content: space-between; gap: 12px;
      padding: 18px 20px; border-bottom: 1px solid var(--border); }
    .modal-header h2 { margin: 0; font-size: 18px; }
    .modal-sub { margin: 2px 0 0; font-size: 12.5px; }
    .icon-close { padding: 4px 6px; background: transparent; box-shadow: none; border: 0; }
    .modal-body { padding: 18px 20px 20px; display: flex; flex-direction: column; gap: 12px; }
    .form-group { margin: 0; }
    .req { color: var(--danger); }
    .modal-actions { display: flex; gap: 10px; justify-content: flex-end; padding-top: 8px;
      border-top: 1px solid var(--border); margin-top: 4px; }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(255,255,255,.45); border-top-color: #fff;
      border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
    @media (max-width: 700px) {
      .grid2, .grid3 { grid-template-columns: 1fr; }
      .modal-backdrop { padding: 12px; }
    }
  `]
})
export class AgileIssueFormComponent implements OnInit {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  @Input() kind: AgileKind = 'epics';
  @Input() projectId: number | null = null;
  @Input() parentId: number | null = null;
  @Input() epicId: number | null = null;
  @Input() editIssue: IssueView | null = null;
  @Output() closed = new EventEmitter<void>();
  @Output() saved = new EventEmitter<IssueView>();

  readonly editableTypes = EDITABLE_TYPES;
  readonly typeInfo = typeInfo;

  epics: IssueSummary[] = [];
  stories: IssueSummary[] = [];
  tasks: IssueSummary[] = [];
  bugs: IssueSummary[] = [];
  saving = false;
  error = '';

  model = {
    projectId: null as number | null,
    issueType: ISSUE_TYPE.EPIC as number,
    summary: '',
    description: '',
    parentIssueId: null as number | null,
    epicId: null as number | null,
    storyPoints: null as number | null,
    acceptanceCriteria: '',
    priority: 30,
    severity: 50,
    startDate: '',
    dueDate: ''
  };

  ngOnInit() {
    const type = this.typeForKind(this.kind);
    this.model.issueType = type;
    this.model.projectId = this.projectId ?? this.auth.projectId();

    if (this.editIssue) {
      const i = this.editIssue;
      this.model = {
        projectId: i.projectId,
        issueType: i.issueType,
        summary: i.summary,
        description: i.description,
        parentIssueId: i.parentIssueId,
        epicId: i.epicId,
        storyPoints: i.storyPoints,
        acceptanceCriteria: i.acceptanceCriteria ?? '',
        priority: i.priority,
        severity: i.severity,
        startDate: i.startDate ?? '',
        dueDate: i.dueDate ?? ''
      };
    } else {
      this.model.issueType = type;
      this.model.parentIssueId = this.parentId;
      this.model.epicId = this.epicId;
    }
    this.loadOptions();
  }

  private typeForKind(kind: AgileKind): number {
    switch (kind) {
      case 'epics': return ISSUE_TYPE.EPIC;
      case 'stories': return ISSUE_TYPE.STORY;
      case 'tasks': return ISSUE_TYPE.TASK;
      default: return ISSUE_TYPE.SUBTASK;
    }
  }

  onProjectChange() {
    this.model.parentIssueId = null;
    this.model.epicId = null;
    this.loadOptions();
  }

  private loadOptions() {
    const pid = this.model.projectId;
    if (pid == null) return;
    forkJoin({
      epics: this.api.agileList('epics', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      stories: this.api.agileList('stories', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      tasks: this.api.agileList('tasks', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      bugs: this.api.issues({ projectId: pid, issueType: 10, hideClosed: false, size: 100 })
        .pipe(catchError(() => of({ items: [] as IssueSummary[], total: 0, page: 0, size: 100 })))
    }).subscribe(({ epics, stories, tasks, bugs }) => {
      this.epics = epics;
      this.stories = stories;
      this.tasks = tasks;
      this.bugs = bugs.items;
    });
  }

  parentOptions(): IssueSummary[] {
    const self = this.editIssue?.id;
    const notSelf = (i: IssueSummary) => i.id !== self;
    switch (this.model.issueType) {
      case ISSUE_TYPE.STORY: return this.epics.filter(notSelf);
      case ISSUE_TYPE.TASK: return [...this.stories, ...this.epics].filter(notSelf);
      case ISSUE_TYPE.BUG: return [...this.stories, ...this.tasks, ...this.epics].filter(notSelf);
      case ISSUE_TYPE.SUBTASK: return [...this.stories, ...this.tasks, ...this.bugs].filter(notSelf);
      default: return [];
    }
  }

  onTypeChange() {
    if (this.model.issueType === ISSUE_TYPE.EPIC) {
      this.model.parentIssueId = null;
      this.model.epicId = null;
    }
    if (!this.parentOptions().some(p => p.id === this.model.parentIssueId)) {
      this.model.parentIssueId = null;
    }
  }

  save() {
    this.error = '';
    if (this.model.projectId == null) { this.error = 'Please select a project.'; return; }
    if (!this.model.summary.trim()) { this.error = 'Summary is required.'; return; }
    if (!this.model.description.trim()) { this.error = 'Description is required.'; return; }
    if (this.model.startDate && this.model.dueDate && this.model.dueDate < this.model.startDate) {
      this.error = 'Due date cannot be before the start date.'; return;
    }

    this.saving = true;
    const body = {
      projectId: this.model.projectId,
      summary: this.model.summary.trim(),
      description: this.model.description,
      issueType: this.model.issueType,
      parentIssueId: this.model.parentIssueId,
      epicId: this.model.epicId,
      storyPoints: this.model.storyPoints,
      acceptanceCriteria: this.model.acceptanceCriteria || null,
      priority: this.model.priority,
      severity: this.model.severity,
      startDate: this.model.startDate || null,
      dueDate: this.model.dueDate || null
    };

    const request = this.editIssue
      ? this.api.updateIssue(this.editIssue.id, {
          ...body,
          // 0 clears a link and 0 points / empty text clear the agile values (null = "unchanged")
          parentIssueId: this.model.parentIssueId ?? 0,
          epicId: this.model.epicId ?? 0,
          storyPoints: this.model.storyPoints ?? 0,
          acceptanceCriteria: this.model.acceptanceCriteria ?? ''
        })
      : this.api.agileCreate(this.kindForType(this.model.issueType), body);

    request.subscribe({
      next: created => { this.saving = false; this.saved.emit(created); },
      error: e => {
        this.saving = false;
        this.error = e?.error?.message || 'Could not save this issue.';
      }
    });
  }

  private kindForType(type: number): AgileKind {
    switch (type) {
      case ISSUE_TYPE.EPIC: return 'epics';
      case ISSUE_TYPE.STORY: return 'stories';
      case ISSUE_TYPE.TASK: return 'tasks';
      default: return 'subtasks';
    }
  }

  cancel() { this.closed.emit(); }
}
