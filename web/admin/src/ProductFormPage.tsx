import { useState, type FormEvent } from 'react';
import { Link, useLoaderData, useNavigate } from 'react-router';
import {
  createProduct,
  getProduct,
  listDefinitions,
  listProductTypes,
  updateProduct,
  withLogin,
  type ProductInput,
} from './api.ts';
import { attributeFields, AttributeInputs, CheckboxGroup, Field, pointerOf, readAttributes } from './fields.tsx';
import { FORM_LABELS, keysOf, TAG_LABELS } from './labels.ts';
import { InvalidInput, pointsInto, ProblemMessage, useSaving } from './saving.tsx';

/** For a new product there is no `productId` in the address. */
export const productFormLoader = withLogin(async ({ request, params }) => {
  const id = params['productId'];
  const [product, types, definitions] = await Promise.all([
    id === undefined ? undefined : getProduct(id, request.signal),
    listProductTypes(request.signal),
    listDefinitions(request.signal),
  ]);
  return { product, types, definitions };
});

const BASIC_FIELDS = ['/slug', '/name', '/brand', '/productType', '/form', '/description', '/dietaryTags'];
const FIXED_HINT = 'Can’t change after the first activation.';

export function ProductFormPage() {
  const { product, types, definitions } = useLoaderData<typeof productFormLoader>();
  const navigate = useNavigate();
  const { busy, problem, save } = useSaving();
  const [typeCode, setTypeCode] = useState(product?.productType ?? '');

  const current = product?.attributes ?? {};
  const fields = attributeFields(types.find(({ code }) => code === typeCode), definitions, 'product', current);
  const errors = problem?.errors ?? [];
  const errorAt = (field: string) => errors.find(({ pointer }) => pointsInto(pointer, field));
  // After the first activation, other systems may know the product by its slug.
  const fixed = product !== undefined && product.lifecycleState !== 'draft';
  const selectable = types.filter(({ code, status }) => status === 'active' || code === product?.productType);
  const title = product ? `Edit ${product.name}` : 'New product';

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const text = (name: string) => ((form.get(name) as string | null) ?? '').trim();
    save(async () => {
      const { attributes, errors } = readAttributes(form, fields);
      if (errors.length > 0) {
        throw new InvalidInput(errors);
      }
      const input: ProductInput = {
        slug: fixed ? product.slug : text('slug'),
        name: text('name'),
        description: text('description') || null,
        brand: text('brand'),
        productType: typeCode,
        form: text('form') as ProductInput['form'],
        dietaryTags: form.getAll('dietaryTags') as NonNullable<ProductInput['dietaryTags']>,
        attributes,
      };
      const saved = product ? await updateProduct(product, input) : await createProduct(input);
      await navigate(`/products/${saved.id}`);
    });
  }

  return (
    <form className="edit" onSubmit={submit}>
      <title>{`${title} | VitaCatalog admin`}</title>
      <h1>{title}</h1>
      <Field label="Name" error={errorAt('/name')}>
        {(input) => <input {...input} name="name" required maxLength={200} defaultValue={product?.name} />}
      </Field>
      <Field
        label="Slug"
        hint={fixed ? FIXED_HINT : 'Used in the product’s address. Lower-case letters, digits and hyphens.'}
        error={errorAt('/slug')}
      >
        {(input) => (
          <input
            {...input}
            name="slug"
            required
            disabled={fixed}
            maxLength={120}
            pattern="[a-z0-9]+(-[a-z0-9]+)*"
            defaultValue={product?.slug}
          />
        )}
      </Field>
      <Field label="Brand" error={errorAt('/brand')}>
        {(input) => <input {...input} name="brand" required maxLength={100} defaultValue={product?.brand} />}
      </Field>
      <Field
        label="Product type"
        hint={fixed ? FIXED_HINT : 'Decides which attributes the product can have.'}
        error={errorAt('/productType')}
      >
        {(input) => (
          <select {...input} required disabled={fixed} value={typeCode} onChange={(event) => setTypeCode(event.target.value)}>
            <option value="">Choose a type</option>
            {selectable.map(({ code, name }) => (
              <option key={code} value={code}>
                {name}
              </option>
            ))}
          </select>
        )}
      </Field>
      <Field label="Form" error={errorAt('/form')}>
        {(input) => (
          <select {...input} name="form" required defaultValue={product?.form ?? ''}>
            <option value="">Choose a form</option>
            {keysOf(FORM_LABELS).map((form) => (
              <option key={form} value={form}>
                {FORM_LABELS[form]}
              </option>
            ))}
          </select>
        )}
      </Field>
      <Field label="Description" hint="What the product is. No health claims." error={errorAt('/description')}>
        {(input) => (
          <textarea {...input} name="description" rows={5} maxLength={5000} defaultValue={product?.description ?? ''} />
        )}
      </Field>
      <CheckboxGroup
        legend="Dietary"
        name="dietaryTags"
        options={keysOf(TAG_LABELS).map((tag) => ({ value: tag, label: TAG_LABELS[tag] }))}
        checked={product?.dietaryTags ?? []}
        error={errorAt('/dietaryTags')}
      />
      <AttributeInputs fields={fields} current={current} errors={errors} />
      <ProblemMessage
        problem={problem}
        fieldsShown={[...BASIC_FIELDS, ...fields.map(({ definition }) => pointerOf(definition.code))]}
      />
      <div className="actions">
        <button className="button" disabled={busy}>
          {busy ? 'Saving…' : product ? 'Save changes' : 'Create draft'}
        </button>
        <Link to={product ? `/products/${product.id}` : '/'}>Cancel</Link>
      </div>
    </form>
  );
}
