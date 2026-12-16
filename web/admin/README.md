# admin

The website for staff: find products in every state, create and change them and their variants, and activate or
discontinue them. Product types and attribute definitions can't be changed here yet.

- **Stack:** React, TypeScript, Vite, React Router (ADR 0013)
- **Still to come:** product types and attribute definitions, and a review queue for AI-suggested attributes

## Build

Requires Node 26.

```sh
npm ci
npm run verify         # generates types from the admin API's spec, then type check, lint, tests and production build
```

The tests use a fake admin server. The build writes static files to `dist/`.

## Run locally

Start `catalog-service` and `web/admin-bff` first (see `web/admin-bff/README.md`, where you also choose the password). Then:

```sh
npm run dev            # http://127.0.0.1:5174
```

The development server forwards `/api` to the admin server on port 8091. It also stops other sites from showing this one
in a frame (`frame-ancestors 'none'`). Whatever hosts the built site has to set that header as well.

## Good to know

- **Two people, one product:** the second one to save is told that someone else changed it. Nothing is overwritten.
- **If the login ends while a form is open,** the typed text stays. Log in again in a new tab, then save.
- **The product form follows the product type.** It shows the attributes that the registry allows for the type, with their
  units and allowed values. The catalog checks the values.
- **Deleting works for drafts only.** Anything that was active is discontinued instead.
