import type { Catalog, CatalogProduct, CatalogVariant } from './catalog.ts';
import type { components } from './generated/bff-api.ts';

type ProductPage = components['schemas']['ProductPage'];
type ProductSummary = components['schemas']['ProductSummary'];
type ProductDetail = components['schemas']['ProductDetail'];
type Variant = components['schemas']['Variant'];

// Shoppers see only what is named here (ADR 0012). Never spread a catalog object into a response.

export async function listProducts(catalog: Catalog, limit: number, cursor?: string): Promise<ProductPage> {
  const page = await catalog.activeProducts(limit, cursor);
  return { items: page.items.map(toSummary), nextCursor: page.nextCursor ?? null };
}

/** Undefined if there is no active product with this slug. */
export async function getProduct(catalog: Catalog, slug: string): Promise<ProductDetail | undefined> {
  const product = await catalog.activeProduct(slug);
  if (!product) {
    return undefined;
  }
  const variants = await catalog.activeVariants(product.id);
  // An active product has an active variant, so it was discontinued between the two calls.
  if (variants.length === 0) {
    return undefined;
  }
  return { ...toSummary(product), description: product.description ?? null, variants: variants.map(toVariant) };
}

function toSummary(product: CatalogProduct): ProductSummary {
  return {
    slug: product.slug,
    name: product.name,
    brand: product.brand,
    form: product.form,
    dietaryTags: product.dietaryTags ?? [],
  };
}

function toVariant(variant: CatalogVariant): Variant {
  return {
    sku: variant.sku,
    packQuantity: variant.packQuantity,
    packUnit: variant.packUnit,
    servingsPerContainer: variant.servingsPerContainer ?? null,
  };
}
