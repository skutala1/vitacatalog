import { vi } from 'vitest';
import type { ProductDetail, ProductSummary } from '../src/api.ts';
import type { components } from '../src/generated/bff-api.ts';

type ProductPage = components['schemas']['ProductPage'];

export function summary(slug: string, extra: Partial<ProductSummary> = {}): ProductSummary {
  return { slug, name: `Name of ${slug}`, brand: 'Vitacat Basics', form: 'softgel', dietaryTags: ['gluten_free'], ...extra };
}

export function detail(slug: string, extra: Partial<ProductDetail> = {}): ProductDetail {
  return {
    ...summary(slug),
    description: 'Synthetic description',
    variants: [{ sku: 'VC-1', packQuantity: 1200, packUnit: 'count', servingsPerContainer: 60 }],
    ...extra,
  };
}

/** Answers in the types of the BFF's spec, so a change there that breaks the storefront fails the type check. */
export class FakeBff {
  products: ProductSummary[] = [];
  details: ProductDetail[] = [];
  /** Every answer gets this status instead, for as long as it is set. */
  failWith: number | undefined;
  offline = false;
  /** The BFF may return short or empty pages before the last one. */
  startWithEmptyPage = false;
  /** A BFF bug: every page is empty and points to the next one. */
  neverEnds = false;
  requests: URL[] = [];

  install(): void {
    vi.stubGlobal('fetch', (request: Request) => Promise.resolve().then(() => this.#answer(new URL(request.url))));
  }

  #answer(url: URL): Response {
    this.requests.push(url);
    if (this.offline) {
      throw new TypeError('Failed to fetch');
    }
    if (this.failWith !== undefined) {
      return Response.json({ type: '/problems/x', title: 'internal-cause', status: this.failWith }, { status: this.failWith });
    }
    if (url.pathname === '/api/v1/products') {
      return Response.json(this.#page(url));
    }
    const slug = url.pathname.replace('/api/v1/products/', '');
    const found = this.details.find((product) => product.slug === slug);
    return found
      ? Response.json(found)
      : Response.json({ type: '/problems/not-found', title: 'Product not found', status: 404 }, { status: 404 });
  }

  #page(url: URL): ProductPage {
    const cursor = url.searchParams.get('cursor');
    if (this.neverEnds) {
      return { items: [], nextCursor: 'again' };
    }
    if (this.startWithEmptyPage && cursor === null) {
      return { items: [], nextCursor: '0' };
    }
    const start = Number(cursor ?? 0);
    const end = start + Number(url.searchParams.get('limit') ?? 20);
    return { items: this.products.slice(start, end), nextCursor: end < this.products.length ? String(end) : null };
  }
}
