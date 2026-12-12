import { Component, Input, effect, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { ReleaseNotes } from '../core/models';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-release-notes',
  standalone: true,
  imports: [RouterLink, DatePipe, IconComponent],
  template: `
  <div class="release-notes-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">
          {{ kind === 'roadmap' ? 'Project Roadmap' : 'Changelog & Releases' }}
          @if (auth.currentProject()) {
            <span class="project-badge">{{ auth.currentProject()!.name }}</span>
          }
        </h1>
        <p class="page-subtitle">
          {{ kind === 'roadmap'
              ? 'Unreleased milestones and planned work packages organized by target versions.'
              : 'Completed and resolved tickets grouped by the version they were fixed in.' }}
        </p>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    @if (data?.truncated) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>Very many issues: only the first 5000 were read, the lists below may be incomplete.</span>
      </div>
    }

    <div class="versions-stack">
      @for (v of data?.versions ?? []; track v.versionId) {
        <div class="panel version-card">
          <div class="version-header">
            <div class="version-title-wrap">
              <h2>
                @if (!auth.projectId()) {
                  <span class="proj-prefix">{{ v.projectName }} / </span>
                }
                {{ v.version }}
              </h2>
              @if (v.dateOrder) {
                <span class="version-date">({{ v.dateOrder | date:'yyyy-MM-dd' }})</span>
              }
              @if (v.released) {
                <span class="chip s80">Released</span>
              }
            </div>

            @if (kind === 'roadmap') {
              <div class="version-progress-meta">
                <span>{{ v.resolved }} of {{ v.total }} resolved ({{ percent(v.resolved, v.total) }}%)</span>
              </div>
            } @else {
              <div class="version-progress-meta">
                <span>{{ v.total }} issue{{ v.total === 1 ? '' : 's' }} fixed</span>
              </div>
            }
          </div>

          @if (v.description) {
            <p class="pre version-desc">{{ v.description }}</p>
          }

          @if (kind === 'roadmap') {
            <div class="progress-bar-track">
              <div class="progress-bar-fill" [style.width.%]="percent(v.resolved, v.total)"></div>
            </div>
          }

          <div class="issues-list">
            @for (i of v.issues; track i.id) {
              <div class="issue-item-line" [class.fin]="i.status >= 80 && kind === 'roadmap'">
                <a [routerLink]="['/issues', i.id]" class="issue-id">#{{ i.id.toString().padStart(6, '0') }}</a>
                <span class="chip s{{ i.status }}">{{ auth.label('status', i.status) }}</span>
                <span class="issue-summary">{{ i.summary }}</span>
                @if (i.handler) {
                  <span class="issue-handler">{{ i.handler }}</span>
                }
              </div>
            }
          </div>
        </div>
      } @empty {
        @if (!error) {
          <div class="panel empty-state-panel">
            <app-icon [name]="kind === 'roadmap' ? 'map' : 'git-pull-request'" size="28" extraClass="empty-icon" />
            <p>{{ kind === 'roadmap'
                ? 'No unreleased versions have target issues scheduled yet.'
                : 'No resolved issues have a fixed-in release version attached yet.' }}</p>
          </div>
        }
      }
    </div>
  </div>
  `,
  styles: [`
    .release-notes-page {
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

    .versions-stack {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .version-card {
      margin-bottom: 0;
    }

    .version-header {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      flex-wrap: wrap;
      gap: 10px;
      margin-bottom: 8px;
    }

    .version-title-wrap {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .version-title-wrap h2 {
      margin: 0;
      font-size: 17px;
      font-weight: 700;
      border-bottom: none !important;
      padding-bottom: 0 !important;
    }

    .proj-prefix {
      color: var(--text-muted);
      font-weight: 500;
    }

    .version-date {
      color: var(--text-subtle);
      font-size: 12.5px;
    }

    .version-progress-meta {
      font-size: 12.5px;
      font-weight: 600;
      color: var(--text-muted);
    }

    .version-desc {
      font-size: 13.5px;
      color: var(--text-muted);
      margin: 0 0 12px;
    }

    .progress-bar-track {
      height: 8px;
      background: var(--bg-surface-alt);
      border-radius: var(--radius-full);
      overflow: hidden;
      margin-bottom: 14px;
    }

    .progress-bar-fill {
      height: 100%;
      background: var(--success);
      border-radius: var(--radius-full);
      transition: width 0.3s ease;
    }

    .issues-list {
      display: flex;
      flex-direction: column;
      gap: 6px;
    }

    .issue-item-line {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 6px 8px;
      border-radius: var(--radius-sm);
      font-size: 13px;
      transition: background-color var(--transition-speed) ease;
    }
    .issue-item-line:hover {
      background-color: var(--bg-hover);
    }

    .issue-item-line.fin .issue-summary {
      text-decoration: line-through;
      color: var(--text-muted);
    }

    .issue-id {
      font-family: monospace;
      font-weight: 600;
      font-size: 12px;
    }

    .issue-summary {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .issue-handler {
      font-size: 12px;
      color: var(--text-subtle);
    }

    .empty-state-panel {
      text-align: center;
      padding: 40px;
      color: var(--text-muted);
    }
    .empty-icon {
      color: var(--text-subtle);
      margin-bottom: 8px;
    }
  `]
})
export class ReleaseNotesComponent {
  @Input() kind: 'roadmap' | 'changelog' = 'roadmap';
  auth = inject(AuthService);
  private api = inject(ApiService);
  data: ReleaseNotes | null = null;
  error = '';

  constructor() {
    effect(() => {
      const pid = this.auth.projectId();
      const call = this.kind === 'changelog' ? this.api.changelog(pid) : this.api.roadmap(pid);
      call.subscribe({
        next: d => { this.data = d; this.error = ''; },
        error: e => { this.data = null; this.error = errMsg(e); }
      });
    });
  }

  percent(done: number, total: number) {
    return total ? Math.round((done / total) * 100) : 0;
  }
}
