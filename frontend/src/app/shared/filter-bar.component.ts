import { Component, EventEmitter, Input, Output } from '@angular/core';
import { IconComponent } from './icon.component';

/** Reusable compact, collapsible filter bar for list, backlog, and report screens. */
@Component({
  selector: 'app-filter-bar',
  standalone: true,
  imports: [IconComponent],
  template: `
    <div class="panel filter-shell">
      <div class="filter-top">
        <div class="filter-primary-slot">
          <ng-content select="[filter-primary]" />
        </div>
        <div class="filter-controls-slot">
          <ng-content select="[filter-actions]" />
          <button
            type="button"
            class="small filter-toggle-btn"
            [class.primary]="expanded"
            [attr.aria-expanded]="expanded"
            (click)="toggle()">
            <app-icon name="filter" size="14" />
            <span>{{ label }}</span>
            @if (activeCount > 0) {
              <span class="active-count">{{ activeCount }}</span>
            }
            <app-icon [name]="expanded ? 'chevron-up' : 'chevron-down'" size="13" />
          </button>
          @if (activeCount > 0 && showClear) {
            <button type="button" class="small" (click)="cleared.emit()">Clear</button>
          }
        </div>
      </div>

      @if (expanded) {
        <div class="filter-drawer">
          <ng-content select="[filter-body]" />
        </div>
      }
    </div>
  `,
  styles: [`
    .filter-shell {
      padding: 12px 14px;
      margin-bottom: 14px;
    }
    .filter-top {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 10px;
      flex-wrap: wrap;
    }
    .filter-primary-slot {
      display: flex;
      align-items: center;
      gap: 8px;
      flex: 1 1 260px;
      min-width: 0;
      flex-wrap: wrap;
    }
    .filter-controls-slot {
      display: flex;
      align-items: center;
      gap: 8px;
      flex-wrap: wrap;
    }
    .active-count {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 18px;
      height: 18px;
      padding: 0 5px;
      border-radius: var(--radius-full);
      background: var(--primary-light);
      color: var(--primary-text);
      font-size: 11px;
      font-weight: 700;
    }
    .filter-toggle-btn.primary .active-count {
      background: rgba(255, 255, 255, 0.22);
      color: #fff;
    }
    .filter-drawer {
      margin-top: 12px;
      padding-top: 12px;
      border-top: 1px solid var(--border);
    }
    @media (max-width: 640px) {
      .filter-shell { padding: 10px 12px; }
      .filter-primary-slot { flex-basis: 100%; }
      .filter-controls-slot { width: 100%; justify-content: flex-start; }
    }
  `]
})
export class FilterBarComponent {
  @Input() label = 'Filters';
  @Input() activeCount = 0;
  @Input() expanded = false;
  @Input() showClear = true;
  @Output() expandedChange = new EventEmitter<boolean>();
  @Output() cleared = new EventEmitter<void>();

  toggle() {
    this.expanded = !this.expanded;
    this.expandedChange.emit(this.expanded);
  }
}
