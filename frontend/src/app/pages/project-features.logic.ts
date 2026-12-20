import type {
  BoardConfigForm, BoardColumnConfig, DashboardLayoutItem, DashboardWidgetView,
  GroupValue, ImportReport, SeriesPoint, WidgetDataResponse
} from '../core/models';

/** Pure helpers shared by project settings, dashboards, imports and reports. */

export interface ChartOption {
  [key: string]: any;
}

export function prettyJson(value: unknown): string {
  try { return JSON.stringify(value ?? {}, null, 2); } catch { return '{}'; }
}

/** Parse an object/array JSON text field; returns an error string instead of throwing. */
export function parseJsonField<T>(text: string | null | undefined, fallback: T): { value: T; error: string | null } {
  const raw = (text ?? '').trim();
  if (!raw) return { value: fallback, error: null };
  try {
    const parsed = JSON.parse(raw);
    return { value: parsed as T, error: null };
  } catch (e: any) {
    return { value: fallback, error: e?.message || 'Invalid JSON' };
  }
}

/** Convert one config section value into editable plain string/boolean/number controls. */
export interface ConfigField {
  key: string;
  value: any;
  kind: 'boolean' | 'number' | 'string' | 'json';
}

export function configFields(section: Record<string, any> | null | undefined): ConfigField[] {
  const out: ConfigField[] = [];
  for (const [key, value] of Object.entries(section ?? {})) {
    if (typeof value === 'boolean') out.push({ key, value, kind: 'boolean' });
    else if (typeof value === 'number') out.push({ key, value, kind: 'number' });
    else if (value === null || value === undefined) out.push({ key, value: '', kind: 'string' });
    else if (typeof value === 'string') out.push({ key, value, kind: 'string' });
    else out.push({ key, value: JSON.stringify(value), kind: 'json' });
  }
  return out;
}

/** Build the payload from editable config fields, reporting invalid JSON/numbers. */
export function collectConfigFields(fields: ConfigField[]): { payload: Record<string, any>; error: string | null } {
  const payload: Record<string, any> = {};
  for (const f of fields) {
    if (f.kind === 'boolean') payload[f.key] = !!f.value;
    else if (f.kind === 'number') {
      const n = Number(f.value);
      if (String(f.value).trim() === '' || Number.isNaN(n)) return { payload: {}, error: `${f.key} must be a number` };
      payload[f.key] = n;
    } else if (f.kind === 'json') {
      const parsed = parseJsonField<any>(typeof f.value === 'string' ? f.value : JSON.stringify(f.value), null);
      if (parsed.error) return { payload: {}, error: `${f.key}: ${parsed.error}` };
      payload[f.key] = parsed.value;
    } else payload[f.key] = f.value ?? '';
  }
  return { payload, error: null };
}

export function emptyColumn(position: number, metaStatuses: { value: number; label: string }[]): BoardColumnConfig {
  return {
    id: null,
    name: 'New column',
    position,
    statusIds: metaStatuses.length ? [metaStatuses[0].value] : [],
    statusCategory: null,
    wipLimit: null,
    hidden: false,
    filter: null,
    cardFields: null
  };
}

export function toBoardConfigForm(boardType: string, columns: BoardColumnConfig[]): BoardConfigForm {
  return {
    boardType,
    columns: columns.map((c, index) => ({
      id: c.id,
      name: c.name,
      position: index,
      statusIds: [...c.statusIds],
      statusCategory: c.statusCategory || null,
      wipLimit: c.wipLimit === null || c.wipLimit === undefined || Number.isNaN(Number(c.wipLimit))
        ? null : Number(c.wipLimit),
      hidden: !!c.hidden,
      filter: c.filter || null,
      cardFields: c.cardFields && c.cardFields.length ? c.cardFields : null
    }))
  };
}

export function moveItem<T>(list: T[], index: number, delta: number): T[] {
  const target = index + delta;
  if (index < 0 || index >= list.length || target < 0 || target >= list.length) return [...list];
  const copy = [...list];
  const [item] = copy.splice(index, 1);
  copy.splice(target, 0, item);
  return copy;
}

export function nextWidgetPosition(widgets: DashboardWidgetView[]): number {
  return widgets.reduce((max, w) => Math.max(max, w.position ?? 0), -1) + 1;
}

export function layoutItems(widgets: DashboardWidgetView[]): DashboardLayoutItem[] {
  return widgets.map((w, index) => ({ widgetId: w.id, position: index, width: w.width, height: w.height }));
}

export function resizeWidgetDimensions(
  width: number,
  height: number,
  widthDelta: number,
  heightDelta: number
): { width: number; height: number } {
  const clamp = (value: number) => Math.min(12, Math.max(3, Math.trunc(value)));
  return { width: clamp(width + widthDelta), height: clamp(height + heightDelta) };
}

export function chartTypeFor(visualization: string | null | undefined): 'bar' | 'line' | 'pie' | 'doughnut' | 'table' | 'kpi' {
  const v = (visualization || 'BAR').toUpperCase();
  if (v === 'LINE' || v === 'AREA' || v === 'TREND') return 'line';
  if (v === 'PIE') return 'pie';
  if (v === 'DOUGHNUT' || v === 'DONUT') return 'doughnut';
  if (v === 'TABLE') return 'table';
  if (v === 'KPI' || v === 'NUMBER' || v === 'CARD') return 'kpi';
  return 'bar';
}

/** Normalize group/series data into ECharts options (one chart library: ECharts). */
export function buildChartOption(data: WidgetDataResponse | null, visualization: string | null | undefined,
                                 isDark = false): ChartOption {
  const type = chartTypeFor(visualization || data?.visualization);
  const textColor = isDark ? '#e2e8f0' : '#0f172a';
  const muted = isDark ? '#94a3b8' : '#64748b';
  const gridColor = isDark ? '#1f2937' : '#e2e8f0';
  const palette = ['#2563eb', '#10b981', '#f59e0b', '#ef4444', '#8b5cf6', '#06b6d4', '#ec4899', '#64748b'];
  const base: ChartOption = {
    backgroundColor: 'transparent',
    color: palette,
    textStyle: { color: textColor, fontFamily: 'inherit' },
    tooltip: { trigger: type === 'pie' || type === 'doughnut' ? 'item' : 'axis' },
    grid: { left: 12, right: 18, top: 24, bottom: 12, containLabel: true }
  };
  if (!data) return { ...base, title: { text: 'No data', left: 'center', top: 'middle', textStyle: { color: muted } } };

  if (type === 'kpi' || type === 'table') {
    return { ...base, title: { text: String(data.total ?? data.value ?? 0), left: 'center', top: 'middle',
      textStyle: { color: textColor, fontSize: 32 } } };
  }

  const groups: GroupValue[] = data.groups ?? [];
  const series: SeriesPoint[] = data.series ?? [];

  if (type === 'line') {
    if (series.length) {
      return {
        ...base,
        xAxis: { type: 'category', data: series.map(p => p.bucket), axisLabel: { color: muted },
          axisLine: { lineStyle: { color: gridColor } } },
        yAxis: { type: 'value', axisLabel: { color: muted }, splitLine: { lineStyle: { color: gridColor } } },
        series: [
          { name: 'Created', type: 'line', smooth: true, areaStyle: { opacity: 0.12 }, data: series.map(p => p.created) },
          { name: 'Resolved', type: 'line', smooth: true, areaStyle: { opacity: 0.12 }, data: series.map(p => p.resolved) },
          { name: 'Count', type: 'line', smooth: true, data: series.map(p => p.count) }
        ]
      };
    }
    return {
      ...base,
      xAxis: { type: 'category', data: groups.map(g => g.label || g.key), axisLabel: { color: muted },
        axisLine: { lineStyle: { color: gridColor } } },
      yAxis: { type: 'value', axisLabel: { color: muted }, splitLine: { lineStyle: { color: gridColor } } },
      series: [{ type: 'line', smooth: true, areaStyle: { opacity: 0.12 }, data: groups.map(g => g.count) }]
    };
  }

  if (type === 'pie' || type === 'doughnut') {
    return {
      ...base,
      legend: { bottom: 0, textStyle: { color: muted } },
      series: [{
        type: 'pie',
        radius: type === 'doughnut' ? ['45%', '72%'] : '68%',
        center: ['50%', '45%'],
        label: { color: textColor, formatter: '{b}: {c}' },
        data: groups.length ? groups.map(g => ({ name: g.label || g.key, value: g.count }))
          : series.map(p => ({ name: p.bucket, value: p.count }))
      }]
    };
  }

  const labels = groups.length ? groups.map(g => g.label || g.key) : series.map(p => p.bucket);
  const values = groups.length ? groups.map(g => g.count) : series.map(p => p.count);
  return {
    ...base,
    xAxis: { type: 'category', data: labels, axisLabel: { color: muted, interval: 0, rotate: labels.length > 8 ? 30 : 0 },
      axisLine: { lineStyle: { color: gridColor } } },
    yAxis: { type: 'value', axisLabel: { color: muted }, splitLine: { lineStyle: { color: gridColor } } },
    series: [{ type: 'bar', barMaxWidth: 36, data: values, itemStyle: { borderRadius: [4, 4, 0, 0] } }]
  };
}

export function hasChartData(data: WidgetDataResponse | null): boolean {
  if (!data) return false;
  if ((data.groups ?? []).length > 0 || (data.series ?? []).length > 0) return true;
  if ((data.rows ?? []).length > 0) return true;
  return data.total > 0 || data.value !== null && data.value !== undefined;
}

export interface WidgetBuilderState {
  catalogKey: string;
  widgetType: string;
  title: string;
  visualization: string;
  groupBy: string;
  metric: string;
  dateRange: string;
  issueTypes: number[];
  statuses: number[];
  priorities: number[];
  severities: number[];
  assignees: number[] | null;
  labels: string;
  searchText: string;
  ageMinDays: number | null;
  ageMaxDays: number | null;
  storyPointsMin: number | null;
  storyPointsMax: number | null;
  release: string;
}

export function defaultWidgetBuilder(catalog: any[] = []): WidgetBuilderState {
  const first = catalog[0];
  return {
    catalogKey: first?.key ?? 'issues-by-status',
    widgetType: first?.widgetType ?? 'CHART',
    title: first?.label ?? 'Issues by Status',
    visualization: first?.visualization ?? 'BAR',
    groupBy: 'status',
    metric: 'count',
    dateRange: '30d',
    issueTypes: [],
    statuses: [],
    priorities: [],
    severities: [],
    assignees: null,
    labels: '',
    searchText: '',
    ageMinDays: null,
    ageMaxDays: null,
    storyPointsMin: null,
    storyPointsMax: null,
    release: ''
  };
}

/** Build a FilterCriteria query payload from the visual builder (never raw SQL). */
export function buildWidgetQuery(state: WidgetBuilderState, projectId: number): Record<string, any> {
  const q: Record<string, any> = { projectId };
  if (state.statuses.length) q['status'] = [...state.statuses];
  if (state.issueTypes.length) q['issueTypes'] = [...state.issueTypes];
  if (state.priorities.length) q['priorities'] = [...state.priorities];
  if (state.severities.length) q['severities'] = [...state.severities];
  if (state.assignees && state.assignees.length) q['assigneeIds'] = [...state.assignees];
  if (state.searchText.trim()) q['q'] = state.searchText.trim();
  const labels = state.labels.split(',').map(s => s.trim()).filter(Boolean);
  if (labels.length) q['labels'] = labels;
  if (state.ageMinDays !== null && state.ageMinDays !== undefined) q['ageMinDays'] = Number(state.ageMinDays);
  if (state.ageMaxDays !== null && state.ageMaxDays !== undefined) q['ageMaxDays'] = Number(state.ageMaxDays);
  if (state.storyPointsMin !== null && state.storyPointsMin !== undefined) q['storyPointsMin'] = Number(state.storyPointsMin);
  if (state.storyPointsMax !== null && state.storyPointsMax !== undefined) q['storyPointsMax'] = Number(state.storyPointsMax);
  if (state.release.trim()) q['release'] = state.release.trim();
  return q;
}

export function buildWidgetForm(state: WidgetBuilderState, projectId: number) {
  return {
    widgetType: state.widgetType || 'CHART',
    title: state.title.trim() || 'Untitled widget',
    query: buildWidgetQuery(state, projectId),
    visualization: state.visualization,
    config: { groupBy: state.groupBy, metric: state.metric, dateRange: state.dateRange },
    width: 6,
    height: 5
  };
}

export function summarizeImportReport(report: ImportReport | null | undefined): string {
  if (!report) return '';
  return `${report.totalRows} row(s): ${report.create} create, ${report.update} update, ${report.reject} rejected, ${report.valid} valid`;
}

export function importActionLabel(action: string): string {
  switch ((action || '').toUpperCase()) {
    case 'CREATE': return 'Create';
    case 'UPDATE': return 'Update';
    case 'REJECT': return 'Rejected';
    case 'FAILED': return 'Failed';
    case 'SKIP': return 'Skipped';
    default: return action || 'Unknown';
  }
}

export type ImportSection = 'issues' | 'categories' | 'members';
const BASIC_METHODOLOGY = 10;

export function importSectionsForMethodology(methodology: number | null | undefined): ImportSection[] {
  return methodology === BASIC_METHODOLOGY
    ? ['issues', 'categories', 'members']
    : ['issues', 'members'];
}

export type ExportScope = 'ALL' | 'BUGS' | 'SELECTIVE' | 'SPRINT' | 'EPIC' | 'FILTER';

export function exportScopesForMethodology(methodology: number | null | undefined): ExportScope[] {
  const basic = methodology === BASIC_METHODOLOGY;
  return basic
    ? ['ALL', 'BUGS', 'SELECTIVE', 'FILTER']
    : ['ALL', 'BUGS', 'SELECTIVE', 'SPRINT', 'EPIC', 'FILTER'];
}

export function agingLevelClass(level: string | null | undefined): string {
  switch ((level || '').toUpperCase()) {
    case 'CRITICAL': return 'critical';
    case 'HIGH': return 'high';
    case 'WARNING': return 'warning';
    default: return 'normal';
  }
}
