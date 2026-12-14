import cookie from '@fastify/cookie';
import Fastify, {
  LogController,
  type FastifyError,
  type FastifyInstance,
  type FastifyReply,
  type FastifyRequest,
} from 'fastify';
import { Catalog, CatalogError } from './catalog.ts';
import type { Config } from './config.ts';
import { PasswordCheck, Sessions } from './login.ts';
import { OPERATIONS, type Operation } from './operations.ts';
import {
  catalogUnavailable,
  crossSite,
  internalError,
  loginRequired,
  notFound,
  ProblemError,
  tooManyAttempts,
  validationFailed,
  wrongPassword,
} from './problems.ts';

declare module 'fastify' {
  interface FastifyContextConfig {
    /** Works without a login. Every other route needs one. */
    withoutLogin?: boolean;
  }
}

const API = '/api/v1';
const COOKIE = 'admin_session';
const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i;
const MAX_PASSWORD_LENGTH = 200;
const COMMON_HEADERS = { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };

/** Where log lines go. Tests pass their own. */
export interface LogStream {
  write(line: string): void;
}

export function buildApp(config: Config, logStream: LogStream = process.stdout): FastifyInstance {
  const catalog = new Catalog(config);
  const passwordCheck = new PasswordCheck(config.password);
  const sessions = new Sessions();
  const cookieOptions = { path: '/api', httpOnly: true, sameSite: 'strict', secure: config.cookieSecure } as const;

  const app = Fastify({
    logger: { stream: logStream },
    // Fastify's own request log has the URL with its parameters and the caller's address. We write our own below.
    logController: new LogController({ disableRequestLogging: true }),
    exposeHeadRoutes: false,
    frameworkErrors: (_error, _request, reply) => {
      sendProblem(reply, notFound());
    },
  });

  app.register(cookie);

  // Bodies stay text. catalog-service checks its own, and the login reads the only one that is ours.
  app.removeAllContentTypeParsers();
  app.addContentTypeParser('application/json', { parseAs: 'string' }, (_request, body, done) => done(null, body));

  app.addHook('onRequest', async (request, reply) => {
    reply.headers(COMMON_HEADERS);
    // The cookie rules don't stop the storefront or another site on this machine: browsers ignore the port (ADR 0015).
    if (request.method !== 'GET' && request.headers['sec-fetch-site'] !== 'same-origin') {
      throw crossSite();
    }
    if (!request.routeOptions.config.withoutLogin && !sessions.use(request.cookies[COOKIE])) {
      throw loginRequired();
    }
  });

  app.addHook('onResponse', async (request, reply) => {
    // The route, never the URL: that holds what the caller typed.
    request.log.info(
      {
        method: request.method,
        route: request.routeOptions.url ?? 'none',
        status: reply.statusCode,
        ms: Math.round(reply.elapsedTime),
      },
      'request',
    );
  });

  app.setNotFoundHandler((_request, reply) => sendProblem(reply, notFound()));

  app.setErrorHandler((error: FastifyError | Error, request, reply) => {
    if (error instanceof CatalogError) {
      request.log.error({ reason: error.reason }, 'catalog-service unavailable');
      return sendProblem(reply, catalogUnavailable());
    }
    if (error instanceof ProblemError) {
      return sendProblem(reply, error);
    }
    const status = 'statusCode' in error ? error.statusCode : undefined;
    if (status !== undefined && status >= 400 && status < 500) {
      return sendProblem(reply, validationFailed());
    }
    // The stack says where it happened. The message is left out: it can quote values.
    request.log.error({ error: error.name, at: stackFrames(error) }, 'unexpected error');
    return sendProblem(reply, internalError());
  });

  app.post(`${API}/session`, { config: { withoutLogin: true } }, async (request, reply) => {
    const password = readPassword(request.body);
    const wait = passwordCheck.lockedSeconds();
    if (wait > 0) {
      throw tooManyAttempts(wait);
    }
    if (!(await passwordCheck.matches(password))) {
      request.log.warn('login failed');
      throw wrongPassword();
    }
    sessions.end(request.cookies[COOKIE]);
    reply.setCookie(COOKIE, sessions.create(), cookieOptions);
    return reply.code(204).send();
  });

  app.get(`${API}/session`, (_request, reply) => reply.code(204).send());

  app.delete(`${API}/session`, { config: { withoutLogin: true } }, (request, reply) => {
    sessions.end(request.cookies[COOKIE]);
    return reply.clearCookie(COOKIE, cookieOptions).code(204).send();
  });

  for (const operation of OPERATIONS) {
    app.route({
      method: operation.method,
      url: `${API}${operation.route}`,
      handler: async (request, reply) => {
        const answer = await catalog.send({
          method: operation.method,
          path: catalogPath(operation, request),
          query: catalogQuery(operation, request),
          ifMatch: request.headers['if-match'],
          body: operation.body && typeof request.body === 'string' && request.body !== '' ? request.body : undefined,
        });
        return reply.code(answer.status).headers(answer.headers).send(answer.status === 204 ? undefined : answer.body);
      },
    });
  }

  return app;
}

function readPassword(body: unknown): string {
  let login: unknown;
  try {
    login = JSON.parse(String(body));
  } catch {
    throw validationFailed();
  }
  if (typeof login !== 'object' || login === null || Object.keys(login).join() !== 'password') {
    throw validationFailed();
  }
  const { password } = login as { password: unknown };
  if (typeof password !== 'string' || password.length < 1 || password.length > MAX_PASSWORD_LENGTH) {
    throw validationFailed();
  }
  return password;
}

/** Only UUIDs are filled in, so the path can't lead to an operation that isn't in the list. */
function catalogPath(operation: Operation, request: FastifyRequest): string {
  const params = request.params as Record<string, string>;
  return operation.route.replace(/:(\w+)/g, (_match, name: string) => {
    const value = params[name] ?? '';
    if (!UUID.test(value)) {
      throw notFound();
    }
    return value;
  });
}

function catalogQuery(operation: Operation, request: FastifyRequest): URLSearchParams {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries(request.query as Record<string, string | string[]>)) {
    if (!operation.query?.includes(name) || typeof value !== 'string') {
      throw validationFailed();
    }
    query.set(name, value);
  }
  return query;
}

function sendProblem(reply: FastifyReply, { problem, headers }: ProblemError): FastifyReply {
  // frameworkErrors run before the hook that sets the common headers.
  return reply
    .code(problem.status)
    .headers({ ...COMMON_HEADERS, ...headers })
    .type('application/problem+json')
    .send(problem);
}

function stackFrames(error: Error): string[] {
  return (error.stack ?? '')
    .split('\n')
    .filter((line) => /^\s+at /.test(line))
    .slice(0, 5)
    .map((line) => line.trim());
}
