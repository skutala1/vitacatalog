import { Form, Link, useLoaderData, useNavigation } from 'react-router';
import { listProducts, listProductTypes, withLogin, type ProductFilter } from './api.ts';
import { FORM_LABELS, formatDate, keysOf, STATE_LABELS } from './labels.ts';
import { StateLabel } from './StateLabel.tsx';

const STEP = 50;
const MAX_SHOWN = 1000;

export const productListLoader = withLogin(async ({ request }) => {
  const params = new URL(request.url).searchParams;
  const state = keysOf(STATE_LABELS).find((known) => known === params.get('state'));
  const productType = params.get('type');
  const brand = params.get('brand')?.trim();
  const filter: ProductFilter = {
    ...(state ? { lifecycleState: state } : {}),
    ...(productType ? { productType } : {}),
    ...(brand ? { brand } : {}),
  };
  const asked = Number(params.get('show'));
  const shown = Number.isInteger(asked) && asked >= STEP ? Math.min(asked - (asked % STEP), MAX_SHOWN) : STEP;
  const [page, types] = await Promise.all([
    listProducts(filter, shown, request.signal),
    listProductTypes(request.signal),
  ]);
  return { ...page, types, filter, shown };
});

export function ProductListPage() {
  const { products, hasMore, types, filter, shown } = useLoaderData<typeof productListLoader>();
  const loading = useNavigation().state !== 'idle';
  const filtered = Object.keys(filter).length > 0;
  const more = new URLSearchParams({
    ...(filter.lifecycleState ? { state: filter.lifecycleState } : {}),
    ...(filter.productType ? { type: filter.productType } : {}),
    ...(filter.brand ? { brand: filter.brand } : {}),
    show: String(shown + STEP),
  });

  let count = `Showing ${hasMore ? 'the newest' : 'all'} ${products.length}`;
  if (products.length === 0 && !hasMore) {
    count = filtered ? 'No products match these filters.' : 'There are no products yet.';
  }

  return (
    <>
      <title>Products | VitaCatalog admin</title>
      <div className="title-row">
        <h1>Products</h1>
        <Link className="button" to="/products/new">
          New product
        </Link>
      </div>
      {/* A new key fills the inputs again when the address changes, for example after going back. */}
      <Form className="filters" key={JSON.stringify(filter)}>
        <label>
          State
          <select name="state" defaultValue={filter.lifecycleState ?? ''}>
            <option value="">All</option>
            {keysOf(STATE_LABELS).map((state) => (
              <option key={state} value={state}>
                {STATE_LABELS[state]}
              </option>
            ))}
          </select>
        </label>
        <label>
          Product type
          <select name="type" defaultValue={filter.productType ?? ''}>
            <option value="">All</option>
            {types.map((type) => (
              <option key={type.code} value={type.code}>
                {type.name}
              </option>
            ))}
          </select>
        </label>
        <label>
          Exact brand name
          <input name="brand" maxLength={100} defaultValue={filter.brand ?? ''} />
        </label>
        <button>Filter</button>
        {filtered && <Link to="/">Clear filters</Link>}
      </Form>
      <p className="count" role="status">
        {count}
      </p>
      {products.length > 0 && (
        <div className="table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">State</th>
                <th scope="col">Brand</th>
                <th scope="col">Form</th>
                <th scope="col">Last changed</th>
              </tr>
            </thead>
            <tbody>
              {products.map((product) => (
                <tr key={product.id}>
                  <th scope="row">
                    <Link to={`/products/${product.id}`}>{product.name}</Link>
                  </th>
                  <td>
                    <StateLabel state={product.lifecycleState} />
                  </td>
                  <td>{product.brand}</td>
                  <td>{FORM_LABELS[product.form]}</td>
                  <td>{formatDate(product.updatedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {hasMore && shown < MAX_SHOWN && (
        <p className="more">
          <Link className="button secondary" to={`/?${more.toString()}`} replace preventScrollReset>
            {loading ? 'Loading…' : 'Show more products'}
          </Link>
        </p>
      )}
      {hasMore && shown >= MAX_SHOWN && (
        <p className="more">This page shows at most {MAX_SHOWN} products. Use the filters to find others.</p>
      )}
    </>
  );
}
