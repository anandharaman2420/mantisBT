import { Component, OnInit, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { EpicHierarchy, HierarchyNode, IssueSummary } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { statusClass, typeInfo } from './agile-ui';

interface FlatNode { node: HierarchyNode; depth: number; }

/** Complete Epic -> Story -> Task / Bug / Subtask tree. */
@Component({
  selector: 'app-agile-hierarchy',
  standalone: true,
  imports: [RouterLink, FormsModule, IconComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Issue Hierarchy</h1>
        <p class="page-subtitle">Epic → User Story → Task / Bug → Subtask, with status, assignee and story points.</p>
      </div>
      <div class="header-actions">
        <a routerLink="/agile/epics" class="btn-secondary"><app-icon name="map" size="16" /> Manage Epics</a>
      </div>
    </div>

    @if (error) {
      <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
    }

    <div class="panel selector-panel">
      <div class="selector-row">
        <label for="epic-select">Select epic</label>
        <select id="epic-select" [ngModel]="selectedId" (ngModelChange)="selectEpic($event)">
          @if (!epics.length) { <option [ngValue]="null">No epics available</option> }
          @for (e of epics; track e.id) {
            <option [ngValue]="e.id">#{{ e.id }} · {{ e.summary }}</option>
          }
        </select>
      </div>
    </div>

    @if (loading) {
      <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading hierarchy…</div>
    } @else if (!epics.length) {
      <div class="panel empty-state">
        <app-icon name="map" size="30" />
        <div class="empty-title">No epics yet</div>
        <div class="muted">Create an epic first; its stories, tasks and bugs will appear here.</div>
        <a routerLink="/agile/epics" class="btn-create"><app-icon name="plus-circle" size="16" /> New Epic</a>
      </div>
    } @else if (tree) {
      <div class="panel epic-card">
        <div class="epic-header">
          <span class="type-pill type-epic">EPIC</span>
          <a [routerLink]="['/issues', tree.id]" class="epic-title">#{{ tree.id }} · {{ tree.summary }}</a>
          <span class="chip" [class]="statusClass(tree.status)">{{ auth.label('status', tree.status) }}</span>
        </div>
        <div class="epic-facts">
          <span><span class="fact-label">Assignee</span> {{ tree.assignee?.realname || tree.assignee?.username || 'Unassigned' }}</span>
          <span><span class="fact-label">Points</span> {{ tree.storyPoints ?? '—' }}</span>
          <span><span class="fact-label">Start</span> {{ tree.startDate || '—' }}</span>
          <span><span class="fact-label">Due</span> {{ tree.dueDate || '—' }}</span>
        </div>
        @if (tree.acceptanceCriteria) {
          <div class="criteria"><span class="fact-label">Acceptance criteria</span><div class="pre">{{ tree.acceptanceCriteria }}</div></div>
        }
      </div>

      <div class="panel tree-panel">
        <div class="panel-header">
          <h2>Hierarchy</h2>
          <span class="panel-meta">{{ rows.length }} linked item{{ rows.length === 1 ? '' : 's' }}</span>
        </div>

        @if (!rows.length) {
          <div class="empty-state small">
            <app-icon name="tag" size="24" />
            <div class="muted">This epic has no user stories yet.</div>
            <a [routerLink]="['/agile/stories']" [queryParams]="{parentId: tree.id, epicId: tree.id}" class="btn-create small-btn">
              <app-icon name="plus-circle" size="15" /> Add User Story
            </a>
          </div>
        } @else {
          <div class="tree">
            @for (row of rows; track row.node.id) {
              <div class="tree-row" [style.padding-left.px]="14 + row.depth * 26">
                <span class="tree-guide" [style.width.px]="row.depth * 26"></span>
                <span class="type-pill" [class]="typeInfo(row.node.issueType).className">{{ typeInfo(row.node.issueType).short }}</span>
                <a [routerLink]="['/issues', row.node.id]" class="node-title">#{{ row.node.id }} · {{ row.node.summary }}</a>
                <span class="chip" [class]="statusClass(row.node.status)">{{ auth.label('status', row.node.status) }}</span>
                <span class="node-assignee">{{ row.node.assignee?.realname || row.node.assignee?.username || 'Unassigned' }}</span>
                <span class="node-points">{{ row.node.storyPoints ?? '—' }} pts</span>
                @if (row.node.issueType === 40) {
                  <a [routerLink]="['/agile/stories']" [queryParams]="{parentId: row.node.id, epicId: row.node.id}"
                     class="add-link">+ Story</a>
                }
                @if (row.node.issueType === 30) {
                  <a [routerLink]="['/agile/tasks']" [queryParams]="{parentId: row.node.id, epicId: row.node.epicId}"
                     class="add-link">+ Task</a>
                }
                @if (row.node.issueType === 30 || row.node.issueType === 20 || row.node.issueType === 10) {
                  <a [routerLink]="['/agile/subtasks']" [queryParams]="{parentId: row.node.id, epicId: row.node.epicId}"
                     class="add-link">+ Subtask</a>
                }
              </div>
            }
          </div>
        }
      </div>
    }
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 18px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; letter-spacing: -0.025em; margin: 0 0 4px; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0; }
    .btn-secondary { display: inline-flex; align-items: center; gap: 6px; padding: 8px 14px; border: 1px solid var(--border);
      border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font-weight: 500; font-size: 13px; }
    .btn-secondary:hover { background: var(--bg-hover); text-decoration: none; }
    .btn-create { display: inline-flex; align-items: center; gap: 6px; background: var(--primary); color: #fff;
      padding: 8px 16px; border-radius: var(--radius-sm); font-weight: 600; font-size: 13.5px; }
    .btn-create:hover { background: var(--primary-hover); color: #fff; text-decoration: none; }
    .small-btn { padding: 6px 12px; font-size: 12.5px; }
    .selector-panel { padding: 12px 16px; }
    .selector-row { display: flex; align-items: center; gap: 12px; }
    .selector-row label { margin: 0; white-space: nowrap; }
    .selector-row select { max-width: 520px; }
    .epic-card { display: flex; flex-direction: column; gap: 10px; }
    .epic-header { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .epic-title { font-size: 16px; font-weight: 700; color: var(--text-main); }
    .epic-title:hover { color: var(--primary); }
    .epic-facts { display: flex; gap: 22px; flex-wrap: wrap; font-size: 12.5px; color: var(--text-main); }
    .fact-label { color: var(--text-muted); font-weight: 600; margin-right: 4px; }
    .criteria { font-size: 12.5px; background: var(--bg-surface-alt); border: 1px solid var(--border);
      border-radius: var(--radius-sm); padding: 10px 12px; }
    .criteria .pre { margin-top: 4px; }
    .tree-panel { padding: 0; overflow: hidden; }
    .tree-panel .panel-header { padding: 14px 18px; margin: 0; }
    .panel-meta { color: var(--text-subtle); font-size: 12px; }
    .tree { padding: 6px 0 14px; }
    .tree-row { display: flex; align-items: center; gap: 8px; padding: 7px 14px; position: relative;
      border-bottom: 1px solid var(--border-subtle); flex-wrap: wrap; }
    .tree-row:last-child { border-bottom: 0; }
    .tree-row:hover { background: var(--bg-hover); }
    .tree-guide { display: inline-block; height: 22px; border-right: 1px solid var(--border);
      border-bottom: 1px solid var(--border); border-bottom-right-radius: 6px; opacity: .7; }
    .node-title { font-weight: 600; color: var(--text-main); font-size: 13px; }
    .node-title:hover { color: var(--primary); }
    .node-assignee { color: var(--text-muted); font-size: 12px; margin-left: auto; }
    .node-points { color: var(--text-muted); font-size: 12px; min-width: 48px; text-align: right; }
    .add-link { font-size: 11.5px; font-weight: 600; white-space: nowrap; }
    .type-pill { display: inline-flex; padding: 2px 8px; border-radius: var(--radius-full); font-size: 10.5px;
      font-weight: 700; letter-spacing: .04em; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .type-bug { background: rgba(239, 68, 68, .12); color: #b91c1c; }
    .type-subtask { background: rgba(100, 116, 139, .14); color: #475569; }
    .empty-state { display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 42px 18px;
      color: var(--text-muted); text-align: center; }
    .empty-state.small { padding: 26px 18px; }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted);
      border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
    @media (max-width: 800px) {
      .node-assignee { margin-left: 0; width: 100%; }
      .selector-row { flex-direction: column; align-items: stretch; }
      .selector-row select { max-width: none; }
    }
  `]
})
export class AgileHierarchyComponent implements OnInit {
  auth = inject(AuthService);
  private api = inject(ApiService);
  private route = inject(ActivatedRoute);
  private router = inject(Router);

  epics: IssueSummary[] = [];
  selectedId: number | null = null;
  tree: EpicHierarchy | null = null;
  rows: FlatNode[] = [];
  loading = false;
  error = '';

  readonly typeInfo = typeInfo;
  readonly statusClass = statusClass;

  ngOnInit() {
    const id = this.route.snapshot.paramMap.get('id');
    this.selectedId = id ? Number(id) : null;
    this.loadEpics();
  }

  loadEpics() {
    this.loading = true;
    this.api.agileList('epics', this.auth.projectId()).pipe(catchError(err => {
      this.error = err?.error?.message || 'Could not load epics.';
      return of([] as IssueSummary[]);
    })).subscribe(epics => {
      this.epics = epics;
      if (this.selectedId == null && epics.length) {
        this.selectedId = epics[0].id;
      }
      if (this.selectedId != null && !epics.some(e => e.id === this.selectedId)) {
        this.selectedId = epics.length ? epics[0].id : null;
      }
      if (this.selectedId != null) this.loadTree(this.selectedId);
      else this.loading = false;
    });
  }

  selectEpic(id: number | null) {
    this.selectedId = id;
    if (id == null) { this.tree = null; this.rows = []; return; }
    this.router.navigate(['/agile/hierarchy', id], { replaceUrl: true });
    this.loadTree(id);
  }

  loadTree(id: number) {
    this.loading = true;
    this.error = '';
    this.api.epicHierarchy(id).pipe(catchError(err => {
      this.error = err?.error?.message || 'Could not load this epic hierarchy.';
      return of(null);
    })).subscribe(tree => {
      this.tree = tree;
      this.rows = tree ? this.flatten(tree.children, 1) : [];
      this.loading = false;
    });
  }

  private flatten(nodes: HierarchyNode[], depth: number): FlatNode[] {
    const out: FlatNode[] = [];
    for (const node of nodes) {
      out.push({ node, depth });
      out.push(...this.flatten(node.children || [], depth + 1));
    }
    return out;
  }
}
