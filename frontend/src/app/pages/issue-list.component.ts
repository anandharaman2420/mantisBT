import { Component, effect, inject, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { errMsg } from '../core/auth.interceptor';
import { BulkBarComponent } from '../shared/bulk-bar.component';
import { CategoryView, FilterCriteria, IssueQuery, IssueSummary, SavedFilterView, UserRef } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { buildSavedFilterForm, canSubmitSavedFilter, restoreFilterCriteria } from './saved-filter.logic';

@Component({
  selector: 'app-issue-list',
  standalone: true,
  imports: [FormsModule, RouterLink, DatePipe, BulkBarComponent, IconComponent],
  template: `
  <div class="issue-list-page">
    
    <!-- Header with title & primary action -->
    <div class="page-header">
      <div>
        <h1 class="page-title">
          All Issues
          <span class="total-count-badge">{{ total }}</span>
        </h1>
        <p class="page-subtitle">Search, filter, export and bulk-update tickets across your projects.</p>
      </div>
      <div class="header-actions">
        <a routerLink="/report" class="btn-create">
          <app-icon name="plus-circle" size="16" />
          <span>Report Issue</span>
        </a>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    <!-- Filter Control Card -->
    <div class="panel filter-panel">
      <!-- Top filter bar: Saved filters & Exports -->
      <div class="filter-top-bar">
        <div class="saved-filter-controls">
          <app-icon name="filter" size="16" extraClass="filter-icon" />
          <select [ngModel]="selectedFilterId" (ngModelChange)="onSelectSavedFilter($event)" class="filter-select" [disabled]="savedFiltersLoading || savedFilterBusy">
            <option [ngValue]="null">– Custom Filter –</option>
            @for (f of savedFilters; track f.id) {
              <option [ngValue]="f.id">{{ f.name }}{{ f.projectName ? ' [' + f.projectName + ']' : '' }}</option>
            }
          </select>
          <button class="small" (click)="toggleSaveDialog()" [disabled]="savedFilterBusy">
            {{ showSaveDialog ? 'Cancel' : 'Save filter…' }}
          </button>
          @if (selectedFilter) {
            <button class="small" (click)="updateCurrentFilter()" [disabled]="!canSaveFilter(selectedFilter.name)">Update</button>
            <button class="small danger" (click)="deleteCurrentFilter()" [disabled]="savedFilterBusy">Delete</button>
          }
        </div>

        <div class="export-controls">
          <button type="button" class="small" [class.primary]="filtersExpanded" [attr.aria-expanded]="filtersExpanded" (click)="filtersExpanded = !filtersExpanded">
            <app-icon name="sliders" size="14" />
            <span>{{ filtersExpanded ? 'Hide filters' : 'Filters' }}</span>
            @if (activeFilterCount() > 0) {
              <span class="filter-count-pill">{{ activeFilterCount() }}</span>
            }
          </button>
          <button class="small" (click)="export('csv')" [disabled]="exporting">
            <app-icon name="download" size="14" />
            <span>CSV</span>
          </button>
          <button class="small" (click)="export('excel')" [disabled]="exporting">
            <app-icon name="download" size="14" />
            <span>Excel</span>
          </button>
        </div>
      </div>

      <div class="saved-filter-feedback" aria-live="polite">
        @if (savedFiltersLoading) { <span class="muted">Loading saved filters…</span> }
        @else if (!savedFilters.length && !savedFilterError) { <span class="muted">No saved filters yet.</span> }
        @if (savedFilterError) { <span class="saved-filter-error">{{ savedFilterError }}</span> }
      </div>

      <!-- Save Filter Inline Dialog -->
      @if (showSaveDialog) {
        <div class="save-filter-inline">
          <div class="grow">
            <label>Filter name</label>
            <input [(ngModel)]="newFilterName" maxlength="64" placeholder="e.g. High Priority Open" [disabled]="savedFilterBusy">
          </div>
          <div class="dialog-buttons">
            <button class="primary small" (click)="saveFilter()" [disabled]="!canSaveFilter()">{{ savedFilterBusy ? 'Saving…' : 'Save' }}</button>
            <button class="small" (click)="showSaveDialog = false" [disabled]="savedFilterBusy">Cancel</button>
          </div>
        </div>
      }

      <!-- Advanced search modes -->
      @if (filtersExpanded) {
      <div class="advanced-search-head">
        <div>
          <strong>Search mode</strong>
          <span class="muted">Build conditions visually or write a Jira-style query.</span>
        </div>
        <div class="mode-switch" role="group" aria-label="Search mode">
          <button type="button" class="small" [class.primary]="searchMode === 'basic'" (click)="searchMode = 'basic'">Basic</button>
          <button type="button" class="small" [class.primary]="searchMode === 'builder'" (click)="searchMode = 'builder'">Query builder</button>
          <button type="button" class="small" [class.primary]="searchMode === 'jql'" (click)="searchMode = 'jql'">Advanced query</button>
        </div>
      </div>

      @if (searchMode === 'builder') {
        <div class="query-builder">
          <div class="query-builder-title">
            <div><strong>Visual query builder</strong><p class="muted">Add conditions to narrow down matching issues.</p></div>
            <button type="button" class="small" (click)="addCondition()">＋ Add condition</button>
          </div>
          @for (condition of advancedConditions; track condition.id; let idx = $index) {
            <div class="condition-row">
              @if (idx > 0) {
                <select aria-label="Condition logic" [(ngModel)]="condition.join" class="logic-select">
                  <option value="AND">AND</option><option value="OR">OR</option>
                </select>
              } @else { <span class="logic-label">WHERE</span> }
              <select [(ngModel)]="condition.field" (ngModelChange)="onConditionFieldChange(condition)" aria-label="Field">
                @for (field of advancedFields; track field.value) { <option [value]="field.value">{{ field.label }}</option> }
              </select>
              <select [(ngModel)]="condition.operator" aria-label="Operator">
                <option value="=">is</option><option value="IN">is one of</option><option value="~">contains</option>
              </select>
              <input [(ngModel)]="condition.value" aria-label="Value" [placeholder]="condition.field === 'summary' ? 'Text to find' : 'Value'">
              <button type="button" class="small danger" (click)="removeCondition(condition.id)" [disabled]="advancedConditions.length === 1" aria-label="Remove condition">×</button>
            </div>
          }
          <div class="query-builder-footer">
            <span class="muted">Conditions are combined in the order shown. Use AND for narrower results and OR for alternatives.</span>
            <button type="button" class="primary small" (click)="applyVisualQuery()">Run query</button>
          </div>
          @if (advancedError) { <p class="query-error">{{ advancedError }}</p> }
        </div>
      }

      @if (searchMode === 'jql') {
        <div class="jql-editor">
          <label for="advanced-query">Advanced query</label>
          <textarea id="advanced-query" [(ngModel)]="advancedQuery" rows="3" spellcheck="false" placeholder='status = "In Progress" AND priority = "High"'></textarea>
          <div class="query-builder-footer">
            <span class="muted">Fields: status, priority, severity, assignee, reporter, category, tag, summary. Example: status IN ("New", "Assigned") AND priority = "High"</span>
            <button type="button" class="primary small" (click)="applyTextQuery()">Run query</button>
          </div>
          @if (advancedError) { <p class="query-error">{{ advancedError }}</p> }
        </div>
      }

      <!-- Detailed Filters Grid -->
      @if (searchMode === 'basic') {
      <div class="filter-inputs-grid">
        <div class="grow search-input-col">
          <label>Search text or ID</label>
          <div class="input-with-icon">
            <app-icon name="search" size="15" extraClass="input-icon" />
            <input [(ngModel)]="q" (keyup.enter)="reload()" placeholder="Summary, description, notes...">
          </div>
        </div>

        <!-- Status Filter Dropdown -->
        <div class="msel">
          <label>Status</label>
          <details #statusMenu>
            <summary>{{ statusSummary() }}</summary>
            <div class="menu">
              @for (o of auth.options('status'); track o.value) {
                <label class="opt">
                  <input type="checkbox" [checked]="statuses.includes(o.value)" (change)="toggleStatus(o.value)">
                  <span class="chip s{{ o.value }}">{{ o.label }}</span>
                </label>
              }
              <div class="menu-footer">
                <a href="#" (click)="statuses = []; $event.preventDefault()">Clear all</a>
              </div>
            </div>
          </details>
        </div>

        <div>
          <label>Priority</label>
          <select [(ngModel)]="priority">
            <option [ngValue]="null">Any</option>
            @for (o of auth.options('priority'); track o.value) {
              <option [ngValue]="o.value">{{ o.label }}</option>
            }
          </select>
        </div>

        <div>
          <label>Severity</label>
          <select [(ngModel)]="severity">
            <option [ngValue]="null">Any</option>
            @for (o of auth.options('severity'); track o.value) {
              <option [ngValue]="o.value">{{ o.label }}</option>
            }
          </select>
        </div>

        <div>
          <label>Tag</label>
          <input [(ngModel)]="tag" (keyup.enter)="reload()" style="width:110px" placeholder="Any tag">
        </div>

        @if (reporters.length) {
          <div>
            <label>Reporter</label>
            <select [(ngModel)]="reporterId">
              <option [ngValue]="null">Anyone</option>
              @for (u of reporters; track u.id) {
                <option [ngValue]="u.id">{{ u.username }}</option>
              }
            </select>
          </div>
        } @else if (reporterId) {
          <div>
            <label>Reporter</label>
            <span class="tag">#{{ reporterId }} <a href="#" (click)="reporterId = null; $event.preventDefault()">×</a></span>
          </div>
        }

        @if (auth.projectId()) {
          <div>
            <label>Category</label>
            <select [(ngModel)]="categoryId">
              <option [ngValue]="null">Any</option>
              @for (c of categories; track c.id) {
                <option [ngValue]="c.id">{{ c.name }}</option>
              }
            </select>
          </div>

          <div>
            <label>Assigned to</label>
            <select [(ngModel)]="handlerId">
              <option [ngValue]="null">Anyone</option>
              <option [ngValue]="0">[Unassigned]</option>
              @for (u of handlers; track u.id) {
                <option [ngValue]="u.id">{{ u.username }}</option>
              }
            </select>
          </div>
        }

        <div class="filter-actions-col">
          <label class="checkbox-label hide-closed-label">
            <input type="checkbox" [(ngModel)]="hideClosed">
            <span>Hide closed</span>
          </label>
          <div class="btn-group">
            <button class="primary" (click)="reload()">Apply</button>
            <button (click)="reset()">Reset</button>
          </div>
        </div>
      </div>
      }
      }
    </div>

    <!-- Bulk Action Bar -->
    @if (selectedIds.length) {
      <app-bulk-bar [ids]="selectedIds" [projectId]="auth.projectId()" [categories]="categories" [handlers]="handlers"
                    (done)="load()" (cleared)="selectedIds = []" />
    }

    <!-- Modern Data Table -->
    <div class="panel table-panel">
      <div class="table-responsive">
        <table>
          <thead>
            <tr>
              <th style="width: 38px" class="col-check">
                <input type="checkbox" [checked]="allSelected()" (change)="toggleAll()" title="Select all on this page">
              </th>
              <th class="sortable col-id" (click)="sort('id')">ID{{ arrow('id') }}</th>
              @if (!auth.projectId()) { <th>Project</th> }
              <th>Category</th>
              <th class="sortable" (click)="sort('severity')">Severity{{ arrow('severity') }}</th>
              <th class="sortable" (click)="sort('priority')">Priority{{ arrow('priority') }}</th>
              <th class="sortable" (click)="sort('status')">Status{{ arrow('status') }}</th>
              <th class="sortable col-updated" (click)="sort('lastUpdated')">Updated{{ arrow('lastUpdated') }}</th>
              <th class="sortable col-summary" (click)="sort('summary')">Summary{{ arrow('summary') }}</th>
              <th>Assigned</th>
            </tr>
          </thead>
          <tbody>
            @for (i of items; track i.id) {
              <tr class="clickable" [routerLink]="['/issues', i.id]">
                <td class="col-check" (click)="$event.stopPropagation()">
                  <input type="checkbox" [checked]="isSel(i.id)" (change)="toggle(i.id)">
                </td>
                <td class="nowrap col-id">
                  <span class="id-link">#{{ i.id.toString().padStart(6, '0') }}</span>
                  @if (i.viewState === 50) { <span title="Private issue" class="private-badge">🔒</span> }
                </td>
                @if (!auth.projectId()) { <td class="col-proj">{{ i.projectName }}</td> }
                <td class="col-cat">{{ i.category || '–' }}</td>
                <td>{{ auth.label('severity', i.severity) }}</td>
                <td>{{ auth.label('priority', i.priority) }}</td>
                <td>
                  <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
                  @if (i.status >= 80) {
                    <span class="muted resolution-text">({{ auth.label('resolution', i.resolution) }})</span>
                  }
                </td>
                <td class="nowrap col-updated">{{ i.lastUpdated | date:'yyyy-MM-dd' }}</td>
                <td class="col-summary">
                  <span class="summary-text" [title]="i.summary">{{ i.summary }}</span>
                </td>
                <td class="col-assignee">
                  @if (i.handler?.username) {
                    <div class="user-pill">
                      <span class="user-mini-avatar">{{ i.handler!.username.slice(0, 1).toUpperCase() }}</span>
                      <span>{{ i.handler!.username }}</span>
                    </div>
                  } @else {
                    <span class="muted">–</span>
                  }
                </td>
              </tr>
            } @empty {
              <tr>
                <td colspan="10" class="empty-table-state">
                  <app-icon name="bug" size="24" extraClass="empty-icon" />
                  <p>No issues found matching your current filter criteria.</p>
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>

      <!-- Modern Pagination Controls -->
      <div class="pagination-footer">
        <span class="pagination-info">Showing page {{ page + 1 }} of {{ pages }} ({{ total }} total issues)</span>
        <div class="pagination-buttons">
          <button class="small" (click)="go(page - 1)" [disabled]="page === 0">‹ Previous</button>
          <button class="small" (click)="go(page + 1)" [disabled]="page + 1 >= pages">Next ›</button>
        </div>
      </div>
    </div>

  </div>
  `,
  styles: [`
    .issue-list-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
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
      display: flex;
      align-items: center;
      gap: 10px;
    }

    .total-count-badge {
      font-size: 13px;
      font-weight: 600;
      padding: 2px 8px;
      border-radius: var(--radius-full);
      background-color: var(--bg-surface-alt);
      color: var(--text-muted);
      border: 1px solid var(--border);
    }

    .page-subtitle {
      color: var(--text-muted);
      font-size: 13.5px;
      margin: 0;
    }

    .btn-create {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      background: var(--primary);
      color: #fff;
      padding: 8px 16px;
      border-radius: var(--radius-sm);
      font-weight: 600;
      font-size: 13.5px;
      box-shadow: 0 1px 2px rgba(37, 99, 235, 0.2);
    }
    .btn-create:hover {
      background: var(--primary-hover);
      color: #fff;
      text-decoration: none;
    }

    /* Filter Panel */
    .filter-panel {
      padding: 16px;
      margin-bottom: 0;
    }

    .filter-top-bar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 12px;
      padding-bottom: 14px;
      margin-bottom: 14px;
      border-bottom: 1px solid var(--border-subtle);
    }

    .saved-filter-controls {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }

    .filter-icon {
      color: var(--text-muted);
    }

    .filter-select {
      width: auto;
      min-width: 200px;
      height: 32px;
      font-size: 13px;
    }

    .export-controls {
      display: flex;
      gap: 8px;
    }

    .saved-filter-feedback {
      display: flex;
      gap: 12px;
      flex-wrap: wrap;
      font-size: 12px;
      margin: -5px 0 10px;
    }

    .saved-filter-error {
      color: var(--danger, #b91c1c);
    }

    .save-filter-inline {
      display: flex;
      align-items: flex-end;
      gap: 12px;
      margin-bottom: 14px;
      padding: 12px 14px;
      background: var(--info-bg);
      border: 1px solid var(--info-border);
      border-radius: var(--radius-sm);
      flex-wrap: wrap;
    }

    .checkbox-label {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 400;
      font-size: 13px;
      color: var(--text-main);
      cursor: pointer;
      margin-bottom: 0;
    }

    .dialog-buttons {
      display: flex;
      gap: 6px;
    }

    .filter-inputs-grid {
      display: flex;
      gap: 12px;
      flex-wrap: wrap;
      align-items: flex-end;
    }

    .search-input-col {
      min-width: 220px;
    }

    .input-with-icon {
      position: relative;
      display: flex;
      align-items: center;
    }

    .input-icon {
      position: absolute;
      left: 10px;
      color: var(--text-subtle);
      pointer-events: none;
    }

    .input-with-icon input {
      padding-left: 32px;
    }

    .menu-footer {
      margin-top: 8px;
      padding-top: 6px;
      border-top: 1px solid var(--border-subtle);
      font-size: 12px;
    }

    .filter-actions-col {
      display: flex;
      align-items: center;
      gap: 12px;
      margin-left: auto;
    }

    .hide-closed-label {
      white-space: nowrap;
    }

    .btn-group {
      display: flex;
      gap: 6px;
    }

    .advanced-search-head, .query-builder-title, .query-builder-footer { display:flex; align-items:center; justify-content:space-between; gap:12px; flex-wrap:wrap; }
    .advanced-search-head { padding: 4px 0 14px; border-bottom:1px solid var(--border-subtle); margin-bottom:14px; }
    .advanced-search-head > div:first-child { display:flex; flex-direction:column; gap:3px; }
    .advanced-search-head .muted, .query-builder-title p { margin:0; font-size:12px; }
    .mode-switch { display:flex; gap:6px; }
    .query-builder, .jql-editor { border:1px solid var(--border); background:var(--bg-surface-alt); border-radius:var(--radius-sm); padding:14px; margin-bottom:14px; }
    .query-builder-title { margin-bottom:12px; }
    .query-builder-title p { margin-top:3px; }
    .condition-row { display:grid; grid-template-columns:78px minmax(120px,1fr) minmax(105px,.8fr) minmax(150px,1.4fr) 32px; gap:8px; align-items:center; margin:8px 0; }
    .condition-row:first-of-type { grid-template-columns:78px minmax(120px,1fr) minmax(105px,.8fr) minmax(150px,1.4fr) 32px; }
    .condition-row select, .condition-row input { min-width:0; width:100%; }
    .logic-label { font-size:11px; color:var(--text-muted); font-weight:700; padding-left:8px; }
    .logic-select { font-weight:700; }
    .query-builder-footer { border-top:1px solid var(--border-subtle); padding-top:12px; margin-top:12px; }
    .query-builder-footer .muted { font-size:11px; max-width:75%; }
    .jql-editor textarea { width:100%; font-family:ui-monospace, SFMono-Regular, Menlo, monospace; font-size:13px; margin-top:6px; }
    .query-error { color:var(--danger, #b91c1c); margin:8px 0 0; font-size:12px; }
    @media (max-width: 760px) { .condition-row { grid-template-columns:1fr 1fr; } .condition-row .logic-label, .condition-row .logic-select { grid-column:1/-1; } .query-builder-footer .muted { max-width:100%; } }

    /* Table Panel */
    .table-panel {
      padding: 0;
      margin-bottom: 0;
      overflow: hidden;
    }

    .table-responsive {
      overflow-x: auto;
    }

    .col-check {
      text-align: center;
      padding-left: 14px;
      padding-right: 6px;
    }

    .col-id {
      font-family: monospace;
      font-size: 12px;
      font-weight: 600;
    }

    .id-link {
      color: var(--primary);
    }

    .private-badge {
      font-size: 11px;
      margin-left: 3px;
    }

    .col-summary {
      max-width: 340px;
    }

    .summary-text {
      display: block;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-weight: 500;
    }

    .resolution-text {
      font-size: 11px;
      margin-left: 4px;
    }

    .user-pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-size: 12.5px;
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

    .empty-table-state {
      text-align: center;
      padding: 40px 16px;
      color: var(--text-muted);
    }
    .empty-icon {
      color: var(--text-subtle);
      margin-bottom: 8px;
    }
    .empty-table-state p {
      margin: 0;
      font-size: 13.5px;
    }

    /* Pagination Footer */
    .pagination-footer {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 12px 18px;
      background: var(--bg-surface);
      border-top: 1px solid var(--border);
    }

    .pagination-info {
      font-size: 12.5px;
      color: var(--text-muted);
    }

    .pagination-buttons {
      display: flex;
      gap: 8px;
    }

    .filter-count-pill {
      display: inline-flex; align-items: center; justify-content: center;
      min-width: 18px; height: 18px; padding: 0 5px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary-text); font-size: 11px; font-weight: 700;
    }
    button.primary .filter-count-pill { background: rgba(255,255,255,.22); color: #fff; }
    @media (max-width: 900px) {
      .filter-top-bar { flex-direction: column; align-items: stretch; }
      .saved-filter-controls, .export-controls { flex-wrap: wrap; }
      .pagination-footer { flex-direction: column; gap: 10px; align-items: flex-start; }
    }
  `]
})
export class IssueListComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  items: IssueSummary[] = [];
  total = 0;
  page = 0;
  size = 25;
  error = '';
  q = '';
  statuses: number[] = [];
  tag = '';
  reporterId: number | null = null;
  reporters: UserRef[] = [];
  priority: number | null = null;
  severity: number | null = null;
  categoryId: number | null = null;
  handlerId: number | null = null;
  hideClosed = true;
  sortBy = 'lastUpdated';
  dir = 'desc';
  categories: CategoryView[] = [];
  handlers: UserRef[] = [];

  savedFilters: SavedFilterView[] = [];
  savedFiltersLoading = false;
  savedFilterBusy = false;
  savedFilterError = '';
  selectedFilterId: number | null = null;
  showSaveDialog = false;
  newFilterName = '';
  exporting = false;
  searchMode: 'basic' | 'builder' | 'jql' = 'basic';
  filtersExpanded = false;
  advancedQuery = '';
  advancedError = '';
  backendAdvanced = '';
  advancedFields = [
    { value: 'status', label: 'Status' }, { value: 'priority', label: 'Priority' },
    { value: 'severity', label: 'Severity' }, { value: 'assignee', label: 'Assignee' },
    { value: 'reporter', label: 'Reporter' }, { value: 'category', label: 'Category' },
    { value: 'tag', label: 'Tag' }, { value: 'summary', label: 'Summary' }
  ];
  private conditionSequence = 1;
  advancedConditions: Array<{ id: number; field: string; operator: string; value: string; join: 'AND' | 'OR' }> = [
    { id: 1, field: 'status', operator: '=', value: '', join: 'AND' }
  ];

  selectedIds: number[] = [];
  isSel(id: number) { return this.selectedIds.includes(id); }
  toggle(id: number) { this.selectedIds = this.isSel(id) ? this.selectedIds.filter(x => x !== id) : [...this.selectedIds, id]; }
  allSelected() { return this.items.length > 0 && this.items.every(i => this.isSel(i.id)); }
  toggleAll() { this.selectedIds = this.allSelected() ? [] : this.items.map(i => i.id); }

  get pages() { return Math.max(1, Math.ceil(this.total / this.size)); }

  get selectedFilter(): SavedFilterView | undefined {
    return this.savedFilters.find(f => f.id === this.selectedFilterId);
  }

  canSaveFilter(name = this.newFilterName): boolean { return canSubmitSavedFilter(name, this.savedFilterBusy); }

  constructor() {
    const qp = this.route.snapshot.queryParamMap;
    const st = qp.getAll('status').map(Number).filter(n => !isNaN(n));
    if (st.length) { this.statuses = st; this.hideClosed = false; }
    if (qp.get('tag')) this.tag = qp.get('tag')!;
    if (qp.get('reporterId')) this.reporterId = Number(qp.get('reporterId'));
    if (qp.get('q')) this.q = qp.get('q')!;
    this.api.userLookup().subscribe({ next: u => this.reporters = u, error: () => {} });

    effect(() => {
      const pid = this.auth.projectId();
      untracked(() => {
        this.categoryId = null; this.handlerId = null; this.categories = []; this.handlers = [];
        if (pid) {
          this.api.categories(pid).subscribe(c => this.categories = c);
          this.api.assignable(pid).subscribe(u => this.handlers = u);
        }
        this.loadSavedFilters();
        this.page = 0; this.load();
      });
    });
  }

  activeFilterCount(): number {
    let n = 0;
    if (this.q.trim()) n++;
    if (this.statuses.length) n++;
    if (this.priority !== null) n++;
    if (this.severity !== null) n++;
    if (this.tag.trim()) n++;
    if (this.reporterId !== null) n++;
    if (this.categoryId !== null) n++;
    if (this.handlerId !== null) n++;
    if (!this.hideClosed) n++;
    return n;
  }

  loadSavedFilters() {
    this.savedFiltersLoading = true;
    this.savedFilterError = '';
    this.api.savedFilters(this.auth.projectId()).subscribe({
      next: fs => {
        this.savedFilters = fs;
        if (this.selectedFilterId && !fs.some(f => f.id === this.selectedFilterId)) this.selectedFilterId = null;
        this.savedFiltersLoading = false;
      },
      error: e => {
        this.savedFiltersLoading = false;
        this.savedFilterError = errMsg(e);
      }
    });
  }

  onSelectSavedFilter(id: number | null) {
    this.selectedFilterId = id;
    if (!id) return;
    const f = this.savedFilters.find(x => x.id === id);
    if (!f || !f.criteria) return;
    const c = restoreFilterCriteria(f.criteria);
    this.q = c.q ?? '';
    this.statuses = c.status ? [...c.status] : [];
    this.reporterId = c.reporterId ?? null;
    this.tag = c.tag ?? '';
    this.priority = c.priority ?? null;
    this.severity = c.severity ?? null;
    this.categoryId = c.categoryId ?? null;
    this.handlerId = c.handlerId ?? null;
    this.hideClosed = c.hideClosed ?? true;
    if (c.sortBy) this.sortBy = c.sortBy;
    if (c.dir) this.dir = c.dir;
    this.page = 0;
    this.load();
  }

  toggleSaveDialog() {
    this.showSaveDialog = !this.showSaveDialog;
    if (this.showSaveDialog && !this.newFilterName) {
      this.newFilterName = 'Filter ' + new Date().toISOString().slice(0, 10);
    }
  }

  saveFilter() {
    if (!this.canSaveFilter()) return;
    this.savedFilterBusy = true;
    this.savedFilterError = '';
    this.api.createFilter(buildSavedFilterForm(this.newFilterName, this.auth.projectId(), this.criteria())).subscribe({
      next: saved => {
        this.savedFilterBusy = false;
        this.showSaveDialog = false;
        this.newFilterName = '';
        this.selectedFilterId = saved.id;
        this.loadSavedFilters();
      },
      error: e => {
        this.savedFilterBusy = false;
        this.savedFilterError = errMsg(e);
      }
    });
  }

  updateCurrentFilter() {
    const selected = this.selectedFilter;
    if (!selected || !this.canSaveFilter(selected.name)) return;
    this.savedFilterBusy = true;
    this.savedFilterError = '';
    this.api.updateFilter(selected.id, buildSavedFilterForm(selected.name, this.auth.projectId(), this.criteria())).subscribe({
      next: () => {
        this.savedFilterBusy = false;
        this.loadSavedFilters();
      },
      error: e => {
        this.savedFilterBusy = false;
        this.savedFilterError = errMsg(e);
      }
    });
  }

  deleteCurrentFilter() {
    if (!this.selectedFilterId || this.savedFilterBusy) return;
    if (!confirm('Delete saved filter "' + (this.selectedFilter?.name || '') + '"?')) return;
    this.savedFilterBusy = true;
    this.savedFilterError = '';
    this.api.deleteFilter(this.selectedFilterId).subscribe({
      next: () => {
        this.savedFilterBusy = false;
        this.selectedFilterId = null;
        this.loadSavedFilters();
      },
      error: e => {
        this.savedFilterBusy = false;
        this.savedFilterError = errMsg(e);
      }
    });
  }

  export(type: 'csv' | 'excel') {
    this.exporting = true;
    const q: IssueQuery = this.criteria();
    const call = type === 'csv' ? this.api.exportCsv(q) : this.api.exportExcel(q);
    call.subscribe({
      next: blob => {
        this.exporting = false;
        const ext = type === 'csv' ? 'csv' : 'xls';
        const filename = `issues_${new Date().toISOString().slice(0, 10)}.${ext}`;
        const url = window.URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = filename;
        a.click();
        window.URL.revokeObjectURL(url);
      },
      error: e => {
        this.exporting = false;
        this.error = errMsg(e);
      }
    });
  }

  addCondition() {
    this.advancedConditions = [...this.advancedConditions, { id: ++this.conditionSequence, field: 'status', operator: '=', value: '', join: 'AND' }];
  }

  removeCondition(id: number) { this.advancedConditions = this.advancedConditions.filter(c => c.id !== id); }
  onConditionFieldChange(condition: { field: string; operator: string }) { if (condition.field !== 'summary' && condition.operator === '~') condition.operator = '='; }

  applyVisualQuery() {
    this.advancedError = '';
    const valid = this.advancedConditions.filter(c => c.value.trim());
    if (!valid.length) { this.advancedError = 'Add at least one condition with a value.'; return; }
    const normalized: Array<{ field: string; operator: string; value: string; join: 'AND' | 'OR' }> = [];
    for (const c of valid) {
      let value = c.value.trim();
      if (c.field === 'status') {
        const parts = value.split(',').map(x => x.trim()).filter(Boolean);
        const ids: number[] = [];
        for (const part of parts) {
          const match = this.auth.options('status').find(x => x.label.toLowerCase() === part.toLowerCase() || String(x.value) === part);
          if (!match) { this.advancedError = `Unknown status: ${part}`; return; }
          ids.push(match.value);
        }
        value = ids.join(',');
      } else if (c.field === 'priority' || c.field === 'severity') {
        const match = this.auth.options(c.field).find(x => x.label.toLowerCase() === value.toLowerCase() || String(x.value) === value);
        if (!match) { this.advancedError = `Unknown ${c.field}: ${value}`; return; }
        value = String(match.value);
      } else if (c.field === 'reporter' || c.field === 'assignee') {
        const users = c.field === 'reporter' ? this.reporters : this.handlers;
        const user = users.find(u => u.username.toLowerCase() === value.toLowerCase() || String(u.id) === value);
        if (!user) { this.advancedError = `Unknown ${c.field}: ${value}`; return; }
        value = String(user.id);
      } else if (c.field === 'category') {
        const cat = this.categories.find(x => x.name.toLowerCase() === value.toLowerCase() || String(x.id) === value);
        if (!cat) { this.advancedError = `Unknown category: ${value}`; return; }
        value = String(cat.id);
      }
      normalized.push({ field: c.field, operator: c.operator, value, join: c.join });
    }
    this.q = ''; this.statuses = []; this.tag = ''; this.reporterId = null;
    this.priority = this.severity = this.categoryId = this.handlerId = null;
    this.hideClosed = false;
    this.backendAdvanced = JSON.stringify(normalized);
    this.reload();
  }

  applyTextQuery() {
    this.advancedError = '';
    const tokens = this.advancedQuery.split(/\s+(AND|OR)\s+/i).map(x => x.trim()).filter(Boolean);
    if (!tokens.length) { this.advancedError = 'Enter a query, for example: status = "In Progress" AND priority = "High"'; return; }
    this.advancedConditions = [];
    let join: 'AND' | 'OR' = 'AND';
    for (let i = 0; i < tokens.length; i++) {
      if (/^(AND|OR)$/i.test(tokens[i])) { join = tokens[i].toUpperCase() as 'AND' | 'OR'; continue; }
      const clause = tokens[i];
      const m = clause.match(/^([a-zA-Z]+)\s*(=|!=|~|IN)\s*(.+)$/i);
      if (!m) { this.advancedError = `Invalid clause: ${clause}`; return; }
      const field = m[1].toLowerCase();
      const operator = m[2].toUpperCase();
      if (!this.advancedFields.some(f => f.value === field)) { this.advancedError = `Unknown field: ${field}`; return; }
      if (operator === 'IN' && field !== 'status') { this.advancedError = 'IN is currently supported for status only.'; return; }
      if (operator === '~' && field !== 'summary' && field !== 'tag') { this.advancedError = `Operator ~ is not supported for ${field}.`; return; }
      const value = m[3].trim().replace(/^(["'])(.*)\1$/, '$2');
      this.advancedConditions.push({ id: ++this.conditionSequence, field, operator, value, join });
      join = 'AND';
    }
    this.searchMode = 'builder';
    this.applyVisualQuery();
  }

  private resetCriteriaOnly() {
    this.q = ''; this.statuses = []; this.tag = ''; this.backendAdvanced = ''; this.advancedQuery = ''; this.reporterId = null;
    this.priority = this.severity = this.categoryId = this.handlerId = null;
    this.hideClosed = false;
  }

  load() {
    this.api.issues({ ...this.criteria(), page: this.page, size: this.size }).subscribe({
      next: r => { this.items = r.items; this.total = r.total; this.error = ''; this.selectedIds = []; },
      error: e => this.error = errMsg(e)
    });
  }

  private criteria(): FilterCriteria {
    return {
      projectId: this.auth.projectId(),
      status: [...this.statuses],
      handlerId: this.handlerId,
      reporterId: this.reporterId,
      priority: this.priority,
      severity: this.severity,
      categoryId: this.categoryId,
      q: this.q,
      tag: this.tag.trim() || undefined,
      hideClosed: this.hideClosed,
      sortBy: this.sortBy,
      dir: this.dir,
      advanced: this.backendAdvanced || undefined
    };
  }

  toggleStatus(v: number) {
    this.statuses = this.statuses.includes(v) ? this.statuses.filter(x => x !== v) : [...this.statuses, v];
  }

  statusSummary() {
    if (!this.statuses.length) return 'Any status';
    return this.statuses.length <= 2
      ? this.statuses.map(s => this.auth.label('status', s)).join(', ')
      : `${this.statuses.length} selected`;
  }

  reload() { this.page = 0; this.load(); }

  reset() {
    this.selectedFilterId = null;
    this.q = ''; this.statuses = []; this.tag = ''; this.backendAdvanced = ''; this.advancedQuery = '';
    this.priority = this.severity = this.categoryId = this.handlerId = this.reporterId = null;
    this.hideClosed = true;
    this.reload();
  }

  go(p: number) { this.page = Math.max(0, p); this.load(); }

  sort(f: string) {
    if (this.sortBy === f) {
      this.dir = this.dir === 'asc' ? 'desc' : 'asc';
    } else {
      this.sortBy = f;
      this.dir = 'desc';
    }
    this.reload();
  }

  arrow(f: string) {
    return this.sortBy === f ? (this.dir === 'asc' ? ' ▲' : ' ▼') : '';
  }
}
