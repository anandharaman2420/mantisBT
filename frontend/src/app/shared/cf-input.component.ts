import { Component, Input } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { IssueFieldValue } from '../core/models';

/**
 * Renders the right input control for one custom field.
 * The value lives in the reactive `control`, so the parent form owns validation and submission.
 */
@Component({
  selector: 'app-cf-input', standalone: true, imports: [ReactiveFormsModule],
  template: `
  <label [attr.for]="isGroup() ? null : 'cf-' + field.fieldId">
    {{ field.name }}@if (field.required) { <span class="cf-req"> *</span> }
  </label>
  @switch (kind()) {
    @case ('area') {
      <textarea rows="3" [id]="'cf-' + field.fieldId" [formControl]="control"
                [class.invalid]="invalid()" [attr.aria-invalid]="invalid()"></textarea> }
    @case ('select') {
      <select [id]="'cf-' + field.fieldId" [formControl]="control"
              [class.invalid]="invalid()" [attr.aria-invalid]="invalid()">
        <option value="">–</option>@for (o of field.options; track o) { <option [value]="o">{{ o }}</option> }
      </select> }
    @case ('radio') {
      <div role="group" [attr.aria-label]="field.name">
        @for (o of field.options; track o) {
          <label class="opt"><input type="radio" [name]="'cf' + field.fieldId" [value]="o"
                                    [checked]="control.value === o" (change)="set(o)"> {{ o }}</label>
        }
        @if (!field.required) {
          <label class="opt"><input type="radio" [name]="'cf' + field.fieldId" value=""
                                    [checked]="!control.value" (change)="set('')"> none</label>
        }
      </div> }
    @case ('multi') {
      <div role="group" [attr.aria-label]="field.name">
        @for (o of field.options; track o) {
          <label class="opt"><input type="checkbox" [checked]="has(o)" (change)="toggle(o)"> {{ o }}</label>
        }
      </div> }
    @case ('date') {
      <input type="date" [id]="'cf-' + field.fieldId" [formControl]="control"
             [class.invalid]="invalid()" [attr.aria-invalid]="invalid()"> }
    @case ('number') {
      <input type="number" [step]="field.type === 2 ? 'any' : 1" [id]="'cf-' + field.fieldId" [formControl]="control"
             [class.invalid]="invalid()" [attr.aria-invalid]="invalid()"> }
    @default {
      <input [type]="field.type === 4 ? 'email' : 'text'" [id]="'cf-' + field.fieldId" [formControl]="control"
             [class.invalid]="invalid()" [attr.aria-invalid]="invalid()"> }
  }`,
  styles: [`
    :host { display: block; }
    .opt { display: inline-flex; gap: 5px; align-items: center; margin-right: 12px; font-weight: 400; font-size: 14px; color: inherit; }
    .cf-req { color: var(--danger); }
    .invalid { border-color: var(--danger); }
  `]
})
export class CfInputComponent {
  @Input({ required: true }) field!: IssueFieldValue;
  @Input({ required: true }) control!: FormControl<string>;

  kind(): string {
    switch (this.field.type) {
      case 10: return 'area';
      case 3: case 6: return 'select';
      case 9: return 'radio';
      case 5: case 7: return 'multi';
      case 8: return 'date';
      case 1: case 2: return 'number';
      default: return 'text';
    }
  }

  isGroup(): boolean { const k = this.kind(); return k === 'radio' || k === 'multi'; }

  invalid(): boolean { return !!this.control && this.control.invalid && this.control.touched; }

  set(v: unknown) {
    this.control.setValue(v === null || v === undefined ? '' : String(v));
    this.control.markAsDirty();
    this.control.markAsTouched();
  }

  private parts(): string[] { return (this.control.value || '').split('|').filter(Boolean); }

  has(o: string) { return this.parts().includes(o); }

  toggle(o: string) {
    const p = this.parts();
    this.set((p.includes(o) ? p.filter(x => x !== o) : [...p, o]).join('|'));
  }
}
