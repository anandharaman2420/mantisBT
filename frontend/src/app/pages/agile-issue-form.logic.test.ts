import { readFileSync } from 'node:fs';
import test from 'node:test';
import assert from 'node:assert/strict';
import type { IssueFieldValue } from '../core/models.ts';
import {
  agileSubmitDecision, allOf, customFieldErrorText, customFieldPayload, customFieldValidators,
  decimalNumber, emailAddress, isoDate, mergeCustomFieldValues, oneOf, trimmedRequired, wholeNumber
} from '../agile/agile-issue-form.logic.ts';

const field = (over: Partial<IssueFieldValue> = {}): IssueFieldValue => ({
  fieldId: 7, name: 'Epic Owner', type: 0, value: 'default-owner', options: [],
  required: true, canEdit: true, ...over
});

test('agile custom field values use backend defaults and preserve values for still-applicable fields', () => {
  const fields = [
    field({ fieldId: 1, value: 'server-default' }),
    field({ fieldId: 2, value: 'other-default' }),
    field({ fieldId: 3, value: 'new-default' })
  ];
  const merged = mergeCustomFieldValues(fields, { '1': 'typed-by-user', '2': '' });
  assert.equal(merged.find(f => f.fieldId === 1)?.value, 'typed-by-user');
  assert.equal(merged.find(f => f.fieldId === 2)?.value, '', 'an explicitly cleared value must stay empty');
  assert.equal(merged.find(f => f.fieldId === 3)?.value, 'new-default');
  assert.equal(merged.length, 3, 'removed fields are not kept in the form');
});

test('agile custom field payload is keyed by field id and includes empty values', () => {
  const payload = customFieldPayload(
    [field({ fieldId: 4 }), field({ fieldId: 9 })],
    { '4': { value: 'platform' }, '9': { value: '' } }
  );
  assert.deepEqual(payload, { 4: 'platform', 9: '' });
});

test('agile custom field validators mirror backend required and type rules', () => {
  assert.deepEqual(trimmedRequired({ value: '   ' }), { required: true });
  assert.equal(trimmedRequired({ value: ' ok ' }), null);
  assert.equal(wholeNumber({ value: '12' }), null);
  assert.deepEqual(wholeNumber({ value: '1.5' }), { numeric: true });
  assert.equal(decimalNumber({ value: '1.5' }), null);
  assert.deepEqual(decimalNumber({ value: 'abc' }), { float: true });
  assert.equal(emailAddress({ value: 'dev@example.com' }), null);
  assert.deepEqual(emailAddress({ value: 'nope' }), { email: true });
  assert.equal(isoDate({ value: '2026-12-20' }), null);
  assert.deepEqual(isoDate({ value: '20/12/2026' }), { date: true });
  assert.equal(oneOf(['A', 'B'])({ value: '' }), null);
  assert.deepEqual(oneOf(['A', 'B'])({ value: 'C' }), { option: true });
  assert.equal(allOf(['A', 'B'])({ value: 'A|B' }), null);
  assert.deepEqual(allOf(['A', 'B'])({ value: 'A|C' }), { multiOption: true });

  assert.equal(customFieldValidators(field()).length, 1);
  assert.equal(customFieldValidators(field({ type: 1, required: false })).length, 1);
  assert.equal(customFieldValidators(field({ type: 7, required: true })).length, 2);
});

test('agile custom field error messages and submit blocking are explicit', () => {
  assert.equal(customFieldErrorText({ hasError: n => n === 'required' }), 'This field is required.');
  assert.equal(customFieldErrorText({ hasError: n => n === 'numeric' }), 'Enter a whole number.');
  assert.equal(customFieldErrorText(null), '');

  assert.equal(agileSubmitDecision({
    saving: false, customFieldsLoading: true, customFieldsFailed: false, customFieldsInvalid: false
  }), 'ignore');
  assert.equal(agileSubmitDecision({
    saving: false, customFieldsLoading: false, customFieldsFailed: true, customFieldsInvalid: true
  }), 'ignore');
  assert.equal(agileSubmitDecision({
    saving: false, customFieldsLoading: false, customFieldsFailed: false, customFieldsInvalid: true
  }), 'blocked');
  assert.equal(agileSubmitDecision({
    saving: false, customFieldsLoading: false, customFieldsFailed: false, customFieldsInvalid: false
  }), 'submit');
});

test('agile issue dialog loads, renders and submits issue-type custom fields with explicit states', () => {
  const source = readFileSync(new URL('../agile/agile-issue-form.component.ts', import.meta.url), 'utf8');
  assert.match(source, /app-cf-input/);
  assert.match(source, /reportFields\(/);
  assert.doesNotMatch(source, /reportFields\([^)]*\)\.pipe\(\s*catchError/);
  assert.match(source, /loadingCustomFields/);
  assert.match(source, /customFieldsLoadFailed/);
  assert.match(source, /customFieldsError/);
  assert.match(source, /retryCustomFields\(/);
  assert.match(source, /customFieldsRequestSeq/);
  assert.match(source, /onProjectChange\(\)[\s\S]*loadCustomFields\(/);
  assert.match(source, /onTypeChange\(\)[\s\S]*loadCustomFields\(/);
  assert.match(source, /customFields:\s*this\.customFieldPayload\(\)/);
  assert.match(source, /\[disabled\]="saving \|\| loadingCustomFields \|\| customFieldsLoadFailed"/);
  assert.match(source, /No custom fields are configured for this issue type\./);
});
