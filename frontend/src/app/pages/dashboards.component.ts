import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import {
  ACCESS, DashboardShareForm, DashboardView, DashboardWidgetView, UserRef, WidgetCatalogItem,
  WidgetDataResponse, WidgetForm
} from '../core/models';
import { hasProjectRole } from '../core/project-access.logic';
import { EChartComponent } from '../shared/echart.component';
import { IconComponent } from '../shared/icon.component';
import {
  buildChartOption, buildWidgetForm, chartTypeFor, defaultWidgetBuilder, hasChartData,
  layoutItems, moveItem, nextWidgetPosition, resizeWidgetDimensions, WidgetBuilderState
} from './project-features.logic';

/** Phase 11: Azure DevOps-style custom dashboards, reusable query widgets and ECharts rendering. */
@Component({
  selector: 'app-dashboards',
  standalone: true,
  imports: [FormsModule, RouterLink, DatePipe, IconComponent, EChartComponent],
  template: `
  <div class="dashboards-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Custom Dashboards
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">Build saved dashboards with reusable widgets backed by the safe filter engine.</p>
      </div>
      <div class="header-actions">
        @if (selected) {
          <button class="small" (click)="showDashboardList = !showDashboardList"
                  [attr.aria-expanded]="showDashboardList" aria-controls="dashboard-list">
            {{ showDashboardList ? 'Hide dashboard list' : 'Show dashboard list' }}
          </button>
        }
        @if (projectId) {
          <button class="small" [disabled]="loading" (click)="reload()">
            <app-icon name="refresh-cw" size="14" /> Refresh
          </button>
        }
      </div>
    </div>

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="layout-dashboard" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Dashboards are project-scoped. Pick a project in the top project switcher.</div>
      </div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }

      <div class="mobile-dash-bar panel">
        <label class="mobile-dash-pick">Dashboard
          <select [ngModel]="selectedId" (ngModelChange)="onMobileSelect($event)">
            @for (d of dashboards; track d.id) {
              <option [ngValue]="d.id">{{ d.name }} ({{ d.widgetCount }})</option>
            }
          </select>
        </label>
        <button class="small primary" (click)="startCreate()">+ New</button>
      </div>

      <div class="dashboard-layout" [class.list-collapsed]="!showDashboardList">
        <aside id="dashboard-list" class="panel dash-list"
               [class.mobile-creating]="showCreate" [class.mobile-open]="showDashboardList">
          <div class="panel-header">
            <h2>Dashboards</h2>
            <button class="small" (click)="startCreate()">+ New</button>
          </div>
          @if (loadingDashboards) {
            <div class="loading-row"><span class="spinner spinner-dark"></span> Loading.</div>
          } @else if (!dashboards.length) {
            <div class="empty-state small-empty">No dashboards yet. Create one from scratch or a template.</div>
          } @else {
            <div class="dash-items">
              @for (d of dashboards; track d.id) {
                <button class="dash-item" [class.active]="selectedId === d.id" (click)="select(d)">
                  <span class="dash-name">{{ d.name }}</span>
                  <span class="dash-meta">
                    @if (d.isDefault) { <span class="badge">default</span> }
                    <span>{{ d.widgetCount }} widget(s)</span>
                  </span>
                </button>
              }
            </div>
          }

          @if (showCreate) {
            <div class="create-box">
              <h3>{{ editingId ? 'Rename dashboard' : 'New dashboard' }}</h3>
              <label>Name <input [(ngModel)]="form.name" maxlength="128" placeholder="Delivery overview" /></label>
              <label>Description <textarea rows="2" [(ngModel)]="form.description" maxlength="2000"></textarea></label>
              @if (!editingId) {
                <label>Template
                  <select [(ngModel)]="form.templateKey">
                    <option [ngValue]="null">Blank dashboard</option>
                    @for (t of templates; track t['key']) {
                      <option [ngValue]="t['key']">{{ t['name'] }} - {{ t['description'] }}</option>
                    }
                  </select>
                </label>
              }
              <label>Visibility
                <select [(ngModel)]="form.visibility">
                  <option value="PRIVATE">Private</option>
                  <option value="PROJECT" [disabled]="!canShareProjectDashboard()">Project (Reporter access required)</option>
                </select>
              </label>
              <div class="form-actions">
                <button class="primary" [disabled]="busy || !form.name.trim() || (form.visibility === 'PROJECT' && !canShareProjectDashboard())" (click)="saveDashboard()">
                  {{ editingId ? 'Save' : 'Create' }}
                </button>
                <button (click)="showCreate = false">Cancel</button>
              </div>
              @if (templates.length && !editingId && form.templateKey) {
                <div class="hint">The template widgets are created automatically.</div>
              }
            </div>
          }
        </aside>

        <section class="dash-detail">
          @if (selected) {
            <div class="panel dash-toolbar">
              <div>
                <h2>{{ selected.name }}</h2>
                <div class="muted">{{ selected.description || 'No description' }} · {{ selected.visibility }} · owner {{ selected.owner?.username || 'system' }}</div>
              </div>
              <div class="toolbar-actions">
                @if (selected.canEdit) {
                  <button class="small" (click)="startEdit(selected)">Edit</button>
                  <button class="small" (click)="addWidget()">+ Add widget</button>
                  <button class="small" (click)="duplicate(selected)">Duplicate</button>
                  @if (!selected.isDefault) { <button class="small" (click)="makeDefault(selected)">Set default</button> }
                  <button class="small" (click)="toggleShares(selected)">Share</button>
                }
                @if (selected.canEdit || selected.isDefault) {
                  <button class="small" (click)="toggleShares(selected, true)">Sharing</button>
                }
                @if (selected.canDelete) {
                  <button class="small danger" (click)="removeDashboard(selected)">Delete</button>
                }
                <button class="small" (click)="reloadWidgetData()" [disabled]="loadingWidgets">Refresh data</button>
              </div>
            </div>

            @if (showShares) {
              <div class="panel share-panel">
                <div class="panel-header">
                  <h2>Sharing</h2>
                  <button class="small" (click)="showShares = false">Close</button>
                </div>
                <div class="share-row">
                  <select [(ngModel)]="shareUserId">
                    <option [ngValue]="null">Select user</option>
                    @for (u of users; track u.id) {
                      @if (u.id !== selected.owner?.id) {
                        <option [ngValue]="u.id">{{ u.realname || u.username }} ({{ u.username }})</option>
                      }
                    }
                  </select>
                  <select [(ngModel)]="shareCanEdit">
                    <option [ngValue]="false">View only</option>
                    <option [ngValue]="true">Can edit</option>
                  </select>
                  <button class="small primary" [disabled]="!shareUserId || busy" (click)="addShare()">Add share</button>
                </div>
                @for (s of selected.shares; track s.id) {
                  <div class="share-item">
                    <span>{{ s.user.realname || s.user.username }} ({{ s.user.username }})</span>
                    <span class="badge">{{ s.canEdit ? 'can edit' : 'view' }}</span>
                    <button class="small danger" (click)="removeShare(s.user.id)">Remove</button>
                  </div>
                } @empty {
                  <div class="muted">This dashboard is not shared with anyone yet.</div>
                }
              </div>
            }

            @if (showWidgetForm) {
              <div class="panel widget-form">
                <div class="panel-header">
                  <h2>{{ editingWidgetId ? 'Edit widget' : 'Add widget' }}</h2>
                  <button class="small" (click)="showWidgetForm = false">Close</button>
                </div>
                <div class="form-grid">
                  <label>Catalog widget
                    <select [(ngModel)]="builder.catalogKey" (ngModelChange)="applyCatalog($event)">
                      @for (c of catalog; track c.key) {
                        <option [ngValue]="c.key">{{ c.label }} ({{ c.category }})</option>
                      }
                    </select>
                  </label>
                  <label>Title <input [(ngModel)]="builder.title" maxlength="128" /></label>
                  <label>Visualization
                    <select [(ngModel)]="builder.visualization">
                      @for (v of visualizations; track v) { <option [ngValue]="v">{{ v }}</option> }
                    </select>
                  </label>
                  <label>Group by
                    <select [(ngModel)]="builder.groupBy">
                      <option value="">None (KPI)</option>
                      @for (g of groupOptions; track g) { <option [ngValue]="g">{{ g }}</option> }
                    </select>
                  </label>
                  <label>Metric
                    <select [(ngModel)]="builder.metric">
                      <option value="count">Count</option>
                      <option value="storyPoints">Story points</option>
                      <option value="avgStoryPoints">Average story points</option>
                    </select>
                  </label>
                  <label>Date range
                    <select [(ngModel)]="builder.dateRange">
                      @for (r of dateRanges; track r) { <option [ngValue]="r">{{ r }}</option> }
                    </select>
                  </label>
                  <label>Search text <input [(ngModel)]="builder.searchText" placeholder="Summary/description" /></label>
                  <label>Labels (comma separated) <input [(ngModel)]="builder.labels" placeholder="urgent, backend" /></label>
                  <label>Release <input [(ngModel)]="builder.release" placeholder="1.0" /></label>
                  <label>Age min days <input type="number" min="0" [(ngModel)]="builder.ageMinDays" /></label>
                  <label>Age max days <input type="number" min="0" [(ngModel)]="builder.ageMaxDays" /></label>
                  <label>Story points min <input type="number" min="0" [(ngModel)]="builder.storyPointsMin" /></label>
                  <label>Story points max <input type="number" min="0" [(ngModel)]="builder.storyPointsMax" /></label>
                </div>
                <div class="multi-field">
                  <span class="field-label">Issue types</span>
                  <div class="chip-checks">
                    @for (o of auth.options('issueType'); track o.value) {
                      <label class="check-chip"><input type="checkbox" [checked]="builder.issueTypes.includes(o.value)" (change)="toggleNumber(builder.issueTypes, o.value)" /> {{ o.label }}</label>
                    }
                  </div>
                </div>
                <div class="multi-field">
                  <span class="field-label">Statuses</span>
                  <div class="chip-checks">
                    @for (o of auth.options('status'); track o.value) {
                      <label class="check-chip"><input type="checkbox" [checked]="builder.statuses.includes(o.value)" (change)="toggleNumber(builder.statuses, o.value)" /> {{ o.label }}</label>
                    }
                  </div>
                </div>
                <div class="multi-field">
                  <span class="field-label">Priorities</span>
                  <div class="chip-checks">
                    @for (o of auth.options('priority'); track o.value) {
                      <label class="check-chip"><input type="checkbox" [checked]="builder.priorities.includes(o.value)" (change)="toggleNumber(builder.priorities, o.value)" /> {{ o.label }}</label>
                    }
                  </div>
                </div>
                <div class="form-actions">
                  <button class="primary" [disabled]="busy" (click)="saveWidget()">{{ editingWidgetId ? 'Save widget' : 'Add widget' }}</button>
                  <button (click)="previewQuery()" [disabled]="previewLoading">Preview query</button>
                </div>
                @if (previewResult) {
                  <div class="query-preview">
                    <strong>{{ previewResult.count }}</strong> matching issue(s) ·
                    @for (g of previewResult.groups.slice(0, 8); track g.key) {
                      <span class="badge">{{ g.label || g.key }}: {{ g.count }}</span>
                    }
                    @if (previewResult.warning) { <span class="muted"> {{ previewResult.warning }}</span> }
                  </div>
                }
                @if (previewError) { <div class="err">{{ previewError }}</div> }
              </div>
            }

            @if (loadingWidgets) {
              <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading widgets.</div>
            } @else if (!widgets.length) {
              <div class="panel empty-state">
                <app-icon name="bar-chart-2" size="30" />
                <div class="empty-title">No widgets on this dashboard</div>
                @if (selected.canEdit) {
                  <button class="small primary" (click)="addWidget()">Add your first widget</button>
                }
              </div>
            } @else {
              <div class="widget-grid">
                @for (w of widgets; track w.id; let idx = $index) {
                  <article class="panel widget-card" [class.drag-over]="dragOverIndex === idx"
                           [style.grid-column]="'span ' + widgetWidth(w)"
                           [style.height.px]="widgetCardHeight(w)"
                           (dragover)="onWidgetDragOver($event, idx)" (dragleave)="clearDragOver(idx)"
                           (drop)="dropWidget($event, idx)">
                    <div class="widget-header">
                      <div>
                        <h3>{{ w.title }}</h3>
                        <span class="muted">{{ w.widgetType }} · {{ w.visualization }} · {{ w.query?.['hideClosed'] ? 'open only' : 'all states' }}</span>
                      </div>
                      @if (selected.canEdit) {
                        <div class="widget-actions">
                          <button class="icon-small drag-handle" title="Drag to reorder" aria-label="Drag to reorder widget"
                                  draggable="true" [disabled]="layoutSaving"
                                  (dragstart)="startWidgetDrag($event, idx)" (dragend)="endWidgetDrag()">⠿</button>
                          <div class="widget-size-control" aria-label="Widget width">
                            <span>W</span>
                            <button class="icon-small" title="Narrower" aria-label="Narrower widget"
                                    [disabled]="layoutSaving || widgetWidth(w) <= 3" (click)="resizeWidget(w, -1, 0)">−</button>
                            <span>{{ widgetWidth(w) }}/12</span>
                            <button class="icon-small" title="Wider" aria-label="Wider widget"
                                    [disabled]="layoutSaving || widgetWidth(w) >= 12" (click)="resizeWidget(w, 1, 0)">+</button>
                          </div>
                          <div class="widget-size-control" aria-label="Widget height">
                            <span>H</span>
                            <button class="icon-small" title="Shorter" aria-label="Shorter widget"
                                    [disabled]="layoutSaving || widgetHeight(w) <= 3" (click)="resizeWidget(w, 0, -1)">−</button>
                            <span>{{ widgetHeight(w) }}</span>
                            <button class="icon-small" title="Taller" aria-label="Taller widget"
                                    [disabled]="layoutSaving || widgetHeight(w) >= 12" (click)="resizeWidget(w, 0, 1)">+</button>
                          </div>
                          <button class="icon-small" title="Move up" aria-label="Move widget up"
                                  [disabled]="idx === 0 || layoutSaving" (click)="moveWidget(idx, -1)">↑</button>
                          <button class="icon-small" title="Move down" aria-label="Move widget down"
                                  [disabled]="idx === widgets.length - 1 || layoutSaving" (click)="moveWidget(idx, 1)">↓</button>
                          <button class="icon-small" title="Edit" (click)="editWidget(w)">✎</button>
                          <button class="icon-small danger" title="Delete" (click)="removeWidget(w)">✕</button>
                        </div>
                      }
                    </div>

                    <div class="widget-body">
                      @if (dataLoading[w.id]) {
                        <div class="loading-row small"><span class="spinner spinner-dark"></span> Loading.</div>
                      } @else if (widgetErrors[w.id]) {
                        <div class="err small">{{ widgetErrors[w.id] }}</div>
                      } @else {
                        @let data = widgetData[w.id];
                        @if (!hasData(data)) {
                          <div class="empty-state small-empty">
                            No matching issues.
                            @if (data?.warning) { <div class="muted">{{ data?.warning }}</div> }
                          </div>
                        } @else if (chartType(w) === 'table') {
                          <div class="table-wrap">
                            <table class="data-table">
                              <thead>
                                <tr>
                                  @for (col of (data?.columns?.length ? data!.columns : defaultColumns); track col) {
                                    <th>{{ columnLabel(col) }}</th>
                                  }
                                </tr>
                              </thead>
                              <tbody>
                                @for (row of data?.rows ?? []; track row.id) {
                                  <tr>
                                    @for (col of (data?.columns?.length ? data!.columns : defaultColumns); track col) {
                                      <td>
                                        @if (col === 'summary') {
                                          <a [routerLink]="['/issues', row.id]">{{ row.summary }}</a>
                                        } @else {
                                          {{ cellValue(row, col) }}
                                        }
                                      </td>
                                    }
                                  </tr>
                                }
                              </tbody>
                            </table>
                          </div>
                        } @else if (chartType(w) === 'kpi') {
                          <div class="kpi-value-big">{{ data?.value ?? data?.total ?? 0 }}</div>
                          <div class="muted center">total visible issues</div>
                        } @else {
                          <app-echart [option]="chartOption(w, data)" [height]="chartHeight(w)"></app-echart>
                          @if (data?.groups?.length) {
                            <div class="legend-list">
                              @for (g of data!.groups; track g.key) {
                                <span class="legend-item"><span class="dot"></span>{{ g.label || g.key }} <strong>{{ g.count }}</strong></span>
                              }
                            </div>
                          }
                        }
                      }
                    </div>
                  </article>
                }
              </div>
            }
          } @else if (!loadingDashboards) {
            <div class="panel empty-state">
              <app-icon name="layout-dashboard" size="30" />
              <div class="empty-title">No dashboard selected</div>
              <div class="muted">Choose a dashboard on the left or create a new one.</div>
            </div>
          }
        </section>
      </div>
    }
  </div>
  `,
  styles: [`
    .dashboards-page { display: flex; flex-direction: column; gap: 6px; }
    .mobile-dash-bar { display: none; align-items: flex-end; justify-content: space-between; gap: 10px; padding: 10px 12px; margin-bottom: 10px; }
    .mobile-dash-pick { flex: 1; min-width: 0; margin: 0; }
    .dashboard-layout { display: grid; grid-template-columns: 250px minmax(0, 1fr); gap: 16px; align-items: start; }
    .dashboard-layout.list-collapsed { grid-template-columns: minmax(0, 1fr); }
    .dashboard-layout.list-collapsed .dash-list { display: none; }
    .dash-detail { min-width: 0; }
    @media (max-width: 900px) {
      .mobile-dash-bar { display: flex; }
      .dashboard-layout { grid-template-columns: 1fr; }
      .dash-list { position: static !important; max-height: none !important; display: none; }
      .dash-list.mobile-creating, .dash-list.mobile-open { display: block; }
    }
    .dash-list { position: sticky; top: calc(var(--header-height) + 12px); max-height: calc(100vh - 100px); overflow: auto; }
    .dash-items { display: flex; flex-direction: column; gap: 6px; }
    .dash-item { display: flex; flex-direction: column; align-items: flex-start; gap: 3px; width: 100%; text-align: left; padding: 10px 12px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); cursor: pointer; }
    .dash-item:hover { background: var(--bg-hover); }
    .dash-item.active { border-color: var(--primary); background: var(--primary-light); color: var(--primary-text); }
    .dash-name { font-weight: 600; }
    .dash-meta { display: flex; gap: 6px; align-items: center; font-size: 12px; color: var(--text-muted); }
    .create-box { margin-top: 14px; padding-top: 14px; border-top: 1px solid var(--border); display: flex; flex-direction: column; gap: 10px; }
    .create-box label, .form-grid label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    .create-box input, .create-box select, .create-box textarea, .form-grid input, .form-grid select, .share-row select { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 13px; }
    .form-actions { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 8px; }
    .dash-toolbar { display: flex; justify-content: space-between; gap: 14px; flex-wrap: wrap; align-items: flex-start; }
    .toolbar-actions { display: flex; gap: 6px; flex-wrap: wrap; }
    .danger { color: var(--danger); }
    .share-panel { display: flex; flex-direction: column; gap: 10px; }
    .share-row { display: flex; gap: 8px; flex-wrap: wrap; align-items: center; }
    .share-item { display: flex; gap: 10px; align-items: center; padding: 6px 0; border-bottom: 1px solid var(--border-subtle); }
    .form-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(190px, 1fr)); gap: 12px; }
    .multi-field { margin-top: 12px; }
    .field-label { font-size: 12px; color: var(--text-muted); display: block; margin-bottom: 5px; }
    .chip-checks { display: flex; flex-wrap: wrap; gap: 6px; }
    .check-chip { display: inline-flex; align-items: center; gap: 4px; padding: 4px 8px; border: 1px solid var(--border); border-radius: 999px; font-size: 12px; background: var(--bg-surface-alt); cursor: pointer; }
    .query-preview { margin-top: 10px; padding: 10px; border: 1px dashed var(--border); border-radius: var(--radius-sm); display: flex; flex-wrap: wrap; gap: 8px; align-items: center; }
    .widget-grid { display: grid; grid-template-columns: repeat(12, minmax(0, 1fr)); grid-auto-rows: auto; gap: 16px; }
    .widget-card { min-width: 0; margin-bottom: 0; display: flex; flex-direction: column; overflow: hidden; }
    .widget-card.drag-over { outline: 2px dashed var(--primary); outline-offset: 2px; }
    .widget-body { min-height: 0; flex: 1; overflow: auto; }
    @media (max-width: 1100px) { .widget-card { grid-column: span 12 !important; } }
    .widget-header { display: flex; justify-content: space-between; gap: 10px; align-items: flex-start; margin-bottom: 8px; }
    .widget-header h3 { margin: 0; }
    .widget-actions { display: flex; gap: 4px; align-items: center; flex-wrap: wrap; justify-content: flex-end; }
    .widget-size-control { display: inline-flex; gap: 3px; align-items: center; font-size: 11px; color: var(--text-muted); }
    .widget-size-control .icon-small { width: 22px; height: 22px; }
    .drag-handle { cursor: grab; }
    .drag-handle:active { cursor: grabbing; }
    .icon-small { width: 26px; height: 26px; padding: 0; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); cursor: pointer; }
    .icon-small:disabled { opacity: .4; cursor: default; }
    .kpi-value-big { font-size: 42px; font-weight: 700; text-align: center; color: var(--primary); padding: 18px 0 4px; }
    .center { text-align: center; }
    .legend-list { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 8px; font-size: 12px; color: var(--text-muted); }
    .legend-item { display: inline-flex; gap: 4px; align-items: center; }
    .dot { width: 8px; height: 8px; border-radius: 50%; background: var(--primary); display: inline-block; }
    .table-wrap { overflow-x: auto; }
    .data-table { width: 100%; border-collapse: collapse; font-size: 12px; }
    .data-table th, .data-table td { text-align: left; padding: 7px 8px; border-bottom: 1px solid var(--border-subtle); white-space: nowrap; }
    .data-table th { color: var(--text-muted); font-weight: 600; }
    .data-table td:last-child { white-space: normal; }
    .badge { display: inline-block; padding: 1px 7px; border-radius: 999px; background: var(--bg-surface-alt); border: 1px solid var(--border); font-size: 11px; color: var(--text-muted); }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .small-empty { padding: 16px; font-size: 12px; }
    .loading-row.small { padding: 16px; }
    .hint { font-size: 12px; color: var(--text-muted); }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
  `]
})
export class DashboardsComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  projectId: number | null = null;
  dashboards: DashboardView[] = [];
  selected: DashboardView | null = null;
  selectedId: number | null = null;
  widgets: DashboardWidgetView[] = [];
  widgetData: Record<number, WidgetDataResponse | null> = {};
  dataLoading: Record<number, boolean> = {};
  widgetErrors: Record<number, string> = {};
  catalog: WidgetCatalogItem[] = [];
  templates: Record<string, any>[] = [];
  users: UserRef[] = [];

  loadingDashboards = false;
  loadingWidgets = false;
  loading = false;
  busy = false;
  error = '';
  message = '';

  showCreate = false;
  showDashboardList = true;
  editingId: number | null = null;
  form = { name: '', description: '', visibility: 'PRIVATE', templateKey: null as string | null };

  showWidgetForm = false;
  editingWidgetId: number | null = null;
  builder: WidgetBuilderState = defaultWidgetBuilder();
  previewResult: { count: number; groups: { key: string; label: string; count: number }[]; warning: string | null } | null = null;
  previewError = '';
  previewLoading = false;

  showShares = false;
  shareUserId: number | null = null;
  shareCanEdit = false;
  layoutSaving = false;
  draggedWidgetIndex: number | null = null;
  dragOverIndex: number | null = null;

  readonly visualizations = ['KPI', 'BAR', 'HORIZONTAL_BAR', 'STACKED_BAR', 'PIE', 'DONUT', 'LINE', 'AREA', 'TABLE', 'TREND'];
  readonly groupOptions = ['status', 'priority', 'severity', 'issueType', 'resolution', 'assignee', 'reporter', 'category', 'storyPoints', 'agingLevel', 'statusCategory', 'createdDay', 'createdMonth', 'resolvedDay', 'resolvedMonth'];
  readonly dateRanges = ['all', 'today', '7d', '30d', '90d', '12m'];
  readonly defaultColumns = ['id', 'issueType', 'status', 'priority', 'summary', 'handler', 'lastUpdated'];

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      if (pid !== this.projectId) {
        this.projectId = pid;
        if (pid) this.loadAll();
      }
    });
  }

  reload(): void { if (this.projectId) this.loadAll(); }

  private loadAll(): void {
    const pid = this.projectId;
    if (!pid) return;
    this.error = '';
    this.loadingDashboards = true;
    this.loading = true;
    this.api.dashboards(pid).subscribe({
      next: list => {
        this.dashboards = list;
        this.loadingDashboards = false;
        this.loading = false;
        const keep = this.dashboards.find(d => d.id === this.selectedId) ?? this.dashboards.find(d => d.isDefault) ?? this.dashboards[0];
        if (keep) this.select(keep); else { this.selected = null; this.selectedId = null; this.widgets = []; }
      },
      error: e => { this.error = errMsg(e); this.loadingDashboards = false; this.loading = false; }
    });
    this.api.widgetCatalog().subscribe({ next: c => { this.catalog = c; if (!this.builder.catalogKey) this.builder = defaultWidgetBuilder(c); }, error: () => {} });
    this.api.dashboardTemplates(pid).subscribe({ next: t => this.templates = t, error: () => {} });
    this.api.userLookup().subscribe({ next: u => this.users = u, error: () => {} });
  }

  onMobileSelect(id: number | null): void {
    const found = this.dashboards.find(d => d.id === id);
    if (found) this.select(found);
  }

  select(d: DashboardView): void {
    this.selected = d;
    this.selectedId = d.id;
    this.showShares = false;
    this.showWidgetForm = false;
    this.loadWidgets();
  }

  startCreate(): void {
    this.showCreate = true;
    this.editingId = null;
    this.form = { name: '', description: '', visibility: 'PRIVATE', templateKey: null };
  }

  startEdit(d: DashboardView): void {
    this.showCreate = true;
    this.editingId = d.id;
    this.form = { name: d.name, description: d.description || '', visibility: d.visibility, templateKey: d.templateKey };
  }

  canShareProjectDashboard(): boolean {
    return this.auth.isAdmin() || hasProjectRole(this.auth.currentProject()?.myAccess, ACCESS.REPORTER);
  }

  saveDashboard(): void {
    if (!this.projectId || !this.form.name.trim()) return;
    if (this.form.visibility === 'PROJECT' && !this.canShareProjectDashboard()) {
      this.error = 'Reporter access is required to publish a project dashboard.';
      return;
    }
    this.busy = true; this.error = '';
    const req = this.editingId
      ? this.api.updateDashboard(this.editingId, { name: this.form.name.trim(), description: this.form.description,
          visibility: this.form.visibility, templateKey: this.form.templateKey })
      : this.api.createDashboard(this.projectId, { name: this.form.name.trim(), description: this.form.description,
          visibility: this.form.visibility, templateKey: this.form.templateKey });
    req.subscribe({
      next: d => {
        this.busy = false; this.showCreate = false; this.message = this.editingId ? 'Dashboard updated.' : 'Dashboard created.';
        this.editingId = null;
        this.loadAll();
        this.select(d);
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  duplicate(d: DashboardView): void {
    if (!this.projectId) return;
    this.busy = true;
    this.api.duplicateDashboard(d.id, this.projectId).subscribe({
      next: copy => { this.busy = false; this.message = 'Dashboard duplicated.'; this.loadAll(); this.select(copy); },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  makeDefault(d: DashboardView): void {
    this.api.setDefaultDashboard(d.id, true).subscribe({
      next: updated => { this.selected = updated; this.message = 'Set as default dashboard.'; this.loadAll(); },
      error: e => this.error = errMsg(e)
    });
  }

  removeDashboard(d: DashboardView): void {
    if (!confirm(`Delete dashboard "${d.name}" and its widgets?`)) return;
    this.api.deleteDashboard(d.id).subscribe({
      next: () => { this.selected = null; this.selectedId = null; this.message = 'Dashboard deleted.'; this.loadAll(); },
      error: e => this.error = errMsg(e)
    });
  }

  toggleShares(d: DashboardView, onlyOpen = false): void {
    this.showShares = onlyOpen ? true : !this.showShares;
  }

  addShare(): void {
    if (!this.selected || !this.shareUserId) return;
    const existing = this.selected.shares.filter(s => s.user.id !== this.shareUserId);
    const forms: DashboardShareForm[] = [
      ...existing.map(s => ({ userId: s.user.id, accessLevel: s.accessLevel, canEdit: s.canEdit })),
      { userId: this.shareUserId, accessLevel: 10, canEdit: this.shareCanEdit }
    ];
    this.api.updateDashboardShares(this.selected.id, forms).subscribe({
      next: d => { this.selected = d; this.shareUserId = null; this.message = 'Sharing updated.'; this.refreshList(d); },
      error: e => this.error = errMsg(e)
    });
  }

  removeShare(userId: number): void {
    if (!this.selected) return;
    const forms: DashboardShareForm[] = this.selected.shares
      .filter(s => s.user.id !== userId)
      .map(s => ({ userId: s.user.id, accessLevel: s.accessLevel, canEdit: s.canEdit }));
    this.api.updateDashboardShares(this.selected.id, forms).subscribe({
      next: d => { this.selected = d; this.message = 'Sharing updated.'; this.refreshList(d); },
      error: e => this.error = errMsg(e)
    });
  }

  private refreshList(d: DashboardView): void {
    this.dashboards = this.dashboards.map(x => x.id === d.id ? d : x);
  }

  loadWidgets(): void {
    if (!this.selected) return;
    const dashId = this.selected.id;
    this.loadingWidgets = true;
    this.widgetData = {}; this.widgetErrors = {}; this.dataLoading = {};
    this.api.dashboardWidgets(dashId).subscribe({
      next: ws => {
        this.widgets = [...ws].sort((a, b) => (a.position ?? 0) - (b.position ?? 0));
        this.loadingWidgets = false;
        for (const w of this.widgets) this.loadWidgetData(w);
      },
      error: e => { this.loadingWidgets = false; this.error = errMsg(e); }
    });
  }

  loadWidgetData(w: DashboardWidgetView): void {
    if (!this.selected) return;
    this.dataLoading = { ...this.dataLoading, [w.id]: true };
    const errs = { ...this.widgetErrors }; delete errs[w.id]; this.widgetErrors = errs;
    this.api.dashboardWidgetData(this.selected.id, w.id).subscribe({
      next: d => {
        this.widgetData = { ...this.widgetData, [w.id]: d };
        this.dataLoading = { ...this.dataLoading, [w.id]: false };
      },
      error: e => {
        this.dataLoading = { ...this.dataLoading, [w.id]: false };
        this.widgetErrors = { ...this.widgetErrors, [w.id]: errMsg(e) };
      }
    });
  }

  reloadWidgetData(): void { for (const w of this.widgets) this.loadWidgetData(w); }

  addWidget(): void {
    if (!this.catalog.length) {
      this.api.widgetCatalog().subscribe({ next: c => { this.catalog = c; this.openWidgetForm(); }, error: e => this.error = errMsg(e) });
      return;
    }
    this.openWidgetForm();
  }

  private openWidgetForm(): void {
    this.showWidgetForm = true;
    this.editingWidgetId = null;
    this.builder = defaultWidgetBuilder(this.catalog);
    this.previewResult = null; this.previewError = '';
  }

  applyCatalog(key: string): void {
    const c = this.catalog.find(x => x.key === key);
    if (!c) return;
    const q = c.defaultQuery ?? {};
    const cfg = c.defaultConfig ?? {};
    this.builder = {
      ...defaultWidgetBuilder(this.catalog),
      catalogKey: c.key,
      widgetType: c.widgetType,
      title: c.label,
      visualization: c.visualization,
      groupBy: String(cfg['groupBy'] ?? ''),
      metric: String(cfg['metric'] ?? 'count'),
      dateRange: String(cfg['dateRange'] ?? 'all'),
      issueTypes: Array.isArray(q['issueTypes']) ? [...q['issueTypes']] : [],
      statuses: Array.isArray(q['status']) ? [...q['status']] : []
    };
  }

  editWidget(w: DashboardWidgetView): void {
    this.showWidgetForm = true;
    this.editingWidgetId = w.id;
    this.previewResult = null; this.previewError = '';
    const q = w.query ?? {};
    const cfg = w.config ?? {};
    this.builder = {
      catalogKey: '',
      widgetType: w.widgetType,
      title: w.title,
      visualization: w.visualization,
      groupBy: String(cfg['groupBy'] ?? q['groupBy'] ?? ''),
      metric: String(cfg['metric'] ?? q['metric'] ?? 'count'),
      dateRange: String(cfg['dateRange'] ?? q['dateRange'] ?? 'all'),
      issueTypes: Array.isArray(q['issueTypes']) ? [...q['issueTypes']] : q['issueType'] ? [Number(q['issueType'])] : [],
      statuses: Array.isArray(q['status']) ? [...q['status']] : [],
      priorities: Array.isArray(q['priorities']) ? [...q['priorities']] : q['priority'] ? [Number(q['priority'])] : [],
      severities: Array.isArray(q['severities']) ? [...q['severities']] : q['severity'] ? [Number(q['severity'])] : [],
      assignees: null,
      labels: Array.isArray(q['labels']) ? q['labels'].join(', ') : '',
      searchText: String(q['q'] ?? ''),
      ageMinDays: q['ageMinDays'] ?? null,
      ageMaxDays: q['ageMaxDays'] ?? null,
      storyPointsMin: q['storyPointsMin'] ?? null,
      storyPointsMax: q['storyPointsMax'] ?? null,
      release: String(q['release'] ?? '')
    };
  }

  toggleNumber(list: number[], value: number): void {
    const i = list.indexOf(value);
    if (i >= 0) list.splice(i, 1); else list.push(value);
  }

  previewQuery(): void {
    if (!this.projectId) return;
    this.previewLoading = true; this.previewError = '';
    this.api.queryPreview(this.projectId, {
      criteria: buildWidgetQueryForPreview(this.builder, this.projectId),
      groupBy: this.builder.groupBy || undefined,
      metric: this.builder.metric,
      dateRange: this.builder.dateRange === 'all' ? undefined : this.builder.dateRange,
      size: 5
    }).subscribe({
      next: r => { this.previewLoading = false; this.previewResult = { count: r.count, groups: r.groups, warning: r.warning }; },
      error: e => { this.previewLoading = false; this.previewError = errMsg(e); }
    });
  }

  saveWidget(): void {
    if (!this.selected || !this.projectId) return;
    this.busy = true; this.error = '';
    const baseForm = buildWidgetForm(this.builder, this.projectId);
    const form: WidgetForm = this.editingWidgetId
      ? baseForm
      : { ...baseForm, position: nextWidgetPosition(this.widgets) };
    const req = this.editingWidgetId
      ? this.api.updateWidget(this.editingWidgetId, form)
      : this.api.createWidget(this.selected.id, form);
    req.subscribe({
      next: () => {
        this.busy = false; this.showWidgetForm = false; this.editingWidgetId = null;
        this.message = 'Widget saved.';
        this.loadWidgets();
        this.refreshDashboardMeta();
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }

  removeWidget(w: DashboardWidgetView): void {
    if (!confirm(`Delete widget "${w.title}"?`)) return;
    this.api.deleteWidget(w.id).subscribe({
      next: () => { this.message = 'Widget deleted.'; this.loadWidgets(); this.refreshDashboardMeta(); },
      error: e => this.error = errMsg(e)
    });
  }

  moveWidget(index: number, delta: number): void {
    if (!this.selected || this.layoutSaving) return;
    const next = moveItem(this.widgets, index, delta);
    const changed = next.some((w, i) => w.id !== this.widgets[i].id);
    if (!changed) return;
    this.persistWidgetLayout(next, 'Widget order updated.');
  }

  resizeWidget(widget: DashboardWidgetView, widthDelta: number, heightDelta: number): void {
    if (!this.selected || this.layoutSaving) return;
    const dimensions = resizeWidgetDimensions(
      this.widgetWidth(widget), this.widgetHeight(widget), widthDelta, heightDelta
    );
    if (dimensions.width === this.widgetWidth(widget) && dimensions.height === this.widgetHeight(widget)) return;
    const next = this.widgets.map(w => w.id === widget.id ? { ...w, ...dimensions } : w);
    this.persistWidgetLayout(next, 'Widget size updated.');
  }

  widgetWidth(widget: DashboardWidgetView): number {
    return Math.max(3, Math.min(12, Number(widget.width) || 6));
  }

  widgetHeight(widget: DashboardWidgetView): number {
    return Math.max(3, Math.min(12, Number(widget.height) || 5));
  }

  widgetCardHeight(widget: DashboardWidgetView): number {
    return 240 + (this.widgetHeight(widget) - 3) * 40;
  }

  private persistWidgetLayout(widgets: DashboardWidgetView[], successMessage: string): void {
    if (!this.selected) return;
    const dashboardId = this.selected.id;
    this.widgets = widgets.map((widget, position) => ({ ...widget, position }));
    this.layoutSaving = true;
    this.api.updateDashboardLayout(dashboardId, layoutItems(this.widgets)).subscribe({
      next: () => { this.layoutSaving = false; this.message = successMessage; },
      error: e => { this.layoutSaving = false; this.error = errMsg(e); this.loadWidgets(); }
    });
  }

  startWidgetDrag(event: DragEvent, index: number): void {
    if (this.layoutSaving) {
      event.preventDefault();
      return;
    }
    this.draggedWidgetIndex = index;
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'move';
      event.dataTransfer.setData('text/plain', String(index));
    }
  }

  onWidgetDragOver(event: DragEvent, index: number): void {
    if (this.draggedWidgetIndex === null) return;
    event.preventDefault();
    this.dragOverIndex = index;
    if (event.dataTransfer) event.dataTransfer.dropEffect = 'move';
  }

  dropWidget(event: DragEvent, targetIndex: number): void {
    event.preventDefault();
    const storedIndex = event.dataTransfer?.getData('text/plain') ?? '';
    const sourceIndex = this.draggedWidgetIndex ?? (storedIndex ? Number(storedIndex) : Number.NaN);
    this.endWidgetDrag();
    if (!Number.isInteger(sourceIndex) || sourceIndex < 0 || sourceIndex >= this.widgets.length || this.layoutSaving) return;
    const next = moveItem(this.widgets, sourceIndex, targetIndex - sourceIndex);
    if (next.some((widget, index) => widget.id !== this.widgets[index].id))
      this.persistWidgetLayout(next, 'Widget order updated.');
  }

  endWidgetDrag(): void {
    this.draggedWidgetIndex = null;
    this.dragOverIndex = null;
  }

  clearDragOver(index: number): void {
    if (this.dragOverIndex === index) this.dragOverIndex = null;
  }

  private refreshDashboardMeta(): void {
    if (!this.selected) return;
    this.api.dashboard(this.selected.id).subscribe({
      next: d => { this.selected = d; this.dashboards = this.dashboards.map(x => x.id === d.id ? d : x); },
      error: () => {}
    });
  }

  chartType(w: DashboardWidgetView): string {
    if (w.widgetType === 'TABLE') return 'table';
    if (w.widgetType === 'KPI') return 'kpi';
    return chartTypeFor(w.visualization);
  }

  chartOption(w: DashboardWidgetView, data: WidgetDataResponse | null) {
    return buildChartOption(data, w.visualization, document.documentElement.getAttribute('data-theme') === 'dark');
  }

  hasData(data: WidgetDataResponse | null | undefined): boolean { return !!data && hasChartData(data); }

  chartHeight(w: DashboardWidgetView): number {
    return Math.max(120, this.widgetCardHeight(w) - 100);
  }

  columnLabel(col: string): string {
    const map: Record<string, string> = {
      id: 'ID', issueType: 'Type', status: 'Status', priority: 'Priority', severity: 'Severity',
      summary: 'Summary', handler: 'Assignee', reporter: 'Reporter', category: 'Category',
      lastUpdated: 'Updated', dateSubmitted: 'Created', storyPoints: 'Points', resolution: 'Resolution'
    };
    return map[col] ?? col;
  }

  cellValue(row: any, col: string): string {
    if (col === 'issueType') return this.auth.label('issueType', row.issueType);
    if (col === 'status') return this.auth.label('status', row.status);
    if (col === 'priority') return this.auth.label('priority', row.priority);
    if (col === 'severity') return this.auth.label('severity', row.severity);
    if (col === 'handler') return row.handler?.realname || row.handler?.username || 'Unassigned';
    if (col === 'reporter') return row.reporter?.realname || row.reporter?.username || '';
    if (col === 'lastUpdated' || col === 'dateSubmitted') return row[col] ? new Date(row[col]).toLocaleString() : '';
    return row[col] ?? '';
  }
}

// Local helper avoids circular typing issues in template-only preview.
function buildWidgetQueryForPreview(state: WidgetBuilderState, projectId: number): any {
  const q: Record<string, any> = { projectId };
  if (state.statuses.length) q['status'] = [...state.statuses];
  if (state.issueTypes.length) q['issueTypes'] = [...state.issueTypes];
  if (state.priorities.length) q['priorities'] = [...state.priorities];
  if (state.severities.length) q['severities'] = [...state.severities];
  if (state.searchText.trim()) q['q'] = state.searchText.trim();
  const labels = state.labels.split(',').map(s => s.trim()).filter(Boolean);
  if (labels.length) q['labels'] = labels;
  if (state.ageMinDays !== null && state.ageMinDays !== undefined) q['ageMinDays'] = Number(state.ageMinDays);
  if (state.ageMaxDays !== null && state.ageMaxDays !== undefined) q['ageMaxDays'] = Number(state.ageMaxDays);
  if (state.storyPointsMin !== null && state.storyPointsMin !== undefined) q['storyPointsMin'] = Number(state.storyPointsMin);
  if (state.storyPointsMax !== null && state.storyPointsMax !== undefined) q['storyPointsMax'] = Number(state.storyPointsMax);
  if (state.release.trim()) q['release'] = state.release.trim();
  return q;
}
