export const ACCESS = { VIEWER: 10, REPORTER: 25, UPDATER: 40, DEVELOPER: 55, MANAGER: 70, ADMINISTRATOR: 90 };
/** Project methodology codes; labels come from /api/meta. */
export const METHODOLOGY = { BASIC: 10, SCRUM: 20, KANBAN: 30 } as const;

export function supportsAgileProject(
  methodology: number | null | undefined,
  hasScrumEntitlement: boolean,
  hasKanbanEntitlement: boolean
): boolean {
  if (methodology === METHODOLOGY.SCRUM) return hasScrumEntitlement;
  if (methodology === METHODOLOGY.KANBAN) return hasKanbanEntitlement;
  return false;
}

export function hasProjectRole(accessLevel: number | null | undefined, minimum: number): boolean {
  return accessLevel !== null && accessLevel !== undefined && accessLevel >= minimum;
}

export function canImportProjectData(accessLevel: number | null | undefined): boolean {
  return hasProjectRole(accessLevel, ACCESS.MANAGER);
}

export function canViewProjectImportHistory(accessLevel: number | null | undefined): boolean {
  return hasProjectRole(accessLevel, ACCESS.DEVELOPER);
}
