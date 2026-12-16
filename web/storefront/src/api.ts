import createClient from 'openapi-fetch';
import type { components, paths } from './generated/bff-api.ts';

export type ProductSummary = components['schemas']['ProductSummary'];
export type ProductDetail = components['schemas']['ProductDetail'];
export type Variant = components['schemas']['Variant'];
export type ProductForm = components['schemas']['ProductForm'];
export type DietaryTag = components['schemas']['DietaryTag'];

/** The largest page the BFF gives. */
const MAX_PAGE = 100;
/** Enough for 1000 products in full pages, with room for short ones. */
const MAX_CALLS = 20;

const bff = createClient<paths>({
  baseUrl: `${window.location.origin}/api/v1`,
  // Looked up for every call, so that tests can replace it.
  fetch: (request) => globalThis.fetch(request),
});

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number) {
    super(`The API answered ${status}`);
    this.name = 'ApiError';
    this.status = status;
  }
}

/** The newest `count` products. `hasMore` says whether there are others after them. */
export async function fetchProducts(
  count: number,
  signal: AbortSignal,
): Promise<{ products: ProductSummary[]; hasMore: boolean }> {
  const products: ProductSummary[] = [];
  let cursor: string | null = null;
  let calls = 0;
  // A page can be short, or empty, without being the last one: only a null cursor ends the list.
  do {
    const limit = Math.min(count - products.length, MAX_PAGE);
    const query: { limit: number; cursor?: string } = cursor === null ? { limit } : { limit, cursor };
    const { data, response } = await bff.GET('/products', { params: { query }, signal });
    if (!data) {
      throw new ApiError(response.status);
    }
    products.push(...data.items);
    cursor = data.nextCursor;
    calls++;
  } while (cursor !== null && products.length < count && calls < MAX_CALLS);
  return { products, hasMore: cursor !== null };
}

export async function fetchProduct(slug: string, signal: AbortSignal): Promise<ProductDetail> {
  const { data, response } = await bff.GET('/products/{slug}', { params: { path: { slug } }, signal });
  if (!data) {
    throw new ApiError(response.status);
  }
  return data;
}
