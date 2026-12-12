import { Component, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { errMsg } from '../core/auth.interceptor';
import { IconComponent } from '../shared/icon.component';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [FormsModule, IconComponent],
  template: `
  <div class="login-wrapper">
    <div class="login-container">
      
      <!-- Brand & Heading -->
      <div class="login-header">
        <div class="login-logo">
          <app-icon name="bug" size="24" strokeWidth="2.5" />
        </div>
        <h1 class="login-brand">MantisBT</h1>
        <p class="login-subtitle">Enterprise Bug Tracking & Issue Management</p>
      </div>

      <!-- Auth Card -->
      <div class="panel login-card">
        <h2 class="card-title">Sign in to your account</h2>
        
        @if (error) {
          <div class="err">
            <app-icon name="alert-circle" size="16" />
            <span>{{ error }}</span>
          </div>
        }

        <div class="form-group">
          <label>Username</label>
          <input [(ngModel)]="username" (keyup.enter)="go()" placeholder="Enter your username" autofocus>
        </div>

        <div class="form-group">
          <label>Password</label>
          <input type="password" [(ngModel)]="password" (keyup.enter)="go()" placeholder="••••••••">
        </div>

        <button class="primary submit-btn" (click)="go()" [disabled]="busy || !username.trim() || !password">
          <span>{{ busy ? 'Signing in...' : 'Sign in' }}</span>
        </button>

        <div class="login-footer-note">
          <span>Spring Boot 3.3 · Angular 18+ · PostgreSQL</span>
        </div>
      </div>

    </div>
  </div>
  `,
  styles: [`
    .login-wrapper {
      min-height: 100vh;
      display: flex;
      align-items: center;
      justify-content: center;
      background-color: var(--bg-app);
      padding: 24px;
    }

    .login-container {
      width: 100%;
      max-width: 400px;
      display: flex;
      flex-direction: column;
      gap: 20px;
    }

    .login-header {
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 6px;
    }

    .login-logo {
      width: 44px;
      height: 44px;
      border-radius: var(--radius-md);
      background: linear-gradient(135deg, var(--primary) 0%, #1d4ed8 100%);
      color: #fff;
      display: flex;
      align-items: center;
      justify-content: center;
      box-shadow: 0 4px 10px rgba(37, 99, 235, 0.35);
      margin-bottom: 4px;
    }

    .login-brand {
      font-size: 24px;
      font-weight: 800;
      letter-spacing: -0.03em;
      margin: 0;
      color: var(--text-main);
    }

    .login-subtitle {
      font-size: 13px;
      color: var(--text-muted);
      margin: 0;
    }

    .login-card {
      padding: 28px 24px;
      margin-bottom: 0;
      box-shadow: var(--shadow-md);
    }

    .card-title {
      font-size: 16px;
      font-weight: 600;
      margin: 0 0 16px;
      border-bottom: none !important;
      padding-bottom: 0 !important;
    }

    .form-group {
      margin-bottom: 14px;
    }

    .submit-btn {
      width: 100%;
      padding: 10px;
      font-size: 14px;
      margin-top: 6px;
    }

    .login-footer-note {
      text-align: center;
      margin-top: 18px;
      padding-top: 14px;
      border-top: 1px solid var(--border-subtle);
      font-size: 11.5px;
      color: var(--text-subtle);
    }
  `]
})
export class LoginComponent {
  private auth = inject(AuthService);
  private router = inject(Router);
  username = '';
  password = '';
  error = '';
  busy = false;

  go() {
    if (!this.username || !this.password) return;
    this.busy = true;
    this.error = '';
    this.auth.login(this.username, this.password).subscribe({
      next: async () => {
        await this.auth.bootstrap();
        this.router.navigate(['/']);
      },
      error: e => {
        this.error = errMsg(e);
        this.busy = false;
      }
    });
  }
}
