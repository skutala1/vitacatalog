# storefront

The shop's website: a list of active products and a page for each one. It is read-only and gets everything from the BFF.

- **Stack:** React, TypeScript, Vite, React Router (ADR 0013)
- **Still to come:** search, filters, prices and stock, "ask about this product"

## Build

Requires Node 26.

```sh
npm ci
npm run verify         # generates types from the BFF's spec, then type check, lint, tests and production build
```

The tests use a fake BFF. The build writes static files to `dist/`.

## Run locally

Start `catalog-service` and `web/bff` first (see `web/bff/README.md`, which also adds sample products). Then:

```sh
npm run dev            # http://127.0.0.1:5173
```

The development server forwards `/api` to the BFF on port 8090.

## Pages

- `/`: the newest 20 products. "Show more products" changes the address to `/?show=40`, so going back from a product
  shows the same list again.
- `/products/{slug}`: one product with its pack sizes.

The catalog has no product photos yet. `src/FormArt.tsx` draws a picture for each product form instead.
