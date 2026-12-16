import { Link, useLoaderData, useNavigation, type LoaderFunctionArgs } from 'react-router';
import { fetchProducts } from './api.ts';
import { FormArt } from './FormArt.tsx';
import { FORM_LABELS, TAG_LABELS } from './labels.ts';

const STEP = 20;
const MAX_SHOWN = 1000;

/**
 * `?show=40` says how many products are on the page. It is in the URL so that going back from a product shows the same
 * list again, at the same place.
 */
function shownFrom(url: string): number {
  const value = Number(new URL(url).searchParams.get('show'));
  return Number.isInteger(value) && value >= STEP ? Math.min(value - (value % STEP), MAX_SHOWN) : STEP;
}

export async function productListLoader({ request }: LoaderFunctionArgs) {
  const shown = shownFrom(request.url);
  return { ...(await fetchProducts(shown, request.signal)), shown };
}

export function ProductListPage() {
  const { products, hasMore, shown } = useLoaderData<typeof productListLoader>();
  const loadingMore = useNavigation().location?.pathname === '/';

  return (
    <>
      <title>Vitamins and supplements | VitaCatalog</title>
      <h1>Vitamins and supplements</h1>
      {products.length === 0 && !hasMore ? (
        <p className="message">There are no products yet.</p>
      ) : (
        <p className="count" role="status">
          {hasMore ? `Showing the newest ${products.length}` : `Showing all ${products.length}`}
        </p>
      )}
      <ul className="grid">
        {products.map((product) => (
          <li key={product.slug} className="card">
            <FormArt form={product.form} />
            <h2>
              <Link to={`/products/${encodeURIComponent(product.slug)}`}>{product.name}</Link>
            </h2>
            <p className="card-brand">{product.brand}</p>
            <p className="card-facts">
              {[FORM_LABELS[product.form], ...product.dietaryTags.map((tag) => TAG_LABELS[tag])].join(', ')}
            </p>
          </li>
        ))}
      </ul>
      {hasMore && shown >= MAX_SHOWN && <p className="more">This page shows at most {MAX_SHOWN} products.</p>}
      {hasMore && shown < MAX_SHOWN && (
        <p className="more">
          <Link className="button" to={`/?show=${shown + STEP}`} replace preventScrollReset>
            {loadingMore ? 'Loading…' : 'Show more products'}
          </Link>
        </p>
      )}
    </>
  );
}
