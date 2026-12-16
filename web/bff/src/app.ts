import Fastify, { LogController, type FastifyError, type FastifyInstance, type FastifyReply } from 'fastify';
import { Catalog, CatalogError, InvalidCursorError } from './catalog.ts';
import type { Config } from './config.ts';
import {
  catalogUnavailable,
  internalError,
  noSuchResource,
  ProblemError,
  productNotFound,
  validationFailed,
} from './problems.ts';
import { getProduct, listProducts } from './products.ts';

const SLUG = /^[a-z0-9]+(-[a-z0-9]+)*$/;
const SLUG_MAX_LENGTH = 120;

// A discontinued product has to disappear at once, so nothing is cached.
const COMMON_HEADERS = { 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff' };

const listQuery = {
  type: 'object',
  additionalProperties: false,
  properties: {
    limit: { type: 'integer', minimum: 1, maximum: 100, default: 20 },
    cursor: { type: 'string', minLength: 1, maxLength: 200 },
  },
};

/** Where log lines go. Tests pass their own. */
export interface LogStream {
  write(line: string): void;
}

export function buildApp(config: Config, logStream: LogStream = process.stdout): FastifyInstance {
  const catalog = new Catalog(config);
  const app = Fastify({
    logger: { stream: logStream },
    // Fastify's own request log has the URL with its parameters and the caller's address. We write our own below.
    logController: new LogController({ disableRequestLogging: true }),
    exposeHeadRoutes: false,
    // Longer slugs can't exist. Without this, Fastify already refuses slugs above 100 characters.
    routerOptions: { maxParamLength: SLUG_MAX_LENGTH },
    // Refuse unknown parameters instead of dropping them.
    ajv: { customOptions: { removeAdditional: false, coerceTypes: true } },
    // A path that can't be decoded matches no product or route.
    frameworkErrors: (_error, _request, reply) => {
      sendProblem(reply, noSuchResource());
    },
  });

  app.addHook('onRequest', async (_request, reply) => {
    reply.headers(COMMON_HEADERS);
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

  app.setNotFoundHandler((_request, reply) => sendProblem(reply, noSuchResource()));

  app.setErrorHandler((error: FastifyError | Error, request, reply) => {
    if (error instanceof CatalogError) {
      request.log.error({ reason: error.reason }, 'catalog-service unavailable');
      return sendProblem(reply, catalogUnavailable());
    }
    if (error instanceof ProblemError) {
      return sendProblem(reply, error);
    }
    if ('validation' in error && error.validation) {
      return sendProblem(reply, validationFailed('Allowed parameters: limit (1 to 100) and cursor'));
    }
    const status = 'statusCode' in error ? error.statusCode : undefined;
    if (status !== undefined && status >= 400 && status < 500) {
      return sendProblem(reply, validationFailed('The request is malformed'));
    }
    // The stack says where it happened. The message is left out: it can quote values.
    request.log.error({ error: error.name, at: stackFrames(error) }, 'unexpected error');
    return sendProblem(reply, internalError());
  });

  app.get<{ Querystring: { limit: number; cursor?: string } }>(
    '/api/v1/products',
    { schema: { querystring: listQuery } },
    async (request) => {
      try {
        return await listProducts(catalog, request.query.limit, request.query.cursor);
      } catch (error) {
        throw error instanceof InvalidCursorError
          ? validationFailed('Use the nextCursor value from a previous page as cursor')
          : error;
      }
    },
  );

  app.get<{ Params: { slug: string } }>('/api/v1/products/:slug', async (request) => {
    const { slug } = request.params;
    const product = SLUG.test(slug) && slug.length <= SLUG_MAX_LENGTH ? await getProduct(catalog, slug) : undefined;
    if (!product) {
      throw productNotFound();
    }
    return product;
  });

  return app;
}

function sendProblem(reply: FastifyReply, { problem }: ProblemError): FastifyReply {
  // frameworkErrors run before the hook that sets these headers.
  return reply.code(problem.status).headers(COMMON_HEADERS).type('application/problem+json').send(problem);
}

function stackFrames(error: Error): string[] {
  return (error.stack ?? '')
    .split('\n')
    .filter((line) => /^\s+at /.test(line))
    .slice(0, 5)
    .map((line) => line.trim());
}
