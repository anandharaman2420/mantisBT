import { readFileSync } from 'node:fs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {
  agingLevelClass, buildChartOption, buildWidgetForm, buildWidgetQuery, chartTypeFor,
  collectConfigFields, configFields, defaultWidgetBuilder, emptyColumn, hasChartData,
  importActionLabel, layoutItems, moveItem, nextWidgetPosition, parseJsonField, prettyJson, resizeWidgetDimensions,
  summarizeImportReport, toBoardConfigForm, exportScopesForMethodology, importSectionsForMethodology
} from './project-features.logic.ts';
import {
  canImportProjectData, canViewProjectImportHistory, hasProjectRole, supportsAgileProject
} from '../core/project-access.logic.ts';

test('project entitlements require a selected Agile methodology and import actions respect project roles', () => {
  assert.equal(supportsAgileProject(10, true, true), false);
  assert.equal(supportsAgileProject(20, true, false), true);
  assert.equal(supportsAgileProject(30, true, true), true);
  assert.equal(supportsAgileProject(30, true, false), false);
  assert.equal(supportsAgileProject(20, false, true), false);
  assert.equal(hasProjectRole(null, 10), false);
  assert.equal(hasProjectRole(25, 25), true);
  assert.equal(canViewProjectImportHistory(55), true);
  assert.equal(canViewProjectImportHistory(40), false);
  assert.equal(canImportProjectData(70), true);
  assert.equal(canImportProjectData(55), false);
});

test('import and export choices follow the selected project methodology', () => {
  assert.deepEqual(importSectionsForMethodology(10), ['issues', 'categories', 'members']);
  assert.deepEqual(importSectionsForMethodology(20), ['issues', 'members']);
  assert.deepEqual(importSectionsForMethodology(30), ['issues', 'members']);
  assert.deepEqual(exportScopesForMethodology(10), ['ALL', 'BUGS', 'SELECTIVE', 'FILTER']);
  assert.deepEqual(exportScopesForMethodology(20), ['ALL', 'BUGS', 'SELECTIVE', 'SPRINT', 'EPIC', 'FILTER']);
  assert.deepEqual(exportScopesForMethodology(30), ['ALL', 'BUGS', 'SELECTIVE', 'SPRINT', 'EPIC', 'FILTER']);
});

test('parseJsonField handles valid, invalid and blank JSON without throwing', () => {
  assert.deepEqual(parseJsonField('{"priority": 50}', {}), { value: { priority: 50 }, error: null });
  assert.equal(parseJsonField('', { fallback: true }).value.fallback, true);
  const bad = parseJsonField('{oops', {});
  assert.equal(bad.value.fallback, undefined);
  assert.ok(bad.error);
});

test('configFields and collectConfigFields round-trip typed values and reject invalid input', () => {
  const fields = configFields({
    enabled: true, count: 3, name: 'abc', columns: ['status', 'priority'], empty: null
  });
  assert.deepEqual(fields.map(f => f.kind), ['boolean', 'number', 'string', 'json', 'string']);
  const collected = collectConfigFields(fields);
  assert.equal(collected.error, null);
  assert.deepEqual(collected.payload, {
    enabled: true, count: 3, name: 'abc', columns: ['status', 'priority'], empty: ''
  });

  const badNumber = collectConfigFields([{ key: 'count', value: 'abc', kind: 'number' }]);
  assert.ok(badNumber.error && badNumber.error.includes('count'));
  const badJson = collectConfigFields([{ key: 'columns', value: '{bad', kind: 'json' }]);
  assert.ok(badJson.error && badJson.error.includes('columns'));
});

test('board column helpers preserve order and normalize editable values', () => {
  const base = emptyColumn(2, [{ value: 10, label: 'new' }]);
  assert.equal(base.position, 2);
  assert.deepEqual(base.statusIds, [10]);
  assert.equal(base.wipLimit, null);

  const moved = moveItem(['a', 'b', 'c'], 0, 1);
  assert.deepEqual(moved, ['b', 'a', 'c']);
  assert.deepEqual(moveItem(['a', 'b', 'c'], 0, -1), ['a', 'b', 'c']);

  const form = toBoardConfigForm('KANBAN', [
    { ...base, id: 7, name: 'Doing', position: 5, statusIds: [10, 20], wipLimit: '3' as any,
      cardFields: ['priority', 'assignee'] }
  ]);
  assert.equal(form.boardType, 'KANBAN');
  assert.equal(form.columns[0].position, 0);
  assert.equal(form.columns[0].wipLimit, 3);
  assert.deepEqual(form.columns[0].statusIds, [10, 20]);
  assert.deepEqual(form.columns[0].cardFields, ['priority', 'assignee']);
});

test('widget layout and builder helpers produce safe structured payloads', () => {
  const widgets: any[] = [
    { id: 2, position: 0, width: 12, height: 5 },
    { id: 1, position: 2, width: 6, height: 4 }
  ];
  assert.equal(nextWidgetPosition(widgets), 3);
  assert.deepEqual(layoutItems(widgets), [
    { widgetId: 2, position: 0, width: 12, height: 5 },
    { widgetId: 1, position: 1, width: 6, height: 4 }
  ]);

  const state = defaultWidgetBuilder([
    { key: 'bugs-by-status', label: 'Bugs by Status', widgetType: 'CHART', visualization: 'BAR' }
  ]);
  state.statuses = [10, 20];
  state.issueTypes = [10];
  state.priorities = [50];
  state.searchText = ' crash ';
  state.labels = 'urgent, backend ';
  state.ageMinDays = 3;
  state.storyPointsMin = 1;
  state.release = ' 1.0 ';
  const query = buildWidgetQuery(state, 9);
  assert.equal(query['projectId'], 9);
  assert.deepEqual(query['status'], [10, 20]);
  assert.deepEqual(query['labels'], ['urgent', 'backend']);
  assert.equal(query['q'], 'crash');
  assert.equal(query['ageMinDays'], 3);
  assert.equal(query['release'], '1.0');

  const form = buildWidgetForm(state, 9);
  assert.equal(form.widgetType, 'CHART');
  assert.equal(form.title, 'Bugs by Status');
  assert.equal(form.width, 6);
  assert.equal(form.height, 5);
  assert.equal(form.config['groupBy'], 'status');
  assert.equal('sql' in form, false);
});

test('widget layout payload preserves drag-and-drop order', () => {
  const widgets: any[] = [
    { id: 1, position: 0, width: 6, height: 5 },
    { id: 2, position: 1, width: 6, height: 5 }
  ];
  const reordered = moveItem(widgets, 0, 1);
  assert.deepEqual(layoutItems(reordered), [
    { widgetId: 2, position: 0, width: 6, height: 5 },
    { widgetId: 1, position: 1, width: 6, height: 5 }
  ]);
});

test('widget resizing stays within usable 12-column dashboard bounds', () => {
  assert.deepEqual(resizeWidgetDimensions(6, 5, 1, -1), { width: 7, height: 4 });
  assert.deepEqual(resizeWidgetDimensions(6, 5, -10, -10), { width: 3, height: 3 });
  assert.deepEqual(resizeWidgetDimensions(6, 5, 10, 10), { width: 12, height: 12 });
});

test('chart options use ECharts structures for bar, line, pie and KPI', () => {
  assert.equal(chartTypeFor('HORIZONTAL_BAR'), 'bar');
  assert.equal(chartTypeFor('DONUT'), 'doughnut');
  assert.equal(chartTypeFor('AREA'), 'line');
  assert.equal(chartTypeFor('TREND'), 'line');
  assert.equal(chartTypeFor('TABLE'), 'table');
  assert.equal(chartTypeFor('KPI'), 'kpi');

  const data: any = {
    widgetType: 'CHART', visualization: 'BAR', total: 2, value: null,
    groups: [{ key: '10', label: 'new', count: 2, sum: 0, avg: 0 }],
    series: [], rows: [], columns: [], warning: null
  };
  const bar = buildChartOption(data, 'BAR', false);
  assert.equal(bar['series'][0]['type'], 'bar');
  assert.deepEqual(bar['xAxis']['data'], ['new']);

  const pie = buildChartOption(data, 'PIE', true);
  assert.equal(pie['series'][0]['type'], 'pie');
  assert.equal(pie['series'][0]['data'][0]['name'], 'new');

  const line = buildChartOption(data, 'LINE', false);
  assert.equal(line['series'][0]['type'], 'line');

  const kpi = buildChartOption(data, 'KPI', false);
  assert.equal(kpi['title']['text'], '2');
  assert.equal(hasChartData(data), true);
  assert.equal(hasChartData({ ...data, groups: [], total: 0, value: null }), false);
});

test('import summaries, action labels and aging levels', () => {
  const report: any = {
    totalRows: 5, valid: 4, create: 2, update: 2, skip: 0, reject: 1,
    byType: {}, errors: [], warnings: [], records: [], duplicateKeys: [],
    missingParents: [], assigneeMappings: [], templateVersion: '1.0'
  };
  assert.equal(summarizeImportReport(report), '5 row(s): 2 create, 2 update, 1 rejected, 4 valid');
  assert.equal(importActionLabel('CREATE'), 'Create');
  assert.equal(importActionLabel('update'), 'Update');
  assert.equal(importActionLabel('REJECT'), 'Rejected');
  assert.equal(importActionLabel('FAILED'), 'Failed');
  assert.equal(agingLevelClass('CRITICAL'), 'critical');
  assert.equal(agingLevelClass('high'), 'high');
  assert.equal(agingLevelClass('WARNING'), 'warning');
  assert.equal(agingLevelClass('NORMAL'), 'normal');
  assert.equal(prettyJson({ a: 1 }), '{\n  "a": 1\n}');
});

test('phase 11 pages are linked from the existing dashboard and summary without duplicate sidebar entries', () => {
  const layout = readFileSync(new URL('../layout.component.ts', import.meta.url), 'utf8');
  const dashboard = readFileSync(new URL('./dashboard.component.ts', import.meta.url), 'utf8');
  const summary = readFileSync(new URL('./summary.component.ts', import.meta.url), 'utf8');

  assert.doesNotMatch(layout, /routerLink="\/dashboards"/);
  assert.match(dashboard, /routerLink="\/dashboards"/);
  assert.doesNotMatch(layout, /routerLink="\/bug-aging"/);
  assert.match(summary, /routerLink="\/bug-aging"/);
  assert.match(layout, /Agile Overview/);
});

test('project setup is reached from the selected project instead of separate sidebar destinations', () => {
  const layout = readFileSync(new URL('../layout.component.ts', import.meta.url), 'utf8');
  const projects = readFileSync(new URL('./projects.component.ts', import.meta.url), 'utf8');
  const config = readFileSync(new URL('./project-config.component.ts', import.meta.url), 'utf8');
  const fieldDefinitions = readFileSync(new URL('./custom-fields.component.ts', import.meta.url), 'utf8');

  assert.doesNotMatch(layout, /routerLink="\/project-config"/);
  assert.doesNotMatch(layout, /routerLink="\/board-config"/);
  assert.doesNotMatch(layout, /routerLink="\/custom-field-rules"/);
  assert.match(projects, /Project settings/);
  assert.match(projects, /Project members/);
  assert.match(projects, /Linked fields/);
  assert.match(config, /Board columns/);
  assert.match(config, /Custom field rules/);
  assert.match(layout, /Field Definitions/);
  assert.match(fieldDefinitions, /Field Definitions/);
});

test('Agile-only navigation and project tools are gated while import actions follow project roles', () => {
  const routes = readFileSync(new URL('../app.routes.ts', import.meta.url), 'utf8');
  const dashboard = readFileSync(new URL('./dashboard.component.ts', import.meta.url), 'utf8');
  const projectConfig = readFileSync(new URL('./project-config.component.ts', import.meta.url), 'utf8');
  const importExport = readFileSync(new URL('./import-export.component.ts', import.meta.url), 'utf8');
  const dashboards = readFileSync(new URL('./dashboards.component.ts', import.meta.url), 'utf8');
  const fieldRules = readFileSync(new URL('./custom-field-rules.component.ts', import.meta.url), 'utf8');

  assert.match(routes, /path: 'dashboards',[^\n]*selectedAgileGuard/);
  assert.match(routes, /path: 'board-config',[^\n]*selectedAgileGuard/);
  assert.match(routes, /path: 'custom-field-rules',[^\n]*selectedProjectManagerGuard/);
  assert.match(dashboard, /isSelectedAgileProject/);
  assert.match(projectConfig, /isAgileProject/);
  assert.match(importExport, /canImport/);
  assert.match(importExport, /canViewImportHistory/);
  assert.match(fieldRules, /canViewProjectRules/);
  assert.doesNotMatch(dashboards, /value="PUBLIC"/);
});

test('import and export is project-scoped and bulk imports live outside project setup', () => {
  const routes = readFileSync(new URL('../app.routes.ts', import.meta.url), 'utf8');
  const layout = readFileSync(new URL('../layout.component.ts', import.meta.url), 'utf8');
  const projects = readFileSync(new URL('./projects.component.ts', import.meta.url), 'utf8');
  const importExport = readFileSync(new URL('./import-export.component.ts', import.meta.url), 'utf8');

  assert.match(routes, /path: 'import-export',[^\n]*selectedProjectGuard/);
  assert.match(layout, /@if \(auth\.currentProject\(\)\)/);
  assert.match(layout, /administrator to assign you to a project|create one from Projects/i);
  assert.doesNotMatch(projects, /BulkCategoriesComponent|BulkMembersComponent|<app-bulk-categories|<app-bulk-members/);
  assert.match(importExport, /BulkCategoriesComponent/);
  assert.match(importExport, /BulkMembersComponent/);
});
