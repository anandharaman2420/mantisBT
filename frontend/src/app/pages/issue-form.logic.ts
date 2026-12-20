import type { IssueForm } from '../core/models';
import type { ValidatorFn } from '@angular/forms';

const ISSUE_TYPE = { BUG: 10, TASK: 20, STORY: 30, EPIC: 40, SUBTASK: 50 } as const;

/**
 * Pure helpers behind the issue form (create payload, update diff, error mapping).
 * Kept free of Angular so they can be unit-tested with the Node test runner.
 */

/** Comma-separated tag input -> trimmed, non-empty tag names. */
export function parseTags(text: unknown): string[] {
  return String(text ?? '').split(',').map(s => s.trim()).filter(Boolean);
}

/** Case-insensitive set comparison, ignoring order and duplicates. */
export function sameTagSet(a: string[], b: string[]): boolean {
  const norm = (xs: string[]) => xs.map(x => x.trim().toLowerCase()).filter(Boolean).sort();
  return JSON.stringify(norm(a)) === JSON.stringify(norm(b));
}

/** The values that must be cleared when the selected project changes. */
export function projectDependentReset(): {
  parentIssueId: null; categoryId: null; handlerId: null; issueType: number;
  storyPoints: null; acceptanceCriteria: ''; startDate: ''; dueDate: ''; version: ''
} {
  return {
    parentIssueId: null, categoryId: null, handlerId: null, issueType: ISSUE_TYPE.BUG,
    storyPoints: null, acceptanceCriteria: '', startDate: '', dueDate: '', version: ''
  };
}

export function availableIssueTypes<T extends { value: number }>(isAgileProject: boolean, options: T[]): T[] {
  return isAgileProject ? options : options.filter(option => option.value === ISSUE_TYPE.BUG);
}

export function issueTypeOptionsFromMeta(
  isAgileProject: boolean,
  meta: Record<string, Record<string, string>>
): { value: number; label: string }[] {
  const options = Object.entries(meta.issueType ?? {}).map(([value, label]) => ({ value: Number(value), label }));
  return availableIssueTypes(isAgileProject, options);
}

export function parentTypesForIssueType(issueType: number): number[] {
  switch (issueType) {
    case ISSUE_TYPE.BUG: return [ISSUE_TYPE.EPIC, ISSUE_TYPE.STORY, ISSUE_TYPE.TASK];
    case ISSUE_TYPE.TASK: return [ISSUE_TYPE.EPIC, ISSUE_TYPE.STORY];
    case ISSUE_TYPE.STORY: return [ISSUE_TYPE.EPIC];
    case ISSUE_TYPE.SUBTASK: return [ISSUE_TYPE.STORY, ISSUE_TYPE.TASK, ISSUE_TYPE.BUG];
    default: return [];
  }
}

export function requiresParentIssue(issueType: number): boolean {
  return issueType === ISSUE_TYPE.SUBTASK;
}

export type SubmitDecision = 'ignore' | 'blocked' | 'submit';

/**
 * Decide what a submit attempt should do.
 * `ignore` prevents duplicate submissions while a request is in flight (or the issue failed to load);
 * `blocked` means validation must run; `submit` means the payload is ready to send.
 */
export function submitDecision(state: {
  busy: boolean;
  invalid: boolean;
  loadFailed: boolean;
  customFieldsLoading?: boolean;
  customFieldsFailed?: boolean;
}): SubmitDecision {
  if (state.busy || state.loadFailed || state.customFieldsLoading || state.customFieldsFailed) return 'ignore';
  if (state.invalid) return 'blocked';
  return 'submit';
}

/**
 * In edit mode the form only sends the custom fields that actually changed, so an untouched legacy
 * value must not block the rest of the form. Validation applies once the user edits the field.
 */
export function validateOnlyWhenChanged(original: string, validators: ValidatorFn[]): ValidatorFn[] {
  return validators.map(inner => (c) => (String(c.value ?? '') === original ? null : inner(c)));
}

/** Build the create payload. Only fields the current user may set are included. */
export function buildCreatePayload(
  v: Record<string, any>,
  canAssign: boolean,
  customFields: Record<number, string>
): IssueForm {
  const body: IssueForm = {
    projectId: v.projectId,
    issueType: v.issueType ?? ISSUE_TYPE.BUG,
    categoryId: v.categoryId ?? null,
    reproducibility: v.reproducibility,
    severity: v.severity,
    priority: v.priority,
    viewState: v.viewState,
    summary: String(v.summary ?? '').trim(),
    description: v.description ?? '',
    stepsToReproduce: v.stepsToReproduce ?? '',
    additionalInformation: v.additionalInformation ?? '',
    platform: v.platform ?? '',
    os: v.os ?? '',
    osBuild: v.osBuild ?? '',
    version: v.version ?? '',
    build: v.build ?? '',
    tags: parseTags(v.tagsText),
    customFields
  };
  if (canAssign && v.handlerId != null) body.handlerId = v.handlerId;
  // optional hierarchy link; omit for standalone work items
  if (v.parentIssueId != null) body.parentIssueId = v.parentIssueId;
  if (v.storyPoints != null && v.storyPoints !== '') body.storyPoints = Number(v.storyPoints);
  if (v.acceptanceCriteria) body.acceptanceCriteria = String(v.acceptanceCriteria).trim();
  if (v.startDate) body.startDate = v.startDate;
  if (v.dueDate) body.dueDate = v.dueDate;
  return body;
}

/** Build the sparse update payload: only changed fields, plus explicit handler clearing. */
export function buildUpdateDiff(
  v: Record<string, any>,
  original: Record<string, any>,
  tags: string[],
  originalTags: string[],
  customFields: Record<number, string>,
  originalCf: Record<number, string>
): IssueForm {
  const diff: IssueForm = {};
  const o = original ?? {};

  const textFields = ['summary', 'description', 'stepsToReproduce', 'additionalInformation',
    'os', 'osBuild', 'platform', 'version', 'build', 'fixedInVersion', 'targetVersion'];
  const plainFields = ['categoryId', 'reproducibility', 'severity', 'priority', 'viewState', 'status', 'resolution'];

  for (const k of textFields) {
    const cur = String(v[k] ?? '').trim();
    const old = String(o[k] ?? '').trim();
    if (cur !== old) (diff as any)[k] = cur;
  }
  for (const k of plainFields) {
    if (v[k] !== o[k]) (diff as any)[k] = v[k];
  }

  const curHandler = v.handlerId ?? null;
  const oldHandler = o.handlerId ?? null;
  if (curHandler !== oldHandler) {
    if (curHandler == null) diff.clearHandler = true;
    else diff.handlerId = curHandler;
  }

  if (!sameTagSet(tags, originalTags)) diff.tags = tags;

  const cf: Record<number, string> = {};
  for (const key of Object.keys(customFields)) {
    const id = Number(key);
    const cur = String(customFields[id] ?? '');
    if (cur !== (originalCf[id] ?? '')) cf[id] = cur;
  }
  if (Object.keys(cf).length) diff.customFields = cf;

  return diff;
}

/** User-facing message for an HTTP error; never exposes raw stack traces. */
export function describeApiError(e: any): string {
  const status = e?.status as number | undefined;
  const backend = typeof e?.error?.message === 'string' ? e.error.message : '';
  switch (status) {
    case 0: return 'Cannot reach the server. Check your connection and try again.';
    case 400: return backend || 'Some details are invalid. Please review the form and try again.';
    case 401: return 'Your session has expired. Please sign in again.';
    case 403: return 'You do not have permission to perform this action.';
    case 404: return backend || 'The project, issue, or a referenced item could not be found.';
    case 409: return backend || 'This change conflicts with existing data. Refresh and try again.';
    default:
      if (status !== undefined && status >= 500) return 'The server could not process the request. Please try again in a moment.';
      return backend || 'Something went wrong. Please try again.';
  }
}

/** Network failures and server errors are worth retrying; client errors are not. */
export function isRetryable(e: any): boolean {
  const status = e?.status as number | undefined;
  return status === 0 || (status !== undefined && status >= 500);
}

// ------------------------------------------------------------------ attachment helpers

export const ATTACHMENT_LIMITS = {
  maxSizeBytes: 5 * 1024 * 1024,      // 5 MB per file
  maxTotalSizeBytes: 25 * 1024 * 1024, // 25 MB total
  maxCount: 10                         // Max 10 files
};

export type AttachmentStatus = 'pending' | 'uploading' | 'success' | 'error';

export interface SelectedAttachment {
  id: string; // unique local ID (e.g. filename_size_timestamp)
  file: File;
  name: string;
  size: number;
  type: string;
  status: AttachmentStatus;
  progress: number;
  error?: string;
}

export function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export interface AttachmentValidationResult {
  valid: boolean;
  error?: string;
}

/**
 * Validates a single incoming file against individual limits and existing selected files.
 */
export function validateAttachment(
  file: File,
  currentFiles: SelectedAttachment[],
  limits = ATTACHMENT_LIMITS
): AttachmentValidationResult {
  if (!file || file.size === 0) {
    return { valid: false, error: 'Empty files cannot be uploaded.' };
  }
  if (file.size > limits.maxSizeBytes) {
    return {
      valid: false,
      error: `File exceeds maximum allowed size of ${formatFileSize(limits.maxSizeBytes)}.`
    };
  }
  const isDuplicate = currentFiles.some(f => f.name === file.name && f.size === file.size);
  if (isDuplicate) {
    return { valid: false, error: `"${file.name}" is already selected.` };
  }
  if (currentFiles.length >= limits.maxCount) {
    return {
      valid: false,
      error: `Maximum of ${limits.maxCount} attachments allowed per report.`
    };
  }
  const currentTotalSize = currentFiles.reduce((acc, f) => acc + f.size, 0);
  if (currentTotalSize + file.size > limits.maxTotalSizeBytes) {
    return {
      valid: false,
      error: `Total attachment size cannot exceed ${formatFileSize(limits.maxTotalSizeBytes)}.`
    };
  }
  return { valid: true };
}

/**
 * Processes incoming files, filtering out invalid ones with clear error messages,
 * while preserving valid files already in the list.
 */
export function processIncomingFiles(
  incoming: FileList | File[],
  currentList: SelectedAttachment[],
  limits = ATTACHMENT_LIMITS
): { added: SelectedAttachment[]; rejected: { name: string; reason: string }[] } {
  const added: SelectedAttachment[] = [];
  const rejected: { name: string; reason: string }[] = [];
  const filesArray = Array.from(incoming);
  let simulatedList = [...currentList];

  for (const file of filesArray) {
    const res = validateAttachment(file, simulatedList, limits);
    if (!res.valid) {
      rejected.push({ name: file.name, reason: res.error || 'Invalid file' });
    } else {
      const item: SelectedAttachment = {
        id: `${file.name}_${file.size}_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
        file,
        name: file.name,
        size: file.size,
        type: file.type || 'application/octet-stream',
        status: 'pending',
        progress: 0
      };
      added.push(item);
      simulatedList.push(item);
    }
  }

  return { added, rejected };
}

