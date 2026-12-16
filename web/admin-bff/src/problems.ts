import type { components } from './generated/admin-api.ts';

export type Problem = components['schemas']['Problem'];

/** An error that is safe to show to anyone. Never put submitted values or causes in it. */
export class ProblemError extends Error {
  readonly problem: Problem;
  readonly headers: Record<string, string>;

  constructor(status: number, type: string, title: string, headers: Record<string, string> = {}) {
    super(title);
    this.name = 'ProblemError';
    this.problem = { type: `/problems/${type}`, title, status };
    this.headers = headers;
  }
}

export const validationFailed = () => new ProblemError(400, 'validation', 'Request validation failed');
export const wrongPassword = () => new ProblemError(401, 'wrong-password', 'Wrong password');
export const loginRequired = () => new ProblemError(401, 'login-required', 'Login required');
export const crossSite = () => new ProblemError(403, 'cross-site', 'Only the admin site can do this');
export const notFound = () => new ProblemError(404, 'not-found', 'No such resource');
export const tooManyAttempts = (seconds: number) =>
  new ProblemError(429, 'too-many-attempts', 'Too many wrong passwords', { 'Retry-After': String(seconds) });
export const internalError = () => new ProblemError(500, 'internal-error', 'Internal error');
export const catalogUnavailable = () => new ProblemError(503, 'catalog-unavailable', 'The catalog is unavailable');
