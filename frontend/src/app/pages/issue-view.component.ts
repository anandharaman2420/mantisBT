import { Component, HostListener, Input, OnChanges, OnDestroy, OnInit, SimpleChanges, inject } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { errMsg } from '../core/auth.interceptor';
import { fmtMinutes, parseTime } from '../core/time';
import { AttachmentView, BugAgingConfig, HistoryView, IssueAgingView, IssueAuditView, IssueView, NoteView, RelationshipView, UserRef } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { agingLevelClass } from './project-features.logic';
import { agingReferenceLabel, agingThresholdSummary } from './issue-view.logic';

@Component({
  selector: 'app-issue-view',
  standalone: true,
  imports: [FormsModule, RouterLink, DatePipe, DecimalPipe, IconComponent],
  template: `
  @if (error) {
    <div class="err">
      <app-icon name="alert-circle" size="16" />
      <span>{{ error }}</span>
    </div>
  }

  @if (i) {
    <div class="issue-view-page">
      
      <!-- Issue Top Navigation & Action Header -->
      <div class="issue-header-card panel">
        <div class="header-main-info">
          <div class="issue-badges-row">
            <span class="issue-id-tag">#{{ i.id.toString().padStart(6,'0') }}</span>
            <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
            @if (i.viewState === 50) {
              <span class="private-tag" title="Private ticket">🔒 Private</span>
            }
            <span class="project-pill">{{ i.projectName }}</span>
          </div>
          <h1 class="issue-title">{{ i.summary }}</h1>
          <div class="issue-meta-subline">
            <span>Reported by <strong>{{ i.reporter.username }}</strong> on {{ i.dateSubmitted | date:'MMM d, y, HH:mm' }}</span>
            <span>·</span>
            <span>Updated {{ i.lastUpdated | date:'MMM d, y, HH:mm' }}</span>
          </div>
        </div>

        <div class="header-action-buttons">
          @if (i.canUpdate) {
            <a [routerLink]="['/issues', i.id, 'edit']" class="btn-action edit-btn">
              <app-icon name="sliders" size="15" />
              <span>Edit</span>
            </a>
          }
          <button (click)="toggleMonitor()" class="btn-action" [class.monitoring]="i.monitoring">
            <app-icon name="bell" size="15" />
            <span>{{ i.monitoring ? 'Unmonitor' : 'Monitor' }}</span>
          </button>
          @if (i.canChangeStatus) {
            <button (click)="toggleTransfer()" class="btn-action">
              <app-icon name="git-pull-request" size="15" />
              <span>Move / Copy</span>
            </button>
          }
          @if (i.canDelete) {
            <button class="danger btn-action" (click)="remove()">
              <span>Delete</span>
            </button>
          }
        </div>
      </div>

      <!-- Move / Copy Inline Panel -->
      @if (showTransfer) {
        <div class="panel transfer-panel">
          <h2>Move or Copy Issue</h2>
          <div class="row align-end">
            <div>
              <label>Target project</label>
              <select [(ngModel)]="targetProject">
                <option [ngValue]="null">– Select Target Project –</option>
                @for (p of transferProjects(); track p.id) {
                  <option [ngValue]="p.id">{{ p.name }}{{ p.id === i.projectId ? ' (Current)' : '' }}</option>
                }
              </select>
            </div>
            <div>
              <label>&nbsp;</label>
              <button (click)="doMove()" [disabled]="!targetProject || targetProject === i.projectId">Move</button>
            </div>
            <div>
              <label>&nbsp;</label>
              <button class="primary" (click)="doCopy()" [disabled]="!targetProject">Copy</button>
            </div>
            <label class="check-opt"><input type="checkbox" [(ngModel)]="copyNotes"> Copy notes</label>
            <label class="check-opt"><input type="checkbox" [(ngModel)]="copyFiles"> Copy attachments</label>
            <label class="check-opt"><input type="checkbox" [(ngModel)]="linkOriginal"> Link to original</label>
          </div>
          <p class="muted transfer-hint">Move retains the issue ID and history; category is matched by name. Unassigned users or incompatible custom fields are dropped.</p>
        </div>
      }

      <!-- Main Two-Column Issue Workspace Grid -->
      <div class="issue-layout-grid">
        
        <!-- Left Main Column (Details, Description, Custom fields, Attachments, Notes) -->
        <div class="main-column">

          <!-- Description & Details -->
          <div class="panel content-panel">
            <div class="section-block">
              <h3>Description</h3>
              <div class="pre description-text">{{ i.description }}</div>
            </div>

            @if (i.stepsToReproduce) {
              <div class="section-block">
                <h3>Steps to Reproduce</h3>
                <div class="pre description-text">{{ i.stepsToReproduce }}</div>
              </div>
            }

            @if (i.additionalInformation) {
              <div class="section-block">
                <h3>Additional Information</h3>
                <div class="pre description-text">{{ i.additionalInformation }}</div>
              </div>
            }
          </div>

          <!-- Custom Fields Card -->
          @if (i.customFields.length) {
            <div class="panel">
              <div class="panel-header">
                <h2>Custom Fields</h2>
              </div>
              <dl class="kv custom-fields-kv">
                @for (f of i.customFields; track f.fieldId) {
                  <dt>{{ f.name }}</dt>
                  <dd class="pre">{{ f.value ? f.value.split('|').join(', ') : '–' }}</dd>
                }
              </dl>
            </div>
          }

          <!-- Attachments Card -->
          <div class="panel attachments-panel">
            <div class="panel-header">
              <h2>Attachments ({{ files.length }})</h2>
              @if (i.canAttach) {
                <span class="file-limit-hint">Max file size: 5 MB</span>
              }
            </div>

            <div class="files-list">
              @for (f of files; track f.id) {
                <div class="file-item">
                  <div class="file-info">
                    <app-icon name="paperclip" size="16" extraClass="file-icon" />
                    <span class="file-name" [title]="f.filename">{{ f.filename }}</span>
                    <span class="file-meta">{{ f.filesize / 1024 | number:'1.0-1' }} KB · {{ f.dateAdded | date:'yyyy-MM-dd' }}</span>
                  </div>
                  <div class="file-actions">
                    @if (isImageAttachment(f)) {
                      <button class="small btn-view" (click)="viewImage(f)" title="View image preview">
                        <app-icon name="eye" size="13" /> View
                      </button>
                    }
                    <button class="small" (click)="download(f)" title="Download file">
                      <app-icon name="download" size="13" /> Download
                    </button>
                    @if (f.canDelete) {
                      <button class="small danger" (click)="deleteFile(f)" title="Delete attachment">Delete</button>
                    }
                  </div>
                </div>
              } @empty {
                <div class="empty-state">No files attached to this issue.</div>
              }
            </div>

            @if (i.canAttach) {
              <div class="upload-wrapper">
                <input type="file" (change)="upload($event)" class="file-input">
              </div>
            }
          </div>

          <!-- Relationships Card -->
          <div class="panel relationships-panel">
            <div class="panel-header">
              <h2>Issue Relationships ({{ rels.length }})</h2>
            </div>
            <div class="rels-list">
              @for (r of rels; track r.id) {
                <div class="rel-row">
                  <span class="rel-type-badge">{{ r.typeLabel }}</span>
                  <a [routerLink]="['/issues', r.otherIssueId]" class="rel-id">#{{ r.otherIssueId.toString().padStart(6,'0') }}</a>
                  <span class="chip s{{ r.otherStatus }}">{{ auth.label('status', r.otherStatus) }}</span>
                  <span class="rel-summary">{{ r.otherSummary }}</span>
                  @if (i.canUpdate) {
                    <button class="small danger" (click)="deleteRel(r)">Remove</button>
                  }
                </div>
              } @empty {
                <div class="empty-state">No relationships linked.</div>
              }
            </div>

            @if (i.canUpdate) {
              <div class="add-rel-bar">
                <select [(ngModel)]="relType" class="rel-type-select">
                  @for (o of auth.options('relationship'); track o.value) {
                    <option [ngValue]="o.value">{{ o.label }}</option>
                  }
                </select>
                <input type="number" [(ngModel)]="relOther" placeholder="Target issue ID" class="rel-id-input">
                <button (click)="addRel()">Link Issue</button>
              </div>
            }
          </div>

          <!-- Notes / Activity Comments -->
          <div class="panel notes-panel">
            <div class="panel-header">
              <h2>Activity & Notes ({{ notes.length }})</h2>
              @if (i.timeMinutes) {
                <span class="time-spent-badge">⏱ Time spent: {{ fmt(i.timeMinutes) }} h</span>
              }
            </div>

            <div class="notes-timeline">
              @for (n of notes; track n.id) {
                <div class="timeline-note-card" [class.private]="n.viewState === 50">
                  <div class="note-header">
                    <div class="note-author">
                      <span class="note-avatar">{{ n.reporter.username.slice(0, 1).toUpperCase() }}</span>
                      <strong class="author-name">{{ n.reporter.username }}</strong>
                      <span class="note-date">{{ n.dateSubmitted | date:'medium' }}</span>
                      @if (n.viewState === 50) {
                        <span class="private-chip">🔒 Private</span>
                      }
                      @if (n.timeMinutes) {
                        <span class="time-logged-chip">⏱ {{ fmt(n.timeMinutes) }} h</span>
                      }
                    </div>
                    @if (n.canEdit) {
                      <div class="note-actions">
                        <button class="small" (click)="editNote(n)">Edit</button>
                        <button class="small danger" (click)="deleteNote(n)">Delete</button>
                      </div>
                    }
                  </div>

                  @if (editingNote?.id === n.id) {
                    <div class="note-edit-box">
                      <textarea [(ngModel)]="editText" rows="3"></textarea>
                      <div class="note-edit-btns">
                        <button class="small primary" (click)="saveNote()">Save Changes</button>
                        <button class="small" (click)="editingNote = null">Cancel</button>
                      </div>
                    </div>
                  } @else {
                    <div class="note-body pre">{{ n.text }}</div>
                  }
                </div>
              } @empty {
                <div class="empty-state">No notes added yet.</div>
              }
            </div>

            <!-- Add Note Form -->
            @if (i.canAddNote) {
              <div class="new-note-container">
                <label>Add a comment or note</label>
                <textarea [(ngModel)]="newNote" placeholder="Write markdown or updates here..." rows="3"></textarea>
                <div class="new-note-footer">
                  @if (isDev()) {
                    <label class="check-opt">
                      <input type="checkbox" [(ngModel)]="notePrivate">
                      <span>Private note (team only)</span>
                    </label>
                  }
                  @if (auth.config().timeTracking && isDev()) {
                    <input [(ngModel)]="timeText" placeholder="Time spent (e.g. 1h 30m, 90)" class="time-input">
                  }
                  <button class="primary" (click)="addNote()" [disabled]="!newNote.trim()">Add Note</button>
                </div>
              </div>
            }
          </div>

          <!-- History Timeline -->
          <div class="panel history-panel">
            <div class="panel-header">
              <h2>Audit & History Log</h2>
              <button class="small" (click)="toggleHistory()">{{ showHistory ? 'Hide history' : 'Show history' }}</button>
            </div>

            @if (showHistory) {
              <div class="table-responsive">
                <table>
                  <thead>
                    <tr>
                      <th>Date</th>
                      <th>User</th>
                      <th>Field</th>
                      <th>Change</th>
                    </tr>
                  </thead>
                  <tbody>
                    @for (h of hist; track h.id) {
                      <tr>
                        <td class="nowrap">{{ h.date | date:'yyyy-MM-dd HH:mm' }}</td>
                        <td>{{ h.user?.username }}</td>
                        <td>{{ historyField(h) }}</td>
                        <td>{{ historyChange(h) }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            }
          </div>

          <!-- Phase 11 Audit Trail (only real history timestamps/users, never fabricated) -->
          <div class="panel history-panel audit-panel">
            <div class="panel-header">
              <h2>Audit Trail</h2>
              <button class="small" (click)="toggleAudit()">{{ showAudit ? 'Hide audit' : 'Show audit' }}</button>
            </div>
            @if (showAudit) {
              @if (auditLoading) {
                <div class="loading-row"><span class="spinner spinner-dark"></span> Loading audit.</div>
              } @else if (audit) {
                <div class="audit-grid">
                  <div>
                    <h3>Timestamps</h3>
                    @for (k of auditKeys(audit.timestamps); track k) {
                      <div class="audit-row">
                        <span class="audit-label">{{ auditLabel(k) }}</span>
                        <span>{{ audit.timestamps[k] ? (audit.timestamps[k] | date:'yyyy-MM-dd HH:mm') : 'Not recorded' }}</span>
                      </div>
                    }
                  </div>
                  <div>
                    <h3>Users</h3>
                    @for (k of auditKeys(audit.users); track k) {
                      <div class="audit-row">
                        <span class="audit-label">{{ auditLabel(k) }}</span>
                        <span>{{ audit.users[k] || 'Not recorded' }}</span>
                      </div>
                    }
                  </div>
                </div>
                <p class="muted audit-note">Audit values come from real Mantis history events. Missing timestamps are shown as "Not recorded" and are never fabricated.</p>
              } @else {
                <div class="muted">No audit data available.</div>
              }
            }
          </div>

        </div>

        <!-- Right Sidebar Column (Attributes, Workflow Status, Assignee) -->
        <div class="sidebar-column">

          <!-- Workflow / Status Changer Card -->
          @if (i.canChangeStatus) {
            <div class="panel workflow-card">
              <div class="panel-header">
                <h2>Workflow & Status</h2>
              </div>
              <div class="form-stack">
                <div>
                  <label>Status</label>
                  <select [(ngModel)]="st.status">
                    @for (o of auth.options('status'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div>
                  <label>Resolution</label>
                  <select [(ngModel)]="st.resolution">
                    <option [ngValue]="null">(Auto)</option>
                    @for (o of auth.options('resolution'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div>
                  <label>Assignee</label>
                  <select [(ngModel)]="st.handlerId">
                    <option [ngValue]="null">(Keep current)</option>
                    @for (u of handlers; track u.id) {
                      <option [ngValue]="u.id">{{ u.username }}</option>
                    }
                  </select>
                </div>
                @if (st.resolution === 60) {
                  <div>
                    <label>Duplicate of Issue #</label>
                    <input type="number" [(ngModel)]="st.duplicateId">
                  </div>
                }
                <div>
                  <label>Status Change Note (Optional)</label>
                  <input [(ngModel)]="st.note" placeholder="Reason for change...">
                </div>
                <button class="primary apply-status-btn" (click)="applyStatus()">Update Status</button>
              </div>
            </div>
          }

          <!-- Bug Aging Card -->
          <div class="panel aging-card">
            <div class="panel-header">
              <h2>Bug Aging</h2>
            </div>
            @if (agingLoading) {
              <div class="loading-row" role="status"><span class="spinner spinner-dark"></span> Loading aging…</div>
            } @else if (agingError) {
              <div class="err aging-error" role="alert">
                <app-icon name="alert-circle" size="16" />
                <span class="aging-error-text">{{ agingError }}</span>
                <button type="button" class="small" (click)="retryAging()">Retry</button>
              </div>
            } @else if (aging) {
              @if (!aging.eligible) {
                <div class="muted aging-not-tracked">Not tracked by this project’s aging rules.</div>
              } @else {
                <dl class="aging-details">
                  <div class="aging-row">
                    <dt>Level</dt>
                    <dd><span class="level-badge" [class]="levelClass(aging.level)">{{ aging.level }}</span></dd>
                  </div>
                  <div class="aging-row">
                    <dt>Age</dt>
                    <dd><strong>{{ aging.ageDays }} day{{ aging.ageDays === 1 ? '' : 's' }}</strong></dd>
                  </div>
                  <div class="aging-row">
                    <dt>Reference</dt>
                    <dd>{{ referenceLabel(aging.config?.reference) }}</dd>
                  </div>
                  <div class="aging-row">
                    <dt>Reference date</dt>
                    <dd>{{ aging.referenceDate ? (aging.referenceDate | date:'yyyy-MM-dd HH:mm') : 'Not recorded' }}</dd>
                  </div>
                  <div class="aging-row">
                    <dt>Due date</dt>
                    <dd>{{ aging.dueDate || 'Not set' }}</dd>
                  </div>
                </dl>
                @if (aging.config) {
                  <div class="aging-thresholds">{{ thresholdsLabel(aging.config) }}</div>
                }
              }
            }
          </div>

          <!-- Attributes Sidebar Card -->
          <div class="panel attributes-card">
            <div class="panel-header">
              <h2>Attributes</h2>
            </div>
            <dl class="attr-list">
              <div class="attr-item">
                <dt>Project</dt>
                <dd>{{ i.projectName }}</dd>
              </div>
              <div class="attr-item">
                <dt>Category</dt>
                <dd>{{ i.category || '–' }}</dd>
              </div>
              <div class="attr-item">
                <dt>Assignee</dt>
                <dd>
                  @if (i.handler?.username) {
                    <div class="user-pill">
                      <span class="user-mini-avatar">{{ i.handler!.username.slice(0, 1).toUpperCase() }}</span>
                      <strong>{{ i.handler!.username }}</strong>
                    </div>
                  } @else {
                    <span class="muted">Unassigned</span>
                  }
                </dd>
              </div>
              <div class="attr-item">
                <dt>Reporter</dt>
                <dd>
                  <div class="user-pill">
                    <span class="user-mini-avatar">{{ i.reporter.username.slice(0, 1).toUpperCase() }}</span>
                    <span>{{ i.reporter.username }}</span>
                  </div>
                </dd>
              </div>
              <div class="attr-item">
                <dt>Priority</dt>
                <dd>{{ auth.label('priority', i.priority) }}</dd>
              </div>
              <div class="attr-item">
                <dt>Severity</dt>
                <dd>{{ auth.label('severity', i.severity) }}</dd>
              </div>
              <div class="attr-item">
                <dt>Reproducibility</dt>
                <dd>{{ auth.label('reproducibility', i.reproducibility) }}</dd>
              </div>
              <div class="attr-item">
                <dt>Resolution</dt>
                <dd>
                  {{ auth.label('resolution', i.resolution) }}
                  @if (i.duplicateId) {
                    <span> of <a [routerLink]="['/issues', i.duplicateId]">#{{ i.duplicateId }}</a></span>
                  }
                </dd>
              </div>
              <div class="attr-item">
                <dt>Visibility</dt>
                <dd>{{ auth.label('viewState', i.viewState) }}</dd>
              </div>
              <div class="attr-item">
                <dt>Platform / OS</dt>
                <dd>{{ i.platform }} {{ i.os }} {{ i.osBuild }}</dd>
              </div>
              <div class="attr-item">
                <dt>Product Version</dt>
                <dd>{{ i.version }} {{ i.build }}</dd>
              </div>
              <div class="attr-item">
                <dt>Target Version</dt>
                <dd>{{ i.targetVersion || '–' }}</dd>
              </div>
              <div class="attr-item">
                <dt>Fixed in</dt>
                <dd>{{ i.fixedInVersion || '–' }}</dd>
              </div>
            </dl>

            <!-- Tags Section -->
            <div class="attr-tags-section">
              <h3>Tags</h3>
              <div class="tags-container">
                @for (t of i.tags; track t) {
                  <a class="tag" [routerLink]="['/issues']" [queryParams]="{tag: t}">
                    <app-icon name="tag" size="12" />
                    <span>{{ t }}</span>
                  </a>
                } @empty {
                  <span class="muted">No tags assigned.</span>
                }
              </div>
            </div>

            <!-- Monitors Section -->
            @if (i.monitors.length) {
              <div class="attr-monitors-section">
                <h3>Monitored by</h3>
                <span class="monitors-list">{{ monitorNames() }}</span>
              </div>
            }
          </div>

        </div>

      </div>

    </div>

    <!-- Image Preview Modal / Lightbox -->
    @if (previewAttachment) {
      <div class="image-viewer-backdrop" (click)="closeViewer()" role="dialog" aria-modal="true" aria-label="Image Preview">
        <div class="image-viewer-container" (click)="$event.stopPropagation()">

          <!-- Viewer Toolbar -->
          <div class="viewer-toolbar">
            <div class="toolbar-left">
              <span class="viewer-filename" [title]="previewAttachment.filename">{{ previewAttachment.filename }}</span>
              <span class="viewer-meta">{{ previewAttachment.filesize / 1024 | number:'1.0-1' }} KB</span>
              @if (imageAttachments.length > 1) {
                <span class="viewer-position">{{ previewIndex + 1 }} / {{ imageAttachments.length }}</span>
              }
            </div>

            <div class="toolbar-actions">
              @if (imageAttachments.length > 1) {
                <button class="viewer-btn" (click)="navigateImage(-1)" [disabled]="previewIndex <= 0" title="Previous image (←)">←</button>
                <button class="viewer-btn" (click)="navigateImage(1)" [disabled]="previewIndex >= imageAttachments.length - 1" title="Next image (→)">→</button>
              }
              <button class="viewer-btn" (click)="zoomOut()" [disabled]="previewZoom <= 0.5" title="Zoom out">
                <app-icon name="zoom-out" size="16" />
              </button>
              <span class="zoom-indicator">{{ (previewZoom * 100) | number:'1.0-0' }}%</span>
              <button class="viewer-btn" (click)="zoomIn()" [disabled]="previewZoom >= 3" title="Zoom in">
                <app-icon name="zoom-in" size="16" />
              </button>
              <button class="viewer-btn" (click)="resetZoom()" title="Reset zoom">
                1:1
              </button>
              <button class="viewer-btn" (click)="toggleFullscreen()" title="Toggle fullscreen">
                <app-icon [name]="isFullscreen ? 'minimize' : 'maximize'" size="16" />
              </button>
              <button class="viewer-btn" (click)="openInNewTab()" title="Open image in new tab">
                <app-icon name="external-link" size="16" />
              </button>
              <button class="viewer-btn" (click)="download(previewAttachment)" title="Download image">
                <app-icon name="download" size="16" />
              </button>
              <button class="viewer-btn viewer-close-btn" (click)="closeViewer()" title="Close viewer (ESC)">
                <app-icon name="x" size="18" />
              </button>
            </div>
          </div>

          <!-- Viewer Content Stage -->
          <div class="viewer-content">
            @if (previewLoading) {
              <div class="viewer-loading">
                <span class="spinner spinner-white"></span>
                <span>Loading preview…</span>
              </div>
            } @else if (previewError) {
              <div class="viewer-error">
                <app-icon name="alert-circle" size="32" />
                <span>{{ previewError }}</span>
                <button class="small" (click)="download(previewAttachment)">Download file instead</button>
              </div>
            } @else if (previewUrl) {
              <div class="viewer-img-wrapper" [style.transform]="'scale(' + previewZoom + ')'">
                <img [src]="previewUrl" [alt]="previewAttachment.filename" class="viewer-image">
              </div>
            }
          </div>

        </div>
      </div>
    }
  }
  `,
  styles: [`
    .issue-view-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    /* Top Issue Header Card */
    .issue-header-card {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      flex-wrap: wrap;
      gap: 16px;
      margin-bottom: 0;
      padding: 20px 24px;
    }

    .header-main-info {
      flex: 1;
      min-width: 280px;
    }

    .issue-badges-row {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
      margin-bottom: 8px;
    }

    .issue-id-tag {
      font-family: monospace;
      font-weight: 700;
      font-size: 14px;
      color: var(--primary);
      background: var(--primary-light);
      padding: 2px 8px;
      border-radius: var(--radius-sm);
    }

    .private-tag {
      font-size: 11.5px;
      padding: 2px 8px;
      background: var(--warning-bg);
      color: var(--warning-text);
      border-radius: var(--radius-full);
      font-weight: 600;
    }

    .project-pill {
      font-size: 12px;
      color: var(--text-muted);
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      padding: 2px 8px;
      border-radius: var(--radius-full);
    }

    .issue-title {
      font-size: 22px;
      font-weight: 700;
      letter-spacing: -0.02em;
      margin: 0 0 6px;
      line-height: 1.3;
    }

    .issue-meta-subline {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 12.5px;
      color: var(--text-muted);
      flex-wrap: wrap;
    }

    .header-action-buttons {
      display: flex;
      gap: 8px;
      flex-wrap: wrap;
    }

    .btn-action {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      padding: 7px 12px;
      font-size: 13px;
    }

    .edit-btn {
      background: var(--primary);
      color: #fff;
      border-color: var(--primary);
    }
    .edit-btn:hover {
      background: var(--primary-hover);
      color: #fff;
      text-decoration: none;
    }

    .monitoring {
      color: var(--primary);
      border-color: var(--primary-border);
      background: var(--primary-light);
    }

    /* Transfer Panel */
    .transfer-panel {
      background: var(--info-bg);
      border-color: var(--info-border);
      margin-bottom: 0;
    }

    .align-end {
      align-items: flex-end;
    }

    .check-opt {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 400;
      font-size: 13px;
      margin-bottom: 4px;
      cursor: pointer;
    }

    .transfer-hint {
      margin: 10px 0 0;
      font-size: 12px;
    }

    /* Main Grid Layout */
    .issue-layout-grid {
      display: grid;
      grid-template-columns: 1fr 340px;
      gap: 16px;
      align-items: start;
    }

    .main-column, .sidebar-column {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    /* Description and Content */
    .content-panel {
      display: flex;
      flex-direction: column;
      gap: 20px;
      margin-bottom: 0;
    }

    .section-block h3 {
      font-size: 13.5px;
      font-weight: 600;
      color: var(--text-muted);
      text-transform: uppercase;
      letter-spacing: 0.05em;
      margin: 0 0 8px;
    }

    .description-text {
      font-size: 14px;
      line-height: 1.6;
      color: var(--text-main);
    }

    /* Attachments */
    .file-limit-hint {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .files-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin-bottom: 12px;
    }

    .file-item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 8px 12px;
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
    }

    .file-info {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .file-icon {
      color: var(--text-muted);
    }

    .file-name {
      font-weight: 500;
      font-size: 13px;
    }

    .file-meta {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .file-input {
      font-size: 13px;
    }

    /* Relationships */
    .rels-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin-bottom: 12px;
    }

    .rel-row {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 10px;
      background: var(--bg-surface-alt);
      border-radius: var(--radius-sm);
      font-size: 13px;
    }

    .rel-type-badge {
      font-weight: 600;
      font-size: 11.5px;
      color: var(--text-muted);
    }

    .rel-id {
      font-family: monospace;
      font-weight: 600;
    }

    .rel-summary {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .add-rel-bar {
      display: flex;
      gap: 8px;
      align-items: center;
      flex-wrap: wrap;
    }

    .rel-type-select {
      width: auto;
    }

    .rel-id-input {
      width: 140px;
    }

    /* Notes Timeline */
    .time-spent-badge {
      font-size: 12px;
      color: var(--text-muted);
      font-weight: 500;
    }

    .notes-timeline {
      display: flex;
      flex-direction: column;
      gap: 12px;
      margin-bottom: 16px;
    }

    .timeline-note-card {
      border: 1px solid var(--border);
      background: var(--bg-surface);
      border-radius: var(--radius-sm);
      padding: 12px 16px;
      display: flex;
      flex-direction: column;
      gap: 8px;
    }

    .timeline-note-card.private {
      border-color: var(--warning-border);
      background: var(--warning-bg);
    }

    .note-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
    }

    .note-author {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 12.5px;
    }

    .note-avatar {
      width: 22px;
      height: 22px;
      border-radius: var(--radius-full);
      background: var(--primary-light);
      color: var(--primary);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      font-size: 10px;
      font-weight: 700;
    }

    .author-name {
      color: var(--text-main);
    }

    .note-date {
      color: var(--text-subtle);
      font-size: 11.5px;
    }

    .private-chip {
      font-size: 10.5px;
      background: #fed7aa;
      color: #7c2d12;
      padding: 1px 6px;
      border-radius: var(--radius-full);
      font-weight: 600;
    }

    .time-logged-chip {
      font-size: 11px;
      color: var(--primary);
      font-weight: 600;
    }

    .note-actions {
      display: flex;
      gap: 4px;
    }

    .note-body {
      font-size: 13.5px;
      line-height: 1.5;
      color: var(--text-main);
    }

    .new-note-container {
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      padding: 14px;
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .new-note-footer {
      display: flex;
      justify-content: flex-end;
      align-items: center;
      gap: 12px;
      flex-wrap: wrap;
    }

    .time-input {
      width: 170px;
    }

    /* Attributes Card */
    .attributes-card, .workflow-card {
      margin-bottom: 0;
    }

    .aging-card {
      margin-bottom: 0;
    }
    .aging-details {
      display: flex;
      flex-direction: column;
      gap: 8px;
      margin: 0;
    }
    .aging-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 10px;
      font-size: 13px;
      padding-bottom: 6px;
      border-bottom: 1px solid var(--border-subtle);
    }
    .aging-row:last-child {
      border-bottom: none;
      padding-bottom: 0;
    }
    .aging-row dt {
      color: var(--text-muted);
      font-weight: 500;
    }
    .aging-row dd {
      margin: 0;
      color: var(--text-main);
      text-align: right;
    }
    .aging-thresholds {
      margin-top: 12px;
      padding-top: 10px;
      border-top: 1px solid var(--border);
      font-size: 12px;
      color: var(--text-muted);
    }
    .aging-not-tracked {
      font-size: 13px;
      line-height: 1.5;
    }
    .aging-error {
      margin: 0;
    }
    .aging-error-text {
      flex: 1;
    }
    .level-badge {
      display: inline-block;
      padding: 2px 8px;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 600;
      background: var(--bg-surface-alt);
      color: var(--text-muted);
    }
    .level-badge.warning { background: var(--warning-bg); color: var(--warning-text); }
    .level-badge.high { background: var(--warning-bg); color: var(--danger-text); }
    .level-badge.critical { background: var(--danger-bg); color: var(--danger-text); }
    .level-badge.normal { background: var(--success-bg); color: var(--success-text); }

    .attr-list {
      display: flex;
      flex-direction: column;
      gap: 10px;
      margin: 0;
    }

    .attr-item {
      display: flex;
      justify-content: space-between;
      align-items: center;
      font-size: 13px;
      padding-bottom: 6px;
      border-bottom: 1px solid var(--border-subtle);
    }
    .attr-item:last-child {
      border-bottom: none;
      padding-bottom: 0;
    }

    .attr-item dt {
      color: var(--text-muted);
      font-weight: 500;
    }

    .attr-item dd {
      margin: 0;
      color: var(--text-main);
      text-align: right;
    }

    .user-pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
    }

    .user-mini-avatar {
      width: 20px;
      height: 20px;
      border-radius: var(--radius-full);
      background: var(--bg-surface-alt);
      color: var(--text-muted);
      border: 1px solid var(--border);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      font-size: 10px;
      font-weight: 600;
    }

    .attr-tags-section, .attr-monitors-section {
      margin-top: 16px;
      padding-top: 14px;
      border-top: 1px solid var(--border);
    }

    .attr-tags-section h3, .attr-monitors-section h3 {
      font-size: 12px;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      color: var(--text-muted);
      margin: 0 0 8px;
    }

    .tags-container {
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
    }

    .monitors-list {
      font-size: 13px;
      color: var(--text-muted);
    }

    .form-stack {
      display: flex;
      flex-direction: column;
      gap: 12px;
    }

    .apply-status-btn {
      width: 100%;
      margin-top: 4px;
    }

    .file-actions {
      display: flex;
      align-items: center;
      gap: 6px;
    }

    .btn-view {
      background: var(--primary-light, #eff6ff);
      color: var(--primary, #2563eb);
      border-color: rgba(37, 99, 235, 0.25);
    }
    .btn-view:hover {
      background: var(--primary, #2563eb);
      color: #fff;
    }

    /* Image Viewer Modal / Overlay */
    .image-viewer-backdrop {
      position: fixed;
      inset: 0;
      background: rgba(15, 23, 42, 0.52);
      z-index: 9999;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      padding: 16px;
      backdrop-filter: blur(4px);
    }

    .image-viewer-container {
      display: flex;
      flex-direction: column;
      width: 100%;
      height: 100%;
      max-width: 1400px;
      max-height: 95vh;
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-md, 8px);
      box-shadow: 0 25px 50px -12px rgba(0, 0, 0, 0.6);
      overflow: hidden;
    }

    .viewer-toolbar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 10px 16px;
      background: var(--bg-surface-alt);
      border-bottom: 1px solid var(--border);
      color: var(--text-main);
      gap: 12px;
      flex-wrap: wrap;
    }

    .toolbar-left {
      display: flex;
      align-items: center;
      gap: 10px;
      min-width: 0;
      flex: 1;
    }

    .viewer-filename {
      font-weight: 600;
      font-size: 14px;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .viewer-meta {
      font-size: 12px;
      color: var(--text-muted);
      white-space: nowrap;
    }

    .viewer-position { color: var(--text-muted); font-size: 12px; white-space: nowrap; font-variant-numeric: tabular-nums; }

    .toolbar-actions {
      display: flex;
      align-items: center;
      gap: 6px;
    }

    .viewer-btn {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      background: var(--bg-surface);
      border: 1px solid var(--border);
      color: var(--text-main);
      border-radius: var(--radius-sm, 4px);
      padding: 6px 10px;
      font-size: 12.5px;
      font-weight: 500;
      cursor: pointer;
      transition: background-color 0.15s ease, color 0.15s ease;
    }

    .viewer-btn:hover:not(:disabled) {
      background: var(--bg-hover);
      color: var(--text-main);
    }

    .viewer-btn:disabled {
      opacity: 0.4;
      cursor: not-allowed;
    }

    .viewer-close-btn {
      background: rgba(239, 68, 68, 0.2);
      border-color: rgba(239, 68, 68, 0.4);
      color: #fca5a5;
      padding: 6px 8px;
    }
    .viewer-close-btn:hover:not(:disabled) {
      background: rgba(239, 68, 68, 0.8);
      color: #ffffff;
    }

    .zoom-indicator {
      font-size: 12px;
      color: var(--text-muted);
      min-width: 42px;
      text-align: center;
      font-variant-numeric: tabular-nums;
    }

    .viewer-content {
      flex: 1;
      display: flex;
      align-items: center;
      justify-content: center;
      overflow: auto;
      padding: 16px;
      position: relative;
      background: var(--bg-surface-alt);
    }

    .viewer-loading, .viewer-error {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 12px;
      color: var(--text-muted);
      font-size: 14px;
      text-align: center;
    }

    .viewer-error {
      color: #f87171;
    }

    .spinner-white {
      width: 24px;
      height: 24px;
      border: 3px solid var(--border);
      border-top-color: var(--primary);
      border-radius: 50%;
      animation: spin 0.7s linear infinite;
    }

    .viewer-img-wrapper {
      display: flex;
      align-items: center;
      justify-content: center;
      transition: transform 0.15s ease-out;
      transform-origin: center center;
    }

    .viewer-image {
      max-width: 100%;
      max-height: 80vh;
      object-fit: contain;
      user-select: none;
      border-radius: 2px;
      box-shadow: 0 4px 20px rgba(0, 0, 0, 0.5);
    }

    .audit-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
      gap: 16px;
    }
    .audit-grid h3 {
      margin: 0 0 8px;
      font-size: 13px;
      color: var(--text-muted);
    }
    .audit-row {
      display: flex;
      justify-content: space-between;
      gap: 10px;
      padding: 5px 0;
      border-bottom: 1px solid var(--border-subtle);
      font-size: 12px;
    }
    .audit-label {
      color: var(--text-muted);
    }
    .audit-note {
      margin-top: 10px;
      font-size: 11px;
    }

    @media (max-width: 960px) {
      .issue-layout-grid {
        grid-template-columns: 1fr;
      }
      .image-viewer-container {
        max-height: 100vh;
        height: 100%;
        border-radius: 0;
      }
      .viewer-image {
        max-height: 70vh;
      }
    }
  `]
})
export class IssueViewComponent implements OnInit, OnChanges, OnDestroy {
  @Input() id!: string;
  auth = inject(AuthService);
  private api = inject(ApiService);
  private router = inject(Router);

  i: IssueView | null = null;
  error = '';
  notes: NoteView[] = [];
  files: AttachmentView[] = [];
  rels: RelationshipView[] = [];
  hist: HistoryView[] = [];
  audit: IssueAuditView | null = null;
  auditLoading = false;
  aging: IssueAgingView | null = null;
  agingLoading = false;
  agingError = '';
  private agingRequestSeq = 0;
  handlers: UserRef[] = [];
  showHistory = false;
  showAudit = false;
  fmt = fmtMinutes;
  timeText = '';
  newNote = '';
  notePrivate = false;
  editingNote: { id: number; text: string; viewState: number } | null = null;
  editText = '';
  relType = 1;
  relOther: number | null = null;
  st: any = { status: 10, resolution: null, handlerId: null, duplicateId: null, note: '' };

  showTransfer = false;
  targetProject: number | null = null;
  copyNotes = false;
  copyFiles = false;
  linkOriginal = true;

  // Image viewer state
  previewAttachment: AttachmentView | null = null;
  previewUrl: string | null = null;
  previewLoading = false;
  previewError = '';
  previewZoom = 1;
  isFullscreen = false;
  imageAttachments: AttachmentView[] = [];
  previewIndex = 0;
  private previewRequestId = 0;

  private static readonly PREVIEWABLE_EXTS = new Set(['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp']);

  ngOnInit() { this.load(); }

  ngOnDestroy() {
    this.agingRequestSeq++;
    this.revokePreviewUrl();
  }

  @HostListener('window:keydown.escape')
  onEscapeKey() {
    if (this.previewAttachment) {
      this.closeViewer();
    }
  }

  @HostListener('window:keydown', ['$event'])
  onViewerArrowKey(event: KeyboardEvent) {
    if (!this.previewAttachment || this.imageAttachments.length < 2) return;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
      event.preventDefault();
      this.navigateImage(event.key === 'ArrowLeft' ? -1 : 1);
    }
  }

  @HostListener('document:fullscreenchange')
  onFullscreenChange() {
    this.isFullscreen = !!document.fullscreenElement;
  }

  ngOnChanges(c: SimpleChanges) {
    if (c['id'] && !c['id'].firstChange) {
      this.i = null;
      this.error = '';
      this.aging = null;
      this.agingError = '';
      this.showTransfer = false;
      this.handlers = [];
      this.hist = [];
      this.load();
    }
  }

  toggleTransfer() {
    this.showTransfer = !this.showTransfer;
    this.targetProject = null;
  }

  transferProjects() {
    return this.auth.projects().filter(p => p.myAccess >= 25);
  }

  doMove() {
    if (!confirm('Move this issue to the selected project?')) return;
    this.api.moveIssue(this.i!.id, this.targetProject!).subscribe({
      next: () => { this.showTransfer = false; this.error = ''; this.load(); },
      error: this.fail
    });
  }

  doCopy() {
    this.api.copyIssue(this.i!.id, {
      projectId: this.targetProject,
      copyNotes: this.copyNotes,
      copyAttachments: this.copyFiles,
      linkToOriginal: this.linkOriginal
    }).subscribe({
      next: n => { this.showTransfer = false; this.router.navigate(['/issues', n.id]); },
      error: this.fail
    });
  }

  isDev() { return this.i?.canChangeStatus ?? false; }
  monitorNames() { return this.i!.monitors.map(m => m.username).join(', '); }

  load() {
    const id = Number(this.id);
    this.loadAging(id);
    this.api.issue(id).subscribe({
      next: i => {
        this.i = i;
        this.st.status = i.status;
        if (i.canChangeStatus && !this.handlers.length) {
          this.api.assignable(i.projectId).subscribe(u => this.handlers = u);
        }
      },
      error: e => this.error = errMsg(e)
    });
    this.api.notes(id).subscribe(n => this.notes = n);
    this.api.attachments(id).subscribe(f => this.files = f);
    this.api.relationships(id).subscribe(r => this.rels = r);
    if (this.showHistory) this.api.history(id).subscribe(h => this.hist = h);
  }

  private loadAging(id: number) {
    const requestId = ++this.agingRequestSeq;
    this.aging = null;
    this.agingError = '';
    this.agingLoading = true;
    this.api.issueAging(id).subscribe({
      next: aging => {
        if (requestId !== this.agingRequestSeq || Number(this.id) !== id) return;
        this.aging = aging;
        this.agingLoading = false;
      },
      error: e => {
        if (requestId !== this.agingRequestSeq || Number(this.id) !== id) return;
        this.agingLoading = false;
        this.agingError = errMsg(e);
      }
    });
  }

  retryAging() {
    this.loadAging(Number(this.id));
  }

  levelClass(level: string | null | undefined): string {
    return agingLevelClass(level);
  }

  referenceLabel(reference: string | null | undefined): string {
    return agingReferenceLabel(reference);
  }

  thresholdsLabel(config: BugAgingConfig | null | undefined): string {
    return agingThresholdSummary(config);
  }

  private fail = (e: any) => this.error = errMsg(e);

  toggleMonitor() {
    const call = this.i!.monitoring ? this.api.unmonitor(this.i!.id) : this.api.monitor(this.i!.id);
    call.subscribe({ next: () => this.load(), error: this.fail });
  }

  remove() {
    if (!confirm('Delete this issue permanently?')) return;
    this.api.deleteIssue(this.i!.id).subscribe({
      next: () => this.router.navigate(['/issues']),
      error: this.fail
    });
  }

  applyStatus() {
    this.api.changeStatus(this.i!.id, {
      ...this.st,
      duplicateId: this.st.resolution === 60 ? this.st.duplicateId : null
    }).subscribe({
      next: () => { this.st.note = ''; this.error = ''; this.load(); },
      error: this.fail
    });
  }

  addNote() {
    const minutes = parseTime(this.timeText);
    if (minutes === null) {
      this.error = 'Time must look like 1:30, 90 or 1.5h';
      return;
    }
    this.api.addNote(this.i!.id, this.newNote, this.notePrivate ? 50 : 10, minutes)
      .subscribe({
        next: () => {
          this.newNote = '';
          this.notePrivate = false;
          this.timeText = '';
          this.error = '';
          this.load();
        },
        error: this.fail
      });
  }

  editNote(n: NoteView) {
    this.editingNote = { id: n.id, text: n.text, viewState: n.viewState };
    this.editText = n.text;
  }

  saveNote() {
    const e = this.editingNote!;
    this.api.updateNote(e.id, this.editText, e.viewState).subscribe({
      next: () => { this.editingNote = null; this.load(); },
      error: this.fail
    });
  }

  deleteNote(n: NoteView) {
    if (confirm('Delete this note?')) {
      this.api.deleteNote(n.id).subscribe({ next: () => this.load(), error: this.fail });
    }
  }

  upload(ev: Event) {
    const input = ev.target as HTMLInputElement;
    const f = input.files?.[0];
    if (!f) return;
    this.api.upload(this.i!.id, f).subscribe({
      next: () => { input.value = ''; this.load(); },
      error: this.fail
    });
  }

  download(f: AttachmentView) {
    this.api.downloadAttachment(f.id).subscribe({
      next: blob => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = f.filename;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: this.fail
    });
  }

  // ------------------------------------------------------------------ Image viewer

  isImageAttachment(f: AttachmentView): boolean {
    if (f.fileType && f.fileType.startsWith('image/')) {
      // Exclude svg for security (as required)
      if (f.fileType.includes('svg')) return false;
      return true;
    }
    const ext = f.filename.split('.').pop()?.toLowerCase();
    return !!ext && IssueViewComponent.PREVIEWABLE_EXTS.has(ext);
  }

  viewImage(f: AttachmentView) {
    this.imageAttachments = this.files.filter(file => this.isImageAttachment(file));
    this.previewIndex = this.imageAttachments.findIndex(file => file.id === f.id);
    this.loadPreview(f);
  }

  navigateImage(direction: number) {
    const next = this.previewIndex + direction;
    if (next < 0 || next >= this.imageAttachments.length) return;
    this.previewIndex = next;
    this.loadPreview(this.imageAttachments[next]);
  }

  private loadPreview(f: AttachmentView) {
    const requestId = ++this.previewRequestId;
    this.previewAttachment = f;
    this.previewLoading = true;
    this.previewError = '';
    this.previewZoom = 1;
    this.revokePreviewUrl();

    this.api.downloadAttachment(f.id).subscribe({
      next: blob => {
        if (requestId !== this.previewRequestId) return;
        // Double check MIME or ext safety before creating URL
        const ext = f.filename.split('.').pop()?.toLowerCase();
        if ((blob.type && blob.type.includes('svg')) || ext === 'svg') {
          this.previewLoading = false;
          this.previewError = 'SVG preview is disabled for security. Please download the file.';
          return;
        }
        this.previewUrl = URL.createObjectURL(blob);
        this.previewLoading = false;
      },
      error: err => {
        if (requestId !== this.previewRequestId) return;
        this.previewLoading = false;
        this.previewError = 'Could not load image preview. Please try downloading the file.';
      }
    });
  }

  closeViewer() {
    this.previewRequestId++;
    this.previewAttachment = null;
    this.previewError = '';
    this.previewLoading = false;
    this.previewZoom = 1;
    this.imageAttachments = [];
    this.previewIndex = 0;
    this.revokePreviewUrl();
    if (document.fullscreenElement) {
      document.exitFullscreen().catch(() => {});
    }
  }

  private revokePreviewUrl() {
    if (this.previewUrl) {
      URL.revokeObjectURL(this.previewUrl);
      this.previewUrl = null;
    }
  }

  zoomIn() {
    if (this.previewZoom < 3) {
      this.previewZoom = Math.min(3, +(this.previewZoom + 0.25).toFixed(2));
    }
  }

  zoomOut() {
    if (this.previewZoom > 0.5) {
      this.previewZoom = Math.max(0.5, +(this.previewZoom - 0.25).toFixed(2));
    }
  }

  resetZoom() {
    this.previewZoom = 1;
  }

  toggleFullscreen() {
    const el = document.querySelector('.image-viewer-container');
    if (!el) return;
    if (!document.fullscreenElement) {
      el.requestFullscreen().catch(() => {});
    } else {
      document.exitFullscreen().catch(() => {});
    }
  }

  openInNewTab() {
    if (this.previewUrl) {
      window.open(this.previewUrl, '_blank');
    }
  }

  deleteFile(f: AttachmentView) {
    if (confirm('Delete ' + f.filename + '?')) {
      this.api.deleteAttachment(f.id).subscribe({ next: () => this.load(), error: this.fail });
    }
  }

  addRel() {
    if (!this.relOther) return;
    this.api.addRelationship(this.i!.id, this.relType, this.relOther).subscribe({
      next: () => { this.relOther = null; this.error = ''; this.load(); },
      error: this.fail
    });
  }

  deleteRel(r: RelationshipView) {
    this.api.deleteRelationship(r.id).subscribe({ next: () => this.load(), error: this.fail });
  }

  toggleHistory() {
    this.showHistory = !this.showHistory;
    if (this.showHistory) this.api.history(this.i!.id).subscribe(h => this.hist = h);
  }

  toggleAudit() {
    this.showAudit = !this.showAudit;
    if (this.showAudit && this.i) {
      this.auditLoading = true;
      this.api.issueAudit(this.i.id).subscribe({
        next: a => { this.audit = a; this.auditLoading = false; },
        error: e => { this.auditLoading = false; this.error = errMsg(e); }
      });
    }
  }

  auditKeys(obj: Record<string, string | null> | null | undefined): string[] {
    return Object.keys(obj ?? {});
  }

  auditLabel(key: string): string {
    return key.replace(/([A-Z])/g, ' $1').replace(/^./, c => c.toUpperCase());
  }

  historyField(h: HistoryView): string {
    const t: Record<number, string> = {
      1: 'New issue', 2: 'Note added', 3: 'Note changed', 9: 'File added', 10: 'File deleted',
      12: 'Monitor', 13: 'Monitor removed', 18: 'Relationship added', 19: 'Relationship removed',
      25: 'Tag attached', 26: 'Tag detached'
    };
    return h.type === 0 ? h.field.replace(/_/g, ' ') : (t[h.type] ?? 'Change');
  }

  historyChange(h: HistoryView): string {
    if (h.type === 0 && ['description', 'steps_to_reproduce', 'additional_information'].includes(h.field)) return 'updated';
    if (h.oldValue && h.newValue) return h.oldValue + ' → ' + h.newValue;
    return h.newValue ?? h.oldValue ?? '';
  }
}
