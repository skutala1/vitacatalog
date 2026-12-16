import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import type { FastifyInstance } from 'fastify';
import { afterEach, beforeEach, describe, expect, test } from 'vitest';
import { buildApp } from '../src/app.ts';
import { CREATED_AT, FakeCatalog, json, product, variant } from './fake-catalog.ts';
import { expectMatchesSpec, spec } from './spec.ts';

const TOKEN = 'synthetic.catalog.token';
const LIST = '/api/v1/products';

let catalog: FakeCatalog;
let app: FastifyInstance;
let directory: string;
let tokenFile: string;
let baseUrl: string;
let log: string;

function newApp(catalogBaseUrl: string): FastifyInstance {
  return buildApp(
    { host: '127.0.0.1', port: 8090, catalogBaseUrl, catalogTokenFile: tokenFile, catalogTimeoutMs: 300 },
    { write: (line) => void (log += line) },
  );
}

beforeEach(async () => {
  log = '';
  directory = await mkdtemp(join(tmpdir(), 'bff-'));
  tokenFile = join(directory, 'token');
  await writeFile(tokenFile, `${TOKEN}\n`);
  catalog = new FakeCatalog();
  baseUrl = await catalog.start();
  app = newApp(baseUrl);
});

afterEach(async () => {
  await app.close();
  await catalog.stop();
  await rm(directory, { recursive: true });
});

const get = (url: string) => app.inject({ method: 'GET', url });
const slugs = (answer: { json: () => unknown }) =>
  (answer.json() as { items: { slug: string }[] }).items.map((item) => item.slug);

describe('product list', () => {
  test('returns active products with exactly the fields in the spec', async () => {
    catalog.add(product('vitamin-d3'), variant('VC-1'));

    const answer = await get(LIST);

    expect(answer.statusCode).toBe(200);
    expect(answer.json()).toEqual({
      items: [
        {
          slug: 'vitamin-d3',
          name: 'Synthetic vitamin-d3',
          brand: 'Vitacat Basics',
          form: 'softgel',
          dietaryTags: ['vegan'],
        },
      ],
      nextCursor: null,
    });
    await expectMatchesSpec('/products', answer);
  });

  test('asks for active products only, with a page size of 20', async () => {
    await get(LIST);

    expect(Object.fromEntries(catalog.requests[0]!.url.searchParams)).toEqual({ lifecycleState: 'active', limit: '20' });
  });

  test('drops other states even if the catalog returns them', async () => {
    catalog.ignoreStateFilter = true;
    catalog.add(product('a-draft', 'draft'));
    catalog.add(product('an-active'));
    catalog.add(product('a-discontinued', 'discontinued'));

    expect(slugs(await get(LIST))).toEqual(['an-active']);
  });

  test('passes limit and cursor on and returns the next cursor', async () => {
    catalog.nextCursor = 'bmV4dA';

    const answer = await get(`${LIST}?limit=5&cursor=cHJldg`);

    expect(catalog.requests[0]!.url.searchParams.get('limit')).toBe('5');
    expect(catalog.requests[0]!.url.searchParams.get('cursor')).toBe('cHJldg');
    expect(answer.json()).toEqual({ items: [], nextCursor: 'bmV4dA' });
    await expectMatchesSpec('/products', answer);
  });

  test.each(['limit=1', 'limit=100'])('accepts %s', async (query) => {
    expect((await get(`${LIST}?${query}`)).statusCode).toBe(200);
  });

  test.each([
    'limit=0',
    'limit=101',
    'limit=abc-typed',
    'limit=',
    'limit=1&limit=2',
    'cursor=',
    `cursor=${'x'.repeat(201)}`,
    'cursor=a&cursor=b',
    'lifecycleState=draft',
    'brand=typed',
  ])('refuses %s without calling the catalog', async (query) => {
    const answer = await get(`${LIST}?${query}`);

    expect(answer.statusCode).toBe(400);
    expect(answer.json()).toMatchObject({ type: '/problems/validation' });
    expect(answer.body).not.toContain('typed');
    expect(catalog.requests).toEqual([]);
    await expectMatchesSpec('/products', answer);
  });

  test('answers 400 if the catalog refuses the cursor', async () => {
    catalog.override = (_request, response) => json(response, 400, { title: 'catalog-detail' });

    const answer = await get(`${LIST}?cursor=wrong`);

    expect(answer.statusCode).toBe(400);
    expect(answer.body).not.toContain('catalog-detail');
    await expectMatchesSpec('/products', answer);
  });
});

describe('product page', () => {
  test('returns an active product and its active variants with exactly the fields in the spec', async () => {
    catalog.add(
      product('vitamin-d3'),
      variant('VC-DRAFT', 'draft'),
      variant('VC-120'),
      variant('VC-OLD', 'discontinued'),
      variant('VC-POWDER', 'active', { packQuantity: 0.5, packUnit: 'g', servingsPerContainer: null }),
    );

    const answer = await get(`${LIST}/vitamin-d3`);

    expect(answer.statusCode).toBe(200);
    expect(answer.json()).toEqual({
      slug: 'vitamin-d3',
      name: 'Synthetic vitamin-d3',
      description: 'Synthetic description',
      brand: 'Vitacat Basics',
      form: 'softgel',
      dietaryTags: ['vegan'],
      variants: [
        { sku: 'VC-120', packQuantity: 120, packUnit: 'count', servingsPerContainer: 60 },
        { sku: 'VC-POWDER', packQuantity: 0.5, packUnit: 'g', servingsPerContainer: null },
      ],
    });
    await expectMatchesSpec('/products/{slug}', answer);
  });

  test('asks for an active product only', async () => {
    await get(`${LIST}/vitamin-d3`);

    expect(Object.fromEntries(catalog.requests[0]!.url.searchParams)).toEqual({
      slug: 'vitamin-d3',
      lifecycleState: 'active',
      limit: '1',
    });
  });

  test('fills in optional fields that the catalog leaves out', async () => {
    catalog.add(
      product('plain', 'active', { description: undefined, dietaryTags: undefined }),
      variant('VC-1', 'active', { servingsPerContainer: undefined }),
    );

    const answer = await get(`${LIST}/plain`);

    expect(answer.json()).toMatchObject({ description: null, dietaryTags: [] });
    await expectMatchesSpec('/products/{slug}', answer);
  });

  test.each([false, true])('gives every hidden product the same 404 (catalog ignores the filter: %s)', async (ignore) => {
    catalog.ignoreStateFilter = ignore;
    catalog.add(product('a-draft', 'draft'), variant('VC-1', 'draft'));
    catalog.add(product('a-discontinued', 'discontinued'), variant('VC-2', 'discontinued'));
    catalog.add(product('just-discontinued'), variant('VC-3', 'discontinued'));

    const unknown = await get(`${LIST}/unknown`);
    expect(unknown.statusCode).toBe(404);
    await expectMatchesSpec('/products/{slug}', unknown);
    for (const slug of ['a-draft', 'a-discontinued', 'just-discontinued', 'Not_A_Slug', 'a%00b', 'a%2Fb', 'x'.repeat(121)]) {
      const answer = await get(`${LIST}/${slug}`);
      expect(answer.statusCode, slug).toBe(404);
      expect(answer.json(), slug).toMatchObject({ type: '/problems/not-found', status: 404 });
    }
    for (const slug of ['a-draft', 'a-discontinued', 'just-discontinued']) {
      expect((await get(`${LIST}/${slug}`)).body).toBe(unknown.body);
    }
  });

  test('answers 404 if the product is gone before its variants are read', async () => {
    catalog.products.push(product('vanished'));

    expect((await get(`${LIST}/vanished`)).statusCode).toBe(404);
  });

  test('finds a slug of the maximum length', async () => {
    const slug = 'x'.repeat(120);
    catalog.add(product(slug), variant('VC-1'));

    expect((await get(`${LIST}/${slug}`)).statusCode).toBe(200);
  });

  test('never calls the catalog with something that is not a slug', async () => {
    await get(`${LIST}/..%2Fattribute-definitions`);

    expect(catalog.requests).toEqual([]);
  });
});

describe('when the catalog cannot be read', () => {
  const failures: Record<string, () => void | Promise<void>> = {
    'refuses the token': () => void (catalog.override = (_, response) => json(response, 401, { title: 'catalog-detail' })),
    'refuses the scope': () => void (catalog.override = (_, response) => json(response, 403, { title: 'catalog-detail' })),
    fails: () => void (catalog.override = (_, response) => json(response, 500, { title: 'catalog-detail' })),
    'refuses a request we made': () => void (catalog.override = (_, response) => json(response, 400, {})),
    'never answers': () => void (catalog.override = () => undefined),
    'stops halfway': () =>
      void (catalog.override = (_, response) => {
        response.writeHead(200, { 'Content-Type': 'application/json' }).write('{"items": [');
      }),
    'sends something else than JSON': () => void (catalog.override = (_, response) => response.end('<html>catalog-detail')),
    'sends JSON without items': () => void (catalog.override = (_, response) => json(response, 200, {})),
    'redirects elsewhere': () =>
      void (catalog.override = (_, response) => response.writeHead(302, { Location: `${baseUrl}/elsewhere` }).end()),
    'is down': () => catalog.stop(),
    'gets no token file': () => rm(tokenFile),
    'gets an empty token file': () => writeFile(tokenFile, '\n'),
    'gets a broken token file': () => writeFile(tokenFile, `${TOKEN}\n${TOKEN}`),
  };

  test.each(Object.entries(failures))('answers 503 without the cause: catalog %s', async (_name, breakIt) => {
    catalog.add(product('vitamin-d3'), variant('VC-1'));
    await breakIt();

    for (const [path, url] of [
      ['/products', LIST],
      ['/products/{slug}', `${LIST}/vitamin-d3`],
    ] as const) {
      const answer = await get(url);
      expect(answer.statusCode).toBe(503);
      expect(answer.json()).toEqual({
        type: '/problems/catalog-unavailable',
        title: 'The catalog is unavailable',
        status: 503,
        detail: 'Try again later',
      });
      await expectMatchesSpec(path, answer);
    }
    expect(catalog.requests.some(({ url }) => url.pathname.endsWith('elsewhere'))).toBe(false);
    expect(log).toContain('catalog-service unavailable');
    expect(log).not.toContain(TOKEN);
    expect(log).not.toContain('catalog-detail');
  });
});

describe('token and logs', () => {
  test('reads the token again for every call', async () => {
    await get(LIST);
    await writeFile(tokenFile, 'replaced.token');
    await get(LIST);

    expect(catalog.requests.map((request) => request.authorization)).toEqual([`Bearer ${TOKEN}`, 'Bearer replaced.token']);
  });

  test("ignores the caller's own credentials", async () => {
    await app.inject({ method: 'GET', url: LIST, headers: { authorization: 'Bearer from-the-caller' } });

    expect(catalog.requests[0]!.authorization).toBe(`Bearer ${TOKEN}`);
  });

  test('never returns the token or internal fields', async () => {
    catalog.add(product('vitamin-d3'), variant('VC-1'));

    for (const url of [LIST, `${LIST}/vitamin-d3`]) {
      const answer = await get(url);
      const everything = JSON.stringify(answer.headers) + answer.body;
      for (const secret of [TOKEN, 'internal', CREATED_AT, 'version', 'lifecycleState', '00000000-']) {
        expect(everything).not.toContain(secret);
      }
    }
  });

  test('logs the route, not what the caller typed or where they are', async () => {
    await get(`${LIST}/typed-by-caller`);
    await get(`${LIST}?cursor=typed-by-caller`);
    await get('/typed-by-caller');
    await get(`${LIST}/typed-by-caller%ZZ`);

    expect(log).toContain('"route":"/api/v1/products/:slug"');
    expect(log).not.toContain('typed-by-caller');
    expect(log).not.toContain('127.0.0.1');
  });
});

test('an unexpected error shows its message to nobody', async () => {
  app.get('/broken', () => {
    throw new TypeError('quoted-value');
  });

  const answer = await get('/broken');

  expect(answer.statusCode).toBe(500);
  expect(answer.json()).toEqual({ type: '/problems/internal-error', title: 'Internal error', status: 500 });
  await expectMatchesSpec('/products', answer);
  await expectMatchesSpec('/products/{slug}', answer);
  expect(log).toContain('"error":"TypeError"');
  expect(log).not.toContain('quoted-value');
});

describe('every answer', () => {
  test('serves exactly the operations in the spec', async () => {
    const routes: string[] = [];
    for (const path of Object.keys(spec.paths)) {
      expect(Object.keys(spec.paths[path]!)).toEqual(['get']);
      const url = `/api/v1${path.replace(/\{(\w+)\}/g, ':$1')}`;
      expect(app.hasRoute({ method: 'GET', url }), url).toBe(true);
      routes.push(url);
    }
    expect(routes).toHaveLength(2);
    for (const method of ['POST', 'PUT', 'PATCH', 'DELETE'] as const) {
      expect((await app.inject({ method, url: LIST })).statusCode).toBe(404);
    }
  });

  test.each([LIST, `${LIST}?limit=0`, `${LIST}/unknown`, `${LIST}/%ZZ`, '/nowhere'])(
    'is not cached, and errors are problem details: %s',
    async (url) => {
      const answer = await get(url);

      expect(answer.headers['cache-control']).toBe('no-store');
      expect(answer.headers['x-content-type-options']).toBe('nosniff');
      if (answer.statusCode !== 200) {
        expect(answer.headers['content-type']).toMatch(/^application\/problem\+json/);
      }
    },
  );
});
