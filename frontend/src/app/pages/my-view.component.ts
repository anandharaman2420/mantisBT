import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { MyView } from '../core/models';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-my-view',
  standalone: true,
  imports: [RouterLink, DatePipe, IconComponent],
  template: `
  <div class="my-view-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          My Issues
          @if (auth.currentProject()) {
            <span class="project-badge">{{ auth.currentProject()!.name }}</span>
          } @else {
            <span class="project-badge all">All Projects</span>
          }
        </h1>
        <p class="page-subtitle">Your personal workspace queue: assigned, reported, and recently modified tickets.</p>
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

    @if (data) {
      <div class="boxes-grid">
        @for (b of data.boxes; track b.key) {
          <div class="panel box-panel">
            <div class="box-header">
              <div class="box-title-wrap">
                <h2>{{ b.title }}</h2>
                <span class="box-count">{{ b.total }}</span>
              </div>
            </div>

            <div class="box-items">
              @for (i of b.items; track i.id) {
                <a [routerLink]="['/issues', i.id]" class="issue-item-row">
                  <span class="issue-id">#{{ i.id.toString().padStart(6, '0') }}</span>
                  <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
                  <span class="issue-summary" [title]="i.summary">{{ i.summary }}</span>
                  <span class="issue-time">{{ i.lastUpdated | date:'MMM d, HH:mm' }}</span>
                </a>
              } @empty {
                <div class="empty-box">No issues in this queue</div>
              }
            </div>

            @if (b.total > b.items.length) {
              <div class="box-footer">
                <a [routerLink]="['/issues']" class="more-link">
                  View all {{ b.total }} issues &rarr;
                </a>
              </div>
            }
          </div>
        }
      </div>
    }
  </div>
  `,
  styles: [`
    .my-view-page {
      display: flex;
      flex-direction: column;
      gap: 20px;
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
      gap: 12px;
      flex-wrap: wrap;
    }

    .project-badge {
      font-size: 13px;
      font-weight: 500;
      padding: 3px 10px;
      border-radius: var(--radius-full);
      background-color: var(--primary-light);
      color: var(--primary);
      border: 1px solid var(--primary-border);
    }
    .project-badge.all {
      background-color: var(--bg-surface-alt);
      color: var(--text-muted);
      border-color: var(--border);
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

    .boxes-grid {
      display: grid;
      grid-template-columns: repeat(2, 1fr);
      gap: 18px;
    }

    .box-panel {
      margin-bottom: 0;
      display: flex;
      flex-direction: column;
      padding: 16px;
    }

    .box-header {
      padding-bottom: 12px;
      margin-bottom: 10px;
      border-bottom: 1px solid var(--border);
    }

    .box-title-wrap {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .box-title-wrap h2 {
      margin: 0;
      font-size: 15px;
      font-weight: 600;
      border-bottom: none !important;
      padding-bottom: 0 !important;
    }

    .box-count {
      font-size: 11px;
      font-weight: 600;
      padding: 1px 7px;
      border-radius: var(--radius-full);
      background: var(--bg-surface-alt);
      color: var(--text-muted);
      border: 1px solid var(--border);
    }

    .box-items {
      display: flex;
      flex-direction: column;
      gap: 2px;
      flex: 1;
    }

    .issue-item-row {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 8px 10px;
      border-radius: var(--radius-sm);
      color: var(--text-main);
      text-decoration: none;
      font-size: 13px;
      transition: background-color var(--transition-speed) ease;
    }
    .issue-item-row:hover {
      background-color: var(--bg-hover);
      text-decoration: none;
    }

    .issue-id {
      font-family: monospace;
      font-weight: 600;
      color: var(--primary);
      white-space: nowrap;
      font-size: 12px;
    }

    .issue-summary {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      color: var(--text-main);
    }

    .issue-time {
      font-size: 11.5px;
      color: var(--text-subtle);
      white-space: nowrap;
    }

    .empty-box {
      padding: 24px 0;
      text-align: center;
      color: var(--text-subtle);
      font-size: 13px;
    }

    .box-footer {
      padding-top: 10px;
      margin-top: 8px;
      border-top: 1px solid var(--border-subtle);
      text-align: right;
    }

    .more-link {
      font-size: 12.5px;
      font-weight: 500;
      color: var(--primary);
    }

    @media (max-width: 900px) {
      .boxes-grid {
        grid-template-columns: 1fr;
      }
    }
  `]
})
export class MyViewComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  data: MyView | null = null;
  error = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      this.api.myView(pid).subscribe({
        next: d => { this.data = d; this.error = ''; },
        error: e => this.error = errMsg(e)
      });
    });
  }
}
