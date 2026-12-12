import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-account',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="account-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">My Account</h1>
        <p class="page-subtitle">Manage profile credentials, notification preferences, and password security.</p>
      </div>
    </div>

    @if (msg) {
      <div class="ok">
        <app-icon name="check-circle" size="16" />
        <span>{{ msg }}</span>
      </div>
    }
    @if (err) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ err }}</span>
      </div>
    }

    <div class="account-cards-grid">
      
      <!-- Profile Information Card -->
      <div class="panel">
        <div class="panel-header">
          <h2>User Profile Details</h2>
        </div>
        <div class="profile-avatar-row">
          <div class="large-avatar">
            {{ userInitials() }}
          </div>
          <div>
            <div class="user-display-name">{{ auth.user()?.realname || auth.user()?.username }}</div>
            <div class="user-role-text">{{ auth.label('access', auth.user()?.accessLevel) }}</div>
          </div>
        </div>

        <dl class="kv profile-kv">
          <dt>Username</dt>
          <dd><strong>{{ auth.user()?.username }}</strong></dd>
          <dt>Real Name</dt>
          <dd>{{ auth.user()?.realname || '–' }}</dd>
          <dt>Email Address</dt>
          <dd>{{ auth.user()?.email || '–' }}</dd>
          <dt>Global Access</dt>
          <dd><span class="chip s50">{{ auth.label('access', auth.user()?.accessLevel) }}</span></dd>
        </dl>
      </div>

      <!-- Notifications & Preferences -->
      <div class="panel">
        <div class="panel-header">
          <h2>Notification Preferences</h2>
        </div>
        <p class="muted">Receive automated email alerts whenever tickets assigned to you or reported by you are modified.</p>
        <label class="checkbox-label notif-checkbox">
          <input type="checkbox" [ngModel]="auth.user()?.emailEnabled" (ngModelChange)="setEmail($event)">
          <span>Send email notifications when issues I reported, handle, or monitor change</span>
        </label>
      </div>

      <!-- Security / Change Password -->
      <div class="panel">
        <div class="panel-header">
          <h2>Security & Password</h2>
        </div>
        <div class="form-stack">
          <div class="form-group">
            <label>Current Password</label>
            <input type="password" [(ngModel)]="cur" placeholder="••••••••">
          </div>
          <div class="form-group">
            <label>New Password (Min. 6 characters)</label>
            <input type="password" [(ngModel)]="next" placeholder="••••••••">
          </div>
          <div>
            <button class="primary" (click)="save()" [disabled]="!cur || !next || next.length < 6">
              Update Password
            </button>
          </div>
        </div>
      </div>

    </div>
  </div>
  `,
  styles: [`
    .account-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
      max-width: 720px;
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

    .account-cards-grid {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .profile-avatar-row {
      display: flex;
      align-items: center;
      gap: 16px;
      margin-bottom: 18px;
      padding-bottom: 16px;
      border-bottom: 1px solid var(--border-subtle);
    }

    .large-avatar {
      width: 52px;
      height: 52px;
      border-radius: var(--radius-full);
      background: linear-gradient(135deg, var(--primary) 0%, #1d4ed8 100%);
      color: #fff;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 20px;
      font-weight: 700;
      box-shadow: 0 2px 6px rgba(37, 99, 235, 0.3);
    }

    .user-display-name {
      font-size: 16px;
      font-weight: 700;
    }

    .user-role-text {
      font-size: 12.5px;
      color: var(--text-muted);
    }

    .profile-kv {
      font-size: 13.5px;
    }

    .notif-checkbox {
      margin-top: 8px;
    }

    .checkbox-label {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      font-weight: 400;
      font-size: 13.5px;
      cursor: pointer;
    }

    .form-stack {
      display: flex;
      flex-direction: column;
      gap: 12px;
      max-width: 360px;
    }

    .form-group {
      margin-bottom: 0;
    }
  `]
})
export class AccountComponent {
  auth = inject(AuthService);
  private api = inject(ApiService);
  cur = '';
  next = '';
  msg = '';
  err = '';

  userInitials(): string {
    const u = this.auth.user();
    if (!u) return 'M';
    const name = u.realname || u.username || '';
    const parts = name.trim().split(/\s+/);
    if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
    return name.slice(0, 2).toUpperCase();
  }

  setEmail(v: boolean) {
    this.api.setPreferences(v).subscribe({
      next: u => this.auth.user.set(u),
      error: e => this.err = errMsg(e)
    });
  }

  save() {
    this.msg = '';
    this.err = '';
    this.api.changePassword(this.cur, this.next).subscribe({
      next: r => { this.msg = r.message; this.cur = this.next = ''; },
      error: e => this.err = errMsg(e)
    });
  }
}
