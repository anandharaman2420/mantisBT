import { Component, EventEmitter, Input, Output } from '@angular/core';
import { IconComponent } from './icon.component';

/** Reusable collapsible panel for lengthy settings, forms, and secondary sections. */
@Component({
  selector: 'app-collapsible-panel',
  standalone: true,
  imports: [IconComponent],
  template: `
    <div class="panel collapsible-panel" [class.is-open]="expanded">
      <button
        type="button"
        class="collapsible-trigger"
        [attr.aria-expanded]="expanded"
        (click)="toggle()">
        <span class="trigger-left">
          <app-icon [name]="expanded ? 'chevron-down' : 'chevron-right'" size="15" />
          <span class="trigger-title">{{ title }}</span>
          @if (badge) {
            <span class="trigger-badge">{{ badge }}</span>
          }
        </span>
        @if (hint) {
          <span class="trigger-hint">{{ hint }}</span>
        }
      </button>
      @if (expanded) {
        <div class="collapsible-body">
          <ng-content />
        </div>
      }
    </div>
  `,
  styles: [`
    .trigger-left {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      min-width: 0;
    }
    .trigger-title {
      font-weight: 600;
      color: var(--text-main);
    }
    .trigger-badge {
      padding: 1px 7px;
      border-radius: var(--radius-full);
      background: var(--primary-light);
      color: var(--primary-text);
      font-size: 11px;
      font-weight: 600;
    }
    .trigger-hint {
      font-size: 12px;
      font-weight: 400;
      color: var(--text-muted);
    }
    @media (max-width: 640px) {
      .trigger-hint { display: none; }
    }
  `]
})
export class CollapsiblePanelComponent {
  @Input({ required: true }) title = '';
  @Input() badge = '';
  @Input() hint = '';
  @Input() expanded = false;
  @Output() expandedChange = new EventEmitter<boolean>();

  toggle() {
    this.expanded = !this.expanded;
    this.expandedChange.emit(this.expanded);
  }
}
