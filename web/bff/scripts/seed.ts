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
const brands = ['Vitacat Basics', 'Vitacat Daily'];
const forms: { form: Form; label: string; unit: VariantCreate['packUnit']; sizes: number[]; perServing: number }[] = [
  { form: 'capsule', label: 'Capsules', unit: 'count', sizes: [60, 120], perServing: 1 },
  { form: 'softgel', label: 'Softgels', unit: 'count', sizes: [90, 180], perServing: 1 },
  { form: 'tablet', label: 'Tablets', unit: 'count', sizes: [100, 250], perServing: 1 },
  { form: 'gummy', label: 'Gummies', unit: 'count', sizes: [60, 120], perServing: 2 },
  { form: 'powder', label: 'Powder', unit: 'g', sizes: [250, 500], perServing: 5 },
  { form: 'liquid', label: 'Liquid', unit: 'ml', sizes: [100, 250], perServing: 5 },
];

// 24 active products: more than one page. Each ingredient comes in three of the six forms.
let number = 0;
for (const round of [0, 1, 2]) {
  for (const [index, ingredient] of ingredients.entries()) {
    number++;
    const { form, label, unit, sizes, perServing } = forms[(index + round * 2) % forms.length]!;
    const name = `${ingredient} ${label}`;
    await createProduct(
      {
        slug: name.toLowerCase().replaceAll(' ', '-'),
        name,
        description:
          number % 5 === 0 ? null : `Synthetic sample product. ${ingredient} in ${form} form, in two pack sizes.`,
        brand: brands[number % brands.length]!,
        productType: PRODUCT_TYPE,
        form,
        dietaryTags: number % 4 === 0 ? [] : number % 2 === 0 ? ['vegan', 'gluten_free'] : ['gluten_free', 'soy_free'],
      },
      sizes.map((size) => ({
        sku: `VC-${String(number).padStart(6, '0')}-${size}`,
        packQuantity: size,
        packUnit: unit,
        servingsPerContainer: size / perServing,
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
