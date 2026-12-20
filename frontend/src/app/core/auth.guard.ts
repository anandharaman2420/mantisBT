import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';
import { FeatureService } from './feature.service';
import { ACCESS, hasProjectRole } from './project-access.logic';

export const authGuard: CanActivateFn = async () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.loggedIn) return router.createUrlTree(['/login']);
  if (!auth.user()) {
    try { await auth.bootstrap(); } catch { auth.logout(); return false; }
  }
  return true;
};

export const adminGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isAdmin() ? true : inject(Router).createUrlTree(['/']);
};

export const developerOrAdminGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isAdmin() || (auth.user()?.accessLevel ?? 0) >= 55 ? true : inject(Router).createUrlTree(['/']);
};

/** Agile pages need both an Agile edition and a Scrum/Kanban project. */
export const agileGuard: CanActivateFn = () => {
  const features = inject(FeatureService);
  return features.isAgile() ? true : inject(Router).createUrlTree(['/']);
};

/** Project-specific Agile tools need an explicitly selected Scrum or Kanban project. */
export const selectedAgileGuard: CanActivateFn = () => {
  const features = inject(FeatureService);
  return features.isSelectedAgileProject() ? true : inject(Router).createUrlTree(['/']);
};

/** Project custom-field rules require manager access to the selected project. */
export const selectedProjectManagerGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.currentProject()) return router.createUrlTree(['/projects']);
  return auth.isAdmin() || hasProjectRole(auth.currentProject()?.myAccess, ACCESS.MANAGER)
    ? true : router.createUrlTree(['/']);
};

/** Project-scoped pages require a selected project the current user can access. */
export const selectedProjectGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.currentProject() ? true : inject(Router).createUrlTree(['/projects']);
};

/** Scrum Backlog and Sprint pages need SCRUM_BACKLOG entitlement and a Scrum project. */
export const scrumGuard: CanActivateFn = () => {
  const features = inject(FeatureService);
  return features.isScrum() ? true : inject(Router).createUrlTree(['/']);
};

/** Kanban Board needs KANBAN_BOARD entitlement and a Kanban project. */
export const kanbanGuard: CanActivateFn = () => {
  const features = inject(FeatureService);
  return features.isKanban() ? true : inject(Router).createUrlTree(['/']);
};
