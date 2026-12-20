import { Component, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { ApiService } from '../core/api.service';
import { FeatureService } from '../core/feature.service';
import { errMsg } from '../core/auth.interceptor';
import { BulkVersionsComponent } from '../shared/bulk-versions.component';
import { CopySetupComponent } from '../shared/copy-setup.component';
import { ACCESS, CategoryView, CustomFieldView, MemberView, METHODOLOGY, NewsView, ProjectView, UserRef, VersionView } from '../core/models';
import { IconComponent } from '../shared/icon.component';
import { CollapsiblePanelComponent } from '../shared/collapsible-panel.component';

@Component({
  selector: 'app-projects',
  standalone: true,
  imports: [
    FormsModule, DatePipe, BulkVersionsComponent, CopySetupComponent, IconComponent, CollapsiblePanelComponent
  ],
  template: `
  <div class="projects-page">
    <div class="page-header">
      <div>
        <h1 class="page-title">Manage Projects</h1>
        <p class="page-subtitle">Configure workspace projects, team members, categories, versions, and custom field associations.</p>
      </div>
    </div>

    @if (error) {
      <div class="err">
        <app-icon name="alert-circle" size="16" />
        <span>{{ error }}</span>
      </div>
    }

    <div class="projects-grid-layout">
      
      <!-- Project List & Creation Column -->
      <div class="panel projects-list-panel">
        <div class="panel-header">
          <h2>All Projects ({{ auth.projects().length }})</h2>
        </div>

        <div class="project-list" role="list" aria-label="Projects">
          @for (o of auth.projectOptions(); track o.project.id) {
            <div class="project-row" role="listitem" [class.selected-row]="sel?.id === o.project.id">
              <div class="project-row-main">
                <span class="project-indent-label">{{ o.label }}</span>
                <span class="project-meta">
                  <span class="meta-item">
                    <span class="meta-label">Methodology</span>
                    <span>{{ features.methodologyLabel(o.project.methodology) }}</span>
                  </span>
                  <span class="meta-item">
                    <span class="meta-label">Status</span>
                    <span>{{ auth.label('projectStatus', o.project.status) }}</span>
                  </span>
                  <span class="meta-item">
                    <span class="meta-label">Visibility</span>
                    <span>{{ auth.label('viewState', o.project.viewState) }}</span>
                  </span>
                </span>
              </div>
              <div class="project-row-action">
                @if (o.project.myAccess >= MANAGER) {
                  <button class="small manage-action" (click)="select(o.project)"
                          [attr.aria-label]="'Manage ' + o.project.name"
                          [attr.aria-pressed]="sel?.id === o.project.id">Manage</button>
                }
              </div>
            </div>
          } @empty {
            <div class="empty-projects muted">
              No projects available. @if (auth.isAdmin()) { Create one below. }
            </div>
          }
        </div>

        @if (auth.isAdmin()) {
          <div class="create-project-card">
            <app-collapsible-panel title="Create New Project" hint="Add a project or subproject" [expanded]="!sel">
              <div class="form-grid">
                <div class="grow form-group">
                  <label>Project Name <span class="req">*</span></label>
                  <input [(ngModel)]="np.name" placeholder="e.g. Mobile App">
                </div>
                <div class="form-group">
                  <label>Status</label>
                  <select [(ngModel)]="np.status">
                    @for (o of auth.options('projectStatus'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group">
                  <label>Visibility</label>
                  <select [(ngModel)]="np.viewState">
                    @for (o of auth.options('viewState'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group">
                  <label>Methodology</label>
                  <select [(ngModel)]="np.methodology">
                    @for (o of features.methodologyOptions(np.methodology); track o.value) {
                      <option [ngValue]="o.value" [disabled]="o.disabled">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group">
                  <label>Parent Project</label>
                  <select [(ngModel)]="np.parentId">
                    <option [ngValue]="null">– Top Level (None) –</option>
                    @for (o of auth.projectOptions(); track o.project.id) {
                      <option [ngValue]="o.project.id">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group btn-col">
                  <button class="primary" (click)="create()" [disabled]="!np.name.trim()">
                    <app-icon name="plus-circle" size="14" />
                    <span>Create</span>
                  </button>
                </div>
              </div>
            </app-collapsible-panel>
          </div>
        }
      </div>

      <!-- Selected Project Details & Sub-Tabs Column -->
      @if (sel) {
        <div class="panel project-manage-panel">
          <div class="project-manage-header">
            <div>
              <span class="parent-chip">Selected Project · {{ features.methodologyLabel(sel.methodology) }}</span>
              <h2 class="project-name-title">{{ sel.name }}</h2>
            </div>
            <button class="small" (click)="openProjectSettings()">
              <app-icon name="settings" size="14" /> Project settings
            </button>
          </div>

          <!-- Tab Bar -->
          <div class="tabs">
            @for (t of tabs; track t) {
              <button [class.active]="tab === t" (click)="setTab(t)">{{ t }}</button>
            }
          </div>

          <!-- Details Tab -->
          @if (tab === 'Details') {
            <div class="tab-content">
              <div class="row">
                <div class="grow form-group">
                  <label>Project Name</label>
                  <input [(ngModel)]="edit.name">
                </div>
                <div class="form-group">
                  <label>Status</label>
                  <select [(ngModel)]="edit.status">
                    @for (o of auth.options('projectStatus'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group">
                  <label>Visibility</label>
                  <select [(ngModel)]="edit.viewState">
                    @for (o of auth.options('viewState'); track o.value) {
                      <option [ngValue]="o.value">{{ o.label }}</option>
                    }
                  </select>
                </div>
                <div class="form-group">
                  <label>Methodology</label>
                  <select [(ngModel)]="edit.methodology">
                    @for (o of features.methodologyOptions(edit.methodology); track o.value) {
                      <option [ngValue]="o.value" [disabled]="o.disabled">{{ o.label }}</option>
                    }
                  </select>
                </div>
              </div>

              <div class="form-group">
                <label>Description</label>
                <textarea [(ngModel)]="edit.description" rows="3" placeholder="Overview of project scope..."></textarea>
              </div>

              <div class="row">
                <div class="grow form-group">
                  <label>Parent Project {{ auth.isAdmin() ? '' : '(Administrator only)' }}</label>
                  <select [(ngModel)]="edit.parentId" [disabled]="!auth.isAdmin()">
                    <option [ngValue]="null">– Top Level (None) –</option>
                    @for (o of parentChoices(); track o.project.id) {
                      <option [ngValue]="o.project.id">{{ o.label }}</option>
                    }
                  </select>
                </div>
                @if (edit.parentId) {
                  <label class="checkbox-label inherit-check">
                    <input type="checkbox" [(ngModel)]="edit.inheritParent" [disabled]="!auth.isAdmin()">
                    <span>Inherit categories, versions and custom fields from parent</span>
                  </label>
                }
              </div>

              <div class="form-group">
                <label class="checkbox-label">
                  <input type="checkbox" [(ngModel)]="edit.enabled">
                  <span>Project Enabled & Active</span>
                </label>
              </div>

              <div class="form-actions-row">
                <button class="primary" (click)="saveProject()">Save Changes</button>
                @if (auth.isAdmin()) {
                  <button class="danger" (click)="deleteProject()">Delete Project</button>
                }
              </div>
            </div>
          }

          <!-- Categories Tab -->
          @if (tab === 'Categories') {
            <div class="tab-content">
              <table>
                <thead>
                  <tr>
                    <th>Category Name</th>
                    <th>Default Assignee</th>
                    <th class="right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  @for (c of cats; track c.id) {
                    <tr>
                      <td>{{ c.name }} @if (c.inherited) { <span class="muted">(inherited)</span> }</td>
                      <td>{{ c.defaultHandlerName || '–' }}</td>
                      <td class="right">
                        @if (!c.inherited) {
                          <button class="small danger" (click)="delCat(c)">Delete</button>
                        }
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="3" class="muted">No categories defined.</td></tr>
                  }
                </tbody>
              </table>

              <div class="add-subitem-card">
                <div class="row">
                  <div class="grow form-group">
                    <label>New Category Name</label>
                    <input [(ngModel)]="newCat" placeholder="e.g. Frontend">
                  </div>
                  <div class="form-group">
                    <label>Default Assignee</label>
                    <select [(ngModel)]="newCatHandler">
                      <option [ngValue]="null">–</option>
                      @for (u of devs; track u.id) {
                        <option [ngValue]="u.id">{{ u.username }}</option>
                      }
                    </select>
                  </div>
                  <div class="form-group btn-col">
                    <label>&nbsp;</label>
                    <button class="primary" (click)="addCat()" [disabled]="!newCat.trim()">Add Category</button>
                  </div>
                </div>
              </div>

            </div>
          }

          <!-- Versions Tab -->
          @if (tab === 'Versions') {
            <div class="tab-content">
              <table>
                <thead>
                  <tr>
                    <th>Version</th>
                    <th>Released</th>
                    <th>Obsolete</th>
                    <th class="right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  @for (v of vers; track v.id) {
                    <tr>
                      <td>{{ v.version }} @if (v.inherited) { <span class="muted">(inherited)</span> }</td>
                      <td>
                        <input type="checkbox" [disabled]="v.inherited" [ngModel]="v.released" (ngModelChange)="toggleVer(v, 'released', $event)">
                      </td>
                      <td>
                        <input type="checkbox" [disabled]="v.inherited" [ngModel]="v.obsolete" (ngModelChange)="toggleVer(v, 'obsolete', $event)">
                      </td>
                      <td class="right">
                        @if (!v.inherited) {
                          <button class="small danger" (click)="delVer(v)">Delete</button>
                        }
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="4" class="muted">No versions defined.</td></tr>
                  }
                </tbody>
              </table>

              <div class="add-subitem-card">
                <div class="row">
                  <div class="grow form-group">
                    <label>New Version String</label>
                    <input [(ngModel)]="newVer" placeholder="e.g. 1.1.0">
                  </div>
                  <div class="form-group btn-col">
                    <label>&nbsp;</label>
                    <button class="primary" (click)="addVer()" [disabled]="!newVer.trim()">Add Version</button>
                  </div>
                </div>
              </div>

              <app-bulk-versions [projectId]="sel.id" (done)="setTab('Versions')" />
            </div>
          }

          <!-- Project Members Tab -->
          @if (tab === 'Project members') {
            <div class="tab-content">
              <p class="muted tab-instruction">Manage who can access this project. These roles are separate from global user accounts.</p>
              <table>
                <thead>
                  <tr>
                    <th>User</th>
                    <th>Project Access Level</th>
                    <th class="right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  @for (m of mems; track m.userId) {
                    <tr>
                      <td>{{ m.username }}</td>
                      <td>{{ auth.label('access', m.accessLevel) }}</td>
                      <td class="right">
                        <button class="small danger" (click)="delMember(m)">Remove</button>
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="3" class="muted">No project-specific members assigned.</td></tr>
                  }
                </tbody>
              </table>

              @if (auth.isAdmin() || (auth.user()?.accessLevel ?? 0) >= ACCESS.DEVELOPER) {
              <div class="add-subitem-card">
                <div class="row">
                  <div class="grow form-group">
                    <label>User</label>
                    <select [(ngModel)]="memUser">
                      <option [ngValue]="null">– Select User –</option>
                      @for (u of allUsers; track u.id) {
                        <option [ngValue]="u.id">{{ u.username }}</option>
                      }
                    </select>
                  </div>
                  <div class="form-group">
                    <label>Access Level</label>
                    <select [(ngModel)]="memLevel">
                      @for (o of levels(); track o.value) {
                        <option [ngValue]="o.value">{{ o.label }}</option>
                      }
                    </select>
                  </div>
                  <div class="form-group btn-col">
                    <label>&nbsp;</label>
                    <button class="primary" (click)="setMember()" [disabled]="!memUser">Assign Access</button>
                  </div>
                </div>
              </div>
              } @else {
                <p class="muted tab-instruction">To add or import project members, use Import / Export → Import → Project members.</p>
              }
            </div>
          }

          <!-- Linked Fields Tab -->
          @if (tab === 'Linked fields') {
            <div class="tab-content">
              <p class="muted tab-instruction">Choose which globally defined fields appear on this project's issues.</p>
              <table>
                <thead>
                  <tr>
                    <th>Field Name</th>
                    <th class="right">Action</th>
                  </tr>
                </thead>
                <tbody>
                  @for (f of linked; track f.id) {
                    <tr>
                      <td>{{ f.name }}</td>
                      <td class="right">
                        <button class="small danger" (click)="unlink(f)">Unlink</button>
                      </td>
                    </tr>
                  } @empty {
                    <tr><td colspan="2" class="muted">No custom fields linked to this project.</td></tr>
                  }
                </tbody>
              </table>

              <div class="add-subitem-card">
                <div class="row">
                  <div class="grow form-group">
                    <label>Link Available Field</label>
                    <select [(ngModel)]="linkId">
                      <option [ngValue]="null">– Select Field –</option>
                      @for (f of available; track f.id) {
                        <option [ngValue]="f.id">{{ f.name }}</option>
                      }
                    </select>
                  </div>
                  <div class="form-group btn-col">
                    <label>&nbsp;</label>
                    <button class="primary" (click)="link()" [disabled]="!linkId">Link Field</button>
                  </div>
                </div>
              </div>
            </div>
          }

          <!-- Copy Setup Tab -->
          @if (tab === 'Copy setup') {
            <div class="tab-content">
              <app-copy-setup [projectId]="sel.id" (done)="setTab('Copy setup')" />
            </div>
          }

          <!-- News Tab -->
          @if (tab === 'News') {
            <div class="tab-content">
              @for (n of news; track n.id) {
                <div class="note">
                  <div class="row align-center space-between">
                    <b>{{ n.headline }}</b>
                    <button class="small danger" (click)="delNews(n)">Delete</button>
                  </div>
                  <span class="muted">– {{ n.poster.username }}, {{ n.datePosted | date:'yyyy-MM-dd' }}</span>
                  <div class="pre news-body-text">{{ n.body }}</div>
                </div>
              } @empty {
                <p class="muted">No announcements posted for this project.</p>
              }

              <div class="add-subitem-card">
                <h3>Post Project News</h3>
                <div class="form-group">
                  <label>Headline (Max 64)</label>
                  <input [(ngModel)]="nn.headline" maxlength="64" placeholder="Announcement subject...">
                </div>
                <div class="form-group">
                  <label>Body</label>
                  <textarea [(ngModel)]="nn.body" rows="3" placeholder="Message content..."></textarea>
                </div>
                <button class="primary" (click)="addNews()" [disabled]="!nn.headline.trim() || !nn.body.trim()">Post News</button>
              </div>
            </div>
          }

        </div>
      }

    </div>
  </div>
  `,
  styles: [`
    .projects-page {
      display: flex;
      flex-direction: column;
      gap: 16px;
    }

    .page-header {
      margin-bottom: 4px;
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

    .projects-grid-layout {
      display: grid;
      grid-template-columns: minmax(320px, 0.95fr) minmax(0, 1.45fr);
      gap: 18px;
      align-items: start;
    }

    .projects-list-panel, .project-manage-panel {
      margin-bottom: 0;
      min-width: 0;
    }

    .project-list {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }

    .project-row {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      align-items: center;
      gap: 10px 12px;
      padding: 10px 12px;
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      background: var(--bg-surface);
    }

    .project-row.selected-row {
      background: var(--primary-light);
      border-color: var(--primary-border);
      font-weight: 500;
    }

    .project-row-main {
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: 5px;
    }

    .project-row-action {
      display: flex;
      justify-content: flex-end;
    }

    .manage-action { white-space: nowrap; }

    .project-meta {
      display: flex;
      flex-wrap: wrap;
      gap: 4px 10px;
      font-size: 11.5px;
      font-weight: 400;
      color: var(--text-muted);
    }

    .meta-item {
      display: inline-flex;
      align-items: baseline;
      gap: 4px;
    }

    .meta-label {
      font-size: 10px;
      font-weight: 600;
      text-transform: uppercase;
      letter-spacing: 0.04em;
      color: var(--text-subtle);
    }

    .empty-projects {
      padding: 16px;
      text-align: center;
      font-size: 12.5px;
      border: 1px dashed var(--border);
      border-radius: var(--radius-sm);
    }

    .project-indent-label {
      font-family: inherit;
      overflow-wrap: anywhere;
    }

    .create-project-card {
      margin-top: 16px;
    }

    .form-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
      gap: 10px 12px;
      align-items: end;
    }

    .form-group {
      margin-bottom: 0;
    }

    .req { color: var(--danger); }

    .btn-col {
      display: flex;
      flex-direction: column;
    }

    .project-manage-header {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 12px;
      flex-wrap: wrap;
      margin-bottom: 14px;
      padding-bottom: 12px;
      border-bottom: 1px solid var(--border-subtle);
    }

    .parent-chip {
      font-size: 11px;
      color: var(--text-muted);
      text-transform: uppercase;
      letter-spacing: 0.05em;
      font-weight: 600;
    }

    .project-name-title {
      font-size: 20px;
      font-weight: 700;
      margin: 2px 0 0;
      border-bottom: none !important;
      padding-bottom: 0 !important;
    }

    .tab-content {
      display: flex;
      flex-direction: column;
      gap: 14px;
    }

    .tab-instruction {
      margin: 0;
      font-size: 12.5px;
    }

    .checkbox-label {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-weight: 400;
      font-size: 13px;
      cursor: pointer;
    }

    .inherit-check {
      margin-top: 24px;
    }

    .form-actions-row {
      display: flex;
      gap: 10px;
      margin-top: 8px;
    }

    .add-subitem-card {
      background: var(--bg-surface-alt);
      border: 1px solid var(--border);
      border-radius: var(--radius-sm);
      padding: 14px;
      margin-top: 10px;
    }
    .add-subitem-card h3 {
      font-size: 13.5px;
      margin: 0 0 10px;
    }

    .space-between { justify-content: space-between; }
    .align-center { align-items: center; }

    .news-body-text {
      margin-top: 6px;
      font-size: 13.5px;
    }

    @media (max-width: 1100px) {
      .projects-grid-layout {
        grid-template-columns: 1fr;
      }
    }

    @media (max-width: 520px) {
      .project-row {
        grid-template-columns: 1fr;
      }
      .project-row-action {
        justify-content: stretch;
      }
      .manage-action {
        width: 100%;
      }
    }
  `]
})
export class ProjectsComponent {
  auth = inject(AuthService);
  features = inject(FeatureService);
  private api = inject(ApiService);
  private router = inject(Router);
  MANAGER = ACCESS.MANAGER;
  ACCESS = ACCESS;
  error = '';
  np: any = { name: '', status: 10, viewState: 10, parentId: null, methodology: METHODOLOGY.BASIC };
  sel: ProjectView | null = null;
  edit: any = {};
  tabs = ['Details', 'Categories', 'Versions', 'Project members', 'Linked fields', 'Copy setup', 'News'];
  tab = 'Details';
  cats: CategoryView[] = [];
  vers: VersionView[] = [];
  mems: MemberView[] = [];
  news: NewsView[] = [];
  newCat = '';
  newCatHandler: number | null = null;
  newVer = '';
  devs: UserRef[] = [];
  allUsers: UserRef[] = [];
  memUser: number | null = null;
  memLevel = 25;
  nn = { headline: '', body: '' };
  linked: CustomFieldView[] = [];
  available: CustomFieldView[] = [];
  linkId: number | null = null;

  private fail = (e: any) => this.error = errMsg(e);

  parentChoices() {
    const banned = new Set<number>([this.sel!.id]);
    let grew = true;
    while (grew) {
      grew = false;
      for (const p of this.auth.projects()) {
        if (p.parentId !== null && banned.has(p.parentId) && !banned.has(p.id)) {
          banned.add(p.id);
          grew = true;
        }
      }
    }
    return this.auth.projectOptions().filter(o => !banned.has(o.project.id));
  }

  levels() {
    return this.auth.options('access').filter(o => o.value >= 10 && o.value < 90 && o.value <= (this.sel?.myAccess ?? 0));
  }

  create() {
    this.api.createProject(this.np).subscribe({
      next: async () => {
        this.np = { name: '', status: 10, viewState: 10, parentId: null, methodology: METHODOLOGY.BASIC };
        this.error = '';
        await this.auth.reloadProjects();
      },
      error: this.fail
    });
  }

  select(p: ProjectView) {
    this.sel = p;
    this.edit = { ...p };
    this.tab = 'Details';
    this.error = '';
    this.api.assignable(p.id).subscribe(u => this.devs = u);
    this.allUsers = [];
    if (this.auth.isAdmin() || (this.auth.user()?.accessLevel ?? 0) >= ACCESS.DEVELOPER)
      this.api.userLookup().subscribe({ next: u => this.allUsers = u, error: this.fail });
    this.setTab('Details');
  }

  openProjectSettings(): void {
    if (!this.sel) return;
    this.auth.selectProject(this.sel.id);
    void this.router.navigate(['/project-config']);
  }

  setTab(t: string) {
    this.tab = t;
    const id = this.sel!.id;
    if (t === 'Categories') this.api.categories(id).subscribe(c => this.cats = c);
    if (t === 'Versions') this.api.versions(id).subscribe(v => this.vers = v);
    if (t === 'Project members') this.api.members(id).subscribe(m => this.mems = m);
    if (t === 'Linked fields') {
      this.api.linkedFields(id).subscribe(l => this.linked = l);
      this.api.availableFields(id).subscribe(a => this.available = a);
    }
    if (t === 'News') this.api.news(id).subscribe(n => this.news = n.filter(x => x.projectId === id));
  }

  saveProject() {
    const body = this.auth.isAdmin()
      ? { ...this.edit, parentId: this.edit.parentId ?? 0, inheritParent: this.edit.parentId ? this.edit.inheritParent : true }
      : { ...this.edit, parentId: undefined, inheritParent: undefined };
    this.api.updateProject(this.sel!.id, body).subscribe({
      next: async p => {
        await this.auth.reloadProjects();
        this.sel = this.auth.projects().find(x => x.id === p.id) ?? null;
        this.error = '';
      },
      error: this.fail
    });
  }

  deleteProject() {
    if (!confirm('Delete project "' + this.sel!.name + '"?')) return;
    this.api.deleteProject(this.sel!.id).subscribe({
      next: async () => {
        this.sel = null;
        await this.auth.reloadProjects();
        this.auth.selectProject(null);
      },
      error: this.fail
    });
  }

  addCat() {
    this.api.addCategory(this.sel!.id, { name: this.newCat, defaultHandlerId: this.newCatHandler }).subscribe({
      next: () => { this.newCat = ''; this.newCatHandler = null; this.error = ''; this.setTab('Categories'); },
      error: this.fail
    });
  }

  delCat(c: CategoryView) {
    this.api.deleteCategory(c.id).subscribe({ next: () => this.setTab('Categories'), error: this.fail });
  }

  addVer() {
    this.api.addVersion(this.sel!.id, { version: this.newVer }).subscribe({
      next: () => { this.newVer = ''; this.error = ''; this.setTab('Versions'); },
      error: this.fail
    });
  }

  toggleVer(v: VersionView, field: 'released' | 'obsolete', val: boolean) {
    this.api.updateVersion(v.id, {
      version: v.version,
      description: v.description,
      released: field === 'released' ? val : v.released,
      obsolete: field === 'obsolete' ? val : v.obsolete
    }).subscribe({ next: () => this.setTab('Versions'), error: this.fail });
  }

  delVer(v: VersionView) {
    this.api.deleteVersion(v.id).subscribe({ next: () => this.setTab('Versions'), error: this.fail });
  }

  setMember() {
    this.api.setMember(this.sel!.id, this.memUser!, this.memLevel).subscribe({
      next: () => { this.error = ''; this.setTab('Project members'); },
      error: this.fail
    });
  }

  delMember(m: MemberView) {
    this.api.removeMember(this.sel!.id, m.userId).subscribe({ next: () => this.setTab('Project members'), error: this.fail });
  }

  link() {
    this.api.linkField(this.sel!.id, this.linkId!).subscribe({
      next: () => { this.linkId = null; this.error = ''; this.setTab('Linked fields'); },
      error: this.fail
    });
  }

  unlink(f: CustomFieldView) {
    if (confirm('Remove "' + f.name + '" from this project (its values on the project\'s issues are deleted)?')) {
      this.api.unlinkField(this.sel!.id, f.id).subscribe({ next: () => this.setTab('Linked fields'), error: this.fail });
    }
  }

  addNews() {
    this.api.addNews({ projectId: this.sel!.id, headline: this.nn.headline, body: this.nn.body }).subscribe({
      next: () => { this.nn = { headline: '', body: '' }; this.setTab('News'); },
      error: this.fail
    });
  }

  delNews(n: NewsView) {
    this.api.deleteNews(n.id).subscribe({ next: () => this.setTab('News'), error: this.fail });
  }
}
