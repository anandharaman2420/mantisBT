import { Component, EventEmitter, Input, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { BacklogItemView, BoardColumnView, MemberView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { statusClass, typeInfo } from './agile-ui';
import { canMoveCard, groupItemsByStatus, isWipExceeded } from './board.logic';

export interface BoardFilterState {
  q: string;
  issueType: number | null;
  priority: number | null;
  handlerId: number | null;
}

/** Phase 9: Shared Scrum/Kanban Board component with status columns, filters, and HTML5 drag-and-drop. */
@Component({
  selector: 'app-board',
  standalone: true,
  imports: [FormsModule, RouterLink, IconComponent],
  template: `
  <div class="board-shell">
    <!-- Filter Bar -->
    <div class="panel filter-bar">
      <input [(ngModel)]="q" (ngModelChange)="emitFilter()" placeholder="Search ID or title…" class="search-input" />

      <select [(ngModel)]="issueType" (ngModelChange)="emitFilter()" aria-label="Issue type">
        <option [ngValue]="null">All Types</option>
        <option [ngValue]="30">User Story</option>
        <option [ngValue]="20">Task</option>
        <option [ngValue]="10">Bug</option>
        <option [ngValue]="50">Subtask</option>
        <option [ngValue]="40">Epic</option>
      </select>

      <select [(ngModel)]="priority" (ngModelChange)="emitFilter()" aria-label="Priority">
        <option [ngValue]="null">All Priorities</option>
        @for (o of auth.options('priority'); track o.value) {
          <option [ngValue]="o.value">{{ o.label }}</option>
        }
      </select>

      <select [(ngModel)]="handlerId" (ngModelChange)="emitFilter()" aria-label="Assignee">
        <option [ngValue]="null">All Assignees</option>
        <option [ngValue]="0">Unassigned</option>
        @for (m of members; track m.userId) {
          <option [ngValue]="m.userId">{{ m.realname || m.username }}</option>
        }
      </select>

      @if (hasFilters()) {
        <button class="small" (click)="resetFilters()">Clear Filters</button>
      }
    </div>

    @if (error) {
      <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div>
    }

    @if (loading) {
      <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading board…</div>
    } @else {
      <div class="columns-scroll">
        @for (group of grouped(); track group.column.status) {
          <div class="board-col"
               [class.drop-over]="dragOverStatus === group.column.status"
               [class.wip-exceeded]="showWipLimits && isWipExceeded(group.column, group.items.length)"
               (dragover)="onDragOver($event, group.column.status)"
               (dragleave)="onDragLeave(group.column.status)"
               (drop)="onDrop($event, group.column.status)">
            <div class="col-header">
              <div class="col-title-row">
                <span class="chip" [class]="statusClass(group.column.status)">{{ group.column.label }}</span>
                <span class="col-count" [class.over]="showWipLimits && isWipExceeded(group.column, group.items.length)">
                  {{ group.items.length }}@if (showWipLimits && group.column.wipLimit !== null) { / {{ group.column.wipLimit }}}
                </span>
              </div>
              @if (showWipLimits && isWipExceeded(group.column, group.items.length)) {
                <div class="wip-warn">WIP limit exceeded</div>
              }
            </div>

            <div class="col-body">
              @for (item of group.items; track item.id) {
                <div class="card"
                     [class.draggable]="canDrag(item)"
                     [class.updating]="updatingIssueId === item.id"
                     [attr.draggable]="canDrag(item)"
                     (dragstart)="onDragStart($event, item)"
                     (dragend)="onDragEnd()">
                  <div class="card-top">
                    <a [routerLink]="['/issues', item.id]" class="card-id">#{{ item.id }}</a>
                    <span class="type-pill" [class]="typeInfo(item.issueType).className">{{ typeInfo(item.issueType).short }}</span>
                    @if (item.storyPoints !== null) {
                      <span class="pts-pill">{{ item.storyPoints }} pts</span>
                    }
                  </div>

                  <a [routerLink]="['/issues', item.id]" class="card-title">{{ item.summary }}</a>

                  @if (item.epicSummary || item.parentSummary) {
                    <div class="card-context">
                      {{ item.epicSummary || ('#' + item.parentIssueId + ' ' + item.parentSummary) }}
                    </div>
                  }

                  <div class="card-meta">
                    <span class="priority-lbl">{{ item.priorityLabel }}</span>
                    <span class="assignee-lbl">{{ item.handler?.realname || item.handler?.username || 'Unassigned' }}</span>
                  </div>

                  <div class="card-footer">
                    @if (canMoveAny(item)) {
                      <select class="move-select"
                              [ngModel]="item.status"
                              [disabled]="updatingIssueId !== null"
                              (ngModelChange)="requestMove(item, +$event)"
                              aria-label="Change status">
                        @for (c of columns; track c.status) {
                          <option [ngValue]="c.status">{{ c.label }}</option>
                        }
                      </select>
                    }
                    <a [routerLink]="['/issues', item.id, 'edit']" class="edit-link">Edit</a>
                  </div>
                </div>
              } @empty {
                <div class="col-empty">No items</div>
              }
            </div>
          </div>
        }
      </div>
    }
  </div>
  `,
  styles: [`
    .board-shell { display: flex; flex-direction: column; gap: 14px; }
    .filter-bar { display: flex; flex-wrap: wrap; gap: 8px; align-items: center; padding: 12px 14px; }
    .search-input { min-width: 190px; flex: 1 1 190px; }
    .columns-scroll { display: grid; grid-auto-flow: column; grid-auto-columns: minmax(250px, 1fr); gap: 12px;
      overflow-x: auto; padding-bottom: 8px; align-items: start; }
    .board-col { background: var(--bg-surface-alt); border: 1px solid var(--border-color); border-radius: var(--radius-md);
      padding: 10px; display: flex; flex-direction: column; gap: 10px; min-height: 320px; transition: border-color .15s, background .15s; }
    .board-col.drop-over { border-color: var(--primary); background: var(--primary-light); }
    .board-col.wip-exceeded { border-color: rgba(239, 68, 68, .55); }
    .col-header { display: flex; flex-direction: column; gap: 4px; padding-bottom: 6px; border-bottom: 1px solid var(--border-color); }
    .col-title-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
    .col-count { font-size: 12px; font-weight: 700; padding: 2px 8px; border-radius: var(--radius-full); background: var(--bg-surface); border: 1px solid var(--border-color); }
    .col-count.over { background: rgba(239, 68, 68, .12); color: #b91c1c; border-color: rgba(239, 68, 68, .4); }
    .wip-warn { font-size: 11px; font-weight: 600; color: #b91c1c; }
    .col-body { display: flex; flex-direction: column; gap: 8px; }
    .card { background: var(--bg-surface); border: 1px solid var(--border-color); border-radius: var(--radius-sm);
      padding: 10px; display: flex; flex-direction: column; gap: 6px; box-shadow: 0 1px 2px rgba(15, 23, 42, .04); }
    .card.draggable { cursor: grab; }
    .card.updating { opacity: .6; pointer-events: none; }
    .card-top { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
    .card-id { font-size: 12px; font-weight: 600; color: var(--text-muted); }
    .pts-pill { margin-left: auto; font-size: 11px; font-weight: 700; padding: 1px 7px; border-radius: var(--radius-full);
      background: var(--bg-surface-alt); color: var(--text-main); }
    .card-title { font-size: 13.5px; font-weight: 600; color: var(--text-main); line-height: 1.35; }
    .card-title:hover { color: var(--primary); }
    .card-context { font-size: 11.5px; color: #6d28d9; background: rgba(124, 58, 237, .08); padding: 2px 6px;
      border-radius: var(--radius-sm); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .card-meta { display: flex; justify-content: space-between; font-size: 11.5px; color: var(--text-muted); gap: 6px; }
    .card-footer { display: flex; justify-content: space-between; align-items: center; gap: 6px; padding-top: 4px; border-top: 1px solid var(--border-color); }
    .move-select { font-size: 11.5px; padding: 2px 5px; max-width: 145px; }
    .edit-link { font-size: 12px; font-weight: 600; margin-left: auto; }
    .col-empty { text-align: center; padding: 20px 8px; font-size: 12.5px; color: var(--text-subtle); }
    .type-pill { display: inline-flex; padding: 1px 7px; border-radius: var(--radius-full); font-size: 10px; font-weight: 700; }
    .type-epic { background: rgba(124, 58, 237, .12); color: #6d28d9; }
    .type-story { background: rgba(37, 99, 235, .12); color: #1d4ed8; }
    .type-task { background: rgba(13, 148, 136, .12); color: #0f766e; }
    .type-bug { background: rgba(239, 68, 68, .12); color: #b91c1c; }
    .type-subtask { background: rgba(100, 116, 139, .14); color: #475569; }
    .loading-row { display: flex; align-items: center; gap: 10px; padding: 24px 18px; color: var(--text-muted); }
    .spinner { width: 14px; height: 14px; border: 2px solid rgba(100,116,139,.35); border-top-color: var(--text-muted); border-radius: 50%; animation: spin .7s linear infinite; }
    @keyframes spin { to { transform: rotate(360deg); } }
  `]
})
export class BoardComponent {
  @Input() columns: BoardColumnView[] = [];
  @Input() items: BacklogItemView[] = [];
  @Input() members: MemberView[] = [];
  @Input() loading = false;
  @Input() error = '';
  @Input() updatingIssueId: number | null = null;
  @Input() canDevelop = false;
  @Input() canManage = false;
  @Input() showWipLimits = false;

  @Output() filterChange = new EventEmitter<BoardFilterState>();
  @Output() moveStatus = new EventEmitter<{ issue: BacklogItemView; targetStatus: number }>();

  q = '';
  issueType: number | null = null;
  priority: number | null = null;
  handlerId: number | null = null;

  draggingItem: BacklogItemView | null = null;
  dragOverStatus: number | null = null;

  typeInfo = typeInfo;
  statusClass = statusClass;
  isWipExceeded = isWipExceeded;

  constructor(public auth: AuthService) {}

  grouped() {
    return groupItemsByStatus(this.columns, this.items);
  }

  hasFilters(): boolean {
    return !!(this.q.trim() || this.issueType !== null || this.priority !== null || this.handlerId !== null);
  }

  emitFilter() {
    this.filterChange.emit({
      q: this.q.trim(),
      issueType: this.issueType,
      priority: this.priority,
      handlerId: this.handlerId
    });
  }

  resetFilters() {
    this.q = '';
    this.issueType = null;
    this.priority = null;
    this.handlerId = null;
    this.emitFilter();
  }

  canMoveAny(item: BacklogItemView): boolean {
    if (!this.canDevelop) return false;
    return item.status < 80 || this.canManage;
  }

  canDrag(item: BacklogItemView): boolean {
    return this.canMoveAny(item) && this.updatingIssueId === null;
  }

  onDragStart(ev: DragEvent, item: BacklogItemView) {
    if (!this.canDrag(item)) {
      ev.preventDefault();
      return;
    }
    this.draggingItem = item;
    ev.dataTransfer?.setData('text/plain', String(item.id));
  }

  onDragOver(ev: DragEvent, targetStatus: number) {
    if (!this.draggingItem) return;
    if (canMoveCard(this.draggingItem, targetStatus, this.canDevelop, this.canManage, this.updatingIssueId)) {
      ev.preventDefault();
      this.dragOverStatus = targetStatus;
    }
  }

  onDragLeave(status: number) {
    if (this.dragOverStatus === status) {
      this.dragOverStatus = null;
    }
  }

  onDrop(ev: DragEvent, targetStatus: number) {
    ev.preventDefault();
    this.dragOverStatus = null;
    const item = this.draggingItem;
    this.draggingItem = null;
    if (item) {
      this.requestMove(item, targetStatus);
    }
  }

  onDragEnd() {
    this.draggingItem = null;
    this.dragOverStatus = null;
  }

  requestMove(item: BacklogItemView, targetStatus: number) {
    if (!canMoveCard(item, targetStatus, this.canDevelop, this.canManage, this.updatingIssueId)) {
      return;
    }
    this.moveStatus.emit({ issue: item, targetStatus });
  }
}
