import type { FormEvent } from 'react';
import { Link, useLoaderData, useNavigate } from 'react-router';
import {
  ApiError,
  createVariant,
  getProduct,
  listDefinitions,
  listProductTypes,
  listVariants,
  updateVariant,
  withLogin,
  type VariantInput,
} from './api.ts';
import { attributeFields, AttributeInputs, Field, pointerOf, readAttributes, readNumber } from './fields.tsx';
import { keysOf, UNIT_LABELS } from './labels.ts';
import { InvalidInput, pointsInto, ProblemMessage, useSaving } from './saving.tsx';

/** For a new variant there is no `variantId` in the address. */
export const variantFormLoader = withLogin(async ({ request, params }) => {
  const productId = params['productId'] ?? '';
  const variantId = params['variantId'];
  const [product, variants, types, definitions] = await Promise.all([
    getProduct(productId, request.signal),
    listVariants(productId, request.signal),
    listProductTypes(request.signal),
    listDefinitions(request.signal),
  ]);
  const variant = variants.find(({ id }) => id === variantId);
  if (variantId !== undefined && !variant) {
    throw new ApiError(404);
  }
  return { product, variant, type: types.find(({ code }) => code === product.productType), definitions };
});

const BASIC_FIELDS = ['/sku', '/packQuantity', '/packUnit', '/servingsPerContainer'];

export function VariantFormPage() {
  const { product, variant, type, definitions } = useLoaderData<typeof variantFormLoader>();
  const navigate = useNavigate();
  const { busy, problem, save } = useSaving();

  const current = variant?.attributes ?? {};
  const fields = attributeFields(type, definitions, 'variant', current);
  const errors = problem?.errors ?? [];
  const errorAt = (field: string) => errors.find(({ pointer }) => pointsInto(pointer, field));
  const fixed = variant !== undefined && variant.lifecycleState !== 'draft';
  const title = variant ? `Edit ${variant.sku}` : 'New variant';

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const text = (name: string) => ((form.get(name) as string | null) ?? '').trim();
    save(async () => {
      const { attributes, errors } = readAttributes(form, fields);
      const number = (name: string) => {
        const value = readNumber(text(name));
        if (value === undefined) {
          errors.push({ pointer: `/${name}`, code: 'type-mismatch', message: 'Enter a number, such as 120' });
        }
        return value ?? 0;
      };
      const input: VariantInput = {
        sku: fixed ? variant.sku : text('sku'),
        packQuantity: number('packQuantity'),
        packUnit: text('packUnit') as VariantInput['packUnit'],
        servingsPerContainer: text('servingsPerContainer') === '' ? null : number('servingsPerContainer'),
        attributes,
      };
      if (errors.length > 0) {
        throw new InvalidInput(errors);
      }
      await (variant ? updateVariant(variant, input) : createVariant(product.id, input));
      await navigate(`/products/${product.id}`);
    });
  }

  return (
    <form className="edit" onSubmit={submit}>
      <title>{`${title} | VitaCatalog admin`}</title>
      <p className="back">
        <Link to={`/products/${product.id}`}>{product.name}</Link>
      </p>
      <h1>{title}</h1>
      <Field
        label="SKU"
        hint={fixed ? 'Can’t change after the first activation.' : 'Capital letters, digits and hyphens, such as VC-000123-120.'}
        error={errorAt('/sku')}
      >
        {(input) => (
          <input
            {...input}
            name="sku"
            required
            disabled={fixed}
            minLength={3}
            maxLength={40}
            pattern="[A-Z0-9]+(-[A-Z0-9]+)*"
            defaultValue={variant?.sku}
          />
        )}
      </Field>
      <Field label="Pack size" error={errorAt('/packQuantity')}>
        {(input) => <input {...input} name="packQuantity" required inputMode="decimal" defaultValue={variant?.packQuantity} />}
      </Field>
      <Field label="Unit" error={errorAt('/packUnit')}>
        {(input) => (
          <select {...input} name="packUnit" defaultValue={variant?.packUnit ?? 'count'}>
            {keysOf(UNIT_LABELS).map((unit) => (
              <option key={unit} value={unit}>
                {UNIT_LABELS[unit]}
              </option>
            ))}
          </select>
        )}
      </Field>
      <Field label="Servings per container" hint="Optional." error={errorAt('/servingsPerContainer')}>
        {(input) => (
          <input {...input} name="servingsPerContainer" inputMode="numeric" defaultValue={variant?.servingsPerContainer ?? ''} />
        )}
      </Field>
      <AttributeInputs fields={fields} current={current} errors={errors} />
      <ProblemMessage
        problem={problem}
        fieldsShown={[...BASIC_FIELDS, ...fields.map(({ definition }) => pointerOf(definition.code))]}
      />
      <div className="actions">
        <button className="button" disabled={busy}>
          {busy ? 'Saving…' : variant ? 'Save changes' : 'Add variant'}
        </button>
        <Link to={`/products/${product.id}`}>Cancel</Link>
      </div>
    </form>
  );
}
