# 13. Build the front ends as browser-only React apps

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

`web/storefront` shows products to shoppers, and `web/admin` will let staff manage them. The README plans both in React with TypeScript. It doesn't say how pages are rendered, which tools build them, or how the browser reaches the BFF (ADR 0012).

The options considered for rendering:

- **In the browser only.** The build produces static files that any web server can host. Search engines and slow devices get an empty page until the script has run.
- **On a server first, for example with Next.js.** Better for search engines and the first load. It adds a second server next to the BFF, which also runs code, needs updates, and could be down.

This project has no public site yet, so being found by search engines doesn't matter today.

## Decision

We will build the front ends as **browser-only apps with React, TypeScript, Vite and React Router**.

- **Pages load their data in React Router loaders.** There is no extra library for state or data fetching.
- **Types come from the BFF's spec** (ADR 0003). They are generated on every build and not committed.
- **The browser calls only its own origin.** In development, Vite forwards `/api` to the BFF. A deployed site needs a web server or gateway that does the same. The BFF therefore needs no CORS rules.
- **No secrets in front-end code.** Everything in it is public, including its settings.
- **Text from the catalog is shown as text,** never as HTML.
- **Plain CSS and system fonts.** Pages load nothing from other sites.
- **Each app has its own `package.json`.** There is no shared package until two apps need the same code.

## Consequences

- One server less to run. The site is static files plus the BFF.
- **Search engines and link previews see little.** If the site goes public and that matters, rendering on a server needs a new ADR. React Router supports it, so the pages could mostly stay.
- A page that doesn't exist answers with status 200 and shows "not found" in the browser.
- A breaking change in the BFF's spec fails the front end's type check.
- Tests run the pages in a simulated browser (jsdom) with a fake BFF. They don't check the layout or real browsers.
- Hosting isn't decided. It has to set security headers such as a Content Security Policy, and answer unknown paths with `index.html`.
- `eslint-plugin-jsx-a11y` doesn't support the ESLint version in use, so accessibility has no lint rules. The tests find elements by role and name, which covers part of it.
- Dependencies: `react`, `react-dom`, `react-router` and `openapi-fetch` in the browser. For development: Vite and its React plugin, TypeScript, Vitest, jsdom, Testing Library, ESLint with its TypeScript and React Hooks plugins, `openapi-typescript`, and type packages.
