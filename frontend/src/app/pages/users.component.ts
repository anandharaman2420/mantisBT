import { Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { errMsg } from '../core/auth.interceptor';
import { UserView } from '../core/models';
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
        <p class="page-subtitle">Add team members, modify global permissions, and manage user accounts.</p>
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
      display: flex;
      gap: 12px;
      flex-wrap: wrap;
      align-items: flex-end;
    }

    .form-group {
      flex: 1;
      min-width: 140px;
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
      min-width: 160px;
      flex: 0 0 auto;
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
  `]
})
export class UsersComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  users: UserView[] = [];
  error = '';
  f: any = this.blank();

  constructor() { this.load(); }
  blank() { return { id: null, username: '', realname: '', email: '', password: '', accessLevel: 25, enabled: true }; }
  levels() { return this.auth.options('access').filter(o => o.value >= 10); }
  load() { this.api.users().subscribe(u => this.users = u); }
  reset() { this.f = this.blank(); }
  edit(u: UserView) { this.f = { ...u, password: '' }; }
  save() {
    const call = this.f.id ? this.api.updateUser(this.f.id, this.f) : this.api.createUser(this.f);
    call.subscribe({ next: () => { this.error = ''; this.reset(); this.load(); }, error: e => this.error = errMsg(e) });
  }
  remove(u: UserView) {
    if (!confirm('Delete user ' + u.username + '? (Users that reported/handled issues cannot be deleted – disable them instead.)')) return;
    this.api.deleteUser(u.id).subscribe({ next: () => this.load(), error: e => this.error = errMsg(e) });
  }
}
