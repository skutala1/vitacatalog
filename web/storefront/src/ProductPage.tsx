import { Link, useLoaderData, type LoaderFunctionArgs } from 'react-router';
import { fetchProduct } from './api.ts';
import { FormArt } from './FormArt.tsx';
import { FORM_LABELS, packSize, servings, TAG_LABELS } from './labels.ts';

export async function productLoader({ request, params }: LoaderFunctionArgs) {
  return fetchProduct(params['slug'] ?? '', request.signal);
}

export function ProductPage() {
  const product = useLoaderData<typeof productLoader>();

  return (
    <article className="product">
      <title>{`${product.name} | VitaCatalog`}</title>
      <p className="back">
        <Link to="/">All products</Link>
      </p>
      <FormArt form={product.form} />
      <div className="product-text">
        <h1>{product.name}</h1>
        <p className="product-brand">{product.brand}</p>
        {product.description && <p className="description">{product.description}</p>}
        <section className="facts" aria-labelledby="facts-title">
          <h2 id="facts-title">Product facts</h2>
          <dl>
            <div>
              <dt>Form</dt>
              <dd>{FORM_LABELS[product.form]}</dd>
            </div>
            <div>
              <dt>Dietary</dt>
              <dd>{product.dietaryTags.map((tag) => TAG_LABELS[tag]).join(', ') || 'Not stated'}</dd>
            </div>
          </dl>
          <table>
            <caption>Pack sizes</caption>
            <thead>
              <tr>
                <th scope="col">Size</th>
                <th scope="col">Servings</th>
                <th scope="col">SKU</th>
              </tr>
            </thead>
            <tbody>
              {product.variants.map((variant) => (
                <tr key={variant.sku}>
                  <th scope="row">{packSize(variant)}</th>
                  <td>{servings(variant)}</td>
                  <td>{variant.sku}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      </div>
    </article>
  );
}
