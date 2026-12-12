import { Injectable, computed, inject } from '@angular/core';
import { AuthService } from './auth.service';
import { METHODOLOGY, ProjectView } from './models';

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
  readonly agileProjects = computed<ProjectView[]>(() =>
    this.features().has('SCRUM_BACKLOG')
      ? this.auth.projects().filter(p => p.methodology !== METHODOLOGY.BASIC)
      : []);

  /**
   * Agile navigation needs an Agile edition and an Agile context:
   * the selected project, or - with "All Projects" - at least one Agile project.
   */
  readonly isAgile = computed(() => {
    if (!this.features().has('SCRUM_BACKLOG')) return false;
    const current = this.auth.currentProject();
    return current ? current.methodology !== METHODOLOGY.BASIC : this.agileProjects().length > 0;
  });

  readonly agileProjectOptions = computed(() =>
    this.auth.projectOptions().filter(o => this.agileProjects().some(p => p.id === o.project.id)));

  has(feature: string): boolean {
    return this.features().has(feature);
  }

  /** True when this edition and this project both allow the Agile hierarchy. */
  isAgileProject(projectId: number | null | undefined): boolean {
    if (projectId == null || !this.features().has('SCRUM_BACKLOG')) return false;
    const project = this.auth.projects().find(p => p.id === projectId);
    return !!project && project.methodology !== METHODOLOGY.BASIC;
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
