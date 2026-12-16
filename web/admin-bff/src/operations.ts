/** An operation of catalog-service that the admin site may use. Must match openapi/admin-api.yaml: a test compares them. */
export interface Operation {
  method: 'GET' | 'POST' | 'PUT' | 'DELETE';
  /** Fastify route below `/api/v1`. All parameters are UUIDs. */
  route: string;
  /** Query parameters that are passed on. Others are refused. */
  query?: string[];
  /** Whether a JSON body is passed on. */
  body?: true;
}

const PRODUCT = '/products/:productId';
const VARIANT = `${PRODUCT}/variants/:variantId`;

export const OPERATIONS: Operation[] = [
  { method: 'GET', route: '/products', query: ['slug', 'productType', 'brand', 'lifecycleState', 'limit', 'cursor'] },
  { method: 'POST', route: '/products', body: true },
  { method: 'GET', route: PRODUCT },
  { method: 'PUT', route: PRODUCT, body: true },
  { method: 'DELETE', route: PRODUCT },
  { method: 'POST', route: `${PRODUCT}/activate`, body: true },
  { method: 'POST', route: `${PRODUCT}/discontinue` },
  { method: 'POST', route: `${PRODUCT}/reactivate`, body: true },
  { method: 'GET', route: `${PRODUCT}/variants` },
  { method: 'POST', route: `${PRODUCT}/variants`, body: true },
  { method: 'PUT', route: VARIANT, body: true },
  { method: 'DELETE', route: VARIANT },
  { method: 'POST', route: `${VARIANT}/activate` },
  { method: 'POST', route: `${VARIANT}/discontinue` },
  { method: 'GET', route: '/product-types' },
  { method: 'GET', route: '/attribute-definitions', query: ['limit', 'cursor'] },
];
