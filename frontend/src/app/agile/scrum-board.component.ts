import { Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { FeatureService } from '../core/feature.service';
import { ACCESS, BacklogItemView, MemberView, ScrumBoardView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { BoardComponent, BoardFilterState } from './board.component';
import { resolveMethodologyProjectId } from './board.logic';

/** Phase 9: Scrum Board for the active sprint of a Scrum project. */
@Component({
  selector: 'app-scrum-board',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent, BoardComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Scrum Board
          @if (activeProjectName()) {
            <span class="project-badge">{{ activeProjectName() }}</span>
          }
        </h1>
        @if (board?.activeSprint) {
          <p class="page-subtitle">
            Active Sprint: <strong>{{ board!.activeSprint!.name }}</strong>
            @if (board!.activeSprint!.startDate && board!.activeSprint!.endDate) {
              ({{ board!.activeSprint!.startDate }} → {{ board!.activeSprint!.endDate }})
            }
            @if (board!.activeSprint!.goal) { · {{ board!.activeSprint!.goal }} }
          </p>
        } @else {
          <p class="page-subtitle">Track active sprint work items across workflow statuses.</p>
        }
      </div>
      <div class="header-actions">
        @if (!auth.currentProject() && features.scrumProjects().length > 1) {
          <select [ngModel]="selectedProjectId()" (ngModelChange)="selectedProjectId.set($event)" aria-label="Scrum project">
            @for (o of features.scrumProjectOptions(); track o.project.id) {
              <option [ngValue]="o.project.id">{{ o.project.name }}</option>
            }
          </select>
        }
        @if (board?.activeSprint) {
          <a [routerLink]="['/agile/sprints', board!.activeSprint!.id]" class="btn-link">Sprint Dashboard</a>
        }
        <a routerLink="/agile/sprints" class="btn-link">All Sprints</a>
        <a routerLink="/agile/backlog" class="btn-link">Product Backlog</a>
      </div>
    </div>

    @if (!activeProjectId()) {
      <div class="panel empty-state">
        <app-icon name="folder-kanban" size="28" />
        <div class="empty-title">No Scrum project selected</div>
        <div class="muted">Select a Scrum project from the top project switcher to open its Scrum Board.</div>
      </div>
    } @else if (!loading && board && !board.activeSprint) {
      <div class="panel empty-state">
        <app-icon name="clock" size="28" />
        <div class="empty-title">No active sprint</div>
        <div class="muted">Start a sprint in Sprint Management to track its work items on the Scrum Board.</div>
        <a routerLink="/agile/sprints" class="primary btn-cta">Go to Sprint Management</a>
      </div>
    } @else {
      <app-board
        [columns]="board?.columns ?? []"
        [items]="board?.items ?? []"
        [members]="members"
        [loading]="loading"
        [error]="error"
        [updatingIssueId]="updatingIssueId"
        [canDevelop]="canDevelop()"
        [canManage]="canManage()"
        [showWipLimits]="false"
        (filterChange)="onFilter($event)"
        (moveStatus)="onMove($event)" />
    }
  </div>
  `,
  styles: [`
    .agile-page { display: flex; flex-direction: column; gap: 16px; }
    .page-header { display: flex; justify-content: space-between; align-items: flex-start; flex-wrap: wrap; gap: 12px; }
    .page-title { font-size: 24px; font-weight: 700; margin: 0 0 4px; display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
    .page-subtitle { color: var(--text-muted); font-size: 13.5px; margin: 0; }
    .project-badge { font-size: 13px; font-weight: 500; padding: 3px 10px; border-radius: var(--radius-full);
      background: var(--primary-light); color: var(--primary); border: 1px solid var(--primary-border); }
    .header-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
    .btn-link { font-size: 13px; font-weight: 600; padding: 6px 12px; border-radius: var(--radius-sm);
      border: 1px solid var(--border-color); background: var(--bg-surface); }
    .btn-cta { padding: 8px 16px; border-radius: var(--radius-sm); font-weight: 600; margin-top: 6px; display: inline-block; }
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; color: var(--text-muted); }
    .empty-title { font-weight: 600; color: var(--text-main); }
  `]
})
export class ScrumBoardComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  selectedProjectId = signal<number | null>(null);
  activeProjectId = computed(() =>
    resolveMethodologyProjectId(this.auth.currentProject(), this.features.scrumProjects(), this.selectedProjectId())
  );
  activeProject = computed(() => this.auth.projects().find(p => p.id === this.activeProjectId()) ?? null);
  activeProjectName = computed(() => this.activeProject()?.name ?? '');

  board: ScrumBoardView | null = null;
  members: MemberView[] = [];
  filters: BoardFilterState = { q: '', issueType: null, priority: null, handlerId: null };
  loading = false;
  error = '';
  updatingIssueId: number | null = null;

  constructor() {
    effect(() => {
      const pid = this.activeProjectId();
      if (pid) this.loadAll(pid);
      else { this.board = null; this.members = []; }
    });
  }

  canDevelop(): boolean {
    const p = this.activeProject();
    return !!p && (this.auth.isAdmin() || p.myAccess >= ACCESS.DEVELOPER);
  }

  canManage(): boolean {
    const p = this.activeProject();
    return !!p && (this.auth.isAdmin() || p.myAccess >= ACCESS.MANAGER);
  }

  loadAll(pid: number) {
    this.loading = true;
    this.error = '';
    forkJoin({
      board: this.api.scrumBoard(pid, this.filters),
      members: this.api.members(pid).pipe(catchError(() => of([] as MemberView[])))
    }).subscribe({
      next: res => {
        this.board = res.board;
        this.members = res.members;
        this.loading = false;
      },
      error: e => {
        this.loading = false;
        this.error = errMsg(e);
      }
    });
  }

  loadBoard() {
    const pid = this.activeProjectId();
    if (!pid) return;
    this.loading = true;
    this.error = '';
    this.api.scrumBoard(pid, this.filters).subscribe({
      next: b => { this.board = b; this.loading = false; },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  onFilter(f: BoardFilterState) {
    this.filters = f;
    this.loadBoard();
  }

  onMove(ev: { issue: BacklogItemView; targetStatus: number }) {
    this.updatingIssueId = ev.issue.id;
    this.error = '';
    this.api.changeStatus(ev.issue.id, { status: ev.targetStatus }).subscribe({
      next: () => {
        this.updatingIssueId = null;
        this.loadBoard();
      },
      error: e => {
        this.updatingIssueId = null;
        this.error = errMsg(e);
        this.loadBoard();
      }
    });
  }
}
