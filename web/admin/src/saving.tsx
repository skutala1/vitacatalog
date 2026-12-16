import { useState } from 'react';
import { ApiError, type FieldError } from './api.ts';

export interface SaveProblem {
  message: string;
  errors: FieldError[];
  /** What to offer besides correcting the form. */
  offer?: 'reload' | 'login';
}

export class InvalidInput extends Error {
  readonly errors: FieldError[];

  constructor(errors: FieldError[]) {
    super('Invalid input');
    this.errors = errors;
  }
}

function explain(error: unknown): SaveProblem {
  if (error instanceof InvalidInput) {
    return { message: 'Some fields need correcting.', errors: error.errors };
  }
  if (!(error instanceof ApiError)) {
    return { message: 'Something went wrong on this page. Reload it and check what was saved.', errors: [], offer: 'reload' };
  }
  const { status, problem } = error;
  const errors = problem?.errors ?? [];
  if (status === 401) {
    return { message: 'Your login has ended. Nothing was saved, and what you typed is still here.', errors, offer: 'login' };
  }
  if (status === 412) {
    return { message: 'Someone else changed this in the meantime. Nothing was saved.', errors, offer: 'reload' };
  }
  if (status === 404) {
    return { message: 'This no longer exists. Nothing was saved.', errors, offer: 'reload' };
  }
  if (status === 0 || status >= 500) {
    return {
      message: 'The server didn’t confirm the change. It may or may not have been saved. Reload the page to check.',
      errors,
      offer: 'reload',
    };
  }
  return {
    message: status === 400 ? 'Some fields need correcting.' : (problem?.detail ?? problem?.title ?? 'The catalog refused this.'),
    errors,
  };
}

/** Runs a change, one at a time, and keeps what went wrong. */
export function useSaving() {
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState<SaveProblem>();

  async function run(change: () => Promise<void>): Promise<void> {
    setBusy(true);
    setProblem(undefined);
    try {
      await change();
    } catch (error) {
      setProblem(explain(error));
    } finally {
      setBusy(false);
    }
  }
  return { busy, problem, save: (change: () => Promise<void>) => void run(change) };
}

export const errorText = (error: FieldError) => error.message ?? error.code;

/**
 * `fieldsShown`: the pointers of the fields that show their own error. The others are listed here.
 * `nameOf`: what staff call the field that a pointer is about, if it has a name.
 */
export function ProblemMessage(props: {
  problem: SaveProblem | undefined;
  fieldsShown?: string[];
  nameOf?: (pointer: string) => string | undefined;
}) {
  const { problem, fieldsShown = [], nameOf } = props;
  if (!problem) {
    return null;
  }
  const others = problem.errors.filter(({ pointer }) => !fieldsShown.some((field) => pointsInto(pointer, field)));
  return (
    <div className="problem" role="alert">
      <p>{problem.message}</p>
      {others.length > 0 && (
        <ul>
          {others.map((error) => (
            <li key={error.pointer + error.code}>
              {nameOf?.(error.pointer) ?? <code>{error.pointer}</code>}: {errorText(error)}
            </li>
          ))}
        </ul>
      )}
      {problem.offer === 'reload' && (
        <button type="button" onClick={() => window.location.reload()}>
          Reload the page
        </button>
      )}
      {problem.offer === 'login' && (
        <p>
          <a href="/login" target="_blank" rel="noreferrer">
            Log in again in a new tab
          </a>
          , then come back and save.
        </p>
      )}
    </div>
  );
}

/** Whether an error is about this field or a part of it, such as `/dietaryTags/0`. */
export const pointsInto = (pointer: string, field: string) => pointer === field || pointer.startsWith(`${field}/`);
