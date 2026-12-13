// Creates synthetic products in a local catalog-service, through its API. Products that exist are skipped.
//
//   npm run seed [-- <token file>]
//
// Needs the token of catalog-service's dev-token.sh, which holds all scopes. The BFF's own token can't write.
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import createClient from 'openapi-fetch';
import type { components, paths } from '../src/generated/catalog-api.ts';

type ProductCreate = components['schemas']['ProductCreate'];
type VariantCreate = components['schemas']['VariantCreate'];
type Form = components['schemas']['ProductForm'];

const PRODUCT_TYPE = 'synthetic-supplement';
const tokenFile =
  process.argv[2] ?? fileURLToPath(new URL('../../../services/catalog-service/target/dev-auth/token', import.meta.url));

// Always the local catalog: this script must never write anywhere else.
const catalog = createClient<paths>({
  baseUrl: 'http://localhost:8080/api/v1',
  headers: { Authorization: `Bearer ${readFileSync(tokenFile, 'utf8').trim()}` },
  redirect: 'error',
});

function check<T>(what: string, result: { data?: T; response: Response }): T {
  if (!result.response.ok) {
    throw new Error(`${what}: catalog-service answered ${result.response.status}`);
  }
  return result.data as T;
}

const etag = (version: number) => ({ 'If-Match': `"${version}"` });

async function createProduct(
  body: ProductCreate,
  variants: VariantCreate[],
  state: 'draft' | 'active' | 'discontinued' = 'active',
): Promise<void> {
  const existing = check('find product', await catalog.GET('/products', { params: { query: { slug: body.slug } } }));
  if (existing.items.length > 0) {
    console.log(`exists   ${body.slug}`);
    return;
  }
  const { id: productId, version } = check('create product', await catalog.POST('/products', { body }));
  const variantIds: string[] = [];
  for (const variant of variants) {
    const created = await catalog.POST('/products/{productId}/variants', { params: { path: { productId } }, body: variant });
    variantIds.push(check('create variant', created).id);
  }
  if (state !== 'draft') {
    const active = check(
      'activate product',
      await catalog.POST('/products/{productId}/activate', {
        params: { path: { productId }, header: etag(version) },
        body: { variantIds },
      }),
    );
    if (state === 'discontinued') {
      const params = { path: { productId }, header: etag(active.version) };
      check('discontinue product', await catalog.POST('/products/{productId}/discontinue', { params }));
    }
  }
  console.log(`created  ${body.slug} (${state})`);
}

const type = await catalog.GET('/product-types/{productTypeCode}', { params: { path: { productTypeCode: PRODUCT_TYPE } } });
if (type.response.status === 404) {
  const body = { code: PRODUCT_TYPE, name: 'Synthetic supplement', attributes: [] };
  check('create product type', await catalog.POST('/product-types', { body }));
} else {
  check('find product type', type);
}

const ingredients = ['Vitamin D3', 'Vitamin C', 'Magnesium', 'Zinc', 'Omega 3', 'Vitamin B12', 'Iron', 'Calcium'];
const forms: Form[] = ['capsule', 'gummy', 'powder'];
const brands = ['Vitacat Basics', 'Vitacat Daily'];

// 24 active products: more than one page.
let number = 0;
for (const form of forms) {
  for (const ingredient of ingredients) {
    number++;
    const name = `${ingredient} ${form === 'powder' ? 'Powder' : form === 'gummy' ? 'Gummies' : 'Capsules'}`;
    const sku = `VC-${String(number).padStart(6, '0')}`;
    const powder = form === 'powder';
    const sizes = powder ? [250, 500] : [60, 120];
    await createProduct(
      {
        slug: name.toLowerCase().replaceAll(' ', '-'),
        name,
        description: number % 5 === 0 ? null : `Synthetic sample product. ${ingredient} in ${form} form, in two pack sizes.`,
        brand: brands[number % brands.length]!,
        productType: PRODUCT_TYPE,
        form,
        dietaryTags: number % 4 === 0 ? [] : number % 2 === 0 ? ['vegan', 'gluten_free'] : ['gluten_free', 'soy_free'],
      },
      sizes.map((size) => ({
        sku: `${sku}-${size}`,
        packQuantity: size,
        packUnit: powder ? 'g' : 'count',
        servingsPerContainer: powder ? size / 5 : size,
      })),
    );
  }
}

// These two must never show up in the storefront.
for (const state of ['draft', 'discontinued'] as const) {
  await createProduct(
    { slug: `hidden-${state}`, name: `Hidden ${state} product`, brand: brands[0]!, productType: PRODUCT_TYPE, form: 'tablet' },
    [{ sku: `VC-HIDDEN-${state.toUpperCase()}`, packQuantity: 30, packUnit: 'count' }],
    state,
  );
}
