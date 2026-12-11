# Catalog domain model (draft)

- **Status:** Reviewed 2026-12-11. This is the input to the OpenAPI spec (ADR 0003).
- **Scope:** `catalog-service`: products, variants/SKUs, product types, attribute registry.
- **Out of scope here:** offers and prices (`pricing-availability`), localized content, shipping restrictions, media, supplement facts (Lab 4, AI extraction from label text). Each gets its own step later in Lab 1 or beyond.

All example data is synthetic.

## Overview

```mermaid
erDiagram
    PRODUCT_TYPE ||--o{ PRODUCT : classifies
    PRODUCT_TYPE ||--o{ PRODUCT_TYPE_ATTRIBUTE : "allows"
    ATTRIBUTE_DEFINITION ||--o{ PRODUCT_TYPE_ATTRIBUTE : "is allowed by"
    PRODUCT ||--|{ VARIANT : has
```

- A **product** is what a shopper sees as one item: "Vitamin D3 softgels".
- A **variant** is one sellable SKU of it: "Vitamin D3 softgels, 120 count". Offers (prices) attach to variants, in another service.
- The **attribute registry** defines what can go into the JSONB `attributes` of products and variants, per product type.

## Product

| Field | Type | Notes |
|---|---|---|
| `id` | UUID | Server-generated |
| `slug` | string, unique | URL key, lowercase-hyphenated, e.g. `vitamin-d3-softgels` |
| `name` | string, 1–200 | Default locale (`en`) only until localized content lands |
| `description` | text, optional | Default locale only. Descriptive text only: no health claims (see [Health claims](#health-claims)). |
| `brand` | string | Synthetic brand names only |
| `productType` | code → `PRODUCT_TYPE` | e.g. `vitamin`, `protein-powder`. Managed through the API (see [Product types](#product-types)). Decides which attributes apply. |
| `form` | enum | `capsule`, `softgel`, `tablet`, `gummy`, `powder`, `liquid` |
| `dietaryTags` | set of enum, default empty | `vegan`, `vegetarian`, `gluten_free`, `dairy_free`, `soy_free`. Stored as `text[]` with a check constraint against the enum, indexed for filtering. |
| `lifecycleState` | enum | `draft`, `active`, `discontinued` |
| `attributes` | JSONB | Product-level long-tail attributes, validated against the registry |
| `version` | integer | Optimistic locking. Updates must send the current version. |
| `createdAt`, `updatedAt` | timestamp (UTC) | Server-managed |

**Typed columns vs JSONB** (per CLAUDE.md): `brand`, `productType`, `form`, `dietaryTags` and `lifecycleState` are typed because the storefront filters and facets on them. `dietaryTags` is the most common storefront filter. Everything else goes into `attributes`.

## Variant (SKU)

| Field | Type | Notes |
|---|---|---|
| `id` | UUID | Server-generated |
| `productId` | UUID → product | A variant belongs to exactly one product |
| `sku` | string, unique | Synthetic format, e.g. `VC-000123-120` |
| `packQuantity` | decimal > 0 | e.g. `120`, `500` |
| `packUnit` | enum | `count`, `g`, `ml` |
| `servingsPerContainer` | integer > 0, optional | |
| `lifecycleState` | enum | Same states as product. A size can be discontinued on its own. |
| `attributes` | JSONB | Variant-level attributes, e.g. `flavor` |
| `version`, `createdAt`, `updatedAt` | | As product |

## Attribute registry

### Attribute definition

| Field | Type | Notes |
|---|---|---|
| `code` | string, unique, immutable | snake_case, e.g. `primary_ingredient`, `flavor` |
| `label` | string | Admin UI label |
| `dataType` | enum | `string`, `integer`, `decimal`, `boolean`, `enum`, `string_list` |
| `unit` | string, optional | For numeric types, e.g. `mg`, `IU` |
| `allowedValues` | list, required for `enum` | e.g. flavor: `unflavored`, `vanilla`, `chocolate` |
| `constraints` | JSON, optional | `min`, `max`, `maxLength`, `pattern` |
| `level` | enum | `product` or `variant` |
| `filterable`, `searchable` | boolean | Read by the search-indexer to build facets and full-text fields |
| `status` | enum | `active`, `deprecated` |

### Product type → attributes

`PRODUCT_TYPE_ATTRIBUTE` lists which attributes a product type allows and whether each one is **required for activation**.

Example (synthetic):

| Product type | Attribute | Level | Required |
|---|---|---|---|
| `vitamin` | `primary_ingredient` | product | yes |
| `vitamin` | `potency_per_serving` (decimal, `mg`) | product | no |
| `protein-powder` | `protein_source` | product | yes |
| `protein-powder` | `flavor` | variant | yes |

### Validation rules (on every write)

1. Every key in `attributes` is a registered `code` with `status = active`, allowed for the product's type, at the right level (product vs variant).
2. Every value matches its `dataType`, `allowedValues` and `constraints`.
3. Required attributes may be missing while in `draft`. They must all be present to move to `active`.
4. Values for `deprecated` attributes are kept and readable, but can't be newly set.

### Registry evolution

- A `code` and its `dataType` never change. To change a type, deprecate the attribute and add a new one.
- An attribute that becomes frequently queried is promoted to a typed column with a new Flyway migration (fix-forward). Decide each promotion explicitly.
- Attribute definitions are managed through the API: create, update `label` / `constraints` / `allowedValues` / `filterable` / `searchable`, and deprecate. `code` and `dataType` stay immutable.

## Product types

Product types are managed through the API.

| Field | Type | Notes |
|---|---|---|
| `code` | string, unique, immutable | kebab-case, e.g. `protein-powder` |
| `name` | string | Admin UI label |
| `status` | enum | `active`, `deprecated` |
| `attributes` | list | Attribute code, level, required-for-activation (the `PRODUCT_TYPE_ATTRIBUTE` rows) |

Rules:
- A type that any product uses can't be deleted, only deprecated.
- A deprecated type can't be given to new products. Existing products keep it.
- Changing a type's attribute list doesn't change products that are already active. New required attributes are enforced only at the next activation or reactivation.
- Access control for these admin endpoints (and for attribute definitions) is out of scope for Lab 1 and will be added later.

## Lifecycle

```
draft ──activate──▶ active ──discontinue──▶ discontinued
                      ▲                          │
                      └────────reactivate────────┘
```

- **Activate a product:** all required product attributes are present, and at least one variant is `active` (or is activated in the same operation).
- **Reactivate a product:** runs the same checks as activation, against the type's *current* attribute list. It doesn't reactivate the product's variants: each one is reactivated explicitly, and at least one must be active.
- **Activate a variant:** its product is `active` or is being activated, and its required variant attributes are present.
- **Discontinue a product:** all its variants become `discontinued` too.
- **Delete:** only `draft` products and variants can be deleted. Anything that was ever `active` is discontinued instead, never deleted, because orders and search may still refer to it.

## Invariants (summary)

- `slug` and `sku` are unique across the catalog.
- An `active` product has at least one `active` variant.
- An `active` variant never belongs to a `draft` or `discontinued` product.
- `attributes` always passes registry validation for the current lifecycle state.
- Concurrent updates are rejected unless they carry the current `version`.

## Health claims

Lab 1 stores no health-claim text and has no claim fields. Product copy is descriptive only: what the product is, its form and its size. Handling regulated claims is a later topic, possibly Lab 6.

## Decisions (2026-12-11)

1. **Reactivation:** `discontinued → active` is allowed, with the same checks as activation.
2. **Dietary tags:** a typed column now, not a registry attribute.
3. **Supplement facts:** deferred to Lab 4 (AI extraction from label text).
4. **Health claims:** none stored.
5. **Product types:** managed through the API, like attribute definitions.
