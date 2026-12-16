import { createServer, type IncomingMessage, type ServerResponse } from 'node:http';
import type { AddressInfo } from 'node:net';

type Item = Record<string, unknown> & { id: string; lifecycleState: string };
type Handler = (request: IncomingMessage, response: ServerResponse) => void;

export const CREATED_AT = '2026-01-02T03:04:05Z';

let nextId = 0;
const newId = () => `00000000-0000-4000-8000-${String(++nextId).padStart(12, '0')}`;

export function product(slug: string, lifecycleState = 'active', extra: Record<string, unknown> = {}): Item {
  return {
    id: newId(),
    slug,
    name: `Synthetic ${slug}`,
    description: 'Synthetic description',
    brand: 'Vitacat Basics',
    productType: 'internal-type',
    form: 'softgel',
    dietaryTags: ['vegan'],
    attributes: { internal_note: 'internal-value' },
    lifecycleState,
    version: 7,
    createdAt: CREATED_AT,
    updatedAt: CREATED_AT,
    ...extra,
  };
}

export function variant(sku: string, lifecycleState = 'active', extra: Record<string, unknown> = {}): Item {
  return {
    id: newId(),
    productId: newId(),
    sku,
    packQuantity: 120,
    packUnit: 'count',
    servingsPerContainer: 60,
    attributes: { internal_note: 'internal-value' },
    lifecycleState,
    version: 7,
    createdAt: CREATED_AT,
    updatedAt: CREATED_AT,
    ...extra,
  };
}

/** Answers like catalog-service over real HTTP, and can be told to misbehave. */
export class FakeCatalog {
  products: Item[] = [];
  variants = new Map<string, Item[]>();
  nextCursor: string | null = null;
  /** Return products in every state, whatever the caller asked for. */
  ignoreStateFilter = false;
  /** Replaces the normal answers. */
  override: Handler | undefined;
  requests: { url: URL; authorization: string | undefined }[] = [];

  readonly #server = createServer((request, response) => {
    this.#handle(request, response);
  });

  async start(): Promise<string> {
    await new Promise<void>((resolve) => this.#server.listen(0, '127.0.0.1', resolve));
    return `http://127.0.0.1:${(this.#server.address() as AddressInfo).port}/api/v1`;
  }

  async stop(): Promise<void> {
    this.#server.closeAllConnections();
    await new Promise((resolve) => this.#server.close(resolve));
  }

  add(item: Item, ...variants: Item[]): void {
    this.products.push(item);
    this.variants.set(item.id, variants);
  }

  #handle(request: IncomingMessage, response: ServerResponse): void {
    const url = new URL(request.url ?? '/', 'http://catalog');
    this.requests.push({ url, authorization: request.headers.authorization });
    if (this.override) {
      this.override(request, response);
      return;
    }
    const variantsOf = /^\/api\/v1\/products\/([^/]+)\/variants$/.exec(url.pathname)?.[1];
    if (variantsOf) {
      const items = this.variants.get(variantsOf);
      json(response, items ? 200 : 404, items ? { items } : { title: 'Not found' });
    } else if (url.pathname === '/api/v1/products') {
      const state = this.ignoreStateFilter ? null : url.searchParams.get('lifecycleState');
      const slug = url.searchParams.get('slug');
      const items = this.products.filter(
        (item) => (!state || item.lifecycleState === state) && (!slug || item['slug'] === slug),
      );
      json(response, 200, { items, nextCursor: this.nextCursor });
    } else {
      json(response, 404, { title: 'Not found' });
    }
  }
}

export function json(response: ServerResponse, status: number, body: unknown): void {
  response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body));
}
