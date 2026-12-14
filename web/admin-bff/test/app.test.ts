import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import type { FastifyInstance, InjectOptions } from 'fastify';
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { buildApp } from '../src/app.ts';
import { OPERATIONS } from '../src/operations.ts';
import { FakeCatalog, json } from './fake-catalog.ts';
import { expectMatchesSpec, spec } from './spec.ts';

const TOKEN = 'synthetic.catalog.token';
const PASSWORD = 'synthetic-password';
const API = '/api/v1';
const PRODUCT_ID = '00000000-0000-4000-8000-000000000001';
const VARIANT_ID = '00000000-0000-4000-8000-000000000002';
const SAME_ORIGIN = { 'sec-fetch-site': 'same-origin' };
const JSON_TYPE = { 'content-type': 'application/json' };

const PRODUCT = {
  id: PRODUCT_ID,
  slug: 'vitamin-d3',
  name: 'Vitamin D3',
  brand: 'Vitacat Basics',
  productType: 'vitamin',
  form: 'softgel',
  dietaryTags: [],
  attributes: { potency: 0.05 },
  lifecycleState: 'draft',
  version: 3,
  createdAt: '2026-01-02T03:04:05Z',
  updatedAt: '2026-01-02T03:04:05Z',
};

let catalog: FakeCatalog;
let app: FastifyInstance;
let directory: string;
let tokenFile: string;
let baseUrl: string;
let log: string;

function newApp(cookieSecure: boolean): FastifyInstance {
  return buildApp(
    {
      host: '127.0.0.1',
      port: 8091,
      catalogBaseUrl: baseUrl,
      catalogTokenFile: tokenFile,
      catalogTimeoutMs: 300,
      password: PASSWORD,
      cookieSecure,
    },
    { write: (line) => void (log += line) },
  );
}

beforeEach(async () => {
  log = '';
  directory = await mkdtemp(join(tmpdir(), 'admin-bff-'));
  tokenFile = join(directory, 'token');
  await writeFile(tokenFile, `${TOKEN}\n`);
  catalog = new FakeCatalog();
  baseUrl = await catalog.start();
  app = newApp(true);
});

afterEach(async () => {
  vi.useRealTimers();
  await app.close();
  await catalog.stop();
  await rm(directory, { recursive: true });
});

const logIn = (password: unknown = PASSWORD, headers: Record<string, string> = SAME_ORIGIN) =>
  app.inject({
    method: 'POST',
    url: `${API}/session`,
    headers: { ...JSON_TYPE, ...headers },
    payload: JSON.stringify({ password }),
  });

async function sessionCookie(): Promise<string> {
  const answer = await logIn();
  expect(answer.statusCode).toBe(204);
  return `admin_session=${answer.cookies[0]!.value}`;
}

const send = (cookie: string, options: InjectOptions) =>
  app.inject({ ...options, headers: { ...SAME_ORIGIN, cookie, ...options.headers } });

const check = (cookie: string) => app.inject({ method: 'GET', url: `${API}/session`, headers: { cookie } });

const urlOf = (route: string) => `${API}${route.replace(':productId', PRODUCT_ID).replace(':variantId', VARIANT_ID)}`;
const specPath = (route: string) => route.replace(/:(\w+)/g, '{$1}');
const type = (answer: { json: () => unknown }) => (answer.json() as { type: string }).type;

describe('login', () => {
  test('gives a cookie that scripts and other sites cannot use', async () => {
    const answer = await logIn();

    expect(answer.statusCode).toBe(204);
    expect(answer.cookies).toEqual([
      { name: 'admin_session', value: expect.stringMatching(/^[\w-]{43}$/) as string, path: '/api', httpOnly: true, sameSite: 'Strict', secure: true },
    ]);
    await expectMatchesSpec('POST', '/session', answer);
    expect((await check(`admin_session=${answer.cookies[0]!.value}`)).statusCode).toBe(204);
  });

  test('can leave out Secure for local use', async () => {
    await app.close();
    app = newApp(false);

    expect((await logIn()).cookies[0]).not.toHaveProperty('secure');
  });

  test.each(['wrong-password-1', `${PASSWORD} `, PASSWORD.toUpperCase()])('refuses "%s"', async (password) => {
    const answer = await logIn(password);

    expect(answer.statusCode).toBe(401);
    expect(type(answer)).toBe('/problems/wrong-password');
    expect(answer.cookies).toEqual([]);
    await expectMatchesSpec('POST', '/session', answer);
  });

  test.each(['', '{', 'null', '[]', '{}', '{"password":1}', '{"password":""}', '{"password":"a","b":1}', `{"password":"${'x'.repeat(201)}"}`])(
    'refuses a malformed login: %s',
    async (payload) => {
      const answer = await app.inject({
        method: 'POST',
        url: `${API}/session`,
        headers: { ...SAME_ORIGIN, ...JSON_TYPE },
        payload,
      });

      expect(answer.statusCode).toBe(400);
      await expectMatchesSpec('POST', '/session', answer);
    },
  );

  test('refuses even the right password for 30 seconds after 5 wrong ones', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    for (let attempt = 0; attempt < 5; attempt++) {
      expect((await logIn('wrong')).statusCode).toBe(401);
    }

    const locked = await logIn();
    expect(locked.statusCode).toBe(429);
    expect(locked.headers['retry-after']).toBe('30');
    await expectMatchesSpec('POST', '/session', locked);

    vi.advanceTimersByTime(29_000);
    expect((await logIn()).statusCode).toBe(429);
    vi.advanceTimersByTime(1_000);
    expect((await logIn()).statusCode).toBe(204);
  });

  test('checks at most 5 passwords that are sent at once', async () => {
    const answers = await Promise.all(Array.from({ length: 20 }, () => logIn('wrong')));

    expect(answers.filter((answer) => answer.statusCode === 401)).toHaveLength(5);
    expect(answers.filter((answer) => answer.statusCode === 429)).toHaveLength(15);
  });

  test('counts wrong passwords in a row only', async () => {
    for (let round = 0; round < 3; round++) {
      for (let attempt = 0; attempt < 4; attempt++) {
        expect((await logIn('wrong')).statusCode).toBe(401);
      }
      expect((await logIn()).statusCode).toBe(204);
    }
  });

  test('ends after 30 minutes without use', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const cookie = await sessionCookie();

    vi.advanceTimersByTime(29 * 60_000);
    expect((await check(cookie)).statusCode).toBe(204);
    vi.advanceTimersByTime(29 * 60_000);
    expect((await check(cookie)).statusCode).toBe(204);
    vi.advanceTimersByTime(30 * 60_000);
    expect((await check(cookie)).statusCode).toBe(401);
  });

  test('ends after 8 hours, however much it is used', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const cookie = await sessionCookie();

    for (let quarters = 1; quarters < 32; quarters++) {
      vi.advanceTimersByTime(15 * 60_000);
      expect((await check(cookie)).statusCode).toBe(204);
    }
    vi.advanceTimersByTime(15 * 60_000);
    expect((await check(cookie)).statusCode).toBe(401);
  });

  test('ends on the server at logout', async () => {
    const cookie = await sessionCookie();
    const other = await sessionCookie();

    const answer = await send(cookie, { method: 'DELETE', url: `${API}/session` });

    expect(answer.statusCode).toBe(204);
    expect(answer.cookies[0]).toMatchObject({ name: 'admin_session', value: '', path: '/api' });
    await expectMatchesSpec('DELETE', '/session', answer);
    expect((await check(cookie)).statusCode).toBe(401);
    expect((await check(other)).statusCode).toBe(204);
  });

  test('replaces the old login of the same browser', async () => {
    const cookie = await sessionCookie();
    await logIn(PASSWORD, { ...SAME_ORIGIN, cookie });

    expect((await check(cookie)).statusCode).toBe(401);
  });
});

describe('access', () => {
  const everything = [...OPERATIONS.map(({ method, route }) => ({ method, route })), { method: 'GET' as const, route: '/session' }];

  test.each(everything)('needs a login: $method $route', async ({ method, route }) => {
    for (const cookie of ['', 'admin_session=', 'admin_session=invented']) {
      const answer = await app.inject({ method, url: urlOf(route), headers: { ...SAME_ORIGIN, cookie } });

      expect(answer.statusCode).toBe(401);
      expect(type(answer)).toBe('/problems/login-required');
      await expectMatchesSpec(method, specPath(route), answer);
    }
    expect(catalog.received).toEqual([]);
  });

  const writes = [
    ...everything.filter(({ method }) => method !== 'GET'),
    { method: 'POST' as const, route: '/session' },
    { method: 'DELETE' as const, route: '/session' },
  ];

  test.each(writes)('takes changes from the admin site only: $method $route', async ({ method, route }) => {
    const cookie = await sessionCookie();
    for (const site of ['same-site', 'cross-site', 'none', undefined]) {
      const headers = { cookie, ...(site === undefined ? {} : { 'sec-fetch-site': site }) };
      const answer = await app.inject({ method, url: urlOf(route), headers });

      expect(answer.statusCode).toBe(403);
      expect(type(answer)).toBe('/problems/cross-site');
      await expectMatchesSpec(method, specPath(route), answer);
    }
    expect(catalog.received).toEqual([]);
    expect((await check(cookie)).statusCode).toBe(204);
  });
});

describe('catalog operations', () => {
  test('are exactly those in the spec, with its parameters and bodies', () => {
    const inSpec = Object.entries(spec.paths)
      .filter(([path]) => path !== '/session')
      .flatMap(([path, operations]) =>
        Object.entries(operations)
          .filter(([method]) => method !== 'parameters')
          .map(([method, operation]) => ({
            operation: `${method.toUpperCase()} ${path}`,
            query: (operation.parameters ?? []).filter((parameter) => parameter.in === 'query').map(({ name }) => name),
            body: operation.requestBody !== undefined,
          })),
      );
    const inCode = OPERATIONS.map(({ method, route, query, body }) => ({
      operation: `${method} ${specPath(route)}`,
      query: query ?? [],
      body: body ?? false,
    }));

    expect(inSpec).toHaveLength(16);
    expect(new Set(inCode)).toEqual(new Set(inSpec));
  });

  test.each(OPERATIONS)('$method $route is passed on with our token', async ({ method, route, body }) => {
    const cookie = await sessionCookie();
    const payload = '{"precise": 0.10, "large": 12345678901234567890}';

    const answer = await send(cookie, {
      method,
      url: urlOf(route),
      headers: { 'if-match': '"3"', authorization: 'Bearer from-the-caller', ...(body ? JSON_TYPE : {}) },
      ...(body ? { payload } : {}),
    });

    expect(answer.statusCode).toBe(200);
    const [received] = catalog.received;
    expect(received!.method).toBe(method);
    expect(received!.url.pathname).toBe(urlOf(route));
    expect(received!.headers['if-match']).toBe('"3"');
    expect(received!.headers.authorization).toBe(`Bearer ${TOKEN}`);
    expect(received!.headers.cookie).toBeUndefined();
    expect(received!.body).toBe(body ? payload : '');
  });

  test('returns the product with its version', async () => {
    const cookie = await sessionCookie();
    catalog.answer = (response) => json(response, 200, PRODUCT, { ETag: '"3"' });

    const answer = await send(cookie, { method: 'GET', url: urlOf('/products/:productId') });

    expect(answer.json()).toEqual(PRODUCT);
    expect(answer.headers['etag']).toBe('"3"');
    await expectMatchesSpec('GET', '/products/{productId}', answer);
  });

  test('gives the address of a new product on this server', async () => {
    const cookie = await sessionCookie();
    catalog.answer = (response) =>
      json(response, 201, PRODUCT, { ETag: '"0"', Location: `${baseUrl}/products/${PRODUCT_ID}` });

    const answer = await send(cookie, { method: 'POST', url: `${API}/products`, headers: JSON_TYPE, payload: '{}' });

    expect(answer.statusCode).toBe(201);
    expect(answer.headers['location']).toBe(`/api/v1/products/${PRODUCT_ID}`);
    await expectMatchesSpec('POST', '/products', answer);
  });

  test('can delete a draft', async () => {
    const cookie = await sessionCookie();
    catalog.answer = (response) => response.writeHead(204).end();

    const answer = await send(cookie, { method: 'DELETE', url: urlOf('/products/:productId') });

    expect(answer.statusCode).toBe(204);
    await expectMatchesSpec('DELETE', '/products/{productId}', answer);
  });

  test('activates without a body', async () => {
    const cookie = await sessionCookie();
    await send(cookie, { method: 'POST', url: urlOf('/products/:productId/activate') });

    expect(catalog.received[0]!.body).toBe('');
    expect(catalog.received[0]!.headers['content-type']).toBeUndefined();
  });

  test('passes filters on', async () => {
    const cookie = await sessionCookie();
    await send(cookie, { method: 'GET', url: `${API}/products?lifecycleState=draft&brand=A%26b%3D1&limit=5` });

    expect(Object.fromEntries(catalog.received[0]!.url.searchParams)).toEqual({ lifecycleState: 'draft', brand: 'A&b=1', limit: '5' });
  });

  test.each(['unknown=typed', 'limit=1&limit=2'])('refuses the query %s', async (query) => {
    const cookie = await sessionCookie();
    const answer = await send(cookie, { method: 'GET', url: `${API}/products?${query}` });

    expect(answer.statusCode).toBe(400);
    expect(answer.body).not.toContain('typed');
    expect(catalog.received).toEqual([]);
    await expectMatchesSpec('GET', '/products', answer);
  });

  test.each(OPERATIONS)('$method $route refuses an unknown query as its spec says', async ({ method, route }) => {
    const cookie = await sessionCookie();
    const answer = await send(cookie, { method, url: `${urlOf(route)}?unknown=typed` });

    expect(answer.statusCode).toBe(400);
    expect(catalog.received).toEqual([]);
    await expectMatchesSpec(method, specPath(route), answer);
  });

  test.each(['typed', '..%2Fproduct-types', `${PRODUCT_ID}%2Fvariants`, '%ZZ'])('never asks for product %s', async (id) => {
    const cookie = await sessionCookie();
    const answer = await send(cookie, { method: 'GET', url: `${API}/products/${id}` });

    expect(answer.statusCode).toBe(404);
    expect(catalog.received).toEqual([]);
    await expectMatchesSpec('GET', '/products/{productId}', answer);
  });

  test('refuses a body that is not JSON', async () => {
    const cookie = await sessionCookie();
    const answer = await send(cookie, {
      method: 'POST',
      url: `${API}/products`,
      headers: { 'content-type': 'text/plain' },
      payload: '{}',
    });

    expect(answer.statusCode).toBe(400);
    expect(catalog.received).toEqual([]);
  });

  test.each([400, 404, 409, 412, 428])('passes on answer %i for the staff member', async (status) => {
    const cookie = await sessionCookie();
    const problem = {
      type: '/problems/validation',
      title: 'Request validation failed',
      status,
      errors: [{ pointer: '/name', code: 'required' }],
    };
    catalog.answer = (response) => json(response, status, problem);

    const answer = await send(cookie, { method: 'PUT', url: urlOf('/products/:productId'), headers: JSON_TYPE, payload: '{}' });

    expect(answer.statusCode).toBe(status);
    expect(answer.json()).toEqual(problem);
    await expectMatchesSpec('PUT', '/products/{productId}', answer);
  });
});

describe('when catalog-service cannot be used', () => {
  const failures: Record<string, () => void | Promise<void>> = {
    'refuses the token': () => void (catalog.answer = (response) => json(response, 401, { title: 'catalog-detail' })),
    'refuses the scope': () => void (catalog.answer = (response) => json(response, 403, { title: 'catalog-detail' })),
    fails: () => void (catalog.answer = (response) => json(response, 500, { title: 'catalog-detail' })),
    'is not catalog-service': () =>
      void (catalog.answer = (response) => response.writeHead(404, { 'Content-Type': 'text/html' }).end('catalog-detail')),
    'never answers': () => void (catalog.answer = () => undefined),
    'redirects elsewhere': () =>
      void (catalog.answer = (response) => response.writeHead(302, { Location: `${baseUrl}/elsewhere` }).end()),
    'is down': () => catalog.stop(),
    'gets no token file': () => rm(tokenFile),
    'gets a broken token file': () => writeFile(tokenFile, `${TOKEN}\n${TOKEN}`),
  };

  test.each(Object.entries(failures))('answers 503 and stays logged in: catalog %s', async (_name, breakIt) => {
    const cookie = await sessionCookie();
    await breakIt();

    const answer = await send(cookie, { method: 'GET', url: `${API}/products` });

    expect(answer.statusCode).toBe(503);
    expect(type(answer)).toBe('/problems/catalog-unavailable');
    await expectMatchesSpec('GET', '/products', answer);
    expect(answer.body + log).not.toContain('catalog-detail');
    expect(answer.body + log).not.toContain(TOKEN);
    expect(log).toContain('catalog-service unavailable');
    expect(catalog.received.length).toBeLessThanOrEqual(1);
    expect((await check(cookie)).statusCode).toBe(204);
  });
});

test('the log has no password, session, token, input or address', async () => {
  app.get('/broken', () => {
    throw new TypeError('quoted-value');
  });
  const cookie = await sessionCookie();
  await logIn('typed-password');
  await send(cookie, { method: 'GET', url: `${API}/products?brand=typed-brand` });
  await send(cookie, { method: 'POST', url: `${API}/products`, headers: JSON_TYPE, payload: '{"name":"typed-name"}' });
  await send(cookie, { method: 'GET', url: '/typed-path' });
  const broken = await send(cookie, { method: 'GET', url: '/broken' });

  expect(broken.statusCode).toBe(500);
  await expectMatchesSpec('GET', '/products', broken);
  expect(log).toContain('login failed');
  expect(log).toContain('"error":"TypeError"');
  for (const secret of [PASSWORD, 'typed', 'quoted-value', TOKEN, cookie.split('=')[1]!, '127.0.0.1']) {
    expect(log + broken.body).not.toContain(secret);
  }
});

test('an unknown address needs a login like any other', async () => {
  const cookie = await sessionCookie();

  expect((await app.inject({ method: 'GET', url: '/nowhere' })).statusCode).toBe(401);
  expect((await send(cookie, { method: 'GET', url: '/nowhere' })).statusCode).toBe(404);
});

test.each(['/api/v1/products', '/nowhere', '/api/v1/products/%ZZ'])('no answer is cached: %s', async (url) => {
  const answer = await app.inject({ method: 'GET', url });

  expect(answer.headers['cache-control']).toBe('no-store');
  expect(answer.headers['x-content-type-options']).toBe('nosniff');
  expect(answer.headers['content-type']).toMatch(/^application\/problem\+json/);
});
