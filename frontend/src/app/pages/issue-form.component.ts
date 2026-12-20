import { Component, DestroyRef, Input, OnInit, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl, FormBuilder, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors,
  ValidatorFn, Validators
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subject, catchError, distinctUntilChanged, forkJoin, map, of, switchMap, tap } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { FeatureService } from '../core/feature.service';
import { ACCESS, CategoryView, IssueFieldValue, IssueSummary, IssueView, TagView, UserRef, VersionView } from '../core/models';
import { ISSUE_TYPE } from '../agile/agile-ui';
import { CfInputComponent } from '../shared/cf-input.component';
import { IconComponent } from '../shared/icon.component';
import {
  ATTACHMENT_LIMITS, SelectedAttachment, issueTypeOptionsFromMeta, buildCreatePayload, buildUpdateDiff,
  describeApiError, formatFileSize, isRetryable, parseTags, processIncomingFiles,
  parentTypesForIssueType, projectDependentReset, requiresParentIssue, submitDecision, validateOnlyWhenChanged
} from './issue-form.logic';

// ---------------------------------------------------------------- validators

const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
const INT_RE = /^-?\d+$/;

/** required after trimming, matching the backend's blank() check */
function trimmedRequired(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined) return { required: true };
  if (typeof v === 'string' && v.trim().length === 0) return { required: true };
  return null;
}

function wholeNumber(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return INT_RE.test(String(v)) ? null : { numeric: true };
}

function decimalNumber(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return Number.isFinite(Number(v)) ? null : { float: true };
}

function emailAddress(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return EMAIL_RE.test(String(v)) ? null : { email: true };
}

function isoDate(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return /^\d{4}-\d{2}-\d{2}$/.test(String(v)) ? null : { date: true };
}

function oneOf(options: string[]): ValidatorFn {
  return (c) => {
    const v = c.value;
    if (v === null || v === undefined || v === '') return null;
    return options.includes(String(v)) ? null : { option: true };
  };
}

function allOf(options: string[]): ValidatorFn {
  return (c) => {
    const v = String(c.value ?? '');
    if (!v) return null;
    const parts = v.split('|').filter(Boolean);
    return parts.every(p => options.includes(p)) ? null : { multiOption: true };
  };
}

function tagsLength(c: AbstractControl): ValidationErrors | null {
  const parts = String(c.value ?? '').split(',').map(s => s.trim()).filter(Boolean);
  return parts.some(p => p.length > 100) ? { tagTooLong: true } : null;
}

/** mirrors CustomFieldService.validate() for the rules the report DTO exposes */
function customFieldValidators(f: IssueFieldValue): ValidatorFn[] {
  const v: ValidatorFn[] = [];
  if (f.required) v.push(trimmedRequired);
  switch (f.type) {
    case 1: v.push(wholeNumber); break;                 // numeric
    case 2: v.push(decimalNumber); break;               // float
    case 4: v.push(emailAddress); break;                // e-mail
    case 8: v.push(isoDate); break;                     // date
    case 3: case 6: case 9: v.push(oneOf(f.options)); break;   // enum / list / radio
    case 5: case 7: v.push(allOf(f.options)); break;           // checkbox / multi-list
  }
  return v;
}

interface ProjectData {
  categories: CategoryView[];
  versions: VersionView[];
  handlers: UserRef[];
  parents: IssueSummary[];
}

/** Used for both "Report Issue" (/report) and "Edit Issue" (/issues/:id/edit). */
@Component({
  selector: 'app-issue-form',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink, CfInputComponent, IconComponent],
  template: `
  <div class="issue-form-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">{{ editing ? 'Edit Issue #' + id : (isAgileProject() ? 'Create Work Item' : 'Report New Issue') }}</h1>
        <p class="page-subtitle">{{ editing ? 'Update existing issue details and workflow state.' : (isAgileProject() ? 'Report a defect or add a work item to this Agile project.' : 'Create a new defect report for your team.') }}</p>
      </div>
      <div class="header-actions">
        <a [routerLink]="editing ? ['/issues', id] : ['/issues']" class="btn-cancel">Cancel</a>
      </div>
    </div>

    @if (!editing && isAgileProject()) {
      <div class="guide-banner" role="note">
        <app-icon name="info" size="18" />
        <div>
          <strong>Reporting a defect?</strong>
          Report Issue is used to report software defects and problems. This form creates a Bug in the shared issue backlog.
          To plan features, user stories and development tasks, use <a routerLink="/agile">Agile Dashboard</a>.
        </div>
      </div>
    }

    @if (apiError && !loadFailed) {
      <div class="err" role="alert">
        <app-icon name="alert-circle" size="16" />
        <span class="err-text">{{ apiError }}</span>
        @if (retryable) {
          <button type="button" class="small retry-btn" (click)="retry()" [disabled]="busy">Retry</button>
        }
      </div>
    }

    @if (success) {
      <div class="ok" role="status" aria-live="polite">
        <app-icon name="check-circle" size="16" />
        <span>{{ success }}</span>
      </div>
    }

    @if (loading) {
      <div class="panel loading-panel">
        <span class="spinner spinner-dark"></span>
        <span>Loading issue…</span>
      </div>
    } @else if (loadFailed) {
      <div class="panel load-failed" role="alert">
        <app-icon name="alert-circle" size="18" />
        <div>
          <div class="load-failed-title">This issue could not be loaded.</div>
          <div class="load-failed-hint">{{ apiError }}</div>
          <div class="load-failed-hint">Nothing has been changed.</div>
        </div>
        @if (retryable) {
          <button type="button" class="small retry-btn" (click)="retry()">Retry</button>
        }
      </div>
    } @else {
      <form class="panel form-panel" [formGroup]="form" (ngSubmit)="save()" novalidate>

        <!-- Section 1: Classification & Assignment -->
        <div class="form-section">
          <h2 class="section-title">Classification &amp; Target</h2>
          <div class="grid2">
            <div>
              <div class="form-group">
                <label for="projectId">Project <span class="req">*</span></label>
                <select id="projectId" formControlName="projectId" aria-required="true"
                        [class.invalid]="showError('projectId')"
                        [attr.aria-invalid]="showError('projectId')"
                        [attr.aria-describedby]="showError('projectId') ? 'projectId-err' : null">
                  <option [ngValue]="null">– Select Project –</option>
                  @for (o of auth.projectOptions(); track o.project.id) {
                    <option [ngValue]="o.project.id">{{ o.label }}</option>
                  }
                </select>
                @if (showError('projectId')) {
                  <div class="field-error" id="projectId-err" role="alert">{{ errorFor('projectId') }}</div>
                }
              </div>

              @if (!editing && isAgileProject()) {
                <div class="form-group">
                  <label for="issueType">Work item type <span class="req">*</span></label>
                  <select id="issueType" formControlName="issueType" aria-required="true">
                    @for (o of issueTypeOptions(); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                  <div class="field-hint">Choose Bug for a defect, or Epic, User Story, Task or Subtask for planned work.</div>
                </div>
              }

              @if (!editing && isAgileProject() && parentTypes().length) {
                <div class="form-group">
                  <label for="parentIssueId">Parent work item
                    @if (requiresParent()) { <span class="req">*</span> } @else { <span class="muted">(optional)</span> }
                  </label>
                  <select id="parentIssueId" formControlName="parentIssueId"
                          [required]="requiresParent()" [class.invalid]="showError('parentIssueId')"
                          [attr.aria-invalid]="showError('parentIssueId')">
                    @if (!requiresParent()) { <option [ngValue]="null">– None (standalone) –</option> }
                    @for (g of parentGroups; track g.label) {
                      <optgroup [label]="g.label">
                        @for (p of g.items; track p.id) {
                          <option [ngValue]="p.id">#{{ p.id }} · {{ p.summary }}</option>
                        }
                      </optgroup>
                    }
                  </select>
                  @if (showError('parentIssueId')) { <div class="field-error" role="alert">{{ errorFor('parentIssueId') }}</div> }
                  @if (requiresParent()) { <div class="field-hint">A Subtask must belong to a User Story, Task or Bug in this project.</div> }
                  @if (!parentGroups.length) { <div class="field-hint">No eligible parent work items are available in this project yet.</div> }
                </div>
              }

              @if (!isAgileProject()) {
                <div class="form-group">
                  <label for="categoryId">Category</label>
                  <select id="categoryId" formControlName="categoryId"
                          [class.invalid]="showError('categoryId')"
                          [attr.aria-invalid]="showError('categoryId')"
                          [attr.aria-describedby]="showError('categoryId') ? 'categoryId-err' : null">
                    <option [ngValue]="null">– None –</option>
                    @for (c of categories; track c.id) {
                      <option [ngValue]="c.id">{{ c.name }}</option>
                    }
                  </select>
                  @if (loadingProject) { <div class="loading-hint"><span class="spinner spinner-dark"></span> Loading project data…</div> }
                  @if (showError('categoryId')) {
                    <div class="field-error" id="categoryId-err" role="alert">{{ errorFor('categoryId') }}</div>
                  }
                </div>
              }

              <div class="row">
                @if (isBugIssueType()) {
                  <div class="grow form-group">
                    <label for="reproducibility">Reproducibility</label>
                    <select id="reproducibility" formControlName="reproducibility">
                      @for (o of auth.options('reproducibility'); track o.value) {
                        <option [ngValue]="o.value">{{ o.label }}</option>
                      }
                    </select>
                    </div>
                    <div class="grow form-group">
                      <label for="severity">Severity</label>
                      <select id="severity" formControlName="severity">
                        @for (o of auth.options('severity'); track o.value) {
                          <option [ngValue]="o.value">{{ o.label }}</option>
                        }
                      </select>
                    </div>
                }
                <div class="grow form-group">
                  <label for="priority">Priority</label>
                  <select id="priority" formControlName="priority">
                    @for (o of auth.options('priority'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
              </div>

              @if (canAssign()) {
                <div class="form-group">
                  <label for="handlerId">Assign to Developer</label>
                  <select id="handlerId" formControlName="handlerId"
                          [class.invalid]="showError('handlerId')"
                          [attr.aria-invalid]="showError('handlerId')"
                          [attr.aria-describedby]="showError('handlerId') ? 'handlerId-err' : null">
                    <option [ngValue]="null">[Unassigned]</option>
                    @for (u of handlers; track u.id) {
                      <option [ngValue]="u.id">{{ u.username }}</option>
                    }
                  </select>
                  @if (showError('handlerId')) {
                    <div class="field-error" id="handlerId-err" role="alert">{{ errorFor('handlerId') }}</div>
                  }
                </div>
              }
            </div>

            <div>
              @if (isBugIssueType()) {
              <div class="row">
                <div class="grow form-group">
                  <label for="platform">Platform</label>
                  <input id="platform" formControlName="platform" placeholder="e.g. PC, Mac, Server"
                         [class.invalid]="showError('platform')" [attr.aria-invalid]="showError('platform')">
                  @if (showError('platform')) { <div class="field-error" role="alert">{{ errorFor('platform') }}</div> }
                </div>
                <div class="grow form-group">
                  <label for="os">Operating System</label>
                  <input id="os" formControlName="os" placeholder="e.g. Linux, Windows"
                         [class.invalid]="showError('os')" [attr.aria-invalid]="showError('os')">
                  @if (showError('os')) { <div class="field-error" role="alert">{{ errorFor('os') }}</div> }
                </div>
                <div class="grow form-group">
                  <label for="osBuild">OS Build / Version</label>
                  <input id="osBuild" formControlName="osBuild" placeholder="e.g. 11, Ubuntu 22.04"
                         [class.invalid]="showError('osBuild')" [attr.aria-invalid]="showError('osBuild')">
                  @if (showError('osBuild')) { <div class="field-error" role="alert">{{ errorFor('osBuild') }}</div> }
                </div>
              </div>

              <div class="row">
                <div class="grow form-group">
                  <label for="version">Product Version</label>
                  <input id="version" formControlName="version" list="vers" placeholder="e.g. 1.0.0"
                         [class.invalid]="showError('version')" [attr.aria-invalid]="showError('version')">
                  @if (versionHintVisible()) { <div class="field-hint">{{ versionHint() }}</div> }
                </div>
                <div class="grow form-group">
                  <label for="build">Product Build</label>
                  <input id="build" formControlName="build" placeholder="e.g. 1042"
                         [class.invalid]="showError('build')" [attr.aria-invalid]="showError('build')">
                  @if (showError('build')) { <div class="field-error" role="alert">{{ errorFor('build') }}</div> }
                </div>
              </div>
              <datalist id="vers">
                @for (v of versions; track v.id) { <option [value]="v.version"></option> }
              </datalist>
              }

              <div class="form-group">
                <label for="tagsText">Tags (Comma-separated)</label>
                <input id="tagsText" formControlName="tagsText" list="taglist" placeholder="e.g. backend, urgent, ui"
                       [class.invalid]="showError('tagsText')" [attr.aria-invalid]="showError('tagsText')">
                <datalist id="taglist">
                  @for (t of allTags; track t.id) { <option [value]="t.name"></option> }
                </datalist>
                @if (showError('tagsText')) { <div class="field-error" role="alert">{{ errorFor('tagsText') }}</div> }
              </div>

              <div class="form-group">
                <label for="viewState">Ticket Visibility</label>
                <select id="viewState" formControlName="viewState">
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
          <h2 class="section-title">Issue Summary &amp; Description</h2>

          <div class="form-group">
            <label for="summary">Summary <span class="req">*</span> (Max 128 characters)</label>
            <input id="summary" formControlName="summary" maxlength="128" aria-required="true" placeholder="Short, descriptive overview of the problem"
                   [class.invalid]="showError('summary')"
                   [attr.aria-invalid]="showError('summary')"
                   [attr.aria-describedby]="showError('summary') ? 'summary-err' : null">
            @if (showError('summary')) {
              <div class="field-error" id="summary-err" role="alert">{{ errorFor('summary') }}</div>
            }
          </div>

          <div class="form-group">
            <label for="description">Description <span class="req">*</span></label>
            <textarea id="description" formControlName="description" rows="5" aria-required="true" placeholder="Detailed explanation of the issue..."
                      [class.invalid]="showError('description')"
                      [attr.aria-invalid]="showError('description')"
                      [attr.aria-describedby]="showError('description') ? 'description-err' : null"></textarea>
            @if (showError('description')) {
              <div class="field-error" id="description-err" role="alert">{{ errorFor('description') }}</div>
            }
          </div>

          @if (!editing && isAgileProject() && showScheduleFields()) {
            <div class="row">
              <div class="grow form-group">
                <label for="startDate">Start date</label>
                <input id="startDate" type="date" formControlName="startDate">
              </div>
              <div class="grow form-group">
                <label for="dueDate">Due date</label>
                <input id="dueDate" type="date" formControlName="dueDate">
              </div>
            </div>
          }

          @if (!editing && isAgileProject() && showStoryPoints()) {
            <div class="form-group">
              <label for="storyPoints">Story points</label>
              <input id="storyPoints" type="number" min="0" max="1000000" step="1" formControlName="storyPoints"
                     placeholder="Estimate effort">
            </div>
          }

          @if (!editing && isAgileProject() && isStoryIssueType()) {
            <div class="form-group">
              <label for="acceptanceCriteria">Acceptance criteria</label>
              <textarea id="acceptanceCriteria" formControlName="acceptanceCriteria" rows="3"
                        placeholder="Describe the conditions that make this story complete."></textarea>
            </div>
          }

          @if (isBugIssueType()) {
          <div class="form-group">
            <label for="stepsToReproduce">Steps to Reproduce</label>
            <textarea id="stepsToReproduce" formControlName="stepsToReproduce" rows="3"
                      placeholder="1. Go to...&#10;2. Click on...&#10;3. Observe error..."></textarea>
          </div>

          <div class="form-group">
            <label for="additionalInformation">Additional Information</label>
            <textarea id="additionalInformation" formControlName="additionalInformation" rows="2"
                      placeholder="Any logs, stacktraces, or extra context..."></textarea>
          </div>
          } @else if (isAgileProject()) {
            <div class="form-group">
              <label for="additionalInformation">Additional information</label>
              <textarea id="additionalInformation" formControlName="additionalInformation" rows="2"
                        placeholder="Add context, links or notes for this work item."></textarea>
            </div>
          }
        </div>

        <!-- Section 3: Custom Fields -->
        @if (loadingCustomFields) {
          <div class="form-section">
            <h2 class="section-title">Project Custom Fields</h2>
            <div class="loading-hint" role="status"><span class="spinner spinner-dark"></span> Loading custom fields for this issue type…</div>
          </div>
        } @else if (customFieldsLoadFailed) {
          <div class="form-section">
            <h2 class="section-title">Project Custom Fields</h2>
            <div class="err custom-fields-error" role="alert">
              <app-icon name="alert-circle" size="16" />
              <span class="err-text">{{ customFieldsError }}</span>
              <button type="button" class="small retry-btn" (click)="retryCustomFields()">Retry</button>
            </div>
          </div>
        } @else if (cfFields.length) {
          <div class="form-section">
            <h2 class="section-title">Project Custom Fields</h2>
            <div class="grid2">
              @for (f of cfFields; track f.fieldId) {
                <div class="form-group">
                  <app-cf-input [field]="f" [control]="cfControl(f)!" />
                  @if (showCfError(f)) {
                    <div class="field-error" role="alert">{{ cfErrorText(f) }}</div>
                  }
                </div>
              }
            </div>
          </div>
        }

        <!-- Section: Attachments (Create mode only) -->
        @if (!editing) {
          <div class="form-section attachments-section">
            <div class="section-header-row">
              <h2 class="section-title">Attachments</h2>
              <span class="attachment-limits-hint">
                Max {{ attachmentLimits.maxSizeBytes / 1024 / 1024 }} MB per file · Up to {{ attachmentLimits.maxCount }} files
              </span>
            </div>

            <!-- Drag & Drop Zone -->
            <div class="drop-zone"
                 [class.drag-over]="isDraggingOver"
                 [class.disabled]="busy"
                 tabindex="0"
                 role="button"
                 aria-label="Upload files area. Drag and drop files here, or press enter to browse"
                 (dragover)="onDragOver($event)"
                 (dragleave)="onDragLeave($event)"
                 (drop)="onFileDrop($event)"
                 (click)="fileInput.click()"
                 (keydown.enter)="fileInput.click()"
                 (keydown.space)="fileInput.click(); $event.preventDefault()">
              <input #fileInput type="file" multiple class="hidden-file-input"
                     [disabled]="busy"
                     (change)="onFileSelect($event)">
              <div class="drop-zone-content">
                <app-icon name="paperclip" size="24" extraClass="drop-icon" />
                <div class="drop-text">
                  <span class="drop-primary">Choose files</span> or drag &amp; drop them here
                </div>
                <div class="drop-subtext">Screenshots, documents, logs up to 5 MB each</div>
              </div>
            </div>

            <!-- Rejection warnings (if any) -->
            @if (attachmentWarnings.length) {
              <div class="attachment-warnings" role="alert">
                @for (w of attachmentWarnings; track $index) {
                  <div class="warning-item">
                    <app-icon name="alert-circle" size="14" />
                    <span><strong>{{ w.name }}</strong>: {{ w.reason }}</span>
                  </div>
                }
              </div>
            }

            <!-- Selected Files List -->
            @if (attachments.length) {
              <div class="selected-files-list">
                <div class="list-summary">
                  <span>Selected files ({{ attachments.length }} of {{ attachmentLimits.maxCount }})</span>
                  <span>Total size: {{ formattedTotalSize() }}</span>
                </div>

                @for (item of attachments; track item.id) {
                  <div class="selected-file-item" [class.item-error]="item.status === 'error'" [class.item-success]="item.status === 'success'">
                    <div class="file-item-left">
                      <app-icon name="paperclip" size="16" extraClass="file-icon" />
                      <div class="file-name-size">
                        <span class="file-name" [title]="item.name">{{ item.name }}</span>
                        <span class="file-details">
                          {{ formatSize(item.size) }}
                          @if (item.type) {
                            · <span class="file-type">{{ item.type }}</span>
                          }
                        </span>
                      </div>
                    </div>

                    <div class="file-item-right">
                      @if (item.status === 'pending') {
                        <span class="status-badge status-pending">Ready</span>
                      } @else if (item.status === 'uploading') {
                        <div class="uploading-state">
                          <span class="spinner spinner-dark"></span>
                          <span class="status-badge status-uploading">Uploading…</span>
                        </div>
                      } @else if (item.status === 'success') {
                        <span class="status-badge status-success">
                          <app-icon name="check-circle" size="14" /> Uploaded
                        </span>
                      } @else if (item.status === 'error') {
                        <span class="status-badge status-error" [title]="item.error || 'Upload failed'">
                          <app-icon name="alert-circle" size="14" /> {{ item.error || 'Failed' }}
                        </span>
                      }

                      @if (item.status === 'pending' || item.status === 'error') {
                        <button type="button" class="remove-file-btn"
                                [disabled]="busy && item.status !== 'error'"
                                (click)="removeAttachment(item.id); $event.stopPropagation()"
                                title="Remove file"
                                aria-label="Remove file">
                          <app-icon name="x" size="16" />
                        </button>
                      }
                    </div>
                  </div>
                }
              </div>
            }

            <!-- Partial success notification & actions -->
            @if (createdIssueId && hasFailedUploads()) {
              <div class="partial-success-card" role="alert">
                <div class="partial-success-header">
                  <app-icon name="alert-circle" size="18" />
                  <div>
                    <div class="partial-success-title">Issue #{{ createdIssueId }} created, but some attachments could not be uploaded.</div>
                    <div class="partial-success-desc">You can retry uploading the failed files now, or proceed to the issue page.</div>
                  </div>
                </div>
                <div class="partial-success-actions">
                  <button type="button" class="primary small" (click)="retryFailedAttachments()" [disabled]="busy">
                    @if (busy) {
                      <span class="spinner"></span>
                    }
                    <span>Retry Failed Attachments</span>
                  </button>
                  <a [routerLink]="['/issues', createdIssueId]" class="btn-cancel small">Go to Issue #{{ createdIssueId }}</a>
                </div>
              </div>
            }

          </div>
        }

        <!-- Section 4: Workflow (Editing mode only) -->
        @if (editing && issue?.canChangeStatus) {
          <div class="form-section">
            <h2 class="section-title">Workflow &amp; Resolution</h2>
            <div class="row">
              <div class="grow form-group">
                <label for="status">Status</label>
                <select id="status" formControlName="status">
                  @for (o of auth.options('status'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
              </div>
              <div class="grow form-group">
                <label for="resolution">Resolution</label>
                <select id="resolution" formControlName="resolution">
                  @for (o of auth.options('resolution'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
              </div>
              <div class="grow form-group">
                <label for="fixedInVersion">Fixed in Version</label>
                <input id="fixedInVersion" formControlName="fixedInVersion" list="vers">
              </div>
              <div class="grow form-group">
                <label for="targetVersion">Target Version</label>
                <input id="targetVersion" formControlName="targetVersion" list="vers">
              </div>
            </div>
          </div>
        }

        <!-- Form Actions -->
        @if (createdIssueId && hasFailedUploads()) {
          <div class="form-actions-bar">
            <button type="button" class="primary submit-btn" (click)="retryFailedAttachments()" [disabled]="busy">
              @if (busy) {
                <span class="spinner"></span>
              } @else {
                <app-icon name="paperclip" size="16" />
              }
              <span>{{ busy ? 'Uploading…' : 'Retry Failed Attachments' }}</span>
            </button>
            <a [routerLink]="['/issues', createdIssueId]" class="btn-cancel">Proceed to Issue #{{ createdIssueId }}</a>
          </div>
        } @else {
          <div class="form-actions-bar">
            <button type="submit" class="primary submit-btn" [disabled]="busy || loadingProject || loadingCustomFields || customFieldsLoadFailed">
              @if (busy) {
                <span class="spinner"></span>
              } @else {
                <app-icon [name]="editing ? 'sliders' : 'plus-circle'" size="16" />
              }
              <span>{{ busy ? (editing ? 'Updating…' : (createdIssueId ? 'Uploading Attachments…' : 'Submitting…')) : (editing ? 'Update Issue' : 'Submit Issue') }}</span>
            </button>
            <a [routerLink]="editing ? ['/issues', id] : ['/issues']" class="btn-cancel">Cancel</a>
          </div>
        }

      </form>
    }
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

    .guide-banner {
      display: flex;
      align-items: flex-start;
      gap: 10px;
      padding: 12px 14px;
      background: var(--primary-light);
      border: 1px solid var(--primary-border);
      border-radius: var(--radius-sm);
      color: var(--text-main);
      font-size: 13px;
      line-height: 1.5;
    }

    .guide-banner app-icon {
      color: var(--primary);
      flex-shrink: 0;
      margin-top: 1px;
    }

    .guide-banner a {
      font-weight: 600;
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

    .err-text { flex: 1; }

    .retry-btn { margin-left: auto; }

    input.invalid, select.invalid, textarea.invalid {
      border-color: var(--danger);
    }

    .field-error {
      color: var(--danger);
      font-size: 12px;
      margin-top: 5px;
    }

    .field-hint {
      color: var(--text-muted);
      font-size: 12px;
      margin-top: 5px;
    }

    .loading-hint {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      color: var(--text-muted);
      font-size: 12px;
      margin-top: 5px;
    }

    .loading-panel {
      display: flex;
      align-items: center;
      gap: 10px;
      color: var(--text-muted);
      font-size: 13.5px;
    }

    .load-failed {
      display: flex;
      align-items: flex-start;
      gap: 10px;
      color: var(--danger-text);
      background: var(--danger-bg);
      border: 1px solid var(--danger-border);
    }

    .load-failed-title {
      font-weight: 600;
      font-size: 14px;
    }

    .load-failed-hint {
      font-size: 13px;
      margin-top: 2px;
    }

    .spinner {
      width: 14px;
      height: 14px;
      border: 2px solid rgba(255, 255, 255, 0.45);
      border-top-color: #fff;
      border-radius: 50%;
      animation: spin 0.7s linear infinite;
      flex-shrink: 0;
    }

    .spinner-dark {
      border-color: rgba(100, 116, 139, 0.35);
      border-top-color: var(--text-muted);
    }

    @keyframes spin {
      to { transform: rotate(360deg); }
    }

    /* Attachments Section */
    .attachments-section {
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .section-header-row {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      flex-wrap: wrap;
      gap: 8px;
    }

    .attachment-limits-hint {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .drop-zone {
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: 24px 16px;
      border: 2px dashed var(--border);
      border-radius: var(--radius-md);
      background: var(--bg-surface-alt);
      cursor: pointer;
      transition: border-color 0.15s ease, background-color 0.15s ease;
      text-align: center;
      outline: none;
    }

    .drop-zone:hover:not(.disabled), .drop-zone:focus-visible:not(.disabled) {
      border-color: var(--primary);
      background: var(--bg-hover);
    }

    .drop-zone.drag-over {
      border-color: var(--primary);
      background: rgba(37, 99, 235, 0.06);
    }

    .drop-zone.disabled {
      opacity: 0.6;
      cursor: not-allowed;
    }

    .hidden-file-input {
      display: none;
    }

    .drop-zone-content {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 6px;
      pointer-events: none;
    }

    .drop-icon {
      color: var(--text-muted);
      margin-bottom: 2px;
    }

    .drop-text {
      font-size: 13.5px;
      color: var(--text-main);
    }

    .drop-primary {
      color: var(--primary);
      font-weight: 600;
      text-decoration: underline;
    }

    .drop-subtext {
      font-size: 12px;
      color: var(--text-muted);
    }

    .attachment-warnings {
      display: flex;
      flex-direction: column;
      gap: 6px;
      padding: 10px 14px;
      background: rgba(239, 68, 68, 0.08);
      border: 1px solid rgba(239, 68, 68, 0.25);
      border-radius: var(--radius-sm);
      font-size: 12.5px;
      color: #b91c1c;
    }

    .warning-item {
      display: flex;
      align-items: center;
      gap: 6px;
    }

    .selected-files-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin-top: 4px;
    }

    .list-summary {
      display: flex;
      justify-content: space-between;
      font-size: 12px;
      font-weight: 500;
      color: var(--text-muted);
      padding: 0 4px;
    }

    .selected-file-item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 10px 14px;
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      gap: 12px;
      transition: background-color 0.15s ease, border-color 0.15s ease;
    }

    .selected-file-item.item-error {
      border-color: rgba(239, 68, 68, 0.35);
      background: rgba(239, 68, 68, 0.03);
    }

    .selected-file-item.item-success {
      border-color: rgba(34, 197, 94, 0.35);
    }

    .file-item-left {
      display: flex;
      align-items: center;
      gap: 10px;
      min-width: 0;
      flex: 1;
    }

    .file-name-size {
      display: flex;
      flex-direction: column;
      min-width: 0;
      gap: 2px;
    }

    .file-name {
      font-size: 13px;
      font-weight: 500;
      color: var(--text-main);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .file-details {
      font-size: 11.5px;
      color: var(--text-subtle);
    }

    .file-type {
      text-transform: lowercase;
    }

    .file-item-right {
      display: flex;
      align-items: center;
      gap: 10px;
      flex-shrink: 0;
    }

    .status-badge {
      font-size: 11.5px;
      font-weight: 500;
      padding: 2px 8px;
      border-radius: var(--radius-full);
      display: inline-flex;
      align-items: center;
      gap: 4px;
    }

    .status-pending {
      background: var(--bg-surface-alt);
      color: var(--text-muted);
      border: 1px solid var(--border);
    }

    .status-uploading {
      background: rgba(37, 99, 235, 0.1);
      color: var(--primary);
    }

    .uploading-state {
      display: flex;
      align-items: center;
      gap: 6px;
    }

    .status-success {
      background: rgba(34, 197, 94, 0.12);
      color: #15803d;
    }

    .status-error {
      background: rgba(239, 68, 68, 0.12);
      color: #b91c1c;
      max-width: 220px;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .remove-file-btn {
      background: transparent;
      border: none;
      padding: 4px;
      color: var(--text-muted);
      cursor: pointer;
      border-radius: var(--radius-sm);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      line-height: 1;
    }

    .remove-file-btn:hover:not(:disabled) {
      background: var(--bg-hover);
      color: #b91c1c;
    }

    .remove-file-btn:disabled {
      opacity: 0.4;
      cursor: not-allowed;
    }

    .partial-success-card {
      margin-top: 8px;
      padding: 14px;
      background: rgba(245, 158, 11, 0.08);
      border: 1px solid rgba(245, 158, 11, 0.35);
      border-radius: var(--radius-sm);
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .partial-success-header {
      display: flex;
      align-items: flex-start;
      gap: 10px;
      color: #b45309;
    }

    .partial-success-title {
      font-weight: 600;
      font-size: 13.5px;
    }

    .partial-success-desc {
      font-size: 12.5px;
      margin-top: 2px;
      color: var(--text-main);
    }

    .partial-success-actions {
      display: flex;
      align-items: center;
      gap: 10px;
      padding-left: 28px;
    }
  `]
})
export class IssueFormComponent implements OnInit {
  @Input() id?: string;

  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);
  private router = inject(Router);
  private fb = inject(FormBuilder);
  private destroyRef = inject(DestroyRef);

  editing = false;
  loading = false;
  loadingProject = false;
  loadFailed = false;
  busy = false;
  submitted = false;
  apiError = '';
  retryable = false;
  success = '';
  issue: IssueView | null = null;

  // Attachments state
  attachments: SelectedAttachment[] = [];
  attachmentWarnings: { name: string; reason: string }[] = [];
  isDraggingOver = false;
  createdIssueId: number | null = null;
  readonly attachmentLimits = ATTACHMENT_LIMITS;

  categories: CategoryView[] = [];
  parents: IssueSummary[] = [];
  handlers: UserRef[] = [];
  versions: VersionView[] = [];
  cfFields: IssueFieldValue[] = [];
  loadingCustomFields = false;
  customFieldsError = '';
  customFieldsLoadFailed = false;
  private customFieldsRequestSeq = 0;
  allTags: TagView[] = [];

  private original: Record<string, any> = {};
  private originalTags: string[] = [];
  private originalCf: Record<number, string> = {};
  private successTimer?: ReturnType<typeof setTimeout>;

  private readonly projectLoad$ = new Subject<number | null>();

  private readonly categoryValidator: ValidatorFn = (c) => {
    const v = c.value;
    if (v === null || v === undefined) return null;
    if (this.categories.some(x => x.id === v)) return null;
    // keep a legacy value on edit even if it is no longer offered (e.g. inherited/deleted category)
    if (this.editing && v === this.original['categoryId']) return null;
    return { invalidCategory: true };
  };

  private readonly handlerValidator: ValidatorFn = (c) => {
    const v = c.value;
    if (v === null || v === undefined) return null;
    if (this.handlers.some(x => x.id === v)) return null;
    // keep the existing assignee on edit even if they are no longer assignable
    if (this.editing && v === this.original['handlerId']) return null;
    return { invalidHandler: true };
  };

  readonly form: FormGroup = this.fb.group({
    projectId: this.fb.control<number | null>(null, Validators.required),
    issueType: this.fb.control<number>(ISSUE_TYPE.BUG, Validators.required),
    parentIssueId: this.fb.control<number | null>(null),
    categoryId: this.fb.control<number | null>(null, this.categoryValidator),
    reproducibility: this.fb.control<number>(10, Validators.required),
    severity: this.fb.control<number>(50, Validators.required),
    priority: this.fb.control<number>(30, Validators.required),
    handlerId: this.fb.control<number | null>(null, this.handlerValidator),
    platform: this.fb.control('', Validators.maxLength(32)),
    os: this.fb.control('', Validators.maxLength(32)),
    osBuild: this.fb.control('', Validators.maxLength(32)),
    version: this.fb.control('', Validators.maxLength(64)),
    build: this.fb.control('', Validators.maxLength(32)),
    tagsText: this.fb.control('', tagsLength),
    viewState: this.fb.control<number>(10, Validators.required),
    summary: this.fb.control('', [trimmedRequired, Validators.maxLength(128)]),
    description: this.fb.control('', trimmedRequired),
    stepsToReproduce: this.fb.control(''),
    additionalInformation: this.fb.control(''),
    storyPoints: this.fb.control<number | null>(null, [Validators.min(0), Validators.max(1000000)]),
    acceptanceCriteria: this.fb.control(''),
    startDate: this.fb.control(''),
    dueDate: this.fb.control(''),
    status: this.fb.control<number>(10),
    resolution: this.fb.control<number>(10),
    fixedInVersion: this.fb.control('', Validators.maxLength(64)),
    targetVersion: this.fb.control('', Validators.maxLength(64)),
    customFields: this.fb.group({})
  });

  // ------------------------------------------------------------------ lifecycle

  ngOnInit() {
    this.editing = !!this.id;

    this.projectLoad$.pipe(
      tap(pid => {
        this.loadingProject = true;
        this.categories = [];
        this.versions = [];
        this.handlers = [];
        this.parents = [];
        this.ctl('categoryId').disable({ emitEvent: false });
        this.ctl('handlerId').disable({ emitEvent: false });
        this.customFieldsRequestSeq++;
        this.loadingCustomFields = false;
        this.customFieldsError = '';
        this.customFieldsLoadFailed = false;
        if (!this.editing) {
          this.rebuildCustomFields([]);
          if (pid != null) this.loadCustomFields(pid, this.currentIssueType());
        }
      }),
      switchMap(pid => this.fetchProjectData(pid)),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe({
      next: data => this.applyProjectData(data),
      error: () => {
        this.loadingProject = false;
        this.ctl('categoryId').enable({ emitEvent: false });
        this.ctl('handlerId').enable({ emitEvent: false });
        this.apiError = 'Could not load project data. Please try again.';
        this.retryable = true;
      }
    });

    this.api.tags().pipe(
      catchError(() => of([] as TagView[])),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe(t => this.allTags = t);

    this.destroyRef.onDestroy(() => {
      if (this.successTimer) clearTimeout(this.successTimer);
    });

    if (this.editing) {
      this.loadIssue();
      return;
    }

    this.ctl('projectId').valueChanges.pipe(
      distinctUntilChanged(),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe(pid => this.onProjectChanged(pid));

    this.ctl('issueType').valueChanges.pipe(
      distinctUntilChanged(),
      takeUntilDestroyed(this.destroyRef)
    ).subscribe(() => {
      this.ctl('parentIssueId').setValue(null, { emitEvent: false });
      this.form.patchValue({
        storyPoints: null, acceptanceCriteria: '', startDate: '', dueDate: ''
      }, { emitEvent: false });
      this.updateParentValidator();
      this.reloadCustomFieldsForType();
    });

    const initialPid = this.auth.projectId() ?? this.auth.projects()[0]?.id ?? null;
    this.ctl('projectId').setValue(initialPid, { emitEvent: false });
    if (initialPid == null) {
      this.api.projects().pipe(
        catchError(() => of([])),
        takeUntilDestroyed(this.destroyRef)
      ).subscribe(ps => {
        if (this.ctl('projectId').value == null && ps.length) {
          this.ctl('projectId').setValue(ps[0].id, { emitEvent: false });
          this.projectLoad$.next(ps[0].id);
        }
      });
    } else {
      this.projectLoad$.next(initialPid);
    }
  }

  // ------------------------------------------------------------------ data loading

  get parentGroups(): { label: string; items: IssueSummary[] }[] {
    const groups = [
      { type: ISSUE_TYPE.EPIC, label: 'Epics' },
      { type: ISSUE_TYPE.STORY, label: 'User Stories' },
      { type: ISSUE_TYPE.TASK, label: 'Tasks' },
      { type: ISSUE_TYPE.BUG, label: 'Bugs' }
    ];
    const allowed = new Set(this.parentTypes());
    return groups.filter(g => allowed.has(g.type)).map(g => ({
      label: g.label, items: this.parents.filter(p => p.issueType === g.type)
    })).filter(g => g.items.length > 0);
  }

  issueTypeOptions() {
    return issueTypeOptionsFromMeta(this.isAgileProject(), this.auth.meta());
  }

  isAgileProject(): boolean {
    return this.features.isAgileProject(this.ctl('projectId').value ?? null);
  }

  currentIssueType(): number {
    return this.editing ? this.issue?.issueType ?? ISSUE_TYPE.BUG : Number(this.ctl('issueType').value ?? ISSUE_TYPE.BUG);
  }

  isBugIssueType(): boolean {
    return this.currentIssueType() === ISSUE_TYPE.BUG;
  }

  isStoryIssueType(): boolean {
    return this.currentIssueType() === ISSUE_TYPE.STORY;
  }

  showStoryPoints(): boolean {
    const type = this.currentIssueType();
    return type === ISSUE_TYPE.STORY || type === ISSUE_TYPE.TASK;
  }

  showScheduleFields(): boolean {
    const type = this.currentIssueType();
    return type === ISSUE_TYPE.EPIC || type === ISSUE_TYPE.STORY || type === ISSUE_TYPE.TASK;
  }

  parentTypes(): number[] {
    return parentTypesForIssueType(this.currentIssueType());
  }

  requiresParent(): boolean {
    return requiresParentIssue(this.currentIssueType());
  }

  private updateParentValidator(): void {
    const parent = this.ctl('parentIssueId');
    if (!this.editing && this.isAgileProject() && this.requiresParent()) parent.setValidators(Validators.required);
    else parent.clearValidators();
    parent.updateValueAndValidity({ emitEvent: false });
  }

  private fetchProjectData(pid: number | null): Observable<ProjectData> {
    if (pid == null) return of({ categories: [], versions: [], handlers: [], parents: [] });
    return forkJoin({
      categories: this.features.isAgileProject(pid)
        ? of([] as CategoryView[])
        : this.api.categories(pid).pipe(catchError(() => of([] as CategoryView[]))),
      versions: this.api.versions(pid).pipe(catchError(() => of([] as VersionView[]))),
      handlers: this.canAssignFor(pid)
        ? this.api.assignable(pid).pipe(catchError(() => of([] as UserRef[])))
        : of([] as UserRef[]),
      parents: this.loadParentOptions(pid)
    });
  }

  /** Parent choices for a new Agile work item, limited to types accepted by the hierarchy. */
  private loadParentOptions(pid: number): Observable<IssueSummary[]> {
    if (this.editing || !this.features.isAgileProject(pid)) return of([] as IssueSummary[]);
    return forkJoin({
      epics: this.api.agileList('epics', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      stories: this.api.agileList('stories', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      tasks: this.api.agileList('tasks', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      bugs: this.api.issues({ projectId: pid, issueType: ISSUE_TYPE.BUG, page: 0, size: 100 })
        .pipe(map(page => page.items), catchError(() => of([] as IssueSummary[])))
    }).pipe(map(g => [...g.epics, ...g.stories, ...g.tasks, ...g.bugs]));
  }

  private applyProjectData(data: ProjectData) {
    this.categories = data.categories;
    this.versions = data.versions;
    this.handlers = data.handlers;
    this.parents = data.parents;

    if (!this.editing) {
      const cat = this.ctl('categoryId');
      if (!this.isAgileProject() && cat.value == null && data.categories.length)
        cat.setValue(data.categories[0].id, { emitEvent: false });
      if (!this.isAgileProject()) this.ctl('issueType').setValue(ISSUE_TYPE.BUG, { emitEvent: false });
      this.updateParentValidator();
    }

    this.ctl('categoryId').enable({ emitEvent: false });
    const pid = this.ctl('projectId').value;
    if (this.canAssignFor(pid)) this.ctl('handlerId').enable({ emitEvent: false });
    else this.ctl('handlerId').disable({ emitEvent: false });
    this.ctl('categoryId').updateValueAndValidity({ emitEvent: false });
    this.ctl('handlerId').updateValueAndValidity({ emitEvent: false });
    this.loadingProject = false;
  }

  private loadIssue() {
    this.loading = true;
    this.loadFailed = false;
    this.api.issue(Number(this.id)).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: i => {
        this.issue = i;
        this.patchFromIssue(i);
        this.loading = false;
        this.projectLoad$.next(i.projectId);
      },
      error: e => {
        this.apiError = describeApiError(e);
        this.retryable = isRetryable(e);
        this.loading = false;
        this.loadFailed = true;
      }
    });
  }

  private patchFromIssue(i: IssueView) {
    const editable = i.customFields.filter(f => f.canEdit);
    this.rebuildCustomFields(editable);

    this.form.patchValue({
      projectId: i.projectId,
      categoryId: i.categoryId,
      reproducibility: i.reproducibility,
      severity: i.severity,
      priority: i.priority,
      handlerId: i.handler?.id ?? null,
      viewState: i.viewState,
      summary: i.summary,
      description: i.description,
      stepsToReproduce: i.stepsToReproduce,
      additionalInformation: i.additionalInformation,
      platform: i.platform,
      os: i.os,
      osBuild: i.osBuild,
      version: i.version,
      build: i.build,
      status: i.status,
      resolution: i.resolution,
      fixedInVersion: i.fixedInVersion,
      targetVersion: i.targetVersion,
      tagsText: i.tags.join(', ')
    }, { emitEvent: false });

    this.ctl('projectId').disable({ emitEvent: false });
    this.original = this.form.getRawValue();
    this.originalTags = [...i.tags];
    this.originalCf = this.snapshotCf();
  }

  private onProjectChanged(pid: number | null) {
    const cat = this.ctl('categoryId');
    const handler = this.ctl('handlerId');
    const version = this.ctl('version');
    this.form.patchValue(projectDependentReset(), { emitEvent: false });
    cat.markAsUntouched();
    handler.markAsUntouched();
    version.markAsUntouched();
    this.projectLoad$.next(pid);
    this.updateParentValidator();
  }

  private rebuildCustomFields(fields: IssueFieldValue[]) {
    const group = this.form.get('customFields') as FormGroup;
    for (const key of Object.keys(group.controls)) group.removeControl(key);
    for (const f of fields) {
      let validators = customFieldValidators(f);
      if (this.editing) validators = validateOnlyWhenChanged(String(f.value ?? ''), validators);
      group.addControl(String(f.fieldId), new FormControl(f.value ?? '', {
        nonNullable: true,
        validators
      }));
    }
    this.cfFields = fields;
  }

  /** On the create form the visible custom fields depend on both the project and the selected issue type. */
  private reloadCustomFieldsForType() {
    if (this.editing) return;
    const pid = this.ctl('projectId').value;
    if (pid == null) return;
    this.loadCustomFields(pid, this.currentIssueType());
  }

  /** Retry the failed custom-field request for the currently selected project and issue type. */
  retryCustomFields() {
    if (this.editing) return;
    const pid = this.ctl('projectId').value;
    if (pid == null) return;
    this.loadCustomFields(pid, this.currentIssueType());
  }

  private loadCustomFields(pid: number, type: number) {
    const requestId = ++this.customFieldsRequestSeq;
    const previous = this.snapshotCf();
    this.loadingCustomFields = true;
    this.customFieldsError = '';
    this.customFieldsLoadFailed = false;
    this.api.reportFields(pid, type).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: fields => {
        if (requestId !== this.customFieldsRequestSeq) return;
        if (this.ctl('projectId').value !== pid || this.currentIssueType() !== type) {
          this.loadingCustomFields = false;
          return;
        }
        const keepValues = fields.map(f => ({
          ...f,
          value: String(previous[f.fieldId] ?? '').trim() ? previous[f.fieldId] : (f.value ?? '')
        }));
        this.rebuildCustomFields(keepValues);
        this.loadingCustomFields = false;
        this.customFieldsError = '';
        this.customFieldsLoadFailed = false;
      },
      error: e => {
        if (requestId !== this.customFieldsRequestSeq) return;
        if (this.ctl('projectId').value !== pid || this.currentIssueType() !== type) {
          this.loadingCustomFields = false;
          return;
        }
        this.loadingCustomFields = false;
        this.customFieldsLoadFailed = true;
        this.customFieldsError = describeApiError(e) || 'Could not load custom fields for this issue type. Please try again.';
      }
    });
  }

  // ------------------------------------------------------------------ access helpers

  canAssignFor(pid: number | null): boolean {
    if (pid == null) return false;
    const p = this.auth.projects().find(x => x.id === pid);
    return !!p && p.myAccess >= ACCESS.DEVELOPER;
  }

  canAssign(): boolean {
    return this.canAssignFor(this.ctl('projectId').value ?? null);
  }

  cfControl(f: IssueFieldValue): FormControl<string> | null {
    const group = this.form.get('customFields') as FormGroup | null;
    return group ? group.get(String(f.fieldId)) as FormControl<string> : null;
  }

  // ------------------------------------------------------------------ validation display

  showError(name: string): boolean {
    const c = this.form.get(name);
    return !!c && c.invalid && (c.touched || this.submitted);
  }

  errorFor(name: string): string {
    const c = this.form.get(name);
    if (!c) return '';
    if (c.hasError('required')) {
      if (name === 'projectId') return 'Please select a project.';
      if (name === 'parentIssueId') return 'Select a parent work item for this Subtask.';
      if (name === 'summary') return 'Summary is required.';
      if (name === 'description') return 'Description is required.';
      return 'This field is required.';
    }
    if (c.hasError('maxlength')) return `Use at most ${c.getError('maxlength').requiredLength} characters.`;
    if (c.hasError('invalidCategory')) return 'Choose a category that belongs to the selected project.';
    if (c.hasError('invalidHandler')) return 'Choose a developer who can handle issues in this project.';
    if (c.hasError('tagTooLong')) return 'Each tag must be 100 characters or fewer.';
    return 'Invalid value.';
  }

  showCfError(f: IssueFieldValue): boolean {
    const c = this.cfControl(f);
    return !!c && c.invalid && (c.touched || this.submitted);
  }

  cfErrorText(f: IssueFieldValue): string {
    const c = this.cfControl(f);
    if (!c) return '';
    if (c.hasError('required')) return 'This field is required.';
    if (c.hasError('email')) return 'Enter a valid e-mail address.';
    if (c.hasError('numeric')) return 'Enter a whole number.';
    if (c.hasError('float')) return 'Enter a number.';
    if (c.hasError('date')) return 'Enter a valid date.';
    if (c.hasError('option')) return 'Choose one of the available options.';
    if (c.hasError('multiOption')) return 'One or more selected options are invalid.';
    return 'Invalid value.';
  }

  /** Soft, non-blocking check: the backend stores versions as free text. */
  versionHint(): string {
    const v = String(this.ctl('version').value ?? '').trim();
    if (!v || !this.versions.length) return '';
    return this.versions.some(x => x.version === v)
      ? '' : 'This version is not in the project version list; it will be saved as entered.';
  }

  versionHintVisible(): boolean {
    return !!this.versionHint() && (this.ctl('version').touched || this.submitted);
  }

  // ------------------------------------------------------------------ attachment actions

  onDragOver(e: DragEvent) {
    if (this.busy) return;
    e.preventDefault();
    e.stopPropagation();
    this.isDraggingOver = true;
  }

  onDragLeave(e: DragEvent) {
    e.preventDefault();
    e.stopPropagation();
    this.isDraggingOver = false;
  }

  onFileDrop(e: DragEvent) {
    if (this.busy) return;
    e.preventDefault();
    e.stopPropagation();
    this.isDraggingOver = false;
    if (e.dataTransfer && e.dataTransfer.files) {
      this.handleIncomingFiles(e.dataTransfer.files);
    }
  }

  onFileSelect(e: Event) {
    if (this.busy) return;
    const target = e.target as HTMLInputElement;
    if (target.files) {
      this.handleIncomingFiles(target.files);
    }
    target.value = ''; // Reset input so same file can be re-selected if removed
  }

  private handleIncomingFiles(fileList: FileList | File[]) {
    this.attachmentWarnings = [];
    const { added, rejected } = processIncomingFiles(fileList, this.attachments, this.attachmentLimits);
    if (rejected.length) {
      this.attachmentWarnings = rejected;
    }
    if (added.length) {
      this.attachments = [...this.attachments, ...added];
    }
  }

  removeAttachment(id: string) {
    if (this.busy && !this.createdIssueId) return;
    this.attachments = this.attachments.filter(a => a.id !== id);
    if (!this.attachments.length) {
      this.attachmentWarnings = [];
    }
  }

  formatSize(bytes: number): string {
    return formatFileSize(bytes);
  }

  formattedTotalSize(): string {
    const total = this.attachments.reduce((sum, f) => sum + f.size, 0);
    return formatFileSize(total);
  }

  hasFailedUploads(): boolean {
    return this.attachments.some(a => a.status === 'error');
  }

  // ------------------------------------------------------------------ save

  save() {
    // If the issue was already created and some attachments failed, "Submit" acts as retry failed attachments
    if (this.createdIssueId) {
      this.retryFailedAttachments();
      return;
    }

    // Guard first: a double click must not clear the in-flight state or fire a second request.
    const decision = submitDecision({
      busy: this.busy,
      invalid: this.form.invalid,
      loadFailed: this.loadFailed,
      customFieldsLoading: this.loadingCustomFields,
      customFieldsFailed: this.customFieldsLoadFailed
    });
    if (decision === 'ignore') return;
    this.apiError = '';
    this.success = '';
    this.submitted = true;
    if (decision === 'blocked') {
      this.form.markAllAsTouched();
      return;
    }
    this.busy = true;
    if (this.editing) this.saveEdit(); else this.saveCreate();
  }

  /** Retry the failed load in edit mode, a failed custom-field request, or resubmit after a retryable save failure. */
  retry() {
    if (this.editing && !this.issue) {
      this.apiError = '';
      this.loadIssue();
      return;
    }
    if (this.customFieldsLoadFailed) {
      this.retryCustomFields();
      return;
    }
    this.save();
  }

  private saveCreate() {
    const body = buildCreatePayload(this.form.getRawValue(), this.canAssign(), this.customFieldValues());
    this.api.createIssue(body).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: i => this.onIssueCreated(i),
      error: e => this.onError(e)
    });
  }

  private onIssueCreated(i: IssueView) {
    this.createdIssueId = i.id;
    if (this.attachments.length === 0) {
      this.onSuccess(i);
      return;
    }
    this.uploadAttachmentsForIssue(i.id);
  }

  private uploadAttachmentsForIssue(issueId: number) {
    const pendingFiles = this.attachments.filter(a => a.status === 'pending' || a.status === 'error');
    if (pendingFiles.length === 0) {
      this.onSuccess({ id: issueId } as IssueView);
      return;
    }

    this.busy = true;
    this.apiError = '';

    // Mark as uploading
    pendingFiles.forEach(f => {
      f.status = 'uploading';
      f.error = undefined;
    });

    const uploadObservables = pendingFiles.map(att =>
      this.api.upload(issueId, att.file).pipe(
        tap(() => {
          att.status = 'success';
          att.progress = 100;
        }),
        catchError(err => {
          att.status = 'error';
          att.error = describeApiError(err);
          return of(null);
        })
      )
    );

    forkJoin(uploadObservables).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.busy = false;
        const failed = this.attachments.filter(a => a.status === 'error');
        if (failed.length === 0) {
          this.onSuccess({ id: issueId } as IssueView);
        } else {
          this.apiError = `Issue #${issueId} was created, but ${failed.length} attachment(s) failed to upload.`;
        }
      },
      error: () => {
        this.busy = false;
        this.apiError = `Issue #${issueId} was created, but an unexpected error occurred during file upload.`;
      }
    });
  }

  retryFailedAttachments() {
    if (!this.createdIssueId || this.busy) return;
    this.uploadAttachmentsForIssue(this.createdIssueId);
  }

  private saveEdit() {
    const v = this.form.getRawValue();
    const diff = buildUpdateDiff(v, this.original, parseTags(v.tagsText), this.originalTags,
      this.customFieldValues(), this.originalCf);
    if (!Object.keys(diff).length) {
      this.busy = false;
      this.success = 'No changes to save.';
      return;
    }
    this.api.updateIssue(Number(this.id), diff).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: i => this.onSuccess(i),
      error: e => this.onError(e)
    });
  }

  private onSuccess(i: IssueView) {
    this.success = this.editing ? 'Issue updated successfully.' : `Issue #${i.id} created successfully.`;
    this.retryable = false;
    if (this.successTimer) clearTimeout(this.successTimer);
    this.successTimer = setTimeout(() => this.router.navigate(['/issues', i.id]), 700);
  }

  private onError(e: any) {
    this.busy = false;
    this.apiError = describeApiError(e);
    this.retryable = isRetryable(e);
  }

  // ------------------------------------------------------------------ helpers

  private ctl(name: string): AbstractControl {
    return this.form.get(name)!;
  }

  private customFieldValues(): Record<number, string> {
    const out: Record<number, string> = {};
    for (const f of this.cfFields) out[f.fieldId] = String(this.cfControl(f)?.value ?? '');
    return out;
  }

  private snapshotCf(): Record<number, string> {
    return this.customFieldValues();
  }
}
