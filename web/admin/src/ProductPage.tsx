import { useState, type FormEvent } from 'react';
import { Link, useLoaderData, useNavigate, useRevalidator } from 'react-router';
import {
  activateProduct,
  activateVariant,
  deleteProduct,
  deleteVariant,
  discontinueProduct,
  discontinueVariant,
  getProduct,
  listDefinitions,
  listProductTypes,
  listVariants,
  withLogin,
  type Definition,
  type Product,
  type Variant,
} from './api.ts';
import { FORM_LABELS, formatDate, TAG_LABELS, UNIT_LABELS } from './labels.ts';
import { ProblemMessage, useSaving } from './saving.tsx';
import { StateLabel } from './StateLabel.tsx';

export const productLoader = withLogin(async ({ request, params }) => {
  const id = params['productId'] ?? '';
  const [product, variants, types, definitions] = await Promise.all([
    getProduct(id, request.signal),
    listVariants(id, request.signal),
    listProductTypes(request.signal),
    listDefinitions(request.signal),
  ]);
  return { product, variants, typeName: types.find(({ code }) => code === product.productType)?.name, definitions };
});

type Change = (action: () => Promise<unknown>, question?: string) => void;

export function ProductPage() {
  const { product, variants, typeName, definitions } = useLoaderData<typeof productLoader>();
  const navigate = useNavigate();
  const { revalidate } = useRevalidator();
  const { busy, problem, save } = useSaving();
  const [chosenIds, setChosenIds] = useState<string[]>([]);

  /** Makes a change, after a question if there is one, and shows the new state. */
  const change: Change = (action, question) => {
    if (question === undefined || window.confirm(question)) {
      save(async () => {
        await action();
        await revalidate();
      });
    }
  };

  function activate(variantIds: string[]) {
    setChosenIds(variantIds);
    change(() => activateProduct(product, variantIds));
  }

  /** The catalog names an attribute by its code, and a variant by its position in the request. */
  function nameOf(pointer: string): string | undefined {
    const [, field, key] = pointer.split('/');
    if (field === 'attributes') {
      return definitions.find(({ code }) => code === key)?.label;
    }
    if (field === 'variantIds') {
      return key === undefined ? 'Variants' : variants.find(({ id }) => id === chosenIds[Number(key)])?.sku;
    }
    return undefined;
  }

  function deleteDraft() {
    if (window.confirm(`Delete the draft ${product.name} and its variants? This can’t be undone.`)) {
      save(async () => {
        await deleteProduct(product);
        await navigate('/');
      });
    }
  }

  return (
    <>
      <title>{`${product.name} | VitaCatalog admin`}</title>
      <p className="back">
        <Link to="/">All products</Link>
      </p>
      <div className="title-row">
        <h1>{product.name}</h1>
        <StateLabel state={product.lifecycleState} />
      </div>
      <ProblemMessage problem={problem} nameOf={nameOf} />

      <section aria-labelledby="availability">
        <h2 id="availability">Availability</h2>
        {product.lifecycleState === 'active' ? (
          <>
            <p>Shoppers can see this product. Discontinuing removes it and all its variants from the storefront.</p>
            <button
              type="button"
              className="button danger"
              disabled={busy}
              onClick={() =>
                change(() => discontinueProduct(product), `Discontinue ${product.name} and all its variants?`)
              }
            >
              Discontinue product
            </button>
          </>
        ) : (
          <ActivationForm key={product.version} product={product} variants={variants} busy={busy} activate={activate} />
        )}
        {product.lifecycleState === 'draft' && (
          <button type="button" className="button danger" disabled={busy} onClick={deleteDraft}>
            Delete draft
          </button>
        )}
      </section>

      <section aria-labelledby="variants">
        <div className="title-row">
          <h2 id="variants">Variants</h2>
          {product.lifecycleState !== 'discontinued' && (
            <Link className="button secondary" to={`/products/${product.id}/variants/new`}>
              Add variant
            </Link>
          )}
        </div>
        {variants.length === 0 ? (
          <p>No variants yet. A product needs at least one before it can be activated.</p>
        ) : (
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">SKU</th>
                  <th scope="col">State</th>
                  <th scope="col">Size</th>
                  <th scope="col">Servings</th>
                  <th scope="col">Actions</th>
                </tr>
              </thead>
              <tbody>
                {variants.map((variant) => (
                  <tr key={variant.id}>
                    <th scope="row">{variant.sku}</th>
                    <td>
                      <StateLabel state={variant.lifecycleState} />
                    </td>
                    <td>{`${variant.packQuantity} ${UNIT_LABELS[variant.packUnit]}`}</td>
                    <td>{variant.servingsPerContainer ?? 'Not set'}</td>
                    <td>
                      <VariantActions product={product} variant={variant} busy={busy} change={change} />
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section aria-labelledby="details">
        <div className="title-row">
          <h2 id="details">Details</h2>
          <Link className="button secondary" to={`/products/${product.id}/edit`}>
            Edit details
          </Link>
        </div>
        <dl>
          <Fact name="Slug" value={product.slug} />
          <Fact name="Brand" value={product.brand} />
          <Fact name="Product type" value={typeName ?? product.productType} />
          <Fact name="Form" value={FORM_LABELS[product.form]} />
          <Fact name="Dietary" value={(product.dietaryTags ?? []).map((tag) => TAG_LABELS[tag]).join(', ')} />
          <Fact name="Description" value={product.description ?? ''} />
          <AttributeFacts attributes={product.attributes ?? {}} definitions={definitions} />
          <Fact name="Last changed" value={formatDate(product.updatedAt)} />
        </dl>
      </section>
    </>
  );
}

function Fact({ name, value }: { name: string; value: string }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd>{value || 'Not set'}</dd>
    </div>
  );
}

function attributeText(value: unknown): string {
  if (Array.isArray(value)) {
    return value.join(', ');
  }
  return typeof value === 'boolean' ? (value ? 'Yes' : 'No') : String(value);
}

function AttributeFacts({ attributes, definitions }: { attributes: Record<string, unknown>; definitions: Definition[] }) {
  return Object.entries(attributes).map(([code, value]) => {
    const definition = definitions.find((known) => known.code === code);
    const unit = definition?.unit ? ` ${definition.unit}` : '';
    return <Fact key={code} name={definition?.label ?? code} value={attributeText(value) + unit} />;
  });
}

interface ChangeProps {
  product: Product;
  busy: boolean;
  change: Change;
}

function VariantActions({ product, variant, busy, change }: ChangeProps & { variant: Variant }) {
  const { lifecycleState: state, sku } = variant;
  return (
    <div className="actions">
      <Link to={`/products/${product.id}/variants/${variant.id}`} aria-label={`Edit ${sku}`}>
        Edit
      </Link>
      {state !== 'active' && product.lifecycleState === 'active' && (
        <button type="button" disabled={busy} aria-label={`Activate ${sku}`} onClick={() => change(() => activateVariant(variant))}>
          Activate
        </button>
      )}
      {state === 'active' && (
        <button
          type="button"
          disabled={busy}
          aria-label={`Discontinue ${sku}`}
          onClick={() => change(() => discontinueVariant(variant), `Discontinue ${sku}?`)}
        >
          Discontinue
        </button>
      )}
      {state === 'draft' && (
        <button
          type="button"
          disabled={busy}
          aria-label={`Delete ${sku}`}
          onClick={() => change(() => deleteVariant(variant), `Delete the draft ${sku}? This can’t be undone.`)}
        >
          Delete
        </button>
      )}
    </div>
  );
}

function ActivationForm(props: {
  product: Product;
  variants: Variant[];
  busy: boolean;
  activate: (variantIds: string[]) => void;
}) {
  const { product, variants, busy, activate } = props;
  const again = product.lifecycleState === 'discontinued';

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    activate(new FormData(event.currentTarget).getAll('variant').map(String));
  }

  return (
    <form onSubmit={submit}>
      <p>Shoppers can’t see this product. Activating shows it in the storefront with the variants you choose.</p>
      {variants.length > 0 && (
        <fieldset className="field">
          <legend>Variants to activate</legend>
          <div className="checkboxes">
            {variants.map((variant) => (
              <label key={variant.id}>
                {/* Old sizes may be gone for good, so they have to be chosen on purpose. */}
                <input type="checkbox" name="variant" value={variant.id} defaultChecked={!again} /> {variant.sku}
              </label>
            ))}
          </div>
        </fieldset>
      )}
      <button className="button" disabled={busy || variants.length === 0}>
        {again ? 'Reactivate product' : 'Activate product'}
      </button>
    </form>
  );
}
