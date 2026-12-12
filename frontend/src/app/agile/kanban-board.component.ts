import { Component, computed, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { FeatureService } from '../core/feature.service';
import { ACCESS, BacklogItemView, KanbanBoardView, MemberView, WipLimitEntry } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { BoardComponent, BoardFilterState } from './board.component';
import { resolveMethodologyProjectId } from './board.logic';

/** Phase 9: Kanban Board for Kanban methodology projects (with optional WIP limits). */
@Component({
  selector: 'app-kanban-board',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent, BoardComponent],
  template: `
  <div class="agile-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Kanban Board
          @if (activeProjectName()) {
            <span class="project-badge">{{ activeProjectName() }}</span>
          }
        </h1>
        <p class="page-subtitle">Continuous flow board across Mantis workflow statuses.</p>
      </div>
      <div class="header-actions">
        @if (!auth.currentProject() && features.kanbanProjects().length > 1) {
          <select [ngModel]="selectedProjectId()" (ngModelChange)="selectedProjectId.set($event)" aria-label="Kanban project">
            @for (o of features.kanbanProjectOptions(); track o.project.id) {
              <option [ngValue]="o.project.id">{{ o.project.name }}</option>
            }
          </select>
        }
        @if (activeProjectId() && canManage()) {
          <button class="small" (click)="openWipModal()">Configure WIP Limits</button>
        }
        <a routerLink="/report" class="btn-link">+ Report Issue</a>
      </div>
    </div>

    @if (!activeProjectId()) {
      <div class="panel empty-state">
        <app-icon name="folder-kanban" size="28" />
        <div class="empty-title">No Kanban project selected</div>
        <div class="muted">Select a Kanban project from the top project switcher to open its Kanban Board.</div>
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
        [showWipLimits]="true"
        (filterChange)="onFilter($event)"
        (moveStatus)="onMove($event)" />
    }

    @if (showWipModal && board) {
      <div class="modal-backdrop" (click)="showWipModal = false">
        <div class="modal-card panel" (click)="$event.stopPropagation()">
          <div class="panel-header">
            <h2>Configure WIP Limits</h2>
            <button class="small" (click)="showWipModal = false">✕</button>
          </div>
          @if (wipError) {
            <div class="err">{{ wipError }}</div>
          }
          <div class="wip-list">
            @for (entry of wipDraft; track entry.status) {
              <div class="wip-row">
                <span>{{ auth.label('status', entry.status) }}</span>
                <input type="number" min="1" [(ngModel)]="entry.wipLimit" placeholder="No limit" />
              </div>
            }
          </div>
          <div class="modal-actions">
            <button (click)="showWipModal = false">Cancel</button>
            <button class="primary" [disabled]="savingWip" (click)="saveWipLimits()">
              {{ savingWip ? 'Saving…' : 'Save Limits' }}
            </button>
          </div>
        </div>
      </div>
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
    .empty-state { padding: 42px 18px; display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center; color: var(--text-muted); }
    .empty-title { font-weight: 600; color: var(--text-main); }
    .modal-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, .45); display: flex; align-items: center; justify-content: center; z-index: 50; padding: 16px; }
    .modal-card { width: 100%; max-width: 420px; display: flex; flex-direction: column; gap: 14px; }
    .wip-list { display: flex; flex-direction: column; gap: 8px; }
    .wip-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; font-size: 13px; font-weight: 600; }
    .wip-row input { width: 110px; }
    .modal-actions { display: flex; justify-content: flex-end; gap: 8px; }
  `]
})
export class KanbanBoardComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);

  selectedProjectId = signal<number | null>(null);
  activeProjectId = computed(() =>
    resolveMethodologyProjectId(this.auth.currentProject(), this.features.kanbanProjects(), this.selectedProjectId())
  );
  activeProject = computed(() => this.auth.projects().find(p => p.id === this.activeProjectId()) ?? null);
  activeProjectName = computed(() => this.activeProject()?.name ?? '');

  board: KanbanBoardView | null = null;
  members: MemberView[] = [];
  filters: BoardFilterState = { q: '', issueType: null, priority: null, handlerId: null };
  loading = false;
  error = '';
  updatingIssueId: number | null = null;

  showWipModal = false;
  wipDraft: WipLimitEntry[] = [];
  wipError = '';
  savingWip = false;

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
      board: this.api.kanbanBoard(pid, this.filters),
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
    this.api.kanbanBoard(pid, this.filters).subscribe({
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

  openWipModal() {
    if (!this.board) return;
    this.wipDraft = this.board.columns.map(c => ({ status: c.status, wipLimit: c.wipLimit }));
    this.wipError = '';
    this.showWipModal = true;
  }

  saveWipLimits() {
    const pid = this.activeProjectId();
    if (!pid) return;
    this.savingWip = true;
    this.wipError = '';
    this.api.updateKanbanWipLimits(pid, this.wipDraft).subscribe({
      next: () => {
        this.savingWip = false;
        this.showWipModal = false;
        this.loadBoard();
      },
      error: e => {
        this.savingWip = false;
        this.wipError = errMsg(e);
      }
    });
  }
}
