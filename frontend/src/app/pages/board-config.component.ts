import { Component, effect, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { BoardConfigView, BoardColumnConfig, BoardColumnForm, BoardConfigForm } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { emptyColumn, moveItem, parseJsonField } from './project-features.logic';

interface EditableColumn extends BoardColumnConfig {
  cardText: string;
  filterText: string;
  filterError: string;
}

/** Phase 11: board column configuration (add/rename/reorder/hide/map statuses/WIP/filter/card fields). */
@Component({
  selector: 'app-board-config',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="board-config-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Board Configuration
          @if (auth.currentProject(); as p) { <span class="project-badge">{{ p.name }}</span> }
        </h1>
        <p class="page-subtitle">Customize board columns without changing Mantis status IDs. Columns can map statuses or status categories, carry WIP limits, filters and card fields.</p>
      </div>
      @if (projectId) {
        <button class="small" [disabled]="loading" (click)="load()">
          <app-icon name="refresh-cw" size="14" /> Refresh
        </button>
      }
    </div>

    @if (!projectId) {
      <div class="panel empty-state">
        <app-icon name="folder-kanban" size="30" />
        <div class="empty-title">Select a project</div>
        <div class="muted">Board columns are configured per project. Pick one in the top project switcher.</div>
      </div>
    } @else {
      @if (error) { <div class="err" role="alert"><app-icon name="alert-circle" size="16" /> {{ error }}</div> }
      @if (message) { <div class="info-banner">{{ message }}</div> }
      @if (!canEdit()) {
        <div class="warn-box">You can view board columns, but only project managers and administrators can change them.</div>
      }

      <div class="panel toolbar-panel">
        <div class="form-grid">
          <label>Board type
            <select [(ngModel)]="boardType" (ngModelChange)="load()" [disabled]="personal">
              <option value="SCRUM">Scrum</option>
              <option value="KANBAN">Kanban</option>
            </select>
          </label>
          <label class="check-line">
            <input type="checkbox" [(ngModel)]="personal" (ngModelChange)="load()" [disabled]="!canEdit()" />
            Personal board columns (only for me)
          </label>
        </div>
        <div class="button-row">
          @if (canEdit()) {
            <button (click)="addColumn()" [disabled]="busy || columns.length >= 50">+ Add column</button>
            <button class="primary" (click)="save()" [disabled]="busy || !columns.length">
              {{ busy ? 'Saving...' : 'Save board configuration' }}
            </button>
          }
        </div>
        <p class="muted small">The original 7 Mantis status IDs are preserved. A status may map to only one column; unmapped statuses fall into a server fallback column.</p>
      </div>

      @if (loading) {
        <div class="panel loading-row"><span class="spinner spinner-dark"></span> Loading board columns.</div>
      } @else if (!columns.length) {
        <div class="panel empty-state">
          <app-icon name="folder-kanban" size="30" />
          <div class="empty-title">No columns configured</div>
          <button class="small primary" [disabled]="!canEdit()" (click)="addColumn()">Add column</button>
        </div>
      } @else {
        <div class="columns-list">
          @for (c of columns; track c; let idx = $index) {
            <div class="panel column-card">
              <div class="column-header">
                <div class="column-title">
                  <span class="position-badge">{{ idx + 1 }}</span>
                  <input class="name-input" [(ngModel)]="c.name" maxlength="64" [disabled]="!canEdit()" aria-label="Column name" />
                  @if (c.hidden) { <span class="badge">hidden</span> }
                </div>
                @if (canEdit()) {
                  <div class="column-actions">
                    <button class="small" [disabled]="idx === 0" (click)="move(idx, -1)" title="Move left">↑</button>
                    <button class="small" [disabled]="idx === columns.length - 1" (click)="move(idx, 1)" title="Move right">↓</button>
                    <button class="small danger" (click)="remove(idx)" title="Remove column">Remove</button>
                  </div>
                }
              </div>

              <div class="field-grid">
                <label>WIP limit
                  <input type="number" min="1" [(ngModel)]="c.wipLimit" [disabled]="!canEdit() || c.hidden" placeholder="No limit" />
                </label>
                <label>Status category mapping
                  <select [ngModel]="c.statusCategory || ''" (ngModelChange)="setCategory(c, $event)" [disabled]="!canEdit()">
                    <option value="">None (map statuses)</option>
                    <option value="TO_DO">TO_DO</option>
                    <option value="IN_PROGRESS">IN_PROGRESS</option>
                    <option value="DONE">DONE</option>
                  </select>
                </label>
                <label class="check-line hidden-check">
                  <input type="checkbox" [(ngModel)]="c.hidden" [disabled]="!canEdit()" /> Hide column on board
                </label>
                <label>Card fields (comma separated)
                  <input [ngModel]="c.cardText" (ngModelChange)="c.cardText = $event" placeholder="issueType, priority, assignee, storyPoints" [disabled]="!canEdit()" />
                </label>
              </div>

              <div class="status-block">
                <span class="field-label">Mapped statuses</span>
                <div class="chip-checks">
                  @for (o of statusOptions(); track o.value) {
                    <label class="check-chip" [class.disabled]="!canEdit() || !!c.statusCategory">
                      <input type="checkbox" [checked]="c.statusIds.includes(o.value)" (change)="toggleStatus(c, o.value)"
                             [disabled]="!canEdit() || !!c.statusCategory" />
                      {{ o.label }}
                    </label>
                  }
                </div>
                @if (c.statusCategory) {
                  <div class="hint">This column automatically includes every status currently classified as {{ c.statusCategory }}.</div>
                } @else if (!c.statusIds.length) {
                  <div class="hint warn-text">Map at least one status or choose a status category.</div>
                }
              </div>

              <label class="filter-field">Column filter JSON (optional, uses safe filter criteria)
                <textarea rows="2" [ngModel]="c.filterText" (ngModelChange)="c.filterText = $event; c.filterError = ''" placeholder='{"priority":50}' [disabled]="!canEdit()"></textarea>
              </label>
              @if (c.filterError) { <div class="err small">{{ c.filterError }}</div> }
            </div>
          }
        </div>
      }
    }
  </div>
  `,
  styles: [`
    .board-config-page { display: flex; flex-direction: column; gap: 6px; }
    .toolbar-panel { display: flex; flex-direction: column; gap: 8px; }
    .form-grid { display: flex; gap: 16px; flex-wrap: wrap; align-items: flex-end; }
    .form-grid label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    input, select, textarea { padding: 7px 9px; border: 1px solid var(--border); border-radius: var(--radius-sm); background: var(--bg-surface); color: var(--text-main); font: inherit; font-size: 13px; }
    .check-line { flex-direction: row !important; align-items: center; gap: 6px !important; color: var(--text-main) !important; }
    .check-line input { padding: 0; }
    .button-row { display: flex; gap: 8px; flex-wrap: wrap; margin-top: 6px; }
    .columns-list { display: flex; flex-direction: column; gap: 12px; }
    .column-card { margin-bottom: 0; display: flex; flex-direction: column; gap: 10px; }
    .column-header { display: flex; justify-content: space-between; gap: 10px; align-items: center; flex-wrap: wrap; }
    .column-title { display: flex; align-items: center; gap: 8px; flex: 1; min-width: 220px; }
    .position-badge { width: 26px; height: 26px; border-radius: 50%; background: var(--bg-surface-alt); border: 1px solid var(--border); display: inline-flex; align-items: center; justify-content: center; font-size: 12px; font-weight: 600; color: var(--text-muted); flex: none; }
    .name-input { flex: 1; font-weight: 600; }
    .column-actions { display: flex; gap: 5px; flex-wrap: wrap; }
    .danger { color: var(--danger); }
    .badge { display: inline-block; padding: 1px 7px; border-radius: 999px; background: var(--warning-bg); color: var(--warning-text); border: 1px solid var(--warning-border); font-size: 11px; }
    .field-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(180px, 1fr)); gap: 10px; align-items: end; }
    .field-grid label { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    .hidden-check { padding-bottom: 8px; }
    .status-block { display: flex; flex-direction: column; gap: 6px; }
    .field-label { font-size: 12px; color: var(--text-muted); font-weight: 600; }
    .hint { font-size: 12px; color: var(--text-muted); }
    .warn-text { color: var(--warning-text); }
    .chip-checks { display: flex; flex-wrap: wrap; gap: 6px; }
    .check-chip { display: inline-flex; align-items: center; gap: 4px; padding: 4px 9px; border: 1px solid var(--border); border-radius: 999px; font-size: 12px; background: var(--bg-surface-alt); cursor: pointer; }
    .check-chip.disabled { opacity: .55; cursor: not-allowed; }
    .check-chip input { padding: 0; }
    .filter-field { display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: var(--text-muted); }
    .err.small { padding: 6px 9px; font-size: 12px; }
    .info-banner { padding: 10px 14px; border: 1px solid var(--success-border); background: var(--success-bg); color: var(--success-text); border-radius: var(--radius-sm); margin-bottom: 12px; }
    .warn-box { padding: 10px 14px; border: 1px solid var(--warning-border); background: var(--warning-bg); color: var(--warning-text); border-radius: var(--radius-sm); margin-bottom: 12px; font-size: 13px; }
    .empty-title { font-weight: 600; margin: 8px 0 4px; }
  `]
})
export class BoardConfigComponent {
  readonly api = inject(ApiService);
  readonly auth = inject(AuthService);

  projectId: number | null = null;
  boardType = 'SCRUM';
  personal = false;
  columns: EditableColumn[] = [];
  loading = false;
  busy = false;
  error = '';
  message = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      if (pid !== this.projectId) {
        this.projectId = pid;
        this.message = ''; this.error = '';
        if (pid) {
          const p = this.auth.currentProject();
          const method = (p as any)?.methodology;
          this.boardType = method === 20 ? 'SCRUM' : 'KANBAN';
          this.personal = false;
          this.load();
        }

      }
    });
  }

  canEdit(): boolean {
    const u = this.auth.user();
    if (!u) return false;
    if (u.accessLevel >= 90) return true;
    const project = this.auth.currentProject();
    return (project?.myAccess ?? 0) >= 70;
  }

  statusOptions(): { value: number; label: string }[] {
    return this.auth.options('status');
  }

  load(): void {
    if (!this.projectId) return;
    this.loading = true; this.error = ''; this.message = '';
    this.api.boardConfig(this.projectId, this.boardType, this.personal).subscribe({
      next: view => {
        this.boardType = view.boardType;
        this.columns = view.columns.map(c => this.editable(c));
        this.loading = false;
      },
      error: e => { this.loading = false; this.error = errMsg(e); }
    });
  }

  private editable(c: BoardColumnConfig): EditableColumn {
    return {
      ...c,
      statusIds: [...(c.statusIds ?? [])],
      cardFields: c.cardFields ? [...c.cardFields] : null,
      filter: c.filter && Object.keys(c.filter).length ? c.filter : null,
      cardText: (c.cardFields ?? []).join(', '),
      filterText: c.filter && Object.keys(c.filter).length ? JSON.stringify(c.filter) : '',
      filterError: ''
    };
  }

  addColumn(): void {
    const base = emptyColumn(this.columns.length, this.statusOptions());
    this.columns = [...this.columns, this.editable(base)];
  }

  remove(index: number): void {
    this.columns = this.columns.filter((_, i) => i !== index);
  }

  move(index: number, delta: number): void {
    this.columns = moveItem(this.columns, index, delta);
  }

  toggleStatus(c: EditableColumn, value: number): void {
    if (!this.canEdit()) return;
    const i = c.statusIds.indexOf(value);
    if (i >= 0) c.statusIds.splice(i, 1); else c.statusIds.push(value);
  }

  setCategory(c: EditableColumn, value: string): void {
    c.statusCategory = value || null;
    if (c.statusCategory) c.statusIds = [];
  }

  private buildForm(): { form: BoardConfigForm | null; error: string | null } {
    if (!this.columns.length) return { form: null, error: 'At least one board column is required' };
    const forms: BoardColumnForm[] = [];
    for (let i = 0; i < this.columns.length; i++) {
      const c = this.columns[i];
      let filter: Record<string, any> | null = null;
      const parsed = parseJsonField<Record<string, any> | null>(c.filterText, null);
      if (parsed.error) {
        c.filterError = parsed.error;
        return { form: null, error: `Column "${c.name || i + 1}" filter JSON is invalid: ${parsed.error}` };
      }
      if (parsed.value !== null && typeof parsed.value !== 'object') {
        c.filterError = 'Filter must be a JSON object';
        return { form: null, error: `Column "${c.name || i + 1}" filter must be a JSON object` };
      }
      filter = parsed.value && Object.keys(parsed.value).length ? parsed.value : null;
      const cardFields = (c.cardText || '').split(',').map(s => s.trim()).filter(Boolean);
      const wip = c.wipLimit === null || c.wipLimit === undefined || String(c.wipLimit).trim() === ''
        ? null : Number(c.wipLimit);
      if (wip !== null && (!Number.isFinite(wip) || wip < 1)) {
        return { form: null, error: `Column "${c.name || i + 1}" WIP limit must be at least 1` };
      }
      forms.push({
        id: c.id, name: (c.name || '').trim(), position: i,
        statusIds: [...c.statusIds],
        statusCategory: c.statusCategory || null,
        wipLimit: wip,
        hidden: !!c.hidden,
        filter,
        cardFields: cardFields.length ? cardFields : null
      });
    }
    return { form: { boardType: this.boardType, columns: forms }, error: null };
  }

  save(): void {
    if (!this.projectId || !this.canEdit()) return;
    const built = this.buildForm();
    if (built.error || !built.form) { this.error = built.error || 'Invalid board configuration'; return; }
    this.busy = true; this.error = ''; this.message = '';
    this.api.updateBoardConfig(this.projectId, built.form, this.boardType, this.personal).subscribe({
      next: view => {
        this.busy = false;
        this.boardType = view.boardType;
        this.columns = view.columns.map(c => this.editable(c));
        this.message = this.personal ? 'Personal board columns saved.' : 'Project board columns saved.';
      },
      error: e => { this.busy = false; this.error = errMsg(e); }
    });
  }
}
