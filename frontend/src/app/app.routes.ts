import { Routes } from '@angular/router';
import {
  adminGuard, agileGuard, authGuard, developerOrAdminGuard, kanbanGuard, scrumGuard, selectedAgileGuard,
  selectedProjectGuard, selectedProjectManagerGuard
} from './core/auth.guard';

export const routes: Routes = [
  { path: 'login', loadComponent: () => import('./pages/login.component').then(m => m.LoginComponent) },
  {
    path: '', canActivate: [authGuard],
    loadComponent: () => import('./layout.component').then(m => m.LayoutComponent),
    children: [
      { path: '', pathMatch: 'full', loadComponent: () => import('./pages/dashboard.component').then(m => m.DashboardComponent) },
      { path: 'summary', loadComponent: () => import('./pages/summary.component').then(m => m.SummaryComponent) },
      { path: 'my-view', loadComponent: () => import('./pages/my-view.component').then(m => m.MyViewComponent) },
      { path: 'roadmap', data: { kind: 'roadmap' }, loadComponent: () => import('./pages/release-notes.component').then(m => m.ReleaseNotesComponent) },
      { path: 'changelog', data: { kind: 'changelog' }, loadComponent: () => import('./pages/release-notes.component').then(m => m.ReleaseNotesComponent) },
      { path: 'issues', loadComponent: () => import('./pages/issue-list.component').then(m => m.IssueListComponent) },
      { path: 'report', loadComponent: () => import('./pages/issue-form.component').then(m => m.IssueFormComponent) },
      { path: 'issues/:id', loadComponent: () => import('./pages/issue-view.component').then(m => m.IssueViewComponent) },
      { path: 'issues/:id/edit', loadComponent: () => import('./pages/issue-form.component').then(m => m.IssueFormComponent) },
      { path: 'agile', canActivate: [agileGuard], loadComponent: () => import('./agile/agile-dashboard.component').then(m => m.AgileDashboardComponent) },
      { path: 'agile/epics', canActivate: [agileGuard], data: { kind: 'epics' }, loadComponent: () => import('./agile/agile-list.component').then(m => m.AgileListComponent) },
      { path: 'agile/stories', canActivate: [agileGuard], data: { kind: 'stories' }, loadComponent: () => import('./agile/agile-list.component').then(m => m.AgileListComponent) },
      { path: 'agile/tasks', canActivate: [agileGuard], data: { kind: 'tasks' }, loadComponent: () => import('./agile/agile-list.component').then(m => m.AgileListComponent) },
      { path: 'agile/subtasks', canActivate: [agileGuard], data: { kind: 'subtasks' }, loadComponent: () => import('./agile/agile-list.component').then(m => m.AgileListComponent) },
      { path: 'agile/hierarchy', canActivate: [agileGuard], loadComponent: () => import('./agile/agile-hierarchy.component').then(m => m.AgileHierarchyComponent) },
      { path: 'agile/hierarchy/:id', canActivate: [agileGuard], loadComponent: () => import('./agile/agile-hierarchy.component').then(m => m.AgileHierarchyComponent) },
      { path: 'agile/backlog', canActivate: [scrumGuard], loadComponent: () => import('./agile/backlog.component').then(m => m.BacklogComponent) },
      { path: 'agile/sprints', canActivate: [scrumGuard], loadComponent: () => import('./agile/sprint-list.component').then(m => m.SprintListComponent) },
      { path: 'agile/sprints/:id', canActivate: [scrumGuard], loadComponent: () => import('./agile/sprint-dashboard.component').then(m => m.SprintDashboardComponent) },
      { path: 'agile/scrum-board', canActivate: [scrumGuard], loadComponent: () => import('./agile/scrum-board.component').then(m => m.ScrumBoardComponent) },
      { path: 'agile/kanban-board', canActivate: [kanbanGuard], loadComponent: () => import('./agile/kanban-board.component').then(m => m.KanbanBoardComponent) },
      { path: 'agile/reports', canActivate: [agileGuard], loadComponent: () => import('./agile/reports.component').then(m => m.AgileReportsComponent) },
      { path: 'projects', loadComponent: () => import('./pages/projects.component').then(m => m.ProjectsComponent) },
      { path: 'dashboards', canActivate: [selectedAgileGuard], loadComponent: () => import('./pages/dashboards.component').then(m => m.DashboardsComponent) },
      { path: 'import-export', canActivate: [selectedProjectGuard], loadComponent: () => import('./pages/import-export.component').then(m => m.ImportExportComponent) },
      { path: 'bug-aging', loadComponent: () => import('./pages/bug-aging.component').then(m => m.BugAgingComponent) },
      { path: 'project-config', loadComponent: () => import('./pages/project-config.component').then(m => m.ProjectConfigComponent) },
      { path: 'board-config', canActivate: [selectedAgileGuard], loadComponent: () => import('./pages/board-config.component').then(m => m.BoardConfigComponent) },
      { path: 'custom-field-rules', canActivate: [selectedProjectManagerGuard], loadComponent: () => import('./pages/custom-field-rules.component').then(m => m.CustomFieldRulesComponent) },
      { path: 'users', canActivate: [adminGuard], loadComponent: () => import('./pages/users.component').then(m => m.UsersComponent) },
      { path: 'custom-fields', canActivate: [developerOrAdminGuard], loadComponent: () => import('./pages/custom-fields.component').then(m => m.CustomFieldsComponent) },
      { path: 'time-report', loadComponent: () => import('./pages/time-report.component').then(m => m.TimeReportComponent) },
      { path: 'account', loadComponent: () => import('./pages/account.component').then(m => m.AccountComponent) }
    ]
  },
  { path: '**', redirectTo: '' }
];
