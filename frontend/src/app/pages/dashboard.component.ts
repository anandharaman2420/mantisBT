import { Component, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { FeatureService } from '../core/feature.service';
import { ApiService } from '../core/api.service';
import { CountEntry, NewsView, SummaryView } from '../core/models';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [RouterLink, DatePipe, IconComponent],
  template: `
  <div class="dashboard-page">
    
    <!-- Top Welcome / Overview Bar -->
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Dashboard
          @if (auth.currentProject()) {
            <span class="project-badge">{{ auth.currentProject()!.name }}</span>
          } @else {
            <span class="project-badge all">All Projects</span>
          }
        </h1>
        <p class="page-subtitle">Welcome back, {{ auth.user()?.realname || auth.user()?.username }}. Here is a summary of your workspace activities.</p>
      </div>
      <div class="header-actions">
        @if (features.isSelectedAgileProject()) {
          <a routerLink="/dashboards" class="btn-create">
            <app-icon name="layout-dashboard" size="16" />
            <span>Custom dashboards</span>
          </a>
        }
        <a routerLink="/report" class="btn-create">
          <app-icon name="plus-circle" size="16" />
          <span>Report Issue</span>
        </a>
      </div>
    </div>

    @if (s) {
      <!-- Key Metric KPI Cards (Linear / SaaS Style) -->
      <div class="kpi-grid">
        <div class="kpi-card open">
          <div class="kpi-top">
            <span class="kpi-label">Open Issues</span>
            <span class="kpi-icon"><app-icon name="alert-circle" size="18" /></span>
          </div>
          <div class="kpi-value">{{ s.open }}</div>
          <div class="kpi-footer">Requires attention</div>
        </div>

        <div class="kpi-card unassigned">
          <div class="kpi-top">
            <span class="kpi-label">Unassigned</span>
            <span class="kpi-icon"><app-icon name="user-check" size="18" /></span>
          </div>
          <div class="kpi-value">{{ s.unassigned }}</div>
          <div class="kpi-footer">Awaiting developer</div>
        </div>

        <div class="kpi-card total">
          <div class="kpi-top">
            <span class="kpi-label">Total Issues</span>
            <span class="kpi-icon"><app-icon name="bug" size="18" /></span>
          </div>
          <div class="kpi-value">{{ s.total }}</div>
          <div class="kpi-footer">Across selected project(s)</div>
        </div>
      </div>

      <!-- Distributions Section (Status, Priority, Severity) -->
      <div class="metrics-grid">
        
        <!-- Status Distribution Card -->
        <div class="panel metric-panel">
          <div class="panel-header">
            <h2>Issue Status Distribution</h2>
            <a routerLink="/issues" class="view-link">View all</a>
          </div>
          <div class="chart-list">
            @for (c of s.byStatus; track c.key) {
              <div class="chart-row">
                <a [routerLink]="['/issues']" [queryParams]="{status: c.key}" class="chip-link">
                  <span class="chip s{{ c.key }}">{{ c.label }}</span>
                </a>
                <div class="progress-track">
                  <div class="progress-fill fill-status-{{ c.key }}" [style.width.%]="pct(c, s.byStatus)"></div>
                </div>
                <span class="row-count">{{ c.count }}</span>
              </div>
            } @empty {
              <div class="empty-state">No status data available</div>
            }
          </div>
        </div>

        <!-- Priority Distribution Card -->
        <div class="panel metric-panel">
          <div class="panel-header">
            <h2>Open by Priority</h2>
            <span class="panel-meta">Severity & Urgency</span>
          </div>
          <div class="chart-list">
            @for (c of s.byPriority; track c.key) {
              <div class="chart-row">
                <span class="label-text">{{ c.label }}</span>
                <div class="progress-track">
                  <div class="progress-fill fill-priority" [style.width.%]="pct(c, s.byPriority)"></div>
                </div>
                <span class="row-count">{{ c.count }}</span>
              </div>
            } @empty {
              <div class="empty-state">Nothing open</div>
            }
          </div>
        </div>

        <!-- Severity Distribution Card -->
        <div class="panel metric-panel">
          <div class="panel-header">
            <h2>Open by Severity</h2>
            <span class="panel-meta">Impact breakdown</span>
          </div>
          <div class="chart-list">
            @for (c of s.bySeverity; track c.key) {
              <div class="chart-row">
                <span class="label-text">{{ c.label }}</span>
                <div class="progress-track">
                  <div class="progress-fill fill-severity" [style.width.%]="pct(c, s.bySeverity)"></div>
                </div>
                <span class="row-count">{{ c.count }}</span>
              </div>
            } @empty {
              <div class="empty-state">Nothing open</div>
            }
          </div>
        </div>

      </div>
    }

    <!-- Project Announcements / News Timeline -->
    <div class="panel news-panel">
      <div class="panel-header">
        <h2>Announcements & News</h2>
        <span class="panel-meta">{{ news.length }} update{{ news.length === 1 ? '' : 's' }}</span>
      </div>
      <div class="news-list">
        @for (n of news; track n.id) {
          <div class="news-item">
            <div class="news-avatar">
              {{ n.poster.username.slice(0, 2).toUpperCase() }}
            </div>
            <div class="news-content">
              <div class="news-header">
                <span class="news-title">{{ n.headline }}</span>
                <span class="news-meta">by {{ n.poster.username }} · {{ n.datePosted | date:'mediumDate' }}</span>
              </div>
              <div class="news-body pre">{{ n.body }}</div>
            </div>
          </div>
        } @empty {
          <div class="empty-state">No announcements or news posted yet.</div>
        }
      </div>
    </div>

  </div>
  `,
  styles: [`
    .dashboard-page {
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
      transition: background-color var(--transition-speed) ease;
    }
    .btn-create:hover {
      background: var(--primary-hover);
      color: #fff;
      text-decoration: none;
    }

    /* KPI Cards */
    .kpi-grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 16px;
    }

    .kpi-card {
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-md);
      padding: 18px 20px;
      box-shadow: var(--shadow-xs);
      display: flex;
      flex-direction: column;
      gap: 8px;
      transition: transform var(--transition-speed) ease, box-shadow var(--transition-speed) ease;
    }
    .kpi-card:hover {
      transform: translateY(-2px);
      box-shadow: var(--shadow-sm);
    }

    .kpi-top {
      display: flex;
      justify-content: space-between;
      align-items: center;
    }

    .kpi-label {
      font-size: 12.5px;
      font-weight: 600;
      color: var(--text-muted);
      text-transform: uppercase;
      letter-spacing: 0.05em;
    }

    .kpi-icon {
      color: var(--text-subtle);
    }

    .kpi-card.open .kpi-icon { color: var(--danger); }
    .kpi-card.unassigned .kpi-icon { color: var(--warning); }
    .kpi-card.total .kpi-icon { color: var(--primary); }

    .kpi-value {
      font-size: 32px;
      font-weight: 700;
      letter-spacing: -0.03em;
      color: var(--text-main);
      line-height: 1;
    }

    .kpi-footer {
      font-size: 12px;
      color: var(--text-subtle);
    }

    /* Distribution Section */
    .metrics-grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 16px;
    }

    .metric-panel {
      margin-bottom: 0;
    }

    .panel-meta {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .view-link {
      font-size: 12px;
      font-weight: 500;
      color: var(--primary);
    }

    .chart-list {
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .chart-row {
      display: grid;
      grid-template-columns: 110px 1fr 36px;
      gap: 10px;
      align-items: center;
      font-size: 13px;
    }

    .chip-link:hover {
      text-decoration: none;
    }

    .label-text {
      color: var(--text-muted);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      font-size: 12.5px;
    }

    .progress-track {
      background: var(--bg-surface-alt);
      border-radius: var(--radius-full);
      height: 8px;
      overflow: hidden;
      position: relative;
    }

    .progress-fill {
      height: 100%;
      border-radius: var(--radius-full);
      min-width: 4px;
      transition: width 0.4s ease;
    }

    .fill-priority { background: #3b82f6; }
    .fill-severity { background: #8b5cf6; }

    .fill-status-10 { background: #ef4444; }
    .fill-status-20 { background: #d946ef; }
    .fill-status-30 { background: #f97316; }
    .fill-status-40 { background: #eab308; }
    .fill-status-50 { background: #3b82f6; }
    .fill-status-80 { background: #22c55e; }
    .fill-status-90 { background: #94a3b8; }

    .row-count {
      text-align: right;
      font-weight: 600;
      color: var(--text-main);
      font-size: 12px;
    }

    /* News / Announcements */
    .news-panel {
      margin-bottom: 0;
    }

    .news-list {
      display: flex;
      flex-direction: column;
      gap: 14px;
    }

    .news-item {
      display: flex;
      gap: 14px;
      padding-bottom: 14px;
      border-bottom: 1px solid var(--border-subtle);
    }
    .news-item:last-child {
      padding-bottom: 0;
      border-bottom: none;
    }

    .news-avatar {
      width: 36px;
      height: 36px;
      border-radius: var(--radius-full);
      background: var(--bg-surface-alt);
      color: var(--primary);
      border: 1px solid var(--border);
      display: flex;
      align-items: center;
      justify-content: center;
      font-weight: 600;
      font-size: 12px;
      flex-shrink: 0;
    }

    .news-content {
      flex: 1;
      display: flex;
      flex-direction: column;
      gap: 4px;
    }

    .news-header {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      flex-wrap: wrap;
      gap: 6px;
    }

    .news-title {
      font-weight: 600;
      color: var(--text-main);
      font-size: 14px;
    }

    .news-meta {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .news-body {
      font-size: 13.5px;
      color: var(--text-muted);
      line-height: 1.5;
    }

    .empty-state {
      padding: 18px 0;
      text-align: center;
      color: var(--text-subtle);
      font-size: 13px;
    }

    @media (max-width: 900px) {
      .kpi-grid, .metrics-grid {
        grid-template-columns: 1fr;
      }
    }
  `]
})
export class DashboardComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);
  s: SummaryView | null = null;
  news: NewsView[] = [];

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      this.api.summary(pid).subscribe(s => this.s = s);
      this.api.news(pid).subscribe(n => this.news = n);
    });
  }

  pct(c: CountEntry, all: CountEntry[]) {
    const m = Math.max(...all.map(x => x.count), 1);
    return Math.max(5, (c.count / m) * 100);
  }
}
