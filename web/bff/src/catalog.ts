import { readFile } from 'node:fs/promises';
import createClient from 'openapi-fetch';
import type { Config } from './config.ts';
import type { components, paths } from './generated/catalog-api.ts';

export type CatalogProduct = components['schemas']['Product'];
export type CatalogVariant = components['schemas']['Variant'];
export type CatalogProductPage = components['schemas']['ProductPage'];

/**
 * The catalog couldn't be read. `reason` goes to the log, so it never holds the token, a URL, or a message from
 * another library, which could quote them.
 */
export class CatalogError extends Error {
  readonly reason: string;

  constructor(reason: string) {
    super(reason);
    this.name = 'CatalogError';
    this.reason = reason;
  }
}

/** catalog-service refused the cursor. */
export class InvalidCursorError extends Error {}

/** The only place that talks to catalog-service. It returns nothing but active products and variants (ADR 0012). */
export class Catalog {
  readonly #config: Config;
  readonly #client;

  constructor(config: Config) {
    this.#config = config;
    this.#client = createClient<paths>({
      baseUrl: config.catalogBaseUrl,
      // A redirect could take the token somewhere else.
      redirect: 'error',
    });
  }

  async activeProducts(limit: number, cursor?: string): Promise<CatalogProductPage> {
    const query = { lifecycleState: 'active' as const, limit, ...(cursor === undefined ? {} : { cursor }) };
    const { data, response } = await this.#call((options) =>
      this.#client.GET('/products', { ...options, params: { query } }),
    );
    // We choose the other parameters ourselves, so only the cursor can be wrong.
    if (response.status === 400 && cursor !== undefined) {
      throw new InvalidCursorError();
    }
    const page = expectItems(data, response);
    return { items: page.items.filter(isActive), nextCursor: page.nextCursor ?? null };
  }

  async activeProduct(slug: string): Promise<CatalogProduct | undefined> {
    const query = { slug, lifecycleState: 'active' as const, limit: 1 };
    const { data, response } = await this.#call((options) =>
      this.#client.GET('/products', { ...options, params: { query } }),
    );
    return expectItems(data, response).items.find((product) => isActive(product) && product.slug === slug);
  }

  async activeVariants(productId: string): Promise<CatalogVariant[]> {
    const { data, response } = await this.#call((options) =>
      this.#client.GET('/products/{productId}/variants', { ...options, params: { path: { productId } } }),
    );
    if (response.status === 404) {
      return [];
    }
    return expectItems(data, response).items.filter(isActive);
  }

  async #call<T>(send: (options: { headers: Record<string, string>; signal: AbortSignal }) => Promise<T>): Promise<T> {
    const token = await this.#readToken();
    try {
      return await send({
        headers: { Authorization: `Bearer ${token}` },
        signal: AbortSignal.timeout(this.#config.catalogTimeoutMs),
      });
    } catch (error) {
      throw new CatalogError(`call failed: ${errorCode(error)}`);
    }
  }

  /** Read for every call, so that whatever issues tokens can replace the file. */
  async #readToken(): Promise<string> {
    let token;
    try {
      token = (await readFile(this.#config.catalogTokenFile, 'utf8')).trim();
    } catch (error) {
      throw new CatalogError(`token file not readable: ${errorCode(error)}`);
    }
    if (!/^[\w.~+/-]+=*$/.test(token)) {
      throw new CatalogError('token file does not hold a token');
    }
    return token;
  }
}

function isActive(item: { lifecycleState: string }): boolean {
  return item.lifecycleState === 'active';
}

function expectItems<T extends { items: unknown[] }>(data: T | undefined, response: Response): T {
  if (!response.ok) {
    throw new CatalogError(`answered ${response.status}`);
  }
  if (!Array.isArray(data?.items)) {
    throw new CatalogError('answered without a list of items');
  }
  return data;
}

/** The kind of error, without its message. */
function errorCode(error: unknown): string {
  if (!(error instanceof Error)) {
    return 'unknown';
  }
  const source = error.cause instanceof Error ? error.cause : error;
  return 'code' in source && typeof source.code === 'string' ? source.code : source.name;
}
