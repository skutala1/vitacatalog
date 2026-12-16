import { cleanup, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest';
import { routes } from '../src/routes.tsx';
import { detail, FakeBff, summary } from './fake-bff.ts';

let bff: FakeBff;

beforeEach(() => {
  bff = new FakeBff();
  bff.install();
  vi.stubGlobal('scrollTo', () => undefined);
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

const many = (count: number) => Array.from({ length: count }, (_, index) => summary(`p-${index}`));
const cards = () => screen.queryAllByRole('listitem');

describe('product list', () => {
  test('shows each product with a link to its page', async () => {
    bff.products = [summary('vitamin-d3', { name: 'Vitamin D3', dietaryTags: ['vegan', 'soy_free'] })];
    open('/');

    const link = await screen.findByRole('link', { name: 'Vitamin D3' });
    expect(link.getAttribute('href')).toBe('/products/vitamin-d3');
    expect(cards()[0]!.textContent).toContain('Vitacat Basics');
    expect(cards()[0]!.textContent).toContain('Softgels, Vegan, Soy free');
    expect(screen.getByRole('status').textContent).toBe('Showing all 1');
    expect(screen.queryByRole('link', { name: /more/ })).toBeNull();
    await waitFor(() => expect(document.title).toBe('Vitamins and supplements | VitaCatalog'));
  });

  test('loads more products, and shows the same list again after going back', async () => {
    bff.products = many(45);
    bff.details = [detail('p-30')];
    const router = open('/');
    const user = userEvent.setup();

    await user.click(await screen.findByRole('link', { name: 'Show more products' }));
    await waitFor(() => expect(cards()).toHaveLength(40));
    await user.click(screen.getByRole('link', { name: 'Name of p-30' }));
    await screen.findByRole('heading', { level: 1, name: 'Name of p-30' });
    await router.navigate(-1);

    await waitFor(() => expect(cards()).toHaveLength(40));
    await user.click(screen.getByRole('link', { name: 'Show more products' }));
    await waitFor(() => expect(cards()).toHaveLength(45));
    expect(screen.queryByRole('link', { name: /more/ })).toBeNull();
  });

  test('never asks the BFF for more than 100 at once', async () => {
    bff.products = many(130);
    open('/?show=120');

    await waitFor(() => expect(cards()).toHaveLength(120));
    expect(bff.requests.map((url) => url.searchParams.get('limit'))).toEqual(['100', '20']);
  });

  test('reads on after an empty page that is not the last one', async () => {
    bff.products = many(3);
    bff.startWithEmptyPage = true;
    open('/');

    await waitFor(() => expect(cards()).toHaveLength(3));
  });

  test('gives up on a list that never ends', async () => {
    bff.neverEnds = true;
    open('/');

    await screen.findByText('Showing the newest 0');
    expect(bff.requests).toHaveLength(20);
  });

  test('explains why there is no button after 1000 products', async () => {
    bff.products = many(1001);
    open('/?show=5000');

    // 50 pages of 20 take about a second to render: more than findByText waits by default.
    expect(await screen.findByText('This page shows at most 1000 products.', {}, { timeout: 10_000 })).toBeTruthy();
    expect(cards()).toHaveLength(1000);
    expect(screen.queryByRole('link', { name: /more/ })).toBeNull();
  }, 15_000);

  test.each([
    ['40', 40],
    ['59', 40],
  ])('shows full steps of 20: ?show=%s', async (show, expected) => {
    bff.products = many(100);
    open(`/?show=${show}`);

    await waitFor(() => expect(cards()).toHaveLength(expected));
  });

  test.each(['abc', '-5', '0', '1.5', ''])('ignores a wrong number of products in the URL: "%s"', async (show) => {
    bff.products = many(30);
    open(`/?show=${show}`);

    await waitFor(() => expect(cards()).toHaveLength(20));
  });

  test('says so if there are no products', async () => {
    open('/');

    expect(await screen.findByText('There are no products yet.')).toBeTruthy();
  });
});

describe('product page', () => {
  test('shows the product and its pack sizes', async () => {
    bff.details = [
      detail('vitamin-d3', {
        name: 'Vitamin D3',
        variants: [
          { sku: 'VC-1', packQuantity: 1200, packUnit: 'count', servingsPerContainer: 60 },
          { sku: 'VC-2', packQuantity: 0.5, packUnit: 'g', servingsPerContainer: null },
        ],
      }),
    ];
    open('/products/vitamin-d3');

    expect(await screen.findByRole('heading', { level: 1, name: 'Vitamin D3' })).toBeTruthy();
    expect(screen.getByText('Synthetic description')).toBeTruthy();
    const rows = within(screen.getByRole('table', { name: 'Pack sizes' })).getAllByRole('row');
    expect(rows.map((row) => Array.from(row.children, (cell) => cell.textContent))).toEqual([
      ['Size', 'Servings', 'SKU'],
      ['1,200 count', '60', 'VC-1'],
      ['0.5 g', 'Not stated', 'VC-2'],
    ]);
    await waitFor(() => expect(document.title).toBe('Vitamin D3 | VitaCatalog'));
  });

  test('shows markup in a description as plain text', async () => {
    bff.details = [detail('x', { description: '<img src=x alt="planted">' })];
    open('/products/x');

    expect(await screen.findByText('<img src=x alt="planted">')).toBeTruthy();
    expect(screen.queryByAltText('planted')).toBeNull();
  });

  test('handles a product without description or dietary tags', async () => {
    bff.details = [detail('plain', { description: null, dietaryTags: [] })];
    open('/products/plain');

    await screen.findByRole('heading', { level: 1 });
    expect(screen.getByText('Not stated')).toBeTruthy();
  });

  test('moves the focus to the new page', async () => {
    bff.products = [summary('vitamin-d3')];
    bff.details = [detail('vitamin-d3')];
    open('/');

    await userEvent.click(await screen.findByRole('link', { name: 'Name of vitamin-d3' }));
    await screen.findByRole('table');

    expect(document.activeElement).toBe(screen.getByRole('main'));
  });
});

describe('when something is wrong', () => {
  test.each(['/products/unknown', '/no/such/page'])('says that %s was not found', async (path) => {
    open(path);

    expect(await screen.findByRole('heading', { name: 'We can’t find that page' })).toBeTruthy();
    expect(screen.getByRole('link', { name: 'See all products' }).getAttribute('href')).toBe('/');
  });

  test.each(['/', '/products/vitamin-d3'])('lets the shopper try again if the BFF fails: %s', async (path) => {
    bff.products = [summary('vitamin-d3')];
    bff.details = [detail('vitamin-d3')];
    bff.failWith = 503;
    open(path);

    const retry = await screen.findByRole('button', { name: 'Try again' });
    expect(document.body.textContent).not.toContain('internal-cause');
    bff.failWith = undefined;
    await userEvent.click(retry);

    expect(await screen.findByText('Name of vitamin-d3')).toBeTruthy();
    expect(screen.queryByRole('alert')).toBeNull();
  });

  test('handles a lost connection', async () => {
    bff.offline = true;
    open('/');

    expect(await screen.findByRole('button', { name: 'Try again' })).toBeTruthy();
  });
});
