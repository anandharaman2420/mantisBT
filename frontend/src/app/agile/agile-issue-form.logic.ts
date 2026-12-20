import type { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';
import type { IssueFieldValue } from '../core/models';

const EMAIL_RE = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
const INT_RE = /^-?\d+$/;

/** required after trimming, matching the backend's blank() check */
export function trimmedRequired(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined) return { required: true };
  if (typeof v === 'string' && v.trim().length === 0) return { required: true };
  return null;
}

export function wholeNumber(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return INT_RE.test(String(v)) ? null : { numeric: true };
}

export function decimalNumber(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return Number.isFinite(Number(v)) ? null : { float: true };
}

export function emailAddress(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return EMAIL_RE.test(String(v)) ? null : { email: true };
}

export function isoDate(c: AbstractControl): ValidationErrors | null {
  const v = c.value;
  if (v === null || v === undefined || v === '') return null;
  return /^\d{4}-\d{2}-\d{2}$/.test(String(v)) ? null : { date: true };
}

export function oneOf(options: string[]): ValidatorFn {
  return (c: AbstractControl): ValidationErrors | null => {
    const v = c.value;
    if (v === null || v === undefined || v === '') return null;
    return options.includes(String(v)) ? null : { option: true };
  };
}

export function allOf(options: string[]): ValidatorFn {
  return (c: AbstractControl): ValidationErrors | null => {
    const v = String(c.value ?? '');
    if (!v) return null;
    const parts = v.split('|').filter(Boolean);
    return parts.every(p => options.includes(p)) ? null : { multiOption: true };
  };
}

/** mirrors CustomFieldService.validate() for the rules exposed by the custom-field DTO */
export function customFieldValidators(f: IssueFieldValue): ValidatorFn[] {
  const v: ValidatorFn[] = [];
  if (f.required) v.push(trimmedRequired);
  switch (f.type) {
    case 1: v.push(wholeNumber); break;
    case 2: v.push(decimalNumber); break;
    case 4: v.push(emailAddress); break;
    case 8: v.push(isoDate); break;
    case 3: case 6: case 9: v.push(oneOf(f.options)); break;
    case 5: case 7: v.push(allOf(f.options)); break;
  }
  return v;
}

export function customFieldErrorText(c: { hasError(name: string): boolean } | null | undefined): string {
  if (!c) return '';
  if (c.hasError('required')) return 'This field is required.';
  if (c.hasError('email')) return 'Enter a valid e-mail address.';
  if (c.hasError('numeric')) return 'Enter a whole number.';
  if (c.hasError('float')) return 'Enter a number.';
  if (c.hasError('date')) return 'Enter a valid date.';
  if (c.hasError('option')) return 'Choose one of the available options.';
  if (c.hasError('multiOption')) return 'One or more selected options are invalid.';
  return 'Invalid value.';
}

/**
 * Apply server fields while keeping values already entered for fields that are still applicable.
 * A field removed by a project/issue-type change is simply not returned, so it is cleared from the form.
 * New fields use the backend-supplied default value.
 */
export function mergeCustomFieldValues(
  fields: IssueFieldValue[],
  previous: Record<string, string>
): IssueFieldValue[] {
  return fields.map(f => {
    const key = String(f.fieldId);
    const hasPrevious = Object.prototype.hasOwnProperty.call(previous, key);
    return {
      ...f,
      value: hasPrevious ? String(previous[key] ?? '') : String(f.value ?? '')
    };
  });
}

export function customFieldPayload(
  fields: IssueFieldValue[],
  controls: Record<string, { value?: unknown } | null | undefined>
): Record<number, string> {
  const out: Record<number, string> = {};
  for (const f of fields) {
    const key = String(f.fieldId);
    out[f.fieldId] = String(controls[key]?.value ?? '');
  }
  return out;
}

export function agileSubmitDecision(state: {
  saving: boolean;
  customFieldsLoading: boolean;
  customFieldsFailed: boolean;
  customFieldsInvalid: boolean;
}): 'ignore' | 'blocked' | 'submit' {
  if (state.saving || state.customFieldsLoading || state.customFieldsFailed) return 'ignore';
  if (state.customFieldsInvalid) return 'blocked';
  return 'submit';
}
