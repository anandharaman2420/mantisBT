import { Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { errMsg } from '../core/auth.interceptor';
import { ManagedUserView } from '../core/models';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-users',
  standalone: true,
  imports: [FormsModule, DatePipe, IconComponent],
  template: `
  <div class="users-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Manage Users</h1>
        <p class="page-subtitle">Manage accounts separately from each user's project-specific role assignments.</p>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    <!-- Create or Edit User Form Card -->
    <div class="panel user-form-panel">
      <div class="panel-header">
        <h2>{{ f.id ? 'Edit User: ' + f.username : 'Create New User' }}</h2>
      </div>
      
      <div class="form-row-grid">
        <div class="form-group">
          <label>Username <span class="req">*</span></label>
          <input [(ngModel)]="f.username" placeholder="johndoe">
        </div>
        <div class="form-group">
          <label>Real Name</label>
          <input [(ngModel)]="f.realname" placeholder="John Doe">
        </div>
        <div class="form-group">
          <label>Email Address</label>
          <input [(ngModel)]="f.email" placeholder="john@example.com">
        </div>
        <div class="form-group">
          <label>Password {{ f.id ? '(Leave blank to keep)' : '*' }}</label>
          <input type="password" [(ngModel)]="f.password" placeholder="••••••••">
        </div>
        <div class="form-group">
          <label>Global Access Level</label>
          <select [(ngModel)]="f.accessLevel">
            @for (o of levels(); track o.value) {
              <option [ngValue]="o.value">{{ o.label }}</option>
            }
          </select>
          <span class="muted small">Global administrator access applies across projects. Other users need explicit project assignments below.</span>
        </div>
        <div class="form-group check-group">
          <label>&nbsp;</label>
          <label class="checkbox-label">
            <input type="checkbox" [(ngModel)]="f.enabled">
            <span>Account Enabled</span>
          </label>
        </div>
        <div class="form-group btn-group-inline">
          <label>&nbsp;</label>
          <div class="btn-wrap">
            <button class="primary" (click)="save()" [disabled]="!f.username.trim()">
              {{ f.id ? 'Update User' : 'Create User' }}
            </button>
            @if (f.id) {
              <button (click)="reset()">Cancel</button>
            }
          </div>
        </div>

      </div>

      <div class="project-assignments">
        <div>
          <h3>Project access</h3>
          <p class="muted small">Assign one or more projects with a separate role for each. Only these projects, and configured inherited child projects, are visible to non-administrators.</p>
        </div>
        @for (assignment of f.projectAssignments; track $index) {
          <div class="project-assignment-row">
            <label>
              Project
              <select [(ngModel)]="assignment.projectId">
                <option [ngValue]="null">Select project</option>
                @for (o of availableProjects(assignment); track o.project.id) {
                  <option [ngValue]="o.project.id">{{ o.label }}</option>
                }
              </select>
            </label>
            <label>
              Project role
              <select [(ngModel)]="assignment.accessLevel">
                @for (o of projectRoles(); track o.value) {
                  <option [ngValue]="o.value">{{ o.label }}</option>
                }
              </select>
            </label>
            <button type="button" class="small danger" (click)="removeProjectAssignment($index)">Remove</button>
          </div>
        } @empty {
          <p class="muted small">No project access assigned. This account will not see project data until assigned.</p>
        }
        <button type="button" class="small" (click)="addProjectAssignment()" [disabled]="!availableProjects().length">
          Add project access
        </button>
      </div>
    </div>

    <!-- Users Table Card -->
    <div class="panel table-panel">
      <div class="panel-header" style="padding: 16px 20px 12px; margin-bottom: 0;">
        <h2>Registered Accounts ({{ users.length }})</h2>
      </div>

      <div class="table-responsive">
        <table>
          <thead>
            <tr>
              <th>Username</th>
              <th>Real Name</th>
              <th>Email</th>
              <th>Access Level</th>
              <th>Projects</th>
              <th>Status</th>
              <th>Last Visit</th>
              <th class="right">Actions</th>
            </tr>
          </thead>
          <tbody>
            @for (u of users; track u.id) {
              <tr>
                <td>
                  <div class="user-cell">
                    <span class="user-avatar">{{ u.username.slice(0, 1).toUpperCase() }}</span>
                    <strong class="user-username">{{ u.username }}</strong>
                  </div>
                </td>
                <td>{{ u.realname || '–' }}</td>
                <td>{{ u.email || '–' }}</td>
                <td>
                  <span class="access-pill">{{ auth.label('access', u.accessLevel) }}</span>
                </td>
                <td>
                  @if (u.accessLevel >= 90) {
                    <span class="project-access-badge">All projects (global admin)</span>
                  } @else if (u.projectAssignments.length) {
                    <div class="project-access-list">
                      @for (assignment of u.projectAssignments; track assignment.projectId) {
                        <span class="project-access-badge">
                          {{ assignment.projectName }} ({{ auth.label('access', assignment.accessLevel) }})
                        </span>
                      }
                    </div>
                  } @else {
                    <span class="muted small">No project access</span>
                  }
                </td>
                <td>
                  <span class="chip" [class.s80]="u.enabled" [class.s10]="!u.enabled">
                    {{ u.enabled ? 'Active' : 'Disabled' }}
                  </span>
                </td>
                <td class="nowrap">{{ u.lastVisit ? (u.lastVisit | date:'yyyy-MM-dd HH:mm') : 'Never' }}</td>
                <td class="right nowrap">
                  <button class="small" (click)="edit(u)">Edit</button>
                  <button class="small danger" (click)="remove(u)" [disabled]="u.id === auth.user()?.id">Delete</button>
                </td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </div>

  </div>
  `,
  styles: [`
    .users-page {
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

    .user-form-panel {
      margin-bottom: 0;
    }

    .form-row-grid {
      display: grid;
      grid-template-columns: repeat(4, minmax(0, 1fr));
      gap: 12px;
      align-items: end;
    }

    .form-group {
      min-width: 0;
    }

    .small { font-size: 12px; }

    .project-assignments {
      display: flex;
      flex-direction: column;
      gap: 10px;
      width: 100%;
      box-sizing: border-box;
      margin-top: 18px;
      padding-top: 16px;
      border-top: 1px solid var(--border-subtle);
    }

    .project-assignments h3 { margin: 0 0 4px; font-size: 15px; }
    .project-assignments p { margin: 0; }

    .project-assignment-row {
      display: flex;
      gap: 10px;
      align-items: flex-end;
      flex-wrap: wrap;
    }

    .project-assignment-row label {
      display: flex;
      flex: 1;
      min-width: 180px;
      flex-direction: column;
      gap: 4px;
      font-size: 12px;
      color: var(--text-muted);
    }

    .check-group {
      min-width: 140px;
    }

    .checkbox-label {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 400;
      font-size: 13px;
      cursor: pointer;
      height: 34px;
    }

    .btn-group-inline {
      grid-column: 1 / -1;
    }

    .btn-wrap {
      display: flex;
      gap: 6px;
    }

    .req { color: var(--danger); }

    .table-panel {
      padding: 0;
      margin-bottom: 0;
      overflow: hidden;
    }

    .user-cell {
      display: flex;
      align-items: center;
      gap: 8px;
    }

    .user-avatar {
      width: 26px;
      height: 26px;
      border-radius: var(--radius-full);
      background: var(--primary-light);
      color: var(--primary);
      display: inline-flex;
      align-items: center;
      justify-content: center;
      font-weight: 700;
      font-size: 11px;
    }

    .user-username {
      font-weight: 600;
    }

    .access-pill {
      font-size: 12px;
      font-weight: 500;
      color: var(--text-muted);
    }

    .project-access-list {
      display: flex;
      flex-wrap: wrap;
      gap: 4px;
      max-width: 360px;
    }

    .project-access-badge {
      display: inline-block;
      max-width: 100%;
      padding: 3px 7px;
      border: 1px solid var(--border-subtle);
      border-radius: var(--radius-full);
      color: var(--text-muted);
      font-size: 11px;
      overflow-wrap: anywhere;
    }

    @media (max-width: 1000px) {
      .form-row-grid {
        grid-template-columns: repeat(2, minmax(0, 1fr));
      }
    }

    @media (max-width: 600px) {
      .form-row-grid {
        grid-template-columns: minmax(0, 1fr);
      }

      .project-assignment-row label {
        min-width: 0;
      }
    }
  `]
})
export class UsersComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  users: ManagedUserView[] = [];
  error = '';
  f: any = this.blank();

  constructor() { this.load(); }
  blank() { return { id: null, username: '', realname: '', email: '', password: '', accessLevel: 25, enabled: true, projectAssignments: [] as { projectId: number | null; accessLevel: number }[] }; }
  levels() { return this.auth.options('access').filter(o => o.value >= 10); }
  projectRoles() { return this.auth.options('access').filter(o => o.value >= 10 && o.value < 90); }
  availableProjects(assignment?: { projectId: number | null }) {
    const used = new Set((this.f.projectAssignments as { projectId: number | null }[])
      .filter(item => item !== assignment && item.projectId !== null)
      .map(item => item.projectId));
    return this.auth.projectOptions().filter(o => !used.has(o.project.id));
  }
  addProjectAssignment() {
    const project = this.availableProjects()[0]?.project;
    if (project) this.f.projectAssignments.push({ projectId: project.id, accessLevel: 25 });
  }
  removeProjectAssignment(index: number) { this.f.projectAssignments.splice(index, 1); }
  load() { this.api.users().subscribe(u => this.users = u); }
  reset() { this.f = this.blank(); }
  edit(u: ManagedUserView) {
    this.f = {
      ...u,
      password: '',
      projectAssignments: u.projectAssignments.map(a => ({ projectId: a.projectId, accessLevel: a.accessLevel }))
    };
  }
  save() {
    const call = this.f.id ? this.api.updateUser(this.f.id, this.f) : this.api.createUser(this.f);
    call.subscribe({ next: () => { this.error = ''; this.reset(); this.load(); }, error: e => this.error = errMsg(e) });
  }
  remove(u: ManagedUserView) {
    if (!confirm('Delete user ' + u.username + '? (Users that reported/handled issues cannot be deleted – disable them instead.)')) return;
    this.api.deleteUser(u.id).subscribe({ next: () => this.load(), error: e => this.error = errMsg(e) });
  }
}
