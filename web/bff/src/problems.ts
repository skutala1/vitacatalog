import type { components } from './generated/bff-api.ts';

export type Problem = components['schemas']['Problem'];

/** An error that is safe to show to anyone. Never put submitted values or causes in it. */
export class ProblemError extends Error {
  readonly problem: Problem;

  constructor(problem: Problem) {
    super(problem.title);
    this.name = 'ProblemError';
    this.problem = problem;
  }
}

export const validationFailed = (detail: string) =>
  new ProblemError({ type: '/problems/validation', title: 'Request validation failed', status: 400, detail });

export const productNotFound = () =>
  new ProblemError({ type: '/problems/not-found', title: 'Product not found', status: 404 });

export const noSuchResource = () =>
  new ProblemError({ type: '/problems/not-found', title: 'No such resource', status: 404 });

export const catalogUnavailable = () =>
  new ProblemError({
    type: '/problems/catalog-unavailable',
    title: 'The catalog is unavailable',
    status: 503,
    detail: 'Try again later',
  });

export const internalError = () =>
  new ProblemError({ type: '/problems/internal-error', title: 'Internal error', status: 500 });
