import { Component, DestroyRef, HostListener, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs/operators';
import { FormsModule } from '@angular/forms';
import { AuthService } from './core/auth.service';
import { FeatureService } from './core/feature.service';
import { IconComponent } from './shared/icon.component';

@Component({
  selector: 'app-layout',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, FormsModule, IconComponent],
  template: `
  <div class="app-root" [class.dark-theme]="isDark()" [class.sidebar-collapsed]="collapsed() && !isMobile()" [class.mobile-open]="mobileOpen()">
    
    <!-- Mobile Backdrop -->
    @if (mobileOpen()) {
      <div class="mobile-backdrop" (click)="closeMobileSidebar()"></div>
    }

    <!-- Modern Sidebar -->
    <aside class="sidebar">
      <!-- Sidebar Header / Brand -->
      <div class="sidebar-header">
        <a routerLink="/" class="brand" (click)="closeMobileSidebar()">
          <div class="brand-logo">
            <app-icon name="bug" size="20" strokeWidth="2.4" />
          </div>
          @if (!collapsed() || isMobile()) {
            <span class="brand-text">MantisBT</span>
            <span class="brand-tag">SaaS</span>
          }
        </a>

        @if (isMobile()) {
          <button class="icon-btn close-btn" (click)="closeMobileSidebar()" title="Close sidebar">
            <app-icon name="x" size="18" />
          </button>
        }
      </div>

      <!-- Navigation Structure -->
      <div class="sidebar-nav">

        <!-- WORKSPACE Group -->
        <div class="nav-group">
          @if (!collapsed() || isMobile()) {
            <button type="button" class="group-toggle" [attr.aria-expanded]="isGroupOpen('workspace')" (click)="toggleGroup('workspace')">
              <span class="group-title">WORKSPACE</span>
              <app-icon [name]="isGroupOpen('workspace') ? 'chevron-down' : 'chevron-right'" size="13" />
            </button>
          }
          @if (collapsed() && !isMobile() || isGroupOpen('workspace')) {
            <div class="nav-items">
              <a routerLink="/" routerLinkActive="active" [routerLinkActiveOptions]="{exact:true}" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Dashboard' : null">
                <span class="item-icon"><app-icon name="layout-dashboard" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Dashboard</span> }
              </a>
              <a routerLink="/my-view" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'My Issues' : null">
                <span class="item-icon"><app-icon name="user-check" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">My Issues</span> }
              </a>
              <a routerLink="/issues" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'All Issues' : null">
                <span class="item-icon"><app-icon name="bug" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">All Issues</span> }
              </a>
              <a routerLink="/report" routerLinkActive="active" class="nav-item nav-item-highlight" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Report Issue' : null">
                <span class="item-icon"><app-icon name="plus-circle" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Report Issue</span> }
              </a>
            </div>
          }
        </div>

        <!-- AGILE Group: only for editions/projects that include Agile -->
        @if (features.isAgile()) {
          <div class="nav-group">
            @if (!collapsed() || isMobile()) {
              <button type="button" class="group-toggle" [attr.aria-expanded]="isGroupOpen('agile')" (click)="toggleGroup('agile')">
                <span class="group-title">AGILE</span>
                <app-icon [name]="isGroupOpen('agile') ? 'chevron-down' : 'chevron-right'" size="13" />
              </button>
            }
            @if (collapsed() && !isMobile() || isGroupOpen('agile')) {
              <div class="nav-items">
                <a routerLink="/agile" routerLinkActive="active" [routerLinkActiveOptions]="{exact:true}" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Agile Overview' : null">
                  <span class="item-icon"><app-icon name="folder-kanban" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Agile Overview</span> }
                </a>
                <a routerLink="/agile/epics" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Epics' : null">
                  <span class="item-icon"><app-icon name="map" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Epics</span> }
                </a>
                <a routerLink="/agile/stories" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'User Stories' : null">
                  <span class="item-icon"><app-icon name="tag" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">User Stories</span> }
                </a>
                <a routerLink="/agile/tasks" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Tasks' : null">
                  <span class="item-icon"><app-icon name="check-circle" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Tasks</span> }
                </a>
                <a routerLink="/agile/hierarchy" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Issue Hierarchy' : null">
                  <span class="item-icon"><app-icon name="git-pull-request" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Issue Hierarchy</span> }
                </a>
                @if (features.isScrum()) {
                  <a routerLink="/agile/backlog" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Product Backlog' : null">
                    <span class="item-icon"><app-icon name="sliders" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Product Backlog</span> }
                  </a>
                  <a routerLink="/agile/sprints" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Sprints' : null">
                    <span class="item-icon"><app-icon name="clock" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Sprints</span> }
                  </a>
                  <a routerLink="/agile/scrum-board" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Scrum Board' : null">
                    <span class="item-icon"><app-icon name="folder-kanban" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Scrum Board</span> }
                  </a>
                }
                @if (features.isKanban()) {
                  <a routerLink="/agile/kanban-board" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Kanban Board' : null">
                    <span class="item-icon"><app-icon name="folder-kanban" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Kanban Board</span> }
                  </a>
                }
                <a routerLink="/agile/reports" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Reports & Analytics' : null">
                  <span class="item-icon"><app-icon name="bar-chart-2" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Reports & Analytics</span> }
                </a>
              </div>
            }
          </div>
        }

        <!-- PROJECT Group -->
        <div class="nav-group">
          @if (!collapsed() || isMobile()) {
            <button type="button" class="group-toggle" [attr.aria-expanded]="isGroupOpen('project')" (click)="toggleGroup('project')">
              <span class="group-title">PROJECT</span>
              <app-icon [name]="isGroupOpen('project') ? 'chevron-down' : 'chevron-right'" size="13" />
            </button>
          }
          @if (collapsed() && !isMobile() || isGroupOpen('project')) {
            <div class="nav-items">
              <a routerLink="/projects" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Projects' : null">
                <span class="item-icon"><app-icon name="folder-kanban" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Projects</span> }
              </a>
              <a routerLink="/summary" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Project Overview' : null">
                <span class="item-icon"><app-icon name="bar-chart-2" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Overview & Summary</span> }
              </a>
              <a routerLink="/roadmap" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Roadmap' : null">
                <span class="item-icon"><app-icon name="map" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Roadmap</span> }
              </a>
              <a routerLink="/changelog" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Changelog' : null">
                <span class="item-icon"><app-icon name="git-pull-request" size="18" /></span>
                @if (!collapsed() || isMobile()) { <span class="item-label">Changelog</span> }
              </a>
              @if (auth.currentProject()) {
                <a routerLink="/import-export" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Import / Export' : null">
                  <span class="item-icon"><app-icon name="upload" size="18" /></span>
                  @if (!collapsed() || isMobile()) { <span class="item-label">Import / Export</span> }
                </a>
              }
            </div>
          }
        </div>

        <!-- MANAGEMENT Group -->
        @if (auth.isAdmin() || (auth.user()?.accessLevel ?? 0) >= 55 || (auth.config().timeTracking && auth.isManager())) {
          <div class="nav-group">
            @if (!collapsed() || isMobile()) {
              <button type="button" class="group-toggle" [attr.aria-expanded]="isGroupOpen('management')" (click)="toggleGroup('management')">
                <span class="group-title">MANAGEMENT</span>
                <app-icon [name]="isGroupOpen('management') ? 'chevron-down' : 'chevron-right'" size="13" />
              </button>
            }
            @if (collapsed() && !isMobile() || isGroupOpen('management')) {
              <div class="nav-items">
                @if (auth.isAdmin()) {
                  <a routerLink="/users" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Users' : null">
                    <span class="item-icon"><app-icon name="users" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Users</span> }
                  </a>
                }
                @if (auth.isAdmin() || (auth.user()?.accessLevel ?? 0) >= 55) {
                  <a routerLink="/custom-fields" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Field Definitions' : null">
                    <span class="item-icon"><app-icon name="sliders" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Field Definitions</span> }
                  </a>
                }
                @if (auth.config().timeTracking && auth.isManager()) {
                  <a routerLink="/time-report" routerLinkActive="active" class="nav-item" (click)="closeMobileSidebar()" [attr.title]="collapsed() ? 'Time Report' : null">
                    <span class="item-icon"><app-icon name="clock" size="18" /></span>
                    @if (!collapsed() || isMobile()) { <span class="item-label">Time Report</span> }
                  </a>
                }
              </div>
            }
          </div>
        }

      </div>

      <!-- Sidebar Footer / Bottom Collapse Toggle -->
      <div class="sidebar-footer">
        @if (!isMobile()) {
          <button class="collapse-btn" (click)="toggleCollapse()" [attr.title]="collapsed() ? 'Expand sidebar' : 'Collapse sidebar'">
            <app-icon [name]="collapsed() ? 'chevron-right' : 'chevron-left'" size="16" />
            @if (!collapsed()) {
              <span>Collapse</span>
            }
          </button>
        }
      </div>
    </aside>

    <!-- Main Content Wrapper -->
    <div class="content-wrapper">
      
      <!-- Minimalist Top Header -->
      <header class="top-header">
        <div class="header-left">
          <!-- Mobile or Desktop Sidebar Toggle -->
          <button class="icon-btn toggle-btn" (click)="handleToggleClick()" title="Toggle sidebar">
            <app-icon name="menu" size="20" />
          </button>

          <!-- Breadcrumbs / Active Context -->
          <div class="header-breadcrumb">
            <span class="crumb-prefix">Workspace</span>
            <span class="crumb-separator">/</span>
            <span class="crumb-current">{{ currentSection() }}</span>
          </div>
        </div>

        <div class="header-right">
          <!-- Global Project Switcher -->
          <div class="project-selector-wrapper">
            <span class="proj-icon"><app-icon name="folder-kanban" size="15" /></span>
            <select class="project-selector" [ngModel]="auth.projectId()" (ngModelChange)="auth.selectProject($event)">
              <option [ngValue]="null">All Projects</option>
              @for (o of auth.projectOptions(); track o.project.id) {
                <option [ngValue]="o.project.id">{{ o.label }}</option>
              }
            </select>
          </div>

          <!-- Quick Search Trigger (navigates to issues with search) -->
          <div class="search-box">
            <app-icon name="search" size="15" extraClass="search-icon" />
            <input 
              type="text" 
              placeholder="Search issues..." 
              [(ngModel)]="searchQuery" 
              (keyup.enter)="onSearch()" />
          </div>

          <!-- Compact Mobile Search Trigger -->
          <button class="icon-btn mobile-search-btn" (click)="toggleMobileSearch()" [attr.aria-expanded]="mobileSearchOpen()" title="Search issues">
            <app-icon name="search" size="18" />
          </button>

          <!-- Theme Toggle -->
          <button class="icon-btn theme-toggle" (click)="toggleTheme()" [title]="isDark() ? 'Switch to light mode' : 'Switch to dark mode'">
            <app-icon [name]="isDark() ? 'sun' : 'moon'" size="18" />
          </button>

          <!-- User Profile Dropdown -->
          <div class="user-menu-container">
            <button class="user-avatar-btn" (click)="toggleUserMenu($event)" title="User Menu">
              <div class="avatar-circle">
                {{ userInitials() }}
              </div>
              <span class="username-text">{{ auth.user()?.username }}</span>
            </button>

            @if (userMenuOpen()) {
              <div class="user-dropdown-menu" (click)="$event.stopPropagation()">
                <div class="user-info-banner">
                  <div class="user-name">{{ auth.user()?.realname || auth.user()?.username }}</div>
                  <div class="user-email">{{ auth.user()?.email || auth.user()?.username }}</div>
                  <span class="user-role-badge">{{ auth.label('access', auth.user()?.accessLevel) }}</span>
                </div>
                <div class="dropdown-divider"></div>
                <a routerLink="/account" class="dropdown-link" (click)="userMenuOpen.set(false)">
                  <app-icon name="settings" size="16" />
                  <span>My Profile & Settings</span>
                </a>
                <div class="dropdown-divider"></div>
                <button class="dropdown-link logout-link" (click)="auth.logout()">
                  <app-icon name="log-out" size="16" />
                  <span>Sign out</span>
                </button>
              </div>
            }
          </div>

        </div>
      </header>

      @if (mobileSearchOpen() && isMobile()) {
        <div class="mobile-search-bar">
          <div class="search-box mobile-search-input">
            <app-icon name="search" size="15" extraClass="search-icon" />
            <input
              type="text"
              placeholder="Search issues by ID or keyword..."
              [(ngModel)]="searchQuery"
              (keyup.enter)="onSearch(); mobileSearchOpen.set(false)" />
          </div>
          <button class="small primary" (click)="onSearch(); mobileSearchOpen.set(false)">Go</button>
          <button class="icon-btn" (click)="mobileSearchOpen.set(false)" title="Close search"><app-icon name="x" size="16" /></button>
        </div>
      }

      <!-- Main Router Outlet Page View -->
      <main class="page-content" (click)="onPageClick()">
        @if (auth.projects().length === 0 && auth.isAdmin()) {
          <div class="project-access-notice">
            No projects have been created yet. <a routerLink="/projects">Create one from Projects</a>.
          </div>
        } @else if (auth.projects().length === 0) {
          <div class="project-access-notice" role="status">
            You do not have access to a project yet. Please ask your administrator to assign you to a project.
          </div>
        }
        <router-outlet />
      </main>

    </div>

  </div>
  `,
  styles: [`
    .app-root {
      display: flex;
      min-height: 100vh;
      background-color: var(--bg-app);
      color: var(--text-main);
      overflow-x: hidden;
    }

    /* Mobile Backdrop */
    .mobile-backdrop {
      position: fixed;
      inset: 0;
      background: rgba(0, 0, 0, 0.45);
      backdrop-filter: blur(2px);
      z-index: 90;
      animation: fadeIn 0.2s ease;
    }

    @keyframes fadeIn {
      from { opacity: 0; }
      to { opacity: 1; }
    }

    /* Sidebar Styling */
    .sidebar {
      position: fixed;
      top: 0;
      bottom: 0;
      left: 0;
      width: var(--sidebar-expanded-width);
      background-color: var(--bg-surface);
      border-right: 1px solid var(--border);
      display: flex;
      flex-direction: column;
      z-index: 100;
      transition: width var(--transition-speed) ease, transform var(--transition-speed) ease;
    }

    .sidebar-collapsed .sidebar {
      width: var(--sidebar-collapsed-width);
    }

    .sidebar-header {
      height: var(--header-height);
      padding: 0 16px;
      display: flex;
      align-items: center;
      justify-content: space-between;
      border-bottom: 1px solid var(--border-subtle);
    }

    .brand {
      display: flex;
      align-items: center;
      gap: 10px;
      text-decoration: none;
      color: var(--text-main);
      font-weight: 700;
      font-size: 16px;
    }

    .brand-logo {
      width: 32px;
      height: 32px;
      border-radius: var(--radius-sm);
      background: linear-gradient(135deg, var(--primary) 0%, #1d4ed8 100%);
      color: #fff;
      display: flex;
      align-items: center;
      justify-content: center;
      box-shadow: 0 2px 4px rgba(37, 99, 235, 0.3);
      flex-shrink: 0;
    }

    .brand-text {
      letter-spacing: -0.02em;
    }

    .brand-tag {
      font-size: 10px;
      background: var(--primary-light);
      color: var(--primary);
      padding: 2px 6px;
      border-radius: var(--radius-full);
      font-weight: 600;
    }

    .sidebar-nav {
      flex: 1;
      overflow-y: auto;
      overflow-x: hidden;
      padding: 16px 10px;
      display: flex;
      flex-direction: column;
      gap: 20px;
    }

    .nav-group {
      display: flex;
      flex-direction: column;
      gap: 4px;
    }

    .group-toggle {
      width: 100%;
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 4px 10px;
      border: none;
      background: transparent;
      box-shadow: none;
      color: var(--text-subtle);
      border-radius: var(--radius-sm);
    }

    .group-toggle:hover {
      background: var(--bg-hover);
      color: var(--text-main);
    }

    .group-title {
      font-size: 11px;
      font-weight: 600;
      color: inherit;
      letter-spacing: 0.08em;
      text-transform: uppercase;
    }

    .nav-items {
      display: flex;
      flex-direction: column;
      gap: 3px;
    }

    .nav-item {
      display: flex;
      align-items: center;
      gap: 12px;
      padding: 8px 10px;
      border-radius: var(--radius-sm);
      color: var(--text-muted);
      text-decoration: none;
      font-size: 13.5px;
      font-weight: 500;
      transition: all var(--transition-speed) ease;
      white-space: nowrap;
    }

    .nav-item:hover {
      background-color: var(--bg-hover);
      color: var(--text-main);
      text-decoration: none;
    }

    .nav-item.active {
      background-color: var(--primary-light);
      color: var(--primary);
      font-weight: 600;
    }

    .nav-item.nav-item-highlight {
      color: var(--primary);
    }
    .nav-item.nav-item-highlight:hover {
      background-color: var(--primary-light);
    }

    .item-icon {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 20px;
      flex-shrink: 0;
    }

    .item-label {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .sidebar-collapsed .nav-item {
      justify-content: center;
      padding: 8px 0;
    }

    .sidebar-footer {
      padding: 12px 14px;
      border-top: 1px solid var(--border-subtle);
      display: flex;
      align-items: center;
    }

    .collapse-btn {
      width: 100%;
      display: flex;
      align-items: center;
      gap: 8px;
      justify-content: flex-start;
      border: none;
      background: none;
      box-shadow: none;
      color: var(--text-muted);
      padding: 6px 8px;
      font-size: 12px;
    }
    .collapse-btn:hover {
      background-color: var(--bg-hover);
      color: var(--text-main);
    }

    .sidebar-collapsed .collapse-btn {
      justify-content: center;
      padding: 6px 0;
    }

    /* Content Wrapper & Top Header */
    .content-wrapper {
      flex: 1;
      margin-left: var(--sidebar-expanded-width);
      display: flex;
      flex-direction: column;
      min-width: 0;
      transition: margin-left var(--transition-speed) ease;
    }

    .project-access-notice {
      margin: 16px 24px 0;
      padding: 12px 16px;
      border: 1px solid var(--info-border);
      border-radius: var(--radius-sm);
      background: var(--info-bg);
      color: var(--info-text);
      font-size: 13px;
    }

    .project-access-notice a {
      color: inherit;
      font-weight: 600;
      text-decoration: underline;
    }

    .sidebar-collapsed .content-wrapper {
      margin-left: var(--sidebar-collapsed-width);
    }

    .top-header {
      position: sticky;
      top: 0;
      height: var(--header-height);
      background-color: var(--bg-surface);
      border-bottom: 1px solid var(--border);
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 0 24px;
      z-index: 50;
      backdrop-filter: blur(8px);
    }

    .header-left {
      display: flex;
      align-items: center;
      gap: 12px;
      min-width: 0;
      flex: 1;
    }

    .header-breadcrumb {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 13.5px;
      min-width: 0;
      overflow: hidden;
    }

    .crumb-current {
      font-weight: 600;
      color: var(--text-main);
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }

    .header-right {
      display: flex;
      align-items: center;
      gap: 10px;
      flex-shrink: 0;
    }

    .mobile-search-btn {
      display: none;
    }

    .mobile-search-bar {
      display: flex;
      align-items: center;
      gap: 8px;
      padding: 8px 16px;
      background: var(--bg-surface);
      border-bottom: 1px solid var(--border);
    }

    .mobile-search-input {
      flex: 1;
      display: flex !important;
    }

    .mobile-search-input input {
      width: 100% !important;
    }

    .icon-btn {
      width: 34px;
      height: 34px;
      border-radius: var(--radius-sm);
      border: 1px solid var(--border);
      background: var(--bg-surface);
      color: var(--text-muted);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 0;
      cursor: pointer;
      box-shadow: var(--shadow-xs);
    }

    .icon-btn:hover {
      background: var(--bg-hover);
      color: var(--text-main);
    }

    .header-breadcrumb {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 13.5px;
    }

    .crumb-prefix {
      color: var(--text-subtle);
    }

    .crumb-separator {
      color: var(--border);
    }

    .crumb-current {
      font-weight: 600;
      color: var(--text-main);
    }

    .header-right {
      display: flex;
      align-items: center;
      gap: 12px;
    }

    /* Global Project Switcher */
    .project-selector-wrapper {
      position: relative;
      display: flex;
      align-items: center;
    }

    .proj-icon {
      position: absolute;
      left: 10px;
      color: var(--text-muted);
      pointer-events: none;
    }

    .project-selector {
      padding-left: 32px;
      padding-right: 24px;
      height: 34px;
      font-size: 13px;
      background-color: var(--bg-surface-alt);
      border-color: var(--border);
      border-radius: var(--radius-sm);
      min-width: 170px;
      cursor: pointer;
    }

    /* Quick Search Input */
    .search-box {
      position: relative;
      display: flex;
      align-items: center;
    }

    .search-icon {
      position: absolute;
      left: 10px;
      color: var(--text-subtle);
      pointer-events: none;
    }

    .search-box input {
      padding-left: 32px;
      height: 34px;
      width: 200px;
      font-size: 13px;
      background-color: var(--bg-surface-alt);
      border-color: var(--border);
      border-radius: var(--radius-sm);
      transition: width var(--transition-speed) ease, border-color var(--transition-speed) ease;
    }

    .search-box input:focus {
      width: 250px;
      background-color: var(--bg-surface);
    }

    /* User Profile Dropdown */
    .user-menu-container {
      position: relative;
    }

    .user-avatar-btn {
      display: flex;
      align-items: center;
      gap: 8px;
      background: none;
      border: none;
      padding: 4px;
      box-shadow: none;
      cursor: pointer;
    }

    .user-avatar-btn:hover {
      background: none;
    }

    .avatar-circle {
      width: 32px;
      height: 32px;
      border-radius: var(--radius-full);
      background: linear-gradient(135deg, #3b82f6 0%, #1e40af 100%);
      color: #fff;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: 12px;
      font-weight: 600;
      box-shadow: var(--shadow-xs);
    }

    .username-text {
      font-size: 13px;
      font-weight: 500;
      color: var(--text-main);
    }

    .user-dropdown-menu {
      position: absolute;
      right: 0;
      top: calc(100% + 8px);
      width: 220px;
      background: var(--bg-surface);
      border: 1px solid var(--border);
      border-radius: var(--radius-md);
      box-shadow: var(--shadow-lg);
      padding: 8px;
      z-index: 100;
      animation: fadeIn 0.15s ease;
    }

    .user-info-banner {
      padding: 8px 10px 10px;
    }

    .user-name {
      font-weight: 600;
      font-size: 13.5px;
      color: var(--text-main);
    }

    .user-email {
      font-size: 12px;
      color: var(--text-muted);
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      margin-top: 1px;
    }

    .user-role-badge {
      display: inline-block;
      margin-top: 6px;
      padding: 1px 7px;
      background: var(--bg-surface-alt);
      color: var(--primary);
      border-radius: var(--radius-full);
      font-size: 11px;
      font-weight: 600;
    }

    .dropdown-divider {
      height: 1px;
      background: var(--border-subtle);
      margin: 4px 0;
    }

    .dropdown-link {
      display: flex;
      align-items: center;
      gap: 10px;
      width: 100%;
      padding: 8px 10px;
      border-radius: var(--radius-sm);
      border: none;
      background: none;
      box-shadow: none;
      color: var(--text-muted);
      font-size: 13px;
      text-decoration: none;
      cursor: pointer;
      text-align: left;
    }

    .dropdown-link:hover {
      background: var(--bg-hover);
      color: var(--text-main);
      text-decoration: none;
    }

    .dropdown-link.logout-link {
      color: var(--danger);
    }
    .dropdown-link.logout-link:hover {
      background: var(--danger-bg);
      color: var(--danger-text);
    }

    /* Page Content */
    .page-content {
      flex: 1;
      padding: 24px;
    }

    /* Responsive Behaviors */
    @media (max-width: 1024px) {
      .top-header {
        padding: 0 16px;
      }
      .page-content {
        padding: 18px;
      }
      .search-box input {
        width: 160px;
      }
      .search-box input:focus {
        width: 200px;
      }
      .project-selector {
        min-width: 140px;
        max-width: 180px;
      }
    }

    @media (max-width: 900px) {
      .sidebar {
        transform: translateX(-100%);
        width: 260px !important;
      }
      .mobile-open .sidebar {
        transform: translateX(0);
      }
      .content-wrapper {
        margin-left: 0 !important;
      }
      .search-box {
        display: none;
      }
      .mobile-search-btn {
        display: inline-flex;
      }
      .username-text {
        display: none;
      }
      .crumb-prefix, .crumb-separator {
        display: none;
      }
      .project-selector {
        min-width: 0;
        max-width: 150px;
      }
      .top-header {
        padding: 0 12px;
      }
      .page-content {
        padding: 14px;
      }
    }

    @media (max-width: 480px) {
      .project-selector {
        max-width: 118px;
        font-size: 12px;
        padding-left: 28px;
        padding-right: 18px;
      }
      .header-right {
        gap: 6px;
      }
      .page-content {
        padding: 12px;
      }
    }
  `]
})
export class LayoutComponent implements OnInit {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private router = inject(Router);
  private destroyRef = inject(DestroyRef);

  collapsed = signal<boolean>(false);
  mobileOpen = signal<boolean>(false);
  isMobile = signal<boolean>(false);
  isDark = signal<boolean>(false);
  userMenuOpen = signal<boolean>(false);
  mobileSearchOpen = signal<boolean>(false);
  currentUrl = signal<string>(this.router.url);
  collapsedGroups = signal<Record<string, boolean>>({});
  searchQuery = '';

  userInitials = computed(() => {
    const user = this.auth.user();
    if (!user) return 'M';
    const name = user.realname || user.username || '';
    const parts = name.trim().split(/\s+/);
    if (parts.length >= 2) {
      return (parts[0][0] + parts[1][0]).toUpperCase();
    }
    return name.slice(0, 2).toUpperCase();
  });

  currentSection = computed(() => {
    const url = this.currentUrl();
    if (url === '/' || url === '') return 'Dashboard';
    if (url.startsWith('/my-view')) return 'My Issues';
    if (url.startsWith('/agile/hierarchy')) return 'Issue Hierarchy';
    if (url.startsWith('/agile/backlog')) return 'Product Backlog';
    if (url.startsWith('/agile/sprints')) return 'Sprints';
    if (url.startsWith('/agile/scrum-board')) return 'Scrum Board';
    if (url.startsWith('/agile/kanban-board')) return 'Kanban Board';
    if (url.startsWith('/agile/reports')) return 'Reports & Analytics';
    if (url.startsWith('/agile/epics')) return 'Epic Management';
    if (url.startsWith('/agile/stories')) return 'User Story Management';
    if (url.startsWith('/agile/tasks')) return 'Task Management';
    if (url.startsWith('/agile')) return 'Agile Overview';
    if (url.startsWith('/issues')) return 'Issue Management';
    if (url.startsWith('/report')) return 'Report Issue';
    if (url.startsWith('/projects')) return 'Projects';
    if (url.startsWith('/summary')) return 'Overview & Analytics';
    if (url.startsWith('/roadmap')) return 'Roadmap';
    if (url.startsWith('/changelog')) return 'Changelog';
    if (url.startsWith('/users')) return 'User Management';
    if (url.startsWith('/custom-fields')) return 'Field Definitions';
    if (url.startsWith('/dashboards')) return 'Custom Dashboards';
    if (url.startsWith('/bug-aging')) return 'Bug Aging';
    if (url.startsWith('/import-export')) return 'Import / Export';
    if (url.startsWith('/project-config')) return 'Project Settings';
    if (url.startsWith('/board-config')) return 'Board Columns';
    if (url.startsWith('/custom-field-rules')) return 'Field Rules';
    if (url.startsWith('/time-report')) return 'Time Tracking';
    if (url.startsWith('/account')) return 'Account Settings';
    return 'MantisBT';
  });

  ngOnInit() {
    this.checkScreenSize();
    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd), takeUntilDestroyed(this.destroyRef))
      .subscribe(e => this.currentUrl.set(e.urlAfterRedirects));
    // Restore collapsed preference
    const savedCollapsed = localStorage.getItem('mantis.sidebar.collapsed');
    if (savedCollapsed !== null) {
      this.collapsed.set(savedCollapsed === 'true');
    }
    try {
      const savedGroups = localStorage.getItem('mantis.sidebar.groups');
      if (savedGroups) this.collapsedGroups.set(JSON.parse(savedGroups));
    } catch {}
    // Restore theme preference
    const savedTheme = localStorage.getItem('mantis.theme');
    if (savedTheme === 'dark') {
      this.isDark.set(true);
      document.documentElement.setAttribute('data-theme', 'dark');
    }
  }

  @HostListener('window:resize')
  onResize() {
    this.checkScreenSize();
  }

  @HostListener('document:keydown.escape')
  onEscape() {
    this.mobileOpen.set(false);
    this.userMenuOpen.set(false);
    this.mobileSearchOpen.set(false);
  }

  isGroupOpen(group: string): boolean {
    return !this.collapsedGroups()[group];
  }

  toggleGroup(group: string) {
    this.collapsedGroups.update(cur => {
      const next = { ...cur, [group]: !cur[group] };
      localStorage.setItem('mantis.sidebar.groups', JSON.stringify(next));
      return next;
    });
  }

  toggleMobileSearch() {
    this.mobileSearchOpen.update(v => !v);
  }

  private checkScreenSize() {
    const mobile = window.innerWidth <= 900;
    this.isMobile.set(mobile);
    if (!mobile && this.mobileOpen()) {
      this.mobileOpen.set(false);
    }
  }

  handleToggleClick() {
    if (this.isMobile()) {
      this.mobileOpen.update(v => !v);
    } else {
      this.toggleCollapse();
    }
  }

  toggleCollapse() {
    this.collapsed.update(v => {
      const next = !v;
      localStorage.setItem('mantis.sidebar.collapsed', String(next));
      return next;
    });
  }

  closeMobileSidebar() {
    if (this.isMobile()) {
      this.mobileOpen.set(false);
    }
  }

  toggleTheme() {
    this.isDark.update(v => {
      const next = !v;
      if (next) {
        document.documentElement.setAttribute('data-theme', 'dark');
        localStorage.setItem('mantis.theme', 'dark');
      } else {
        document.documentElement.removeAttribute('data-theme');
        localStorage.setItem('mantis.theme', 'light');
      }
      return next;
    });
  }

  toggleUserMenu(event: MouseEvent) {
    event.stopPropagation();
    this.userMenuOpen.update(v => !v);
  }

  onPageClick() {
    if (this.userMenuOpen()) {
      this.userMenuOpen.set(false);
    }
  }

  onSearch() {
    const q = this.searchQuery.trim();
    if (q) {
      this.router.navigate(['/issues'], { queryParams: { q } });
    }
  }
}
