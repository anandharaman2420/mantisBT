import { Injectable, computed, inject } from '@angular/core';
import { AuthService } from './auth.service';
import { METHODOLOGY, ProjectView } from './models';
import { supportsAgileProject } from './project-access.logic';

/**
 * Single client-side gateway for subscription entitlements and project methodology.
 * Components ask this service instead of hardcoding edition or methodology checks.
 */
@Injectable({ providedIn: 'root' })
export class FeatureService {
  private auth = inject(AuthService);

  readonly edition = computed(() => this.auth.config().edition || 'BASIC');
  readonly features = computed(() => new Set(this.auth.config().features ?? []));
  readonly allowedMethodologies = computed<number[]>(() => this.auth.config().methodologies ?? [METHODOLOGY.BASIC]);
  readonly currentMethodology = computed(() => this.auth.currentProject()?.methodology ?? METHODOLOGY.BASIC);

  /** Projects that may use the Agile hierarchy (Scrum or Kanban). */
  readonly agileProjects = computed<ProjectView[]>(() => this.auth.projects().filter(p =>
    supportsAgileProject(p.methodology, this.features().has('SCRUM_BACKLOG'), this.features().has('KANBAN_BOARD'))));

  /**
   * Agile navigation needs an Agile edition and an Agile context:
   * the selected project, or - with "All Projects" - at least one Agile project.
   */
  readonly isAgile = computed(() => {
    if (!this.features().has('SCRUM_BACKLOG')) return false;
    const current = this.auth.currentProject();
    return current ? current.methodology !== METHODOLOGY.BASIC : this.agileProjects().length > 0;
  });
  readonly isSelectedAgileProject = computed(() => this.isAgileProject(this.auth.projectId()));

  /** Projects that may use Scrum Backlog & Sprint Management. */
  readonly scrumProjects = computed<ProjectView[]>(() =>
    this.features().has('SCRUM_BACKLOG')
      ? this.auth.projects().filter(p => p.methodology === METHODOLOGY.SCRUM)
      : []);

  /**
   * Scrum navigation needs SCRUM_BACKLOG entitlement and a Scrum context:
   * the selected project (must be SCRUM), or - with "All Projects" - at least one Scrum project.
   */
  readonly isScrum = computed(() => {
    if (!this.features().has('SCRUM_BACKLOG')) return false;
    const current = this.auth.currentProject();
    return current ? current.methodology === METHODOLOGY.SCRUM : this.scrumProjects().length > 0;
  });

  readonly scrumProjectOptions = computed(() =>
    this.auth.projectOptions().filter(o => this.scrumProjects().some(p => p.id === o.project.id)));

  /** Projects that may use Kanban Board (PREMIUM feature). */
  readonly kanbanProjects = computed<ProjectView[]>(() =>
    this.features().has('KANBAN_BOARD')
      ? this.auth.projects().filter(p => p.methodology === METHODOLOGY.KANBAN)
      : []);

  /**
   * Kanban navigation needs KANBAN_BOARD entitlement and a Kanban context:
   * the selected project (must be KANBAN), or - with "All Projects" - at least one Kanban project.
   */
  readonly isKanban = computed(() => {
    if (!this.features().has('KANBAN_BOARD')) return false;
    const current = this.auth.currentProject();
    return current ? current.methodology === METHODOLOGY.KANBAN : this.kanbanProjects().length > 0;
  });

  readonly kanbanProjectOptions = computed(() =>
    this.auth.projectOptions().filter(o => this.kanbanProjects().some(p => p.id === o.project.id)));

  /** True when this edition and this project both allow Kanban Board. */
  isKanbanProject(projectId: number | null | undefined): boolean {
    if (projectId == null || !this.features().has('KANBAN_BOARD')) return false;
    const project = this.auth.projects().find(p => p.id === projectId);
    return !!project && project.methodology === METHODOLOGY.KANBAN;
  }

  readonly agileProjectOptions = computed(() =>
    this.auth.projectOptions().filter(o => this.agileProjects().some(p => p.id === o.project.id)));

  has(feature: string): boolean {
    return this.features().has(feature);
  }

  /** True when this edition and this project both allow the Agile hierarchy. */
  isAgileProject(projectId: number | null | undefined): boolean {
    if (projectId == null || !this.features().has('SCRUM_BACKLOG')) return false;
    const project = this.auth.projects().find(p => p.id === projectId);
    return !!project && supportsAgileProject(
      project.methodology, this.features().has('SCRUM_BACKLOG'), this.features().has('KANBAN_BOARD'));
  }

  /** True when this edition and this project both allow Scrum Backlog & Sprints. */
  isScrumProject(projectId: number | null | undefined): boolean {
    if (projectId == null || !this.features().has('SCRUM_BACKLOG')) return false;
    const project = this.auth.projects().find(p => p.id === projectId);
    return !!project && project.methodology === METHODOLOGY.SCRUM;
  }

  methodologyLabel(code: number | null | undefined): string {
    return this.auth.label('methodology', code);
  }

  /** Options for project create/edit, keeping the current value visible after an edition downgrade. */
  methodologyOptions(current?: number | null): { value: number; label: string; disabled: boolean }[] {
    const allowed = this.allowedMethodologies();
    return this.auth.options('methodology')
      .filter(o => allowed.includes(o.value) || o.value === current)
      .map(o => ({ ...o, disabled: !allowed.includes(o.value) }));
  }
}
