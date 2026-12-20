import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import assert from 'node:assert/strict';
import type { SelectedAttachment } from './issue-form.logic.ts';
import {
  ATTACHMENT_LIMITS, buildCreatePayload, buildUpdateDiff,
  describeApiError, formatFileSize, isRetryable, parseTags, processIncomingFiles,
  availableIssueTypes, issueTypeOptionsFromMeta, parentTypesForIssueType, projectDependentReset, sameTagSet, submitDecision, validateAttachment,
  validateOnlyWhenChanged
} from './issue-form.logic.ts';

const baseForm = () => ({
  projectId: 1,
  categoryId: 5,
  reproducibility: 10,
  severity: 50,
  priority: 30,
  handlerId: 7,
  platform: 'PC',
  os: 'Linux',
  osBuild: '22.04',
  version: '1.0.0',
  build: '1042',
  tagsText: 'backend, urgent',
  viewState: 10,
  summary: '  Crash on save  ',
  description: 'Steps to reproduce',
  stepsToReproduce: '1. click',
  additionalInformation: 'logs',
  status: 10,
  resolution: 10,
  fixedInVersion: '',
  targetVersion: ''
});

test('parseTags trims, drops blanks and keeps order', () => {
  assert.deepEqual(parseTags(' a, b ,, c '), ['a', 'b', 'c']);
  assert.deepEqual(parseTags(null), []);
});

test('sameTagSet ignores order, case and duplicates', () => {
  assert.equal(sameTagSet(['A', 'b'], ['b', 'a']), true);
  assert.equal(sameTagSet(['a'], ['a', 'b']), false);
});

test('projectDependentReset clears parent, category, handler and version', () => {
  assert.deepEqual(projectDependentReset(), {
    parentIssueId: null, categoryId: null, handlerId: null, issueType: 10,
    storyPoints: null, acceptanceCriteria: '', startDate: '', dueDate: '', version: ''
  });
});

test('Basic projects offer only defects while Agile projects offer supported work item types', () => {
  const options = [
    { value: 10, label: 'Bug' }, { value: 20, label: 'Task' }, { value: 30, label: 'User Story' },
    { value: 40, label: 'Epic' }, { value: 50, label: 'Subtask' }
  ];
  assert.deepEqual(availableIssueTypes(false, options), [options[0]]);
  assert.deepEqual(availableIssueTypes(true, options), options);
});

test('Agile work item options load from the backend issueType lookup', () => {
  const meta = {
    issueType: { 10: 'Bug', 20: 'Task', 30: 'User Story', 40: 'Epic', 50: 'Subtask' }
  };
  assert.deepEqual(issueTypeOptionsFromMeta(true, meta), [
    { value: 10, label: 'Bug' }, { value: 20, label: 'Task' }, { value: 30, label: 'User Story' },
    { value: 40, label: 'Epic' }, { value: 50, label: 'Subtask' }
  ]);
});

test('Agile parent types follow the Epic, Story, Task, Bug and Subtask hierarchy', () => {
  assert.deepEqual(parentTypesForIssueType(10), [40, 30, 20]);
  assert.deepEqual(parentTypesForIssueType(20), [40, 30]);
  assert.deepEqual(parentTypesForIssueType(30), [40]);
  assert.deepEqual(parentTypesForIssueType(40), []);
  assert.deepEqual(parentTypesForIssueType(50), [30, 20, 10]);
});

test('a second submit while a request is in flight is ignored', () => {
  // This is the duplicate-submit guard: busy wins over everything else.
  assert.equal(submitDecision({ busy: true, invalid: false, loadFailed: false }), 'ignore');
  assert.equal(submitDecision({ busy: true, invalid: true, loadFailed: false }), 'ignore');
});

test('submit is blocked until the form is valid, and ignored after a failed load', () => {
  assert.equal(submitDecision({ busy: false, invalid: true, loadFailed: false }), 'blocked');
  assert.equal(submitDecision({ busy: false, invalid: true, loadFailed: true }), 'ignore');
  assert.equal(submitDecision({ busy: false, invalid: false, loadFailed: false }), 'submit');
});

test('submission is blocked while custom fields are loading or failed to load', () => {
  assert.equal(submitDecision({
    busy: false, invalid: false, loadFailed: false, customFieldsLoading: true
  }), 'ignore');
  assert.equal(submitDecision({
    busy: false, invalid: false, loadFailed: false, customFieldsFailed: true
  }), 'ignore');
});

test('custom-field load errors are surfaced, retryable and not swallowed as an empty field list', () => {
  const source = readFileSync(new URL('./issue-form.component.ts', import.meta.url), 'utf8');
  assert.doesNotMatch(source, /reportFields\([^)]*\)\.pipe\(\s*catchError/);
  assert.match(source, /customFieldsError/);
  assert.match(source, /retryCustomFields\(/);
  assert.match(source, /if \(this\.customFieldsLoadFailed\)/);
});

test('edit mode validates a custom field only once the user changes it', () => {
  const required = (c: any) => (String(c.value ?? '').trim() ? null : { required: true });
  const [changed] = validateOnlyWhenChanged('x', [required]);
  assert.equal(changed({ value: 'x' } as any), null);                 // unchanged legacy value
  assert.deepEqual(changed({ value: '' } as any), { required: true }); // user cleared it

  // an empty required field that was already empty must not block unrelated edits
  const [legacyEmpty] = validateOnlyWhenChanged('', [required]);
  assert.equal(legacyEmpty({ value: '' } as any), null);
});

test('create payload includes required fields, trims summary and parses tags', () => {
  const body = buildCreatePayload(baseForm(), true, { 3: 'x' });
  assert.equal(body.projectId, 1);
  assert.equal(body.summary, 'Crash on save');
  assert.equal(body.description, 'Steps to reproduce');
  assert.deepEqual(body.tags, ['backend', 'urgent']);
  assert.deepEqual(body.customFields, { 3: 'x' });
  assert.equal(body.handlerId, 7);
});

test('create payload omits handler when the user cannot assign or no handler selected', () => {
  const form = baseForm();
  assert.equal(buildCreatePayload(form, false, {}).handlerId, undefined);
  assert.equal(buildCreatePayload({ ...form, handlerId: null }, true, {}).handlerId, undefined);
});

test('create payload sends an optional parent issue and keeps standalone bugs unchanged', () => {
  const standalone = buildCreatePayload(baseForm(), true, {});
  assert.equal(standalone.parentIssueId, undefined);

  const linked = buildCreatePayload({ ...baseForm(), parentIssueId: 21 }, true, {});
  assert.equal(linked.parentIssueId, 21);
});

test('create payload includes selected Agile work item type and hierarchy parent', () => {
  const body = buildCreatePayload({ ...baseForm(), issueType: 30, parentIssueId: 21 }, true, {});
  assert.equal(body.issueType, 30);
  assert.equal(body.parentIssueId, 21);
});

test('create payload does not send edit-only workflow fields', () => {
  const body = buildCreatePayload(baseForm(), true, {});
  assert.equal(body.status, undefined);
  assert.equal(body.resolution, undefined);
  assert.equal(body.fixedInVersion, undefined);
  assert.equal(body.targetVersion, undefined);
});

test('update diff is empty when nothing changed', () => {
  const form = baseForm();
  const original = { ...form };
  const diff = buildUpdateDiff(form, original, ['backend', 'urgent'], ['urgent', 'backend'], {}, {});
  assert.deepEqual(diff, {});
});

test('update diff includes only changed fields', () => {
  const form = baseForm();
  const original = { ...form };
  form.summary = 'New summary';
  form.severity = 70;
  const diff = buildUpdateDiff(form, original, ['backend', 'urgent'], ['backend', 'urgent'], {}, {});
  assert.equal(diff.summary, 'New summary');
  assert.equal(diff.severity, 70);
  assert.equal(diff.description, undefined);
  assert.equal(diff.status, undefined);
});

test('update diff turns a removed handler into clearHandler', () => {
  const form = { ...baseForm(), handlerId: null };
  const original = baseForm();
  const diff = buildUpdateDiff(form, original, [], [], {}, {});
  assert.equal(diff.clearHandler, true);
  assert.equal(diff.handlerId, undefined);
});

test('update diff sends a newly selected handler', () => {
  const form = { ...baseForm(), handlerId: 9 };
  const original = baseForm();
  const diff = buildUpdateDiff(form, original, [], [], {}, {});
  assert.equal(diff.handlerId, 9);
  assert.equal(diff.clearHandler, undefined);
});

test('update diff sends changed tags and custom fields', () => {
  const form = baseForm();
  const original = { ...form };
  const diff = buildUpdateDiff(form, original, ['backend', 'ui'], ['backend', 'urgent'], { 4: 'new' }, { 4: 'old' });
  assert.deepEqual(diff.tags, ['backend', 'ui']);
  assert.deepEqual(diff.customFields, { 4: 'new' });
});

test('error mapping is friendly and status aware', () => {
  assert.equal(describeApiError({ status: 400, error: { message: 'summary is required' } }), 'summary is required');
  assert.equal(describeApiError({ status: 403 }), 'You do not have permission to perform this action.');
  assert.equal(describeApiError({ status: 404, error: { message: 'Issue not found' } }), 'Issue not found');
  assert.equal(describeApiError({ status: 409, error: { message: 'duplicate' } }), 'duplicate');
  assert.equal(describeApiError({ status: 0 }), 'Cannot reach the server. Check your connection and try again.');
  assert.match(describeApiError({ status: 500 }), /try again/i);
});

test('error mapping never leaks stack traces', () => {
  const message = describeApiError({ status: 500, error: { message: 'java.lang.IllegalStateException\n\tat com.mantis.Foo' }, stack: 'at Foo.bar' });
  assert.doesNotMatch(message, /IllegalStateException|at com\.mantis|at Foo/);
});

test('retryability covers network and server errors only', () => {
  assert.equal(isRetryable({ status: 0 }), true);
  assert.equal(isRetryable({ status: 500 }), true);
  assert.equal(isRetryable({ status: 503 }), true);
  assert.equal(isRetryable({ status: 400 }), false);
  assert.equal(isRetryable({ status: 403 }), false);
  assert.equal(isRetryable({ status: 404 }), false);
});

// ------------------------------------------------------------------ attachment tests

const fakeFile = (name: string, size: number, type = 'text/plain') => ({
  name,
  size,
  type
} as unknown as File);

test('formatFileSize formats bytes, KB, and MB accurately', () => {
  assert.equal(formatFileSize(500), '500 B');
  assert.equal(formatFileSize(1024), '1.0 KB');
  assert.equal(formatFileSize(2048), '2.0 KB');
  assert.equal(formatFileSize(1024 * 1024), '1.0 MB');
  assert.equal(formatFileSize(5 * 1024 * 1024), '5.0 MB');
});

test('validateAttachment rejects empty files', () => {
  const f = fakeFile('empty.txt', 0);
  const res = validateAttachment(f, []);
  assert.equal(res.valid, false);
  assert.match(res.error!, /empty/i);
});

test('validateAttachment rejects files exceeding maximum single file size (5MB)', () => {
  const f = fakeFile('huge.zip', 6 * 1024 * 1024);
  const res = validateAttachment(f, []);
  assert.equal(res.valid, false);
  assert.match(res.error!, /exceeds maximum allowed size/i);
});

test('validateAttachment accepts valid file under 5MB', () => {
  const f = fakeFile('screenshot.png', 1024 * 1024, 'image/png');
  const res = validateAttachment(f, []);
  assert.equal(res.valid, true);
  assert.equal(res.error, undefined);
});

test('validateAttachment rejects duplicates with same name and size', () => {
  const f = fakeFile('log.txt', 5000);
  const existing: SelectedAttachment[] = [{
    id: '1',
    file: f,
    name: 'log.txt',
    size: 5000,
    type: 'text/plain',
    status: 'pending',
    progress: 0
  }];
  const res = validateAttachment(f, existing);
  assert.equal(res.valid, false);
  assert.match(res.error!, /already selected/i);
});

test('validateAttachment rejects files when count limit is reached', () => {
  const f = fakeFile('file11.txt', 100);
  const existing: SelectedAttachment[] = Array.from({ length: 10 }).map((_, i) => ({
    id: `id_${i}`,
    file: fakeFile(`f_${i}.txt`, 100),
    name: `f_${i}.txt`,
    size: 100,
    type: 'text/plain',
    status: 'pending',
    progress: 0
  }));
  const res = validateAttachment(f, existing);
  assert.equal(res.valid, false);
  assert.match(res.error!, /maximum of 10 attachments/i);
});

test('validateAttachment rejects files when total size exceeds limit (25MB)', () => {
  const existing: SelectedAttachment[] = [{
    id: '1',
    file: fakeFile('big1.bin', 22 * 1024 * 1024),
    name: 'big1.bin',
    size: 22 * 1024 * 1024,
    type: 'application/octet-stream',
    status: 'pending',
    progress: 0
  }];
  const f = fakeFile('big2.bin', 4 * 1024 * 1024); // 22 + 4 = 26MB > 25MB
  const res = validateAttachment(f, existing);
  assert.equal(res.valid, false);
  assert.match(res.error!, /total attachment size cannot exceed/i);
});

test('processIncomingFiles keeps valid files and rejects invalid ones without dropping valid existing or newly added files', () => {
  const existing: SelectedAttachment[] = [{
    id: '1',
    file: fakeFile('already.txt', 500),
    name: 'already.txt',
    size: 500,
    type: 'text/plain',
    status: 'pending',
    progress: 0
  }];

  const incoming = [
    fakeFile('good1.png', 1024, 'image/png'),
    fakeFile('empty.txt', 0),                    // invalid
    fakeFile('already.txt', 500),                 // duplicate
    fakeFile('too-big.iso', 10 * 1024 * 1024),    // oversized
    fakeFile('good2.pdf', 2048, 'application/pdf')
  ];

  const result = processIncomingFiles(incoming, existing);
  assert.equal(result.added.length, 2);
  assert.equal(result.added[0].name, 'good1.png');
  assert.equal(result.added[1].name, 'good2.pdf');
  assert.equal(result.rejected.length, 3);
  assert.equal(result.rejected[0].name, 'empty.txt');
  assert.equal(result.rejected[1].name, 'already.txt');
  assert.equal(result.rejected[2].name, 'too-big.iso');
});

