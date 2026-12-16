import { useId, type ReactNode } from 'react';
import type { Definition, FieldError, Product, ProductType } from './api.ts';
import { errorText, pointsInto } from './saving.tsx';

type Attributes = NonNullable<Product['attributes']>;

interface InputProps {
  id: string;
  'aria-describedby': string | undefined;
  'aria-invalid': true | undefined;
}

/** One labelled input with its hint and error. */
export function Field(props: {
  label: string;
  hint?: string | undefined;
  error?: FieldError | undefined;
  children: (input: InputProps) => ReactNode;
}) {
  const id = useId();
  const notes = [props.hint && `${id}-hint`, props.error && `${id}-error`].filter(Boolean).join(' ');
  return (
    <div className="field">
      <label htmlFor={id}>{props.label}</label>
      {props.hint && (
        <p className="hint" id={`${id}-hint`}>
          {props.hint}
        </p>
      )}
      {props.children({ id, 'aria-describedby': notes || undefined, 'aria-invalid': props.error ? true : undefined })}
      <ErrorNote id={`${id}-error`} error={props.error} />
    </div>
  );
}

function ErrorNote({ id, error }: { id: string; error: FieldError | undefined }) {
  return error ? (
    <p className="field-error" id={id}>
      {errorText(error)}
    </p>
  ) : null;
}

/** Several checkboxes with the same name. */
export function CheckboxGroup(props: {
  legend: string;
  hint?: string | undefined;
  name: string;
  options: { value: string; label: string }[];
  checked: string[];
  error?: FieldError | undefined;
}) {
  const id = useId();
  return (
    <fieldset className="field" aria-describedby={props.error ? `${id}-error` : undefined}>
      <legend>{props.legend}</legend>
      {props.hint && <p className="hint">{props.hint}</p>}
      <div className="checkboxes">
        {props.options.map(({ value, label }) => (
          <label key={value}>
            <input type="checkbox" name={props.name} value={value} defaultChecked={props.checked.includes(value)} /> {label}
          </label>
        ))}
      </div>
      <ErrorNote id={`${id}-error`} error={props.error} />
    </fieldset>
  );
}

const inputName = (code: string) => `attribute:${code}`;
export const pointerOf = (code: string) => `/attributes/${code}`;

export interface AttributeField {
  definition: Definition;
  required: boolean;
}

/**
 * The attributes that can be filled in for a product type. Deprecated ones can't be newly set, so they only show up if
 * there is a value to keep.
 */
export function attributeFields(
  type: ProductType | undefined,
  definitions: Definition[],
  level: Definition['level'],
  current: Attributes,
): AttributeField[] {
  return (type?.attributes ?? []).flatMap(({ attributeCode, required }) => {
    const definition = definitions.find(({ code }) => code === attributeCode);
    const usable = definition?.level === level && (definition.status === 'active' || attributeCode in current);
    return definition && usable ? [{ definition, required }] : [];
  });
}

export function AttributeInputs({ fields, current, errors }: { fields: AttributeField[]; current: Attributes; errors: FieldError[] }) {
  return fields.map(({ definition, required }) => (
    <AttributeInput
      key={definition.code}
      definition={definition}
      hint={required ? 'Needed before activation.' : undefined}
      value={current[definition.code]}
      error={errors.find(({ pointer }) => pointsInto(pointer, pointerOf(definition.code)))}
    />
  ));
}

function AttributeInput(props: { definition: Definition; hint: string | undefined; value: unknown; error: FieldError | undefined }) {
  const { definition, hint, value, error } = props;
  const { dataType, allowedValues, unit } = definition;
  const name = inputName(definition.code);
  const label = unit ? `${definition.label} (${unit})` : definition.label;
  const list = Array.isArray(value) ? value.map(String) : [];

  if (dataType === 'string_list' && allowedValues) {
    const options = allowedValues.map((allowed) => ({ value: allowed, label: allowed }));
    return <CheckboxGroup legend={label} hint={hint} name={name} options={options} checked={list} error={error} />;
  }
  if (dataType === 'string_list') {
    return (
      <Field label={label} hint={['One per line.', hint].filter(Boolean).join(' ')} error={error}>
        {(input) => <textarea {...input} name={name} rows={3} defaultValue={list.join('\n')} />}
      </Field>
    );
  }
  const text = typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean' ? String(value) : '';
  if (dataType === 'boolean' || dataType === 'enum') {
    const options =
      dataType === 'enum'
        ? (allowedValues ?? []).map((allowed) => ({ value: allowed, label: allowed }))
        : [
            { value: 'true', label: 'Yes' },
            { value: 'false', label: 'No' },
          ];
    return (
      <Field label={label} hint={hint} error={error}>
        {(input) => (
          <select {...input} name={name} defaultValue={text}>
            <option value="">Not set</option>
            {options.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </select>
        )}
      </Field>
    );
  }
  return (
    <Field label={label} hint={hint} error={error}>
      {(input) => <input {...input} name={name} inputMode={dataType === 'string' ? 'text' : 'decimal'} defaultValue={text} />}
    </Field>
  );
}

/** Turns the inputs into values of the registry's types. Everything else is checked by the catalog. */
export function readAttributes(form: FormData, fields: AttributeField[]): { attributes: Attributes; errors: FieldError[] } {
  const attributes: Attributes = {};
  const errors: FieldError[] = [];
  for (const { definition } of fields) {
    const { code, dataType, allowedValues } = definition;
    const values = form.getAll(inputName(code)).map(String);
    const text = (values[0] ?? '').trim();
    if (dataType === 'string_list') {
      const lines = text.split('\n').map((line) => line.trim());
      const list = allowedValues ? values : lines.filter((line) => line !== '');
      if (list.length > 0) {
        attributes[code] = list;
      }
    } else if (text !== '') {
      if (dataType === 'integer' || dataType === 'decimal') {
        const number = readNumber(text);
        if (number === undefined) {
          errors.push({ pointer: pointerOf(code), code: 'type-mismatch', message: 'Enter a number, such as 0.5' });
        } else {
          attributes[code] = number;
        }
      } else {
        attributes[code] = dataType === 'boolean' ? text === 'true' : text;
      }
    }
  }
  return { attributes, errors };
}

/**
 * Decimal notation only: `Number` also takes "", "0x10" and "Infinity". The exponent is how JavaScript writes very small
 * numbers. Beyond the safe range it would change the last digits, so those are refused.
 */
export function readNumber(text: string): number | undefined {
  const number = /^-?\d+(\.\d+)?(e-\d+)?$/.test(text.trim()) ? Number(text) : undefined;
  return number !== undefined && Math.abs(number) <= Number.MAX_SAFE_INTEGER ? number : undefined;
}
