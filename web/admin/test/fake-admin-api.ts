import { vi } from 'vitest';
import type { Definition, Product, ProductType, Variant } from '../src/api.ts';

const TIME = '2026-01-02T03:04:05Z';
const REGISTRY = { status: 'active', version: 0, createdAt: TIME, updatedAt: TIME } as const;

export function product(id: string, extra: Partial<Product> = {}): Product {
  return {
    id,
    slug: `slug-${id}`,
    name: `Name of ${id}`,
    description: null,
    brand: 'Vitacat Basics',
    productType: 'vitamin',
    form: 'softgel',
    dietaryTags: ['vegan'],
    attributes: {},
    lifecycleState: 'draft',
    version: 3,
    createdAt: TIME,
    updatedAt: TIME,
    ...extra,
  };
}

export function variant(id: string, extra: Partial<Variant> = {}): Variant {
  return {
    id,
    productId: 'p1',
    sku: `VC-${id.toUpperCase()}`,
    packQuantity: 120,
    packUnit: 'count',
    servingsPerContainer: 60,
    attributes: {},
    lifecycleState: 'draft',
    version: 5,
    createdAt: TIME,
    updatedAt: TIME,
    ...extra,
  };
}

export function definition(code: string, extra: Partial<Definition> = {}): Definition {
  return {
    code,
    label: `Label of ${code}`,
    dataType: 'string',
    level: 'product',
    filterable: false,
    searchable: false,
    ...REGISTRY,
    ...extra,
  };
}

export function productType(
  code: string,
  attributes: [code: string, required: boolean][] = [],
  extra: Partial<ProductType> = {},
): ProductType {
  return {
    code,
    name: `Type ${code}`,
    attributes: attributes.map(([attributeCode, required]) => ({ attributeCode, required })),
    ...REGISTRY,
    ...extra,
  };
}

interface Change {
  /** Such as `PUT /products/p1`. */
  operation: string;
  ifMatch: string | null;
  body: unknown;
}

/** Answers in the types of the admin API's spec. Changes are recorded, and answered by `onChange`. */
export class FakeAdminApi {
  loggedIn = true;
  password = 'synthetic-password';
  products: Product[] = [];
  variants: Variant[] = [];
  types: ProductType[] = [productType('vitamin')];
  definitions: Definition[] = [];
  queries: URLSearchParams[] = [];
  changes: Change[] = [];
  /** Replaces the answer to a change. Without it, the change succeeds. */
  onChange: ((change: Change) => Response | undefined) | undefined;

  install(): void {
    vi.stubGlobal('fetch', (request: Request) => this.#answer(request));
  }

  async #answer(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const path = url.pathname.replace('/api/v1', '');
    if (path === '/session') {
      return this.#session(request);
    }
    if (!this.loggedIn) {
      return problem(401, 'login-required');
    }
    if (request.method === 'GET') {
      return this.#read(path, url.searchParams);
    }
    const text = await request.text();
    const change = {
      operation: `${request.method} ${path}`,
      ifMatch: request.headers.get('If-Match'),
      body: text === '' ? undefined : (JSON.parse(text) as unknown),
    };
    this.changes.push(change);
    const answer = this.onChange?.(change);
    if (answer) {
      return answer;
    }
    return request.method === 'DELETE' ? new Response(null, { status: 204 }) : Response.json(this.products[0] ?? {});
  }

  async #session(request: Request): Promise<Response> {
    if (request.method === 'POST') {
      const { password } = (await request.json()) as { password: string };
      if (password !== this.password) {
        return problem(401, 'wrong-password');
      }
      this.loggedIn = true;
    } else if (request.method === 'DELETE') {
      this.loggedIn = false;
    } else if (!this.loggedIn) {
      return problem(401, 'login-required');
    }
    return new Response(null, { status: 204 });
  }

  #read(path: string, query: URLSearchParams): Response {
    const [, collection, id, child] = path.split('/');
    if (collection === 'product-types') {
      return Response.json({ items: this.types });
    }
    if (collection === 'attribute-definitions') {
      return Response.json({ items: this.definitions, nextCursor: null });
    }
    if (id === undefined) {
      this.queries.push(query);
      const start = Number(query.get('cursor') ?? 0);
      const end = start + Number(query.get('limit'));
      return Response.json({
        items: this.products.slice(start, end),
        nextCursor: end < this.products.length ? String(end) : null,
      });
    }
    const found = this.products.find((item) => item.id === id);
    if (!found) {
      return problem(404, 'not-found');
    }
    return Response.json(child === 'variants' ? { items: this.variants } : found);
  }
}

export function problem(status: number, type: string, extra: object = {}): Response {
  return Response.json({ type: `/problems/${type}`, title: `Title of ${type}`, status, ...extra }, { status });
}
