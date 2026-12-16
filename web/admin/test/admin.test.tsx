import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { routes } from '../src/routes.tsx';
import { definition, FakeAdminApi, problem, product, productType, variant } from './fake-admin-api.ts';

let api: FakeAdminApi;
let confirmed: boolean;
let questions: string[];

beforeEach(() => {
  api = new FakeAdminApi();
  api.install();
  confirmed = true;
  questions = [];
  vi.stubGlobal('scrollTo', () => undefined);
  vi.stubGlobal('confirm', (question: string) => {
    questions.push(question);
    return confirmed;
  });
  // React Router reports the errors that the error page handles.
  vi.spyOn(console, 'error').mockImplementation(() => undefined);
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

function open(path: string) {
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  render(<RouterProvider router={router} />);
  return router;
}

const user = userEvent.setup();
const heading = (name: string) => screen.findByRole('heading', { level: 1, name });
const click = async (name: string) => user.click(await screen.findByRole('button', { name }));
const fill = async (label: string, text: string) => {
  const input = await screen.findByLabelText(label);
  await user.clear(input);
  await user.type(input, text);
};

describe('login', () => {
  test.each(['/', '/products/p1/edit', '/no/such/page'])('is needed for %s, which opens afterwards', async (path) => {
    api.loggedIn = false;
    api.products = [product('p1')];
    const router = open(path);

    await user.type(await screen.findByLabelText('Staff password'), 'wrong');
    await click('Log in');
    expect((await screen.findByRole('alert')).textContent).toBe('That password is wrong.');

    await fill('Staff password', api.password);
    await click('Log in');
    await waitFor(() => expect(router.state.location.pathname).toBe(path));
    await screen.findByRole('button', { name: 'Log out' });
  });

  test.each(['//evil.example/x', '/\\evil.example', 'https://evil.example', 'javascript:alert(1)'])(
    'never leads to another site: %s',
    async (from) => {
      api.loggedIn = false;
      const router = open(`/login?from=${encodeURIComponent(from)}`);

      await user.type(await screen.findByLabelText('Staff password'), api.password);
      await click('Log in');

      await heading('Products');
      expect(router.state.location.pathname).toBe('/');
    },
  );

  test('says how long to wait after too many attempts', async () => {
    vi.stubGlobal('fetch', () => Promise.resolve(problem(429, 'too-many-attempts')));
    open('/login');

    await user.type(await screen.findByLabelText('Staff password'), 'x');
    await click('Log in');

    expect((await screen.findByRole('alert')).textContent).toContain('Wait 30 seconds');
  });

  test('ends with Log out', async () => {
    open('/');
    await click('Log out');

    await screen.findByLabelText('Staff password');
    expect(api.loggedIn).toBe(false);
  });
});

describe('product list', () => {
  test('shows products in every state', async () => {
    api.products = [
      product('p1'),
      product('p2', { lifecycleState: 'active' }),
      product('p3', { lifecycleState: 'discontinued' }),
    ];
    open('/');

    const rows = within(await screen.findByRole('table')).getAllByRole('row').slice(1);
    expect(rows.map((row) => row.children[1]!.textContent)).toEqual(['Draft', 'Active', 'Discontinued']);
    expect(screen.getByRole('link', { name: 'Name of p1' }).getAttribute('href')).toBe('/products/p1');
  });

  test('filters, and keeps the filters when showing more', async () => {
    api.products = Array.from({ length: 60 }, (_, index) => product(`p${index}`));
    open('/');

    await user.selectOptions(await screen.findByLabelText('State'), 'Draft');
    await user.selectOptions(screen.getByLabelText('Product type'), 'Type vitamin');
    await user.type(screen.getByLabelText('Exact brand name'), 'A & B');
    await click('Filter');
    await screen.findByRole('link', { name: 'Clear filters' });
    await user.click(await screen.findByRole('link', { name: 'Show more products' }));
    await screen.findByText('Showing all 60');

    const filter = { lifecycleState: 'draft', productType: 'vitamin', brand: 'A & B' };
    expect(Object.fromEntries(api.queries[1]!)).toEqual({ ...filter, limit: '50' });
    expect(Object.fromEntries(api.queries[2]!)).toEqual({ ...filter, limit: '100' });
  });
});

describe('product form', () => {
  const definitions = [
    definition('text'),
    definition('whole', { dataType: 'integer' }),
    definition('amount', { dataType: 'decimal', unit: 'mg' }),
    definition('flag', { dataType: 'boolean' }),
    definition('choice', { dataType: 'enum', allowedValues: ['a', 'b'] }),
    definition('list', { dataType: 'string_list' }),
    definition('picks', { dataType: 'string_list', allowedValues: ['x', 'y', 'z'] }),
    definition('empty'),
    definition('old', { status: 'deprecated' }),
    definition('size', { level: 'variant' }),
  ];
  const allCodes = definitions.map(({ code }): [string, boolean] => [code, code === 'text']);

  test('creates a draft with values in the registry’s types', async () => {
    api.types = [productType('vitamin', allCodes), productType('gone', [], { status: 'deprecated' })];
    api.definitions = definitions;
    api.products = [product('p1')];
    open('/products/new');

    await fill('Name', ' Vitamin D3 ');
    await fill('Slug', 'vitamin-d3');
    await fill('Brand', 'Vitacat Basics');
    expect(screen.queryByLabelText('Label of text')).toBeNull();
    expect(screen.queryByRole('option', { name: 'Type gone' })).toBeNull();
    await user.selectOptions(screen.getByLabelText('Product type'), 'Type vitamin');
    await user.selectOptions(screen.getByLabelText('Form'), 'Softgels');
    await user.click(screen.getByLabelText('Vegan'));
    await fill('Label of text', 'some text');
    await fill('Label of whole', '25');
    await fill('Label of amount (mg)', '0.05');
    await user.selectOptions(screen.getByLabelText('Label of flag'), 'No');
    await user.selectOptions(screen.getByLabelText('Label of choice'), 'b');
    await fill('Label of list', 'one{enter}{enter} two');
    await user.click(screen.getByLabelText('x'));
    await user.click(screen.getByLabelText('z'));
    // Deprecated attributes can't be newly set, and variant attributes belong to variants.
    expect(screen.queryByLabelText('Label of old')).toBeNull();
    expect(screen.queryByLabelText('Label of size')).toBeNull();
    await click('Create draft');

    await heading('Name of p1');
    expect(api.changes).toEqual([
      {
        operation: 'POST /products',
        ifMatch: null,
        body: {
          slug: 'vitamin-d3',
          name: 'Vitamin D3',
          description: null,
          brand: 'Vitacat Basics',
          productType: 'vitamin',
          form: 'softgel',
          dietaryTags: ['vegan'],
          attributes: {
            text: 'some text',
            whole: 25,
            amount: 0.05,
            flag: false,
            choice: 'b',
            list: ['one', 'two'],
            picks: ['x', 'z'],
          },
        },
      },
    ]);
  });

  test('saving without changes keeps every value, with the version that was read', async () => {
    const attributes = {
      text: 't',
      whole: 0,
      amount: 0.0000001,
      flag: true,
      choice: 'a',
      list: ['one', 'two'],
      picks: ['y'],
      old: 'kept',
    };
    const before = product('p1', { lifecycleState: 'active', description: 'Line 1\nLine 2', attributes });
    api.types = [productType('vitamin', allCodes, { status: 'deprecated' })];
    api.definitions = definitions;
    api.products = [before];
    open('/products/p1/edit');

    expect((await screen.findByLabelText<HTMLInputElement>('Slug')).disabled).toBe(true);
    expect(screen.getByLabelText<HTMLSelectElement>('Product type').disabled).toBe(true);
    await click('Save changes');
    await heading('Name of p1');

    const { slug, name, description, brand, productType: type, form, dietaryTags } = before;
    expect(api.changes).toEqual([
      {
        operation: 'PUT /products/p1',
        ifMatch: '"3"',
        body: { slug, name, description, brand, productType: type, form, dietaryTags, attributes },
      },
    ]);
  });

  test.each(['abc', '1,5', '0x10', '1e3', 'Infinity', '9007199254740993'])('does not send "%s" as a number', async (text) => {
    api.types = [productType('vitamin', allCodes)];
    api.definitions = definitions;
    api.products = [product('p1')];
    open('/products/p1/edit');

    await fill('Label of amount (mg)', text);
    await click('Save changes');

    const input = screen.getByLabelText('Label of amount (mg)');
    await waitFor(() => expect(input.getAttribute('aria-invalid')).toBe('true'));
    expect(input.parentElement!.textContent).toContain('Enter a number');
    expect(api.changes).toEqual([]);
  });

  test('shows the catalog’s errors at their fields, and lists the others', async () => {
    api.products = [product('p1')];
    api.onChange = () =>
      problem(400, 'validation', {
        errors: [
          { pointer: '/name', code: 'too-long', message: 'Too long' },
          { pointer: '/dietaryTags/0', code: 'unknown', message: 'Unknown tag' },
          { pointer: '/attributes/other', code: 'unknown-attribute' },
        ],
      });
    open('/products/p1/edit');
    await fill('Name', 'Typed name');
    await click('Save changes');

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('/attributes/other: unknown-attribute');
    expect(alert.textContent).not.toContain('Too long');
    expect(screen.getByLabelText('Name').parentElement!.textContent).toContain('Too long');
    expect(screen.getByRole('group', { name: 'Dietary' }).textContent).toContain('Unknown tag');
    expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('Typed name');
  });

  test.each([
    [() => problem(412, 'stale-version'), 'Someone else changed this', 'Reload the page'],
    [() => problem(503, 'catalog-unavailable'), 'may or may not have been saved', 'Reload the page'],
    [() => Response.error(), 'may or may not have been saved', 'Reload the page'],
    [() => problem(409, 'slug-taken', { detail: 'Choose another slug' }), 'Choose another slug', undefined],
  ])('explains why a change failed (%#)', async (answer, message, button) => {
    api.products = [product('p1')];
    api.onChange = answer;
    open('/products/p1/edit');
    await fill('Name', 'Typed name');
    await click('Save changes');

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain(message);
    expect(within(alert).queryByRole('button')?.textContent).toBe(button);
    expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('Typed name');
  });

  test('keeps what was typed if the login has ended', async () => {
    api.products = [product('p1')];
    open('/products/p1/edit');
    await fill('Name', 'Typed name');
    api.loggedIn = false;
    await click('Save changes');

    expect(await screen.findByRole('link', { name: 'Log in again in a new tab' })).toBeTruthy();
    expect(screen.getByLabelText<HTMLInputElement>('Name').value).toBe('Typed name');
    api.loggedIn = true;
    await click('Save changes');
    await heading('Name of p1');
    expect(api.changes).toHaveLength(1);
  });
});

describe('variant form', () => {
  test('adds a variant, and leaves out servings if there are none', async () => {
    api.types = [
      productType('vitamin', [
        ['flavor', true],
        ['text', false],
      ]),
    ];
    api.definitions = [definition('flavor', { level: 'variant' }), definition('text')];
    api.products = [product('p1')];
    open('/products/p1/variants/new');

    await fill('SKU', 'VC-1-250');
    await fill('Pack size', '2.5');
    await user.selectOptions(screen.getByLabelText('Unit'), 'g');
    await fill('Label of flavor', 'vanilla');
    expect(screen.queryByLabelText('Label of text')).toBeNull();
    await click('Add variant');

    await heading('Name of p1');
    expect(api.changes).toEqual([
      {
        operation: 'POST /products/p1/variants',
        ifMatch: null,
        body: {
          sku: 'VC-1-250',
          packQuantity: 2.5,
          packUnit: 'g',
          servingsPerContainer: null,
          attributes: { flavor: 'vanilla' },
        },
      },
    ]);
  });

  test('changes a variant, but not the SKU of an active one', async () => {
    api.products = [product('p1', { lifecycleState: 'active' })];
    api.variants = [variant('v1', { lifecycleState: 'active' })];
    open('/products/p1/variants/v1');

    expect((await screen.findByLabelText<HTMLInputElement>('SKU')).disabled).toBe(true);
    await fill('Servings per container', '30');
    await click('Save changes');

    await heading('Name of p1');
    expect(api.changes).toEqual([
      {
        operation: 'PUT /products/p1/variants/v1',
        ifMatch: '"5"',
        body: { sku: 'VC-V1', packQuantity: 120, packUnit: 'count', servingsPerContainer: 30, attributes: {} },
      },
    ]);
  });
});

describe('availability', () => {
  async function openProduct(extra: Parameters<typeof product>[1], ...variants: ReturnType<typeof variant>[]) {
    api.products = [product('p1', extra)];
    api.variants = variants;
    const router = open('/products/p1');
    await heading('Name of p1');
    return router;
  }
  const lastChange = () => api.changes.at(-1);

  test('activates a draft with the chosen variants, and shows the new state', async () => {
    await openProduct({}, variant('v1'), variant('v2'));
    api.onChange = () => {
      api.products = [product('p1', { lifecycleState: 'active', version: 4 })];
      return undefined;
    };

    await user.click(screen.getByRole('checkbox', { name: 'VC-V2' }));
    await click('Activate product');

    await screen.findByRole('button', { name: 'Discontinue product' });
    expect(api.changes).toEqual([
      { operation: 'POST /products/p1/activate', ifMatch: '"3"', body: { variantIds: ['v1'] } },
    ]);
  });

  test('cannot activate a product without variants', async () => {
    await openProduct({});

    expect(screen.getByRole<HTMLButtonElement>('button', { name: 'Activate product' }).disabled).toBe(true);
  });

  test('lists what is missing for activation', async () => {
    api.definitions = [definition('potency')];
    await openProduct({}, variant('v1'), variant('v2'), variant('v3'));
    await user.click(screen.getByRole('checkbox', { name: 'VC-V1' }));
    api.onChange = () =>
      problem(409, 'activation-requirements-unmet', {
        detail: 'Requirements are not met',
        errors: [
          { pointer: '/attributes/potency', code: 'required', message: 'Needed' },
          { pointer: '/variantIds/1', code: 'required-attributes-missing', message: 'Missing: flavor' },
          { pointer: '/other', code: 'required', message: 'Needed' },
        ],
      });
    await click('Activate product');

    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('Requirements are not met');
    expect(within(alert).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      'Label of potency: Needed',
      'VC-V3: Missing: flavor',
      '/other: Needed',
    ]);
  });

  test('reactivates only the variants that are chosen on purpose', async () => {
    const discontinued = { lifecycleState: 'discontinued' } as const;
    await openProduct(discontinued, variant('v1', discontinued), variant('v2', discontinued));

    expect(screen.queryByRole('link', { name: 'Add variant' })).toBeNull();
    await user.click(screen.getByRole('checkbox', { name: 'VC-V2' }));
    await click('Reactivate product');

    await waitFor(() =>
      expect(lastChange()).toEqual({
        operation: 'POST /products/p1/reactivate',
        ifMatch: '"3"',
        body: { variantIds: ['v2'] },
      }),
    );
  });

  test.each([
    ['Discontinue product', 'active', 'active', 'POST /products/p1/discontinue', '"3"'],
    ['Delete draft', 'draft', 'draft', 'DELETE /products/p1', '"3"'],
    ['Discontinue VC-V1', 'active', 'active', 'POST /products/p1/variants/v1/discontinue', '"5"'],
    ['Delete VC-V1', 'active', 'draft', 'DELETE /products/p1/variants/v1', '"5"'],
  ] as const)('asks first: %s', async (button, state, variantState, operation, ifMatch) => {
    await openProduct({ lifecycleState: state }, variant('v1', { lifecycleState: variantState }));

    confirmed = false;
    await click(button);
    expect(questions).toHaveLength(1);
    expect(api.changes).toEqual([]);

    confirmed = true;
    await click(button);
    await waitFor(() => expect(lastChange()).toEqual({ operation, ifMatch, body: undefined }));
  });

  test('goes back to the list after deleting a draft', async () => {
    const router = await openProduct({});
    await click('Delete draft');

    await heading('Products');
    expect(router.state.location.pathname).toBe('/');
  });

  test('offers variant activation for active products only', async () => {
    await openProduct({ lifecycleState: 'active' }, variant('v1', { lifecycleState: 'active' }), variant('v2'));
    await click('Activate VC-V2');
    await waitFor(() => expect(lastChange()!.operation).toBe('POST /products/p1/variants/v2/activate'));
    expect(screen.queryByRole('button', { name: 'Activate VC-V1' })).toBeNull();

    cleanup();
    await openProduct({}, variant('v1'));
    expect(screen.queryByRole('button', { name: 'Activate VC-V1' })).toBeNull();
  });
});

test('shows catalog text as text', async () => {
  api.products = [product('p1', { description: '<img src=x alt="planted">', attributes: { note: '<b>bold</b>' } })];
  open('/products/p1');

  expect(await screen.findByText('<img src=x alt="planted">')).toBeTruthy();
  expect(screen.getByText('<b>bold</b>')).toBeTruthy();
  expect(screen.queryByAltText('planted')).toBeNull();
});

test.each(['/products/unknown', '/products/p1/variants/unknown', '/no/such/page'])(
  'says that %s was not found',
  async (path) => {
    api.products = [product('p1')];
    open(path);

    expect(await heading('We can’t find that page')).toBeTruthy();
  },
);
