import { Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { TimeReport } from '../core/models';
import { fmtMinutes } from '../core/time';
import { IconComponent } from '../shared/icon.component';

/** Time tracking report (Mantis billing page): who logged how much time, per project and period. Managers only. */
@Component({
  selector: 'app-time-report',
  standalone: true,
  imports: [FormsModule, RouterLink, DatePipe, IconComponent],
  template: `
  <div class="time-report-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Time Tracking Report</h1>
        <p class="page-subtitle">Billing and logged effort analysis across team members and active projects.</p>
      </div>
    </div>

    <!-- Filter Bar Card -->
    <div class="panel filter-panel">
      <div class="row align-end">
        <div class="form-group">
          <label>Project</label>
          <select [(ngModel)]="projectId">
            <option [ngValue]="null">All Managed Projects</option>
            @for (p of managed(); track p.id) {
              <option [ngValue]="p.id">{{ p.name }}</option>
            }
          </select>
        </div>
        <div class="form-group">
          <label>From Date</label>
          <input type="date" [(ngModel)]="from">
        </div>
        <div class="form-group">
          <label>To Date</label>
          <input type="date" [(ngModel)]="to">
        </div>
        <div class="form-group btn-group-inline">
          <label>&nbsp;</label>
          <button class="primary" (click)="load()">Filter Report</button>
        </div>
        @if (r && r.entries.length) {
          <div class="form-group">
            <label>&nbsp;</label>
            <button (click)="csv()">
              <app-icon name="download" size="14" />
              <span>Export CSV</span>
            </button>
          </div>
        }
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    @if (r) {
      <div class="report-content-grid">
        
        <!-- Summary by User Card -->
        <div class="panel summary-card">
          <div class="panel-header">
            <h2>Logged Time by Team Member</h2>
            <span class="total-hours-badge">Total: {{ fmt(r.totalMinutes) }} h</span>
          </div>

          <div class="table-responsive">
            <table>
              <thead>
                <tr>
                  <th>User</th>
                  <th class="right">Logged Hours</th>
                </tr>
              </thead>
              <tbody>
                @for (u of r.byUser; track u.user.id) {
                  <tr>
                    <td>
                      <div class="user-pill">
                        <span class="user-mini-avatar">{{ u.user.username.slice(0, 1).toUpperCase() }}</span>
                        <strong>{{ u.user.username }}</strong>
                      </div>
                    </td>
                    <td class="right nowrap font-mono"><strong>{{ fmt(u.minutes) }} h</strong></td>
                  </tr>
                } @empty {
                  <tr><td colspan="2" class="muted">No logged time recorded in this period.</td></tr>
                }
              </tbody>
            </table>
          </div>
        </div>

        <!-- Detailed Log Entries Card -->
        <div class="panel table-panel">
          <div class="panel-header" style="padding: 16px 20px 12px; margin-bottom: 0;">
            <h2>Detailed Activity Log ({{ r.entries.length }})</h2>
          </div>

          <div class="table-responsive">
            <table>
              <thead>
                <tr>
                  <th>Date</th>
                  <th>User</th>
                  <th>Project</th>
                  <th>Issue</th>
                  <th>Work Note</th>
                  <th class="right">Logged</th>
                </tr>
              </thead>
              <tbody>
                @for (e of r.entries; track $index) {
                  <tr>
                    <td class="nowrap">{{ e.date | date:'yyyy-MM-dd HH:mm' }}</td>
                    <td>
                      <span class="user-name">{{ e.user.username }}</span>
                    </td>
                    <td>{{ e.projectName }}</td>
                    <td>
                      <a [routerLink]="['/issues', e.issueId]" class="issue-link">
                        #{{ e.issueId.toString().padStart(6,'0') }}
                      </a>
                      <span class="issue-title-snippet">{{ e.summary }}</span>
                    </td>
                    <td class="pre note-col">{{ e.note }}</td>
                    <td class="right nowrap font-mono"><strong>{{ fmt(e.minutes) }} h</strong></td>
                  </tr>
                } @empty {
                  <tr><td colspan="6" class="muted" style="padding: 24px; text-align: center;">No activity records found.</td></tr>
                }
              </tbody>
            </table>
          </div>
        </div>

      </div>
    }
  </div>
  `,
  styles: [`
    .time-report-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .page-title {
      font-size: 24px;
      font-weight: 700;
      letter-spacing: -0.025em;
      margin: 0 0 4px;
    }

    .page-subtitle {
      color: var(--text-muted);
      font-size: 13.5px;
      margin: 0;
    }

    .filter-panel {
      margin-bottom: 0;
    }

    .align-end {
      align-items: flex-end;
    }

    .form-group {
      margin-bottom: 0;
    }

    .report-content-grid {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .summary-card {
      margin-bottom: 0;
      max-width: 500px;
    }

    .total-hours-badge {
      font-size: 13px;
      font-weight: 700;
      color: var(--primary);
      background: var(--primary-light);
      padding: 3px 10px;
      border-radius: var(--radius-full);
    }

    .table-panel {
      padding: 0;
      margin-bottom: 0;
      overflow: hidden;
    }

    .user-pill {
      display: inline-flex;
      align-items: center;
      gap: 6px;
    }

    .user-mini-avatar {
      width: 22px;
      height: 22px;
      border-radius: var(--radius-full);
      background: var(--bg-surface-alt);
      color: var(--primary);
      border: 1px solid var(--border);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      font-size: 10px;
      font-weight: 600;
    }

    .font-mono {
      font-family: monospace;
    }

    .issue-link {
      font-family: monospace;
      font-weight: 600;
      margin-right: 6px;
    }

    .issue-title-snippet {
      color: var(--text-muted);
    }

    .note-col {
      max-width: 350px;
      font-size: 13px;
    }
  `]
})
export class TimeReportComponent {
  private api = inject(ApiService);
  auth = inject(AuthService);
  fmt = fmtMinutes;
  projectId: number | null = null;
  from = '';
  to = '';
  r: TimeReport | null = null;
  error = '';

  constructor() {
    const now = new Date();
    const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    this.from = iso(new Date(now.getFullYear(), now.getMonth(), 1));
    this.to = iso(now);
    this.load();
  }

  managed() {
    return this.auth.projects().filter(p => p.myAccess >= 70);
  }

  load() {
    this.api.timeReport(this.projectId, this.from, this.to).subscribe({
      next: r => { this.r = r; this.error = ''; },
      error: e => { this.r = null; this.error = errMsg(e); }
    });
  }

  csv() {
    const q = (s: string) => '"' + (s ?? '').replace(/"/g, '""') + '"';
    const lines = ['Date,User,Project,Issue,Summary,Note,Minutes,Time'];
    for (const e of this.r!.entries) {
      lines.push([q(e.date), q(e.user.username), q(e.projectName), e.issueId, q(e.summary), q(e.note), e.minutes, fmtMinutes(e.minutes)].join(','));
    }
    const blob = new Blob(['\ufeff' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `time-report_${this.from}_${this.to}.csv`;
    a.click();
    URL.revokeObjectURL(a.href);
  }
}
