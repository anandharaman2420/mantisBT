import { Component, computed, effect, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { forkJoin } from 'rxjs';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { FeatureService } from '../core/feature.service';
import {
  AgileHistoryView, BurndownPointView, DeveloperWorkloadView, EpicProgressView,
  ReleaseProgressView, ReportIssueView, SprintBurndownView, SprintComparisonView,
  SprintReportView, SprintSummaryView, StatusCategoryEntry, VelocityView
} from '../core/models';
import { IconComponent } from '../shared/icon.component';
import {
  barPercent, burndownMax, comparisonMax, dateRangeError, formatPercent, idealLinePoints,
  linePoints, resolveReportProjectId, seriesMax, velocityCompletion
} from './reports.logic';

type ReportTab = 'overview' | 'burndown' | 'velocity' | 'sprint'
  | 'epics' | 'workload' | 'comparison' | 'history';

/**
 * Phase 10: Agile reports & analytics. Every figure comes from the backend's historical
 * reconstruction (ledger events, or the legacy audit trail for old data) - never from the
 * current issue rows. Viewers can read reports; the API enforces project access.
 */
@Component({
  selector: 'app-agile-reports',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent, NgTemplateOutlet],
  template: `
  <div class="reports-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Agile Reports & Analytics
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">
          Historical sprint, velocity, epic, release, workload and activity reporting.
        </p>
      </div>
      <div class="header-actions">
        @if (!auth.currentProject() && features.agileProjectOptions().length > 1) {
          <select [ngModel]="projectId()" (ngModelChange)="selectProject($event)" aria-label="Report project">
            @for (o of features.agileProjectOptions(); track o.project.id) {
              <option [ngValue]="o.project.id">{{ o.label }}</option>
            }
          </select>
        }
        @if (projectId()) {
          <button class="small" [disabled]="loading" (click)="reload()">
            <app-icon name="bar-chart-2" size="14" /> Refresh
          </button>
        }
      </div>
    </div>

    @if (!projectId()) {
      <div class="panel empty-state">
        <app-icon name="bar-chart-2" size="30" />
        <div class="empty-title">No Agile project selected</div>
        <div class="muted">Select a Scrum or Kanban project in the top project switcher to see its reports.</div>
      </div>
    } @else {
      @if (error) {
        <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
      }
      @if (loading) {
        <div class="panel loading-row"><span class="spinner spinner-dark"></span> Building historical reports…</div>
      }

      <nav class="report-tabs" aria-label="Report sections">
        @for (t of tabs; track t.key) {
          <button class="report-tab" [class.active]="tab() === t.key" (click)="openTab(t.key)">
            {{ t.label }}
          </button>
        }
      </nav>

      <!-- ============================================================ overview -->
      @if (tab() === 'overview') {
        <div class="kpi-grid">
          <div class="kpi-card">
            <span class="kpi-label">Average Velocity</span>
            <div class="kpi-value">{{ velocity?.averageCompleted ?? 0 }} <small>pts</small></div>
            <div class="kpi-sub">of {{ velocity?.averageCommitted ?? 0 }} committed / sprint</div>
          </div>
          <div class="kpi-card">
            <span class="kpi-label">Completed Sprints</span>
            <div class="kpi-value">{{ velocity?.sprintCount ?? 0 }}</div>
            <div class="kpi-sub">{{ velocityCompletionText() }} average completion</div>
          </div>
          <div class="kpi-card">
            <span class="kpi-label">Active Epics</span>
            <div class="kpi-value">{{ epics.length }}</div>
            <div class="kpi-sub">{{ completedEpics() }} at 100%</div>
          </div>
          <div class="kpi-card">
            <span class="kpi-label">Open Assignments</span>
            <div class="kpi-value">{{ openWorkloadItems() }}</div>
            <div class="kpi-sub">across {{ workload?.rows.length ?? 0 }} developer(s)</div>
          </div>
        </div>

        <div class="grid2">
          <section class="panel">
            <div class="panel-header">
              <h2>Latest Burndown</h2>
              @if (burndown?.sprintName) { <span class="muted">{{ burndown?.sprintName }}</span> }
            </div>
            @if (burndown?.points?.length) {
              <div class="chart-legend">
                <span class="legend actual">Remaining story points</span>
                <span class="legend ideal">Ideal</span>
              </div>
              <svg class="chart" viewBox="0 0 640 220" preserveAspectRatio="none" role="img"
                   aria-label="Sprint burndown chart">
                <line x1="12" y1="55" x2="628" y2="55" class="grid-line" />
                <line x1="12" y1="110" x2="628" y2="110" class="grid-line" />
                <line x1="12" y1="165" x2="628" y2="165" class="grid-line" />
                <polyline [attr.points]="burndownIdeal()" class="ideal-line" />
                <polyline [attr.points]="burndownLine()" class="actual-line" />
              </svg>
              <div class="chart-axis">
                <span>{{ burndown?.startDate }}</span>
                <span>0 pts = done</span>
                <span>{{ burndown?.endDate }}</span>
              </div>
            } @else {
              <div class="empty-inline">{{ burndown?.warnings?.[0] ?? 'No sprint data yet.' }}</div>
            }
          </section>

          <section class="panel">
            <div class="panel-header"><h2>Recent Sprints</h2></div>
            @if (sprints.length) {
              <div class="mini-list">
                @for (s of sprints.slice(0, 6); track s.id) {
                  <a [routerLink]="['/agile/sprints', s.id]" class="mini-row">
                    <span class="mini-name">{{ s.name }}</span>
                    <span class="status-pill" [class]="s.status.toLowerCase()">{{ s.status }}</span>
                    <span class="mini-metric">{{ s.completedStoryPoints }}/{{ s.totalStoryPoints }} pts</span>
                  </a>
                }
              </div>
            } @else {
              <div class="empty-inline">No sprints have been created for this project.</div>
            }
          </section>
        </div>

        <div class="grid2">
          <section class="panel">
            <div class="panel-header"><h2>Epic Progress</h2></div>
            @for (e of epics.slice(0, 8); track e.epicId) {
              <a [routerLink]="['/agile/hierarchy', e.epicId]" class="progress-row">
                <span class="progress-head">
                  <span class="progress-name">{{ e.summary }}</span>
                  <span class="muted">{{ e.completedStoryPoints }}/{{ e.totalStoryPoints }} pts</span>
                </span>
                <span class="progress-track"><span class="progress-fill" [style.width.%]="e.percentComplete"></span></span>
                <span class="progress-value">{{ formatPercent(e.percentComplete) }}</span>
              </a>
            } @empty {
              <div class="empty-inline">No epics with issues in this project.</div>
            }
          </section>

          <section class="panel">
            <div class="panel-header"><h2>Release Progress</h2></div>
            @for (r of releases.slice(0, 8); track r.version) {
              <div class="progress-row">
                <span class="progress-head">
                  <span class="progress-name">{{ r.version }}</span>
                  <span class="muted">{{ r.completedStoryPoints }}/{{ r.totalStoryPoints }} pts</span>
                </span>
                <span class="progress-track"><span class="progress-fill" [style.width.%]="r.percentComplete"></span></span>
                <span class="progress-value">{{ formatPercent(r.percentComplete) }}</span>
              </div>
            } @empty {
              <div class="empty-inline">No versions with target issues yet.</div>
            }
          </section>
        </div>
      }

      <!-- ============================================================ burndown -->
      @if (tab() === 'burndown') {
        <section class="panel">
          <div class="panel-header">
            <h2>Sprint Burndown</h2>
            <select [ngModel]="burndownSprintId()" (ngModelChange)="loadBurndown($event)" aria-label="Burndown sprint">
              @for (s of sprints; track s.id) {
                <option [ngValue]="s.id">{{ s.name }} ({{ s.status }})</option>
              }
            </select>
          </div>

          @if (burndown; as b) {
            @for (w of b.warnings; track w) {
              <div class="notice"><app-icon name="info" size="14" /> {{ w }}</div>
            }
            <div class="stat-row">
              <div class="stat"><span class="stat-val">{{ b.totalItems }}</span><span class="stat-lbl">Scope Items</span></div>
              <div class="stat"><span class="stat-val">{{ b.totalStoryPoints }}</span><span class="stat-lbl">Scope Points</span></div>
              <div class="stat"><span class="stat-val">{{ lastRemainingItems() }}</span><span class="stat-lbl">Remaining Items</span></div>
              <div class="stat"><span class="stat-val">{{ lastRemainingPoints() }}</span><span class="stat-lbl">Remaining Points</span></div>
              @if (b.historicalOnly) {
                <div class="stat"><span class="stat-val badge-hist">Legacy</span><span class="stat-lbl">Reconstructed</span></div>
              }
            </div>

            @if (b.points.length) {
              <div class="chart-legend">
                <span class="legend actual">Remaining story points</span>
                <span class="legend ideal">Ideal line</span>
              </div>
              <svg class="chart tall" viewBox="0 0 640 220" preserveAspectRatio="none" role="img"
                   aria-label="Sprint burndown chart">
                <line x1="12" y1="55" x2="628" y2="55" class="grid-line" />
                <line x1="12" y1="110" x2="628" y2="110" class="grid-line" />
                <line x1="12" y1="165" x2="628" y2="165" class="grid-line" />
                <polyline [attr.points]="burndownIdeal()" class="ideal-line" />
                <polyline [attr.points]="burndownLine()" class="actual-line" />
              </svg>
              <div class="chart-axis">
                <span>{{ b.startDate }}</span>
                <span>Y max: {{ burndownAxisMax() }}</span>
                <span>{{ b.endDate }}</span>
              </div>

              <div class="table-wrap">
                <table class="report-table compact">
                  <thead>
                    <tr><th>Date</th><th>Scope</th><th>Completed</th><th>Remaining</th><th>Scope pts</th><th>Done pts</th><th>Left pts</th></tr>
                  </thead>
                  <tbody>
                    @for (p of b.points; track p.date) {
                      <tr>
                        <td>{{ p.date }}</td>
                        <td>{{ p.scopeItems }}</td>
                        <td>{{ p.completedItems }}</td>
                        <td>{{ p.remainingItems }}</td>
                        <td>{{ p.scopeStoryPoints }}</td>
                        <td>{{ p.completedStoryPoints }}</td>
                        <td>{{ p.remainingStoryPoints }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            } @else {
              <div class="empty-inline">No dated burndown points for this sprint.</div>
            }
          } @else {
            <div class="empty-inline">{{ sprints.length ? 'Choose a sprint.' : 'No sprints have been created for this project.' }}</div>
          }
        </section>
      }

      <!-- ============================================================ velocity -->
      @if (tab() === 'velocity') {
        <section class="panel">
          <div class="panel-header"><h2>Velocity</h2><span class="muted">Story points per completed sprint</span></div>
          @if (velocity; as v) {
            <div class="stat-row">
              <div class="stat"><span class="stat-val">{{ v.averageCommitted }}</span><span class="stat-lbl">Avg Committed</span></div>
              <div class="stat"><span class="stat-val">{{ v.averageCompleted }}</span><span class="stat-lbl">Avg Completed</span></div>
              <div class="stat"><span class="stat-val">{{ v.sprintCount }}</span><span class="stat-lbl">Sprints</span></div>
              <div class="stat"><span class="stat-val">{{ velocityCompletionText() }}</span><span class="stat-lbl">Avg Completion</span></div>
            </div>
            @if (v.sprints.length) {
              <div class="chart-legend">
                <span class="legend committed">Committed</span>
                <span class="legend completed">Completed</span>
              </div>
              <div class="bars" role="img" aria-label="Velocity chart">
                @for (s of v.sprints; track s.sprintId) {
                  <div class="bar-group">
                    <div class="bar-pair">
                      <div class="bar committed" [style.height.%]="barPercent(s.committedStoryPoints, velocityMax())"
                           [attr.title]="s.sprintName + ': ' + s.committedStoryPoints + ' committed'"></div>
                      <div class="bar completed" [style.height.%]="barPercent(s.completedStoryPoints, velocityMax())"
                           [attr.title]="s.sprintName + ': ' + s.completedStoryPoints + ' completed'"></div>
                    </div>
                    <div class="bar-label" [attr.title]="s.sprintName">{{ s.sprintName }}</div>
                  </div>
                }
              </div>
              <div class="table-wrap">
                <table class="report-table">
                  <thead>
                    <tr><th>Sprint</th><th>Dates</th><th>Committed</th><th>Completed</th><th>Added</th><th>Removed</th><th>Completion</th></tr>
                  </thead>
                  <tbody>
                    @for (s of v.sprints; track s.sprintId) {
                      <tr>
                        <td><a [routerLink]="['/agile/sprints', s.sprintId]">{{ s.sprintName }}</a></td>
                        <td class="muted">{{ s.startDate ?? '—' }} → {{ s.endDate ?? '—' }}</td>
                        <td>{{ s.committedItems }} / {{ s.committedStoryPoints }} pts</td>
                        <td>{{ s.completedItems }} / {{ s.completedStoryPoints }} pts</td>
                        <td>{{ s.addedItems }}</td>
                        <td>{{ s.removedItems }}</td>
                        <td>{{ formatPercent(percentOf(s.completedStoryPoints, s.committedStoryPoints)) }}</td>
                      </tr>
                    }
                  </tbody>
                </table>
              </div>
            } @else {
              <div class="empty-inline">Velocity appears after the first sprint is completed.</div>
            }
          }
        </section>
      }

      <!-- ============================================================ sprint report -->
      @if (tab() === 'sprint') {
        <section class="panel">
          <div class="panel-header">
            <h2>Sprint Report</h2>
            <select [ngModel]="sprintId()" (ngModelChange)="selectSprint($event)" aria-label="Sprint report">
              @for (s of sprints; track s.id) {
                <option [ngValue]="s.id">{{ s.name }} ({{ s.status }})</option>
              }
            </select>
          </div>

          @if (sprintLoading) {
            <div class="loading-row"><span class="spinner spinner-dark"></span> Loading sprint report…</div>
          } @else if (sprintReport) {
            @if (sprintReport; as r) {
            @if (r.historicalOnly) {
              <div class="notice"><app-icon name="info" size="14" />
                This sprint predates the reporting ledger; figures were reconstructed from the legacy audit trail.
              </div>
            }
            <div class="stat-row">
              <div class="stat"><span class="stat-val">{{ r.committedItems }}</span><span class="stat-lbl">Committed</span></div>
              <div class="stat"><span class="stat-val">{{ r.committedStoryPoints }}</span><span class="stat-lbl">Committed Pts</span></div>
              <div class="stat"><span class="stat-val text-success">{{ r.completedItems }}</span><span class="stat-lbl">Completed</span></div>
              <div class="stat"><span class="stat-val text-success">{{ r.completedStoryPoints }}</span><span class="stat-lbl">Completed Pts</span></div>
              <div class="stat"><span class="stat-val text-danger">{{ r.notCompletedItems }}</span><span class="stat-lbl">Not Done</span></div>
              <div class="stat"><span class="stat-val">{{ formatPercent(percentOf(r.completedStoryPoints, r.committedStoryPoints)) }}</span><span class="stat-lbl">Completion</span></div>
            </div>

            <div class="grid2">
              <div>
                <h3 class="sub-title">Completed</h3>
                <div class="issue-list">
                  @for (i of r.completedIssues; track i.issueId) { <ng-container *ngTemplateOutlet="issueRow; context: { $implicit: i }" /> }
                  @empty { <div class="empty-inline">Nothing completed in the committed scope.</div> }
                </div>
              </div>
              <div>
                <h3 class="sub-title">Not Completed</h3>
                <div class="issue-list">
                  @for (i of r.notCompletedIssues; track i.issueId) { <ng-container *ngTemplateOutlet="issueRow; context: { $implicit: i }" /> }
                  @empty { <div class="empty-inline">Nothing unfinished at the sprint boundary.</div> }
                </div>
              </div>
              <div>
                <h3 class="sub-title">Added During Sprint</h3>
                <div class="issue-list">
                  @for (i of r.addedDuringSprint; track i.issueId) { <ng-container *ngTemplateOutlet="issueRow; context: { $implicit: i }" /> }
                  @empty { <div class="empty-inline">No items added mid-sprint.</div> }
                </div>
              </div>
              <div>
                <h3 class="sub-title">Removed During Sprint</h3>
                <div class="issue-list">
                  @for (i of r.removedDuringSprint; track i.issueId) { <ng-container *ngTemplateOutlet="issueRow; context: { $implicit: i }" /> }
                  @empty { <div class="empty-inline">No items removed mid-sprint.</div> }
                </div>
              </div>
            </div>
            }
          } @else {
            <div class="empty-inline">{{ sprints.length ? 'Choose a sprint.' : 'No sprints have been created for this project.' }}</div>
          }
        </section>

        <ng-template #issueRow let-i>
          <a [routerLink]="['/issues', i.issueId]" class="issue-row">
            <span class="issue-id">#{{ i.issueId }}</span>
            <span class="chip" [class]="'s' + i.status">{{ i.statusLabel }}</span>
            <span class="issue-summary">{{ i.summary }}</span>
            <span class="muted">{{ i.assignee }}</span>
            <span class="issue-points">{{ i.storyPoints ?? 0 }} pts</span>
          </a>
        </ng-template>
      }

      <!-- ============================================================ epics & releases -->
      @if (tab() === 'epics') {
        <div class="grid2">
          <section class="panel">
            <div class="panel-header"><h2>Epic Progress</h2><span class="muted">{{ epics.length }} epic(s)</span></div>
            <div class="table-wrap">
              <table class="report-table">
                <thead><tr><th>Epic</th><th>Status</th><th>Issues</th><th>Points</th><th>Progress</th></tr></thead>
                <tbody>
                  @for (e of epics; track e.epicId) {
                    <tr>
                      <td><a [routerLink]="['/agile/hierarchy', e.epicId]">{{ e.summary }}</a></td>
                      <td>{{ e.statusLabel }}</td>
                      <td>{{ e.completedIssues }}/{{ e.totalIssues }}</td>
                      <td>{{ e.completedStoryPoints }}/{{ e.totalStoryPoints }}</td>
                      <td class="progress-cell">
                        <span class="progress-track"><span class="progress-fill" [style.width.%]="e.percentComplete"></span></span>
                        {{ formatPercent(e.percentComplete) }}
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="5" class="empty-inline">No epics with issues in this project.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </section>

          <section class="panel">
            <div class="panel-header"><h2>Release Progress</h2><span class="muted">{{ releases.length }} version(s)</span></div>
            <div class="table-wrap">
              <table class="report-table">
                <thead><tr><th>Version</th><th>State</th><th>Issues</th><th>Points</th><th>Progress</th></tr></thead>
                <tbody>
                  @for (r of releases; track r.version) {
                    <tr>
                      <td>{{ r.version }}</td>
                      <td>{{ r.released ? 'Released' : (r.obsolete ? 'Obsolete' : 'Open') }}</td>
                      <td>{{ r.completedIssues }}/{{ r.totalIssues }}</td>
                      <td>{{ r.completedStoryPoints }}/{{ r.totalStoryPoints }}</td>
                      <td class="progress-cell">
                        <span class="progress-track"><span class="progress-fill" [style.width.%]="r.percentComplete"></span></span>
                        {{ formatPercent(r.percentComplete) }}
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="5" class="empty-inline">No versions with target issues yet.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          </section>
        </div>

        <section class="panel">
          <div class="panel-header"><h2>Completion Rules</h2><span class="muted">Configurable status categories</span></div>
          <p class="muted">
            Reports treat an issue as done when its status maps to <strong>DONE</strong>. These mappings
            are served by the backend so they stay compatible with custom workflows (Phase 11).
          </p>
          <div class="category-grid">
            @for (c of statusCategories; track c.status) {
              <span class="category-pill" [class]="c.category.toLowerCase()">
                {{ c.label }} → {{ c.category }}
              </span>
            } @empty {
              <div class="empty-inline">No status categories configured.</div>
            }
          </div>
        </section>
      }

      <!-- ============================================================ workload -->
      @if (tab() === 'workload') {
        <section class="panel">
          <div class="panel-header">
            <h2>Developer Workload</h2>
            <div class="range-controls">
              <label>From <input type="date" [(ngModel)]="from" /></label>
              <label>To <input type="date" [(ngModel)]="to" /></label>
              <button class="primary small" [disabled]="rangeLoading" (click)="applyRange()">Apply</button>
            </div>
          </div>
          @if (rangeError) { <div class="err" role="alert"><app-icon name="alert-circle" size="15" /> {{ rangeError }}</div> }
          @if (workload; as w) {
            <div class="muted range-note">Current assignments as of today; completed/reopened counts for {{ w.from }} → {{ w.to }}.</div>
            <div class="table-wrap">
              <table class="report-table">
                <thead>
                  <tr><th>Developer</th><th>Assigned</th><th>Open</th><th>In Progress</th><th>Done</th>
                    <th>Points</th><th>Done Pts</th><th>Completed in range</th><th>Reopened in range</th></tr>
                </thead>
                <tbody>
                  @for (r of w.rows; track r.userId) {
                    <tr>
                      <td>{{ r.name }}</td>
                      <td>{{ r.assignedItems }}</td>
                      <td>{{ r.openItems }}</td>
                      <td>{{ r.inProgressItems }}</td>
                      <td>{{ r.doneItems }}</td>
                      <td>{{ r.storyPoints }}</td>
                      <td>{{ r.doneStoryPoints }}</td>
                      <td class="text-success">{{ r.completedInRange }}</td>
                      <td class="text-danger">{{ r.reopenedInRange }}</td>
                    </tr>
                  } @empty {
                    <tr><td colspan="9" class="empty-inline">No assigned issues in this project.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </section>
      }

      <!-- ============================================================ comparison -->
      @if (tab() === 'comparison') {
        <section class="panel">
          <div class="panel-header"><h2>Sprint Comparison</h2><span class="muted">Committed vs completed across completed sprints</span></div>
          @if (comparison; as c) {
            <div class="table-wrap">
              <table class="report-table">
                <thead>
                  <tr><th>Sprint</th><th>Dates</th><th>Committed</th><th>Completed</th>
                    <th>Added</th><th>Removed</th><th>Not Completed</th><th>Completion</th></tr>
                </thead>
                <tbody>
                  @for (s of c.sprints; track s.sprintId) {
                    <tr>
                      <td><a [routerLink]="['/agile/sprints', s.sprintId]">{{ s.sprintName }}</a></td>
                      <td class="muted">{{ s.startDate ?? '—' }} → {{ s.endDate ?? '—' }}</td>
                      <td>{{ s.committedItems }} / {{ s.committedStoryPoints }} pts</td>
                      <td>{{ s.completedItems }} / {{ s.completedStoryPoints }} pts</td>
                      <td>{{ s.addedItems }}</td>
                      <td>{{ s.removedItems }}</td>
                      <td>{{ s.notCompletedItems }} / {{ s.notCompletedStoryPoints }} pts</td>
                      <td class="progress-cell">
                        <span class="progress-track"><span class="progress-fill"
                          [style.width.%]="barPercent(s.completedStoryPoints, comparisonScale())"></span></span>
                        {{ formatPercent(percentOf(s.completedStoryPoints, s.committedStoryPoints)) }}
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="8" class="empty-inline">Comparison appears after the first sprint is completed.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </section>
      }

      <!-- ============================================================ history -->
      @if (tab() === 'history') {
        <section class="panel">
          <div class="panel-header">
            <h2>Historical Activity</h2>
            <div class="range-controls">
              <label>From <input type="date" [(ngModel)]="from" /></label>
              <label>To <input type="date" [(ngModel)]="to" /></label>
              <button class="primary small" [disabled]="rangeLoading" (click)="applyRange()">Apply</button>
            </div>
          </div>
          @if (rangeError) { <div class="err" role="alert"><app-icon name="alert-circle" size="15" /> {{ rangeError }}</div> }
          @if (history; as h) {
            <div class="stat-row">
              <div class="stat"><span class="stat-val">{{ h.eventCount }}</span><span class="stat-lbl">Events</span></div>
              <div class="stat"><span class="stat-val">{{ h.from }}</span><span class="stat-lbl">From</span></div>
              <div class="stat"><span class="stat-val">{{ h.to }}</span><span class="stat-lbl">To</span></div>
              @if (h.historicalOnly) {
                <div class="stat"><span class="stat-val badge-hist">Legacy</span><span class="stat-lbl">Reconstructed</span></div>
              }
            </div>

            <div class="chart-legend">
              <span class="legend created">Created</span>
              <span class="legend completed">Completed</span>
              <span class="legend reopened">Reopened</span>
            </div>
            <div class="bars history-bars" role="img" aria-label="Historical activity chart">
              @for (d of h.days; track d.date) {
                <div class="bar-group">
                  <div class="bar-pair">
                    <div class="bar created" [style.height.%]="barPercent(d.created, historyMax())"
                         [attr.title]="d.date + ': ' + d.created + ' created'"></div>
                    <div class="bar completed" [style.height.%]="barPercent(d.completed, historyMax())"
                         [attr.title]="d.date + ': ' + d.completed + ' completed'"></div>
                    <div class="bar reopened" [style.height.%]="barPercent(d.reopened, historyMax())"
                         [attr.title]="d.date + ': ' + d.reopened + ' reopened'"></div>
                  </div>
                  <div class="bar-label">{{ d.date.slice(5) }}</div>
                </div>
              } @empty {
                <div class="empty-inline">No events in this range.</div>
              }
            </div>

            <div class="table-wrap">
              <table class="report-table compact">
                <thead>
                  <tr><th>Date</th><th>Created</th><th>Completed</th><th>Reopened</th>
                    <th>Status changes</th><th>Point changes</th><th>Sprint changes</th></tr>
                </thead>
                <tbody>
                  @for (d of h.days; track d.date) {
                    <tr>
                      <td>{{ d.date }}</td>
                      <td>{{ d.created }}</td>
                      <td>{{ d.completed }}</td>
                      <td>{{ d.reopened }}</td>
                      <td>{{ d.statusChanges }}</td>
                      <td>{{ d.storyPointChanges }}</td>
                      <td>{{ d.sprintChanges }}</td>
                    </tr>
                  } @empty {
                    <tr><td colspan="7" class="empty-inline">No events in this range.</td></tr>
                  }
                </tbody>
              </table>
            </div>
          }
        </section>
      }
    }
  </div>
  `,
  styles: [`
    .reports-page { display: flex; flex-direction: column; gap: 16px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; margin: 0 0 4px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .page-subtitle { margin: 0; color: var(--text-muted); font-size: 13.5px; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .header-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
    .header-actions select, .panel-header select { height: 34px; }

    .report-tabs { display: flex; gap: 4px; flex-wrap: wrap; border-bottom: 1px solid var(--border); padding-bottom: 0; }
    .report-tab { background: none; border: none; border-bottom: 2px solid transparent; border-radius: 0;
      padding: 8px 12px; font-size: 13px; font-weight: 600; color: var(--text-muted); cursor: pointer; }
    .report-tab:hover { color: var(--text-main); background: var(--bg-hover); }
    .report-tab.active { color: var(--primary); border-bottom-color: var(--primary); }

    .kpi-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 16px; }
    .kpi-card { background: var(--bg-surface); border: 1px solid var(--border); border-radius: var(--radius-md);
      padding: 16px 20px; box-shadow: var(--shadow-xs); }
    .kpi-label { font-size: 11.5px; font-weight: 700; color: var(--text-muted); text-transform: uppercase; letter-spacing: .05em; }
    .kpi-value { font-size: 30px; font-weight: 700; letter-spacing: -.03em; margin-top: 4px; line-height: 1.1; }
    .kpi-value small { font-size: 14px; font-weight: 600; color: var(--text-muted); }
    .kpi-sub { font-size: 12px; color: var(--text-muted); margin-top: 4px; }

    .panel { padding: 16px 18px; }
    .panel-header { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 10px; flex-wrap: wrap; }
    .panel-header h2 { font-size: 15px; font-weight: 700; margin: 0; }
    .grid2 { display: grid; grid-template-columns: 1fr 1fr; gap: 16px; align-items: start; }

    .chart { width: 100%; height: 200px; display: block; }
    .chart.tall { height: 250px; }
    .grid-line { stroke: var(--border); stroke-width: 1; vector-effect: non-scaling-stroke; }
    .actual-line { fill: none; stroke: var(--primary); stroke-width: 2.5; vector-effect: non-scaling-stroke; }
    .ideal-line { fill: none; stroke: var(--text-subtle); stroke-width: 1.5; stroke-dasharray: 6 5; vector-effect: non-scaling-stroke; }
    .chart-axis { display: flex; justify-content: space-between; font-size: 11px; color: var(--text-muted); margin-top: 4px; }
    .chart-legend { display: flex; gap: 14px; font-size: 12px; color: var(--text-muted); margin: 4px 0 6px; flex-wrap: wrap; }
    .legend::before { content: ''; display: inline-block; width: 10px; height: 10px; border-radius: 2px; margin-right: 5px; background: currentColor; }
    .legend.actual { color: var(--primary); }
    .legend.ideal { color: var(--text-subtle); }
    .legend.committed { color: #94a3b8; }
    .legend.completed { color: #10b981; }
    .legend.created { color: #3b82f6; }
    .legend.reopened { color: #ef4444; }

    .bars { display: flex; align-items: flex-end; gap: 10px; min-height: 190px; padding: 12px 4px 0;
      border-bottom: 1px solid var(--border); overflow-x: auto; }
    .bar-group { display: flex; flex-direction: column; align-items: center; justify-content: flex-end;
      flex: 1 0 42px; min-width: 42px; height: 180px; }
    .bar-pair { display: flex; align-items: flex-end; gap: 3px; height: 155px; width: 100%; justify-content: center; }
    .bar { width: 13px; min-height: 1px; border-radius: 3px 3px 0 0; transition: height .2s ease; }
    .bar.committed { background: #94a3b8; }
    .bar.completed { background: #10b981; }
    .bar.created { background: #3b82f6; }
    .bar.reopened { background: #ef4444; }
    .bar-label { font-size: 10.5px; color: var(--text-muted); margin-top: 4px; max-width: 70px;
      overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

    .stat-row { display: flex; gap: 26px; flex-wrap: wrap; padding: 10px 0 14px; border-bottom: 1px solid var(--border-subtle); margin-bottom: 12px; }
    .stat { display: flex; flex-direction: column; }
    .stat-val { font-size: 20px; font-weight: 700; line-height: 1.2; }
    .stat-lbl { font-size: 10.5px; color: var(--text-muted); text-transform: uppercase; letter-spacing: .04em; }
    .badge-hist { font-size: 12px; background: var(--warning-bg); color: var(--warning-text);
      padding: 2px 8px; border-radius: var(--radius-full); }

    .table-wrap { overflow-x: auto; margin-top: 10px; }
    .report-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
    .report-table th { text-align: left; font-size: 10.5px; text-transform: uppercase; letter-spacing: .04em;
      color: var(--text-muted); border-bottom: 1px solid var(--border); padding: 7px 9px; white-space: nowrap; }
    .report-table td { border-bottom: 1px solid var(--border-subtle); padding: 7px 9px; vertical-align: middle; }
    .report-table tbody tr:hover { background: var(--bg-hover); }
    .report-table.compact td, .report-table.compact th { padding: 5px 8px; }
    .progress-cell { min-width: 130px; white-space: nowrap; }
    .progress-track { display: inline-block; width: 90px; height: 7px; border-radius: var(--radius-full);
      background: var(--bg-active); overflow: hidden; vertical-align: middle; margin-right: 6px; }
    .progress-fill { display: block; height: 100%; background: var(--success); border-radius: var(--radius-full); }

    .progress-row { display: flex; align-items: center; gap: 10px; padding: 6px 0; color: var(--text-main); }
    .progress-head { display: flex; justify-content: space-between; flex: 1; gap: 8px; min-width: 0; }
    .progress-name { font-weight: 600; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .progress-row .progress-track { width: 110px; flex: none; }
    .progress-value { font-size: 12px; color: var(--text-muted); width: 46px; text-align: right; }

    .mini-list { display: flex; flex-direction: column; }
    .mini-row { display: flex; align-items: center; gap: 8px; padding: 7px 4px; border-bottom: 1px solid var(--border-subtle);
      color: var(--text-main); text-decoration: none; font-size: 13px; }
    .mini-row:hover { background: var(--bg-hover); }
    .mini-name { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .mini-metric { font-size: 12px; color: var(--text-muted); }
    .status-pill { font-size: 10px; font-weight: 700; padding: 2px 8px; border-radius: var(--radius-full); letter-spacing: .04em; }
    .status-pill.future { background: rgba(59, 130, 246, .12); color: #1d4ed8; }
    .status-pill.active { background: rgba(16, 185, 129, .14); color: #047857; }
    .status-pill.completed { background: rgba(100, 116, 139, .15); color: #475569; }

    .issue-list { display: flex; flex-direction: column; margin-top: 4px; }
    .issue-row { display: flex; align-items: center; gap: 8px; padding: 6px 4px; border-bottom: 1px solid var(--border-subtle);
      color: var(--text-main); text-decoration: none; font-size: 12.5px; }
    .issue-row:hover { background: var(--bg-hover); }
    .issue-id { font-family: monospace; font-size: 11.5px; font-weight: 600; }
    .issue-summary { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .issue-points { font-size: 11.5px; color: var(--text-muted); white-space: nowrap; }
    .sub-title { font-size: 12px; text-transform: uppercase; letter-spacing: .04em; color: var(--text-muted); margin: 8px 0 2px; }

    .category-grid { display: flex; gap: 8px; flex-wrap: wrap; }
    .category-pill { font-size: 11.5px; font-weight: 600; padding: 4px 10px; border-radius: var(--radius-full); }
    .category-pill.to_do { background: var(--bg-active); color: var(--text-muted); }
    .category-pill.in_progress { background: var(--primary-light); color: var(--primary-text); }
    .category-pill.done { background: var(--success-bg); color: var(--success-text); }

    .range-controls { display: flex; gap: 8px; align-items: flex-end; flex-wrap: wrap; }
    .range-controls label { display: flex; flex-direction: column; gap: 3px; font-size: 11px; color: var(--text-muted); }
    .range-note { margin-bottom: 4px; font-size: 12px; }
    .notice { display: flex; align-items: center; gap: 7px; font-size: 12.5px; padding: 7px 10px;
      border-radius: var(--radius-sm); background: var(--warning-bg); color: var(--warning-text);
      border: 1px solid var(--warning-border); margin-bottom: 8px; }
    .empty-inline { padding: 18px 6px; text-align: center; color: var(--text-subtle); font-size: 12.5px; }
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; }
    .empty-title { font-size: 15px; font-weight: 700; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 8px; color: var(--text-muted); font-size: 13px; }
    .text-success { color: var(--success-text); }
    .text-danger { color: var(--danger-text); }

    @media (max-width: 1050px) {
      .kpi-grid { grid-template-columns: repeat(2, 1fr); }
      .grid2 { grid-template-columns: 1fr; }
    }
    @media (max-width: 600px) {
      .kpi-grid { grid-template-columns: 1fr; }
    }
  `]
})
export class AgileReportsComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  readonly tabs: { key: ReportTab; label: string }[] = [
    { key: 'overview', label: 'Overview' },
    { key: 'burndown', label: 'Burndown' },
    { key: 'velocity', label: 'Velocity' },
    { key: 'sprint', label: 'Sprint Report' },
    { key: 'epics', label: 'Epics & Releases' },
    { key: 'workload', label: 'Workload' },
    { key: 'comparison', label: 'Comparison' },
    { key: 'history', label: 'History' }
  ];

  tab = signal<ReportTab>('overview');
  projectId = computed(() => resolveReportProjectId(
    this.auth.projectId(), this.features.agileProjects().map(p => p.id)));

  loading = false;
  error = '';
  sprintLoading = false;
  rangeLoading = false;
  rangeError = '';

  statusCategories: StatusCategoryEntry[] = [];
  sprints: SprintSummaryView[] = [];
  sprintId = signal<number | null>(null);
  burndownSprintId = signal<number | null>(null);
  burndown: SprintBurndownView | null = null;
  velocity: VelocityView | null = null;
  sprintReport: SprintReportView | null = null;
  epics: EpicProgressView[] = [];
  releases: ReleaseProgressView[] = [];
  workload: DeveloperWorkloadView | null = null;
  comparison: SprintComparisonView | null = null;
  history: AgileHistoryView | null = null;

  from = this.isoDaysAgo(29);
  to = this.isoDaysAgo(0);

  constructor() {
    effect(() => {
      const pid = this.projectId();
      if (pid === null) {
        this.reset();
        return;
      }
      this.load(pid);
    });
  }

  // ---------------------------------------------------------------- data

  private load(projectId: number): void {
    this.loading = true;
    this.error = '';
    this.sprintReport = null;

    forkJoin({
      statuses: this.api.reportStatusCategories(projectId),
      sprints: this.api.reportSprints(projectId),
      burndown: this.api.burndown(projectId),
      velocity: this.api.velocity(projectId, 6),
      epics: this.api.epicProgress(projectId),
      releases: this.api.releaseProgress(projectId),
      workload: this.api.workload(projectId, this.from, this.to),
      comparison: this.api.sprintComparison(projectId),
      history: this.api.agileHistory(projectId, this.from, this.to)
    }).subscribe({
      next: d => {
        this.statusCategories = d.statuses;
        this.sprints = d.sprints;
        this.burndown = d.burndown;
        this.velocity = d.velocity;
        this.epics = d.epics;
        this.releases = d.releases;
        this.workload = d.workload;
        this.comparison = d.comparison;
        this.history = d.history;

        const preferred = this.sprints.find(s => s.status === 'ACTIVE') ?? this.sprints[0] ?? null;
        const keep = this.sprints.some(s => s.id === this.sprintId()) ? this.sprintId() : preferred?.id ?? null;
        this.sprintId.set(keep);
        this.burndownSprintId.set(d.burndown?.sprintId ?? preferred?.id ?? null);

        this.loading = false;
        if (this.tab() === 'sprint' && keep !== null) this.loadSprintReport(keep);
      },
      error: e => {
        this.loading = false;
        this.error = errMsg(e);
      }
    });
  }

  reload(): void {
    const pid = this.projectId();
    if (pid !== null) this.load(pid);
  }

  openTab(tab: ReportTab): void {
    this.tab.set(tab);
    if (tab === 'sprint' && this.sprintId() !== null && !this.sprintReport) {
      this.loadSprintReport(this.sprintId()!);
    }
  }

  selectProject(id: number | string): void {
    this.auth.selectProject(Number(id));
  }

  selectSprint(id: number): void {
    this.sprintId.set(Number(id));
    this.loadSprintReport(Number(id));
  }

  loadSprintReport(id: number): void {
    const pid = this.projectId();
    if (pid === null) return;
    this.sprintLoading = true;
    this.api.sprintReport(pid, id).subscribe({
      next: r => { this.sprintReport = r; this.sprintLoading = false; },
      error: e => { this.sprintReport = null; this.sprintLoading = false; this.error = errMsg(e); }
    });
  }

  loadBurndown(id: number): void {
    const pid = this.projectId();
    if (pid === null) return;
    this.burndownSprintId.set(Number(id));
    this.api.burndown(pid, Number(id)).subscribe({
      next: b => { this.burndown = b; },
      error: e => { this.error = errMsg(e); }
    });
  }

  applyRange(): void {
    const error = dateRangeError(this.from, this.to);
    this.rangeError = error ?? '';
    if (error) return;
    const pid = this.projectId();
    if (pid === null) return;

    this.rangeLoading = true;
    forkJoin({
      workload: this.api.workload(pid, this.from, this.to),
      history: this.api.agileHistory(pid, this.from, this.to)
    }).subscribe({
      next: d => {
        this.workload = d.workload;
        this.history = d.history;
        this.rangeLoading = false;
      },
      error: e => {
        this.rangeLoading = false;
        this.rangeError = errMsg(e);
      }
    });
  }

  private reset(): void {
    this.loading = false;
    this.error = '';
    this.statusCategories = [];
    this.sprints = [];
    this.burndown = null;
    this.velocity = null;
    this.sprintReport = null;
    this.epics = [];
    this.releases = [];
    this.workload = null;
    this.comparison = null;
    this.history = null;
  }

  // ---------------------------------------------------------------- chart helpers

  burndownPoints(): BurndownPointView[] {
    return this.burndown?.points ?? [];
  }

  burndownAxisMax(): number {
    return Math.max(1, burndownMax(this.burndownPoints()));
  }

  burndownLine(): string {
    return linePoints(this.burndownPoints().map(p => p.remainingStoryPoints), 640, 220, 12);
  }

  burndownIdeal(): string {
    const points = this.burndownPoints();
    const scope = points[0]?.scopeStoryPoints ?? 0;
    const max = Math.max(1, seriesMax(points.map(p => p.remainingStoryPoints)));
    return idealLinePoints(scope, max, 640, 220, 12);
  }

  lastRemainingItems(): number {
    const points = this.burndownPoints();
    return points.length ? points[points.length - 1].remainingItems : 0;
  }

  lastRemainingPoints(): number {
    const points = this.burndownPoints();
    return points.length ? points[points.length - 1].remainingStoryPoints : 0;
  }

  velocityMax(): number {
    return Math.max(1, seriesMax((this.velocity?.sprints ?? [])
      .flatMap(s => [s.committedStoryPoints, s.completedStoryPoints])));
  }

  velocityCompletionText(): string {
    return formatPercent(velocityCompletion(this.velocity?.sprints ?? []));
  }

  historyMax(): number {
    return Math.max(1, seriesMax((this.history?.days ?? [])
      .flatMap(d => [d.created, d.completed, d.reopened])));
  }

  comparisonScale(): number {
    return Math.max(1, comparisonMax(this.comparison?.sprints ?? []));
  }

  openWorkloadItems(): number {
    return (this.workload?.rows ?? []).reduce((total, r) => total + r.openItems, 0);
  }

  completedEpics(): number {
    return this.epics.filter(e => e.percentComplete >= 100).length;
  }

  percentOf(value: number, total: number): number {
    return total > 0 ? (value * 100) / total : 0;
  }

  // template helpers exposed to the template
  readonly barPercent = barPercent;
  readonly formatPercent = formatPercent;

  private isoDaysAgo(days: number): string {
    const d = new Date();
    d.setDate(d.getDate() - days);
    return d.toISOString().slice(0, 10);
  }
}
