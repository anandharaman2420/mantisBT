import { Component, effect, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { SummaryReport } from '../core/models';
import { AgeTableComponent, CountTableComponent, DateTableComponent, PeopleTableComponent } from '../shared/summary-tables.component';
import { IconComponent } from '../shared/icon.component';

/** Summary page (Mantis summary_page.php): where do the issues stand? Follows the project selector. */
@Component({
  selector: 'app-summary',
  standalone: true,
  imports: [RouterLink, CountTableComponent, PeopleTableComponent, DateTableComponent, AgeTableComponent, IconComponent],
  template: `
  <div class="summary-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          Project Analytics & Overview
          @if (auth.currentProject()) {
            <span class="project-badge">{{ auth.currentProject()!.name }}</span>
          }
        </h1>
        <p class="page-subtitle">High-level distribution summaries, velocity by developer, reporter stats, and issue aging.</p>
      </div>
      <div class="header-actions">
        <a routerLink="/bug-aging" class="btn-create">
          <app-icon name="clock" size="16" />
          <span>Detailed bug aging</span>
        </a>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    @if (r) {
      <!-- Top 4 KPI Metrics -->
      <div class="kpi-grid">
        <div class="kpi-card">
          <span class="kpi-label">Total Tickets</span>
          <div class="kpi-value">{{ r.total }}</div>
        </div>
        <div class="kpi-card open">
          <span class="kpi-label">Open Issues</span>
          <div class="kpi-value text-danger">{{ r.open }}</div>
        </div>
        <div class="kpi-card resolved">
          <span class="kpi-label">Resolved Issues</span>
          <div class="kpi-value text-success">{{ r.resolved }}</div>
        </div>
        <div class="kpi-card closed">
          <span class="kpi-label">Closed Issues</span>
          <div class="kpi-value">{{ r.closed }}</div>
        </div>
      </div>

      <!-- Distributions -->
      <div class="grid2">
        <app-count-table title="Issues by Status" [rows]="r.byStatus" />
        <app-count-table title="Issues by Severity" [rows]="r.bySeverity" />
        <app-count-table title="Issues by Priority" [rows]="r.byPriority" />
        <app-count-table title="Issues by Resolution" [rows]="r.byResolution" />
        <app-count-table title="Issues by Category" [rows]="r.byCategory" />
        @if (r.byProject.length > 1) {
          <app-count-table title="Issues by Project" [rows]="r.byProject" />
        }
      </div>

      <!-- Developer & Reporter Tables -->
      <div class="grid2">
        <app-people-table title="Distribution by Developer (Assigned)" [rows]="r.byHandler" />
        <app-people-table title="Distribution by Reporter" [rows]="r.byReporter" />
      </div>

      <!-- Dates & Aging -->
      <div class="grid2">
        <app-date-table [rows]="r.byDate" />
        <app-age-table [rows]="r.openAge" />
      </div>

      <!-- Longest open & Most active -->
      <div class="grid2">
        <div class="panel list-panel">
          <div class="panel-header">
            <h2>Longest Open Tickets</h2>
          </div>
          <div class="items-list">
            @for (i of r.longestOpen; track i.id) {
              <div class="item-line">
                <a [routerLink]="['/issues', i.id]" class="issue-id">#{{ i.id.toString().padStart(6, '0') }}</a>
                <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
                <span class="item-sum">{{ i.summary }}</span>
                <span class="age-badge">{{ i.ageDays }} days old</span>
              </div>
            } @empty {
              <div class="empty-state">No open issues.</div>
            }
          </div>
        </div>

        <div class="panel list-panel">
          <div class="panel-header">
            <h2>Most Active Tickets (Notes)</h2>
          </div>
          <div class="items-list">
            @for (i of r.mostActive; track i.id) {
              <div class="item-line">
                <a [routerLink]="['/issues', i.id]" class="issue-id">#{{ i.id.toString().padStart(6, '0') }}</a>
                <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
                <span class="item-sum">{{ i.summary }}</span>
                <span class="notes-count-badge">{{ i.notes }} notes</span>
              </div>
            } @empty {
              <div class="empty-state">No notes recorded yet.</div>
            }
          </div>
        </div>
      </div>
    }
  </div>
  `,
  styles: [`
    .summary-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .page-title {
      font-size: 24px;
      font-weight: 700;
      letter-spacing: -0.025em;
      margin: 0 0 4px;
      display: flex;
      align-items: center;
      gap: 12px;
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

    .page-subtitle {
      color: var(--text-muted);
      font-size: 13.5px;
      margin: 0;
    }

    .kpi-grid {
      display: grid;
      grid-template-columns: repeat(4, 1fr);
      gap: 16px;
    }

    .kpi-card {
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-md);
      padding: 16px 20px;
      box-shadow: var(--shadow-xs);
    }

    .kpi-label {
      font-size: 12px;
      font-weight: 600;
      color: var(--text-muted);
      text-transform: uppercase;
      letter-spacing: 0.05em;
    }

    .kpi-value {
      font-size: 32px;
      font-weight: 700;
      letter-spacing: -0.03em;
      margin-top: 4px;
      line-height: 1;
    }

    .text-danger { color: var(--danger); }
    .text-success { color: var(--success); }

    .list-panel {
      margin-bottom: 0;
    }

    .items-list {
      display: flex;
      flex-direction: column;
      gap: 6px;
    }

    .item-line {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 8px;
      border-radius: var(--radius-sm);
      font-size: 13px;
    }

    .issue-id {
      font-family: monospace;
      font-weight: 600;
      font-size: 12px;
    }

    .item-sum {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .age-badge {
      font-size: 12px;
      color: var(--danger-text);
      background: var(--danger-bg);
      padding: 1px 7px;
      border-radius: var(--radius-full);
      white-space: nowrap;
    }

    .notes-count-badge {
      font-size: 12px;
      color: var(--primary);
      background: var(--primary-light);
      padding: 1px 7px;
      border-radius: var(--radius-full);
      white-space: nowrap;
    }

    .empty-state {
      padding: 20px 0;
      text-align: center;
      color: var(--text-subtle);
      font-size: 13px;
    }

    @media (max-width: 900px) {
      .kpi-grid {
        grid-template-columns: repeat(2, 1fr);
      }
    }
  `]
})
export class SummaryComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  r: SummaryReport | null = null;
  error = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      this.api.summaryReport(pid).subscribe({
        next: d => { this.r = d; this.error = ''; },
        error: e => { this.r = null; this.error = errMsg(e); }
      });
    });
  }
}
