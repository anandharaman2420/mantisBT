import { Component, effect, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { IssueSummary } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { statusClass } from './agile-ui';

/** Agile overview: counts and quick entry points for the hierarchy pages. */
@Component({
  selector: 'app-agile-dashboard',
  standalone: true,
  imports: [RouterLink, IconComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Agile Dashboard
          @if (auth.currentProject()) {
            <span class="project-badge">{{ auth.currentProject()!.name }}</span>
          } @else {
            <span class="project-badge all">All Projects</span>
          }
        </h1>
        <p class="page-subtitle">Epics, user stories, tasks and bugs in one hierarchical view.</p>
      </div>
      <div class="header-actions">
        <a routerLink="/agile/epics" class="btn-create"><app-icon name="plus-circle" size="16" /> New Epic</a>
      </div>
    </div>

    <div class="guide-banner" role="note">
      <app-icon name="info" size="18" />
      <div>
        <strong>Reporting a defect?</strong>
        Use <a routerLink="/report">Report Issue</a> to create a Bug in this same backlog. A bug can optionally be
        linked to an Epic, User Story or Task, and all items appear together in
        <a routerLink="/issues">All Issues</a>.
      </div>
    </div>

    <div class="kpi-grid">
      <a routerLink="/agile/epics" class="kpi-card epic">
        <div class="kpi-top"><span class="kpi-label">Epics</span><span class="kpi-icon"><app-icon name="map" size="18" /></span></div>
        <div class="kpi-value">{{ counts.epics }}</div>
        <div class="kpi-footer">Large bodies of work</div>
      </a>
      <a routerLink="/agile/stories" class="kpi-card story">
        <div class="kpi-top"><span class="kpi-label">User Stories</span><span class="kpi-icon"><app-icon name="tag" size="18" /></span></div>
        <div class="kpi-value">{{ counts.stories }}</div>
        <div class="kpi-footer">Deliverable increments</div>
      </a>
      <a routerLink="/agile/tasks" class="kpi-card task">
        <div class="kpi-top"><span class="kpi-label">Tasks</span><span class="kpi-icon"><app-icon name="check-circle" size="18" /></span></div>
        <div class="kpi-value">{{ counts.tasks }}</div>
        <div class="kpi-footer">Implementation work</div>
      </a>
      <a routerLink="/agile/subtasks" class="kpi-card subtask">
        <div class="kpi-top"><span class="kpi-label">Subtasks</span><span class="kpi-icon"><app-icon name="git-pull-request" size="18" /></span></div>
        <div class="kpi-value">{{ counts.subtasks }}</div>
        <div class="kpi-footer">Small units of work</div>
      </a>
      <a routerLink="/issues" [queryParams]="{issueType: 10}" class="kpi-card bug">
        <div class="kpi-top"><span class="kpi-label">Bugs</span><span class="kpi-icon"><app-icon name="bug" size="18" /></span></div>
        <div class="kpi-value">{{ counts.bugs }}</div>
        <div class="kpi-footer">Defects in the backlog</div>
      </a>
    </div>

    <div class="agile-columns">
      <div class="panel">
        <div class="panel-header">
          <h2>Epics</h2>
          <a routerLink="/agile/epics" class="view-link">Manage epics</a>
        </div>
        @if (loading) {
          <div class="loading-row"><span class="spinner spinner-dark"></span> Loading…</div>
        } @else {
          @for (e of epics; track e.id) {
            <div class="epic-row">
              <div class="epic-main">
                <span class="type-pill type-epic">EPIC</span>
                <a [routerLink]="['/issues', e.id]" class="epic-title">{{ e.summary }}</a>
                <span class="chip" [class]="statusClass(e.status)">{{ auth.label('status', e.status) }}</span>
              </div>
              <div class="epic-meta">
                <span>{{ e.storyPoints ?? 0 }} pts</span>
                <a [routerLink]="['/agile/hierarchy', e.id]" class="view-link">View hierarchy →</a>
              </div>
            </div>
          } @empty {
            <div class="empty-state">
              <app-icon name="map" size="26" />
              <div class="empty-title">No epics yet</div>
              <div class="muted">Start by creating an epic, then add user stories below it.</div>
            </div>
          }
        }
      </div>

      <div class="panel">
        <div class="panel-header"><h2>Quick actions</h2></div>
        <div class="quick-list">
          @for (q of quickActions; track q.link) {
            <a [routerLink]="q.link" class="quick-item">
              <span class="quick-icon" [class]="q.className"><app-icon [name]="q.icon" size="18" /></span>
              <span class="quick-text"><span class="quick-title">{{ q.title }}</span><span class="quick-sub">{{ q.sub }}</span></span>
              <app-icon name="chevron-right" size="16" />
            </a>
          }
        </div>
      </div>
    </div>
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 18px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; letter-spacing: -0.025em; margin: 0 0 4px;
      display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0; }
    .guide-banner { display: flex; align-items: flex-start; gap: 10px; padding: 12px 14px;
      background: var(--primary-light); border: 1px solid var(--primary-border);
      border-radius: var(--radius-sm); color: var(--text-main); font-size: 13px; line-height: 1.5; }
    .guide-banner app-icon { color: var(--primary); flex-shrink: 0; margin-top: 1px; }
    .guide-banner a { font-weight: 600; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .project-badge.all { background: var(--bg-surface-alt); color: var(--text-muted); border-color: var(--border); }
    .btn-create { display: inline-flex; align-items: center; gap: 6px; background: var(--primary); color: #fff;
      padding: 8px 16px; border-radius: var(--radius-sm); font-weight: 600; font-size: 13.5px; }
    .btn-create:hover { background: var(--primary-hover); color: #fff; text-decoration: none; }
    .kpi-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 14px; }
    .kpi-card { display: block; color: var(--text-main); text-decoration: none; background: var(--bg-surface);
      border: 1px solid var(--border); border-radius: var(--radius-md); padding: 16px; box-shadow: var(--shadow-xs);
      transition: transform .15s ease, box-shadow .15s ease; }
    .kpi-card:hover { text-decoration: none; transform: translateY(-1px); box-shadow: var(--shadow-md); }
    .kpi-top { display: flex; justify-content: space-between; align-items: center; }
    .kpi-label { font-size: 12.5px; font-weight: 600; color: var(--text-muted); text-transform: uppercase;
      letter-spacing: .04em; }
    .kpi-value { font-size: 30px; font-weight: 700; letter-spacing: -.03em; margin: 6px 0 2px; }
    .kpi-footer { font-size: 12px; color: var(--text-subtle); }
    .kpi-card.epic .kpi-icon { color: #7c3aed; } .kpi-card.story .kpi-icon { color: #2563eb; }
    .kpi-card.task .kpi-icon { color: #0f766e; } .kpi-card.subtask .kpi-icon { color: #64748b; }
    .kpi-card.bug .kpi-icon { color: #dc2626; }
    .agile-columns { display: grid; grid-template-columns: 1.6fr 1fr; gap: 18px; }
    .view-link { font-size: 12.5px; font-weight: 600; }
    .epic-row { display: flex; justify-content: space-between; align-items: center; gap: 12px;
      padding: 11px 0; border-bottom: 1px solid var(--border-subtle); }
    .epic-row:last-child { border-bottom: 0; }
    .epic-main { display: flex; align-items: center; gap: 8px; min-width: 0; flex-wrap: wrap; }
    .epic-title { font-weight: 600; color: var(--text-main); overflow: hidden; text-overflow: ellipsis; }
    .epic-title:hover { color: var(--primary); }
    .epic-meta { display: flex; align-items: center; gap: 12px; color: var(--text-muted); font-size: 12px; white-space: nowrap; }
    .type-pill { display: inline-flex; padding: 2px 8px; border-radius: var(--radius-full); font-size: 10.5px;
      font-weight: 700; letter-spacing: .04em; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .quick-list { display: flex; flex-direction: column; gap: 8px; }
    .quick-item { display: flex; align-items: center; gap: 10px; padding: 10px; border: 1px solid var(--border);
      border-radius: var(--radius-sm); color: var(--text-main); }
    .quick-item:hover { background: var(--bg-hover); text-decoration: none; }
    .quick-icon { width: 32px; height: 32px; border-radius: var(--radius-sm); background: var(--bg-surface-alt);
      display: inline-flex; align-items: center; justify-content: center; }
    .quick-text { display: flex; flex-direction: column; flex: 1; }
    .quick-title { font-size: 13px; font-weight: 600; }
    .quick-sub { font-size: 11.5px; color: var(--text-muted); }
    .empty-state { padding: 26px 8px; display: flex; flex-direction: column; align-items: center; gap: 6px;
      color: var(--text-muted); text-align: center; }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .loading-row { display: flex; align-items: center; gap: 10px; color: var(--text-muted); padding: 10px 0; }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted);
      border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
    @media (max-width: 1100px) { .kpi-grid { grid-template-columns: repeat(3, 1fr); } }
    @media (max-width: 800px) { .kpi-grid { grid-template-columns: repeat(2, 1fr); }
      .agile-columns { grid-template-columns: 1fr; } }
  `]
})
export class AgileDashboardComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);

  loading = false;
  counts = { epics: 0, stories: 0, tasks: 0, subtasks: 0, bugs: 0 };
  epics: IssueSummary[] = [];

  readonly statusClass = statusClass;
  readonly quickActions = [
    { link: '/agile/epics', icon: 'map', title: 'Create an epic', sub: 'Group a large initiative', className: 'type-epic' },
    { link: '/agile/stories', icon: 'tag', title: 'Create a user story', sub: 'Describe user value', className: 'type-story' },
    { link: '/agile/tasks', icon: 'check-circle', title: 'Create a task', sub: 'Plan implementation work', className: 'type-task' },
    { link: '/agile/hierarchy', icon: 'folder-kanban', title: 'Open hierarchy view', sub: 'Browse the full tree', className: 'type-subtask' }
  ];

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      this.load(pid);
    });
  }

  load(pid: number | null) {
    this.loading = true;
    forkJoin({
      epics: this.api.agileList('epics', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      stories: this.api.agileList('stories', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      tasks: this.api.agileList('tasks', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      subtasks: this.api.agileList('subtasks', pid).pipe(catchError(() => of([] as IssueSummary[]))),
      bugs: this.api.issues({ projectId: pid, issueType: 10, hideClosed: false, size: 1 })
        .pipe(catchError(() => of({ items: [], total: 0, page: 0, size: 1 })))
    }).subscribe(({ epics, stories, tasks, subtasks, bugs }) => {
      this.epics = epics;
      this.counts = { epics: epics.length, stories: stories.length, tasks: tasks.length,
        subtasks: subtasks.length, bugs: bugs.total };
      this.loading = false;
    });
  }
}
