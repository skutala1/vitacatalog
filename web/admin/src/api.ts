import createClient from 'openapi-fetch';
import { redirect, type LoaderFunctionArgs } from 'react-router';
import type { components, operations, paths } from './generated/admin-api.ts';

type JsonOf<T> = T extends { content: { 'application/json': infer Body } } ? Body : never;

export type Product = JsonOf<operations['getProduct']['responses'][200]>;
export type ProductInput = JsonOf<NonNullable<operations['createProduct']['requestBody']>>;
export type VariantInput = JsonOf<NonNullable<operations['createVariant']['requestBody']>>;
export type Variant = JsonOf<operations['listVariants']['responses'][200]>['items'][number];
export type ProductType = JsonOf<operations['listProductTypes']['responses'][200]>['items'][number];
export type Definition = JsonOf<operations['listAttributeDefinitions']['responses'][200]>['items'][number];
export type LifecycleState = Product['lifecycleState'];
export type ProductFilter = { lifecycleState?: LifecycleState; productType?: string; brand?: string };
export type Problem = components['schemas']['Problem'];
export type FieldError = NonNullable<Problem['errors']>[number];

const MAX_PAGE = 100;
const MAX_CALLS = 20;

const client = createClient<paths>({
  baseUrl: `${window.location.origin}/api/v1`,
  // Looked up for every call, so that tests can replace it.
  fetch: (request) => globalThis.fetch(request),
});

export class ApiError extends Error {
  /** 0 if there was no answer. */
  readonly status: number;
  readonly problem: Problem | undefined;

  constructor(status: number, problem?: Problem) {
    super(`The API answered ${status}`);
    this.name = 'ApiError';
    this.status = status;
    this.problem = problem;
  }
}

async function answerOf<T>(call: Promise<{ data?: T; error?: unknown; response: Response }>): Promise<T> {
  let result;
  try {
    result = await call;
  } catch (error) {
    if (error instanceof Error && error.name === 'AbortError') {
      throw error;
    }
    throw new ApiError(0);
  }
  if (!result.response.ok) {
    const problem = result.error;
    const isProblem = typeof problem === 'object' && problem !== null && 'type' in problem;
    throw new ApiError(result.response.status, isProblem ? (problem as Problem) : undefined);
  }
  return result.data as T;
}

/** The version of the last read. The server refuses the change if someone else was faster. */
const ifMatch = ({ version }: { version: number }) => ({ 'If-Match': `"${version}"` });

export const logIn = (password: string) => answerOf<unknown>(client.POST('/session', { body: { password } }));
export const logOut = () => answerOf<unknown>(client.DELETE('/session'));
export const checkSession = (signal: AbortSignal) => answerOf<unknown>(client.GET('/session', { signal }));

export async function listProducts(filter: ProductFilter, count: number, signal: AbortSignal) {
  const products: Product[] = [];
  let cursor: string | undefined;
  let calls = 0;
  do {
    const limit = Math.min(count - products.length, MAX_PAGE);
    const query = { ...filter, limit, ...(cursor === undefined ? {} : { cursor }) };
    const page = await answerOf(client.GET('/products', { params: { query }, signal }));
    products.push(...page.items);
    cursor = page.nextCursor ?? undefined;
    calls++;
  } while (cursor !== undefined && products.length < count && calls < MAX_CALLS);
  return { products, hasMore: cursor !== undefined };
}

export const getProduct = (productId: string, signal: AbortSignal) =>
  answerOf(client.GET('/products/{productId}', { params: { path: { productId } }, signal }));

export const createProduct = (body: ProductInput) => answerOf(client.POST('/products', { body }));

const productParams = (product: Product) => ({ path: { productId: product.id }, header: ifMatch(product) });

export const updateProduct = (product: Product, body: ProductInput) =>
  answerOf(client.PUT('/products/{productId}', { params: productParams(product), body }));

export const deleteProduct = (product: Product) =>
  answerOf<unknown>(client.DELETE('/products/{productId}', { params: productParams(product) }));

/** Activates a draft, or reactivates a discontinued product, together with these variants. */
export function activateProduct(product: Product, variantIds: string[]) {
  const options = { params: productParams(product), body: { variantIds } };
  return product.lifecycleState === 'draft'
    ? answerOf(client.POST('/products/{productId}/activate', options))
    : answerOf(client.POST('/products/{productId}/reactivate', options));
}

export const discontinueProduct = (product: Product) =>
  answerOf(client.POST('/products/{productId}/discontinue', { params: productParams(product) }));

export const listVariants = async (productId: string, signal: AbortSignal) =>
  (await answerOf(client.GET('/products/{productId}/variants', { params: { path: { productId } }, signal }))).items ?? [];

export const createVariant = (productId: string, body: VariantInput) =>
  answerOf(client.POST('/products/{productId}/variants', { params: { path: { productId } }, body }));

const variantParams = (variant: Variant) => ({
  path: { productId: variant.productId, variantId: variant.id },
  header: ifMatch(variant),
});

export const updateVariant = (variant: Variant, body: VariantInput) =>
  answerOf(client.PUT('/products/{productId}/variants/{variantId}', { params: variantParams(variant), body }));

export const deleteVariant = (variant: Variant) =>
  answerOf<unknown>(client.DELETE('/products/{productId}/variants/{variantId}', { params: variantParams(variant) }));

export const activateVariant = (variant: Variant) =>
  answerOf(client.POST('/products/{productId}/variants/{variantId}/activate', { params: variantParams(variant) }));

export const discontinueVariant = (variant: Variant) =>
  answerOf(client.POST('/products/{productId}/variants/{variantId}/discontinue', { params: variantParams(variant) }));

export const listProductTypes = async (signal: AbortSignal) =>
  (await answerOf(client.GET('/product-types', { signal }))).items;

export async function listDefinitions(signal: AbortSignal): Promise<Definition[]> {
  const definitions: Definition[] = [];
  let cursor: string | undefined;
  do {
    const query = { limit: MAX_PAGE, ...(cursor === undefined ? {} : { cursor }) };
    const page = await answerOf(client.GET('/attribute-definitions', { params: { query }, signal }));
    definitions.push(...page.items);
    cursor = page.nextCursor ?? undefined;
  } while (cursor !== undefined);
  return definitions;
}

/** Wraps a loader: without a login, it leads to the login page and back. */
export function withLogin<T>(load: (args: LoaderFunctionArgs) => Promise<T>) {
  return async (args: LoaderFunctionArgs): Promise<T> => {
    try {
      return await load(args);
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        const { pathname, search } = new URL(args.request.url);
        // React Router takes a thrown Response as its answer.
        // eslint-disable-next-line @typescript-eslint/only-throw-error
        throw redirect(`/login?from=${encodeURIComponent(pathname + search)}`);
      }
      throw error;
    }
  };
}
