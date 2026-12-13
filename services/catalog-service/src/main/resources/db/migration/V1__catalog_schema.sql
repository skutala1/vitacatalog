-- catalog-service schema, version 1.
-- Source of the rules: docs/catalog-domain-model.md and the OpenAPI spec (field limits).
-- Append-only once applied: change the schema with a new migration, never by editing this file.
--
-- Enumerations are text columns with CHECK constraints rather than PostgreSQL enum types,
-- so adding a value later is a simple constraint swap in a new migration.
-- These constraints back up the service's own validation; they are the last line of defense.

-- ---------------------------------------------------------------------------
-- Product types
-- ---------------------------------------------------------------------------
CREATE TABLE product_type (
    code        varchar(60)  PRIMARY KEY,
    name        varchar(100) NOT NULL,
    status      text         NOT NULL DEFAULT 'active',
    version     bigint       NOT NULL DEFAULT 0,
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT product_type_code_format CHECK (code ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT product_type_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT product_type_status_valid CHECK (status IN ('active', 'deprecated'))
);

-- ---------------------------------------------------------------------------
-- Attribute registry
-- ---------------------------------------------------------------------------
CREATE TABLE attribute_definition (
    code            varchar(60)  PRIMARY KEY,
    label           varchar(100) NOT NULL,
    data_type       text         NOT NULL,
    unit            varchar(20),
    allowed_values  text[],
    constraints     jsonb,
    level           text         NOT NULL,
    filterable      boolean      NOT NULL DEFAULT false,
    searchable      boolean      NOT NULL DEFAULT false,
    status          text         NOT NULL DEFAULT 'active',
    version         bigint       NOT NULL DEFAULT 0,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT attribute_definition_code_format CHECK (code ~ '^[a-z][a-z0-9]*(_[a-z0-9]+)*$'),
    CONSTRAINT attribute_definition_label_not_blank CHECK (length(btrim(label)) > 0),
    CONSTRAINT attribute_definition_data_type_valid
        CHECK (data_type IN ('string', 'integer', 'decimal', 'boolean', 'enum', 'string_list')),
    CONSTRAINT attribute_definition_level_valid CHECK (level IN ('product', 'variant')),
    CONSTRAINT attribute_definition_status_valid CHECK (status IN ('active', 'deprecated')),
    -- A unit only makes sense for numbers.
    CONSTRAINT attribute_definition_unit_numeric_only
        CHECK (unit IS NULL OR data_type IN ('integer', 'decimal')),
    -- allowed_values: required for enum, optional for string_list, not allowed otherwise.
    CONSTRAINT attribute_definition_allowed_values_required_for_enum
        CHECK (data_type <> 'enum' OR allowed_values IS NOT NULL),
    CONSTRAINT attribute_definition_allowed_values_only_for_lists
        CHECK (allowed_values IS NULL OR data_type IN ('enum', 'string_list')),
    CONSTRAINT attribute_definition_allowed_values_size
        CHECK (allowed_values IS NULL OR cardinality(allowed_values) BETWEEN 1 AND 500),
    CONSTRAINT attribute_definition_allowed_values_no_nulls
        CHECK (allowed_values IS NULL OR array_position(allowed_values, NULL) IS NULL),
    CONSTRAINT attribute_definition_constraints_is_object
        CHECK (constraints IS NULL OR jsonb_typeof(constraints) = 'object')
);

-- Which attributes a product type allows, and whether each is required for activation.
-- The level is not stored here: it comes from the attribute definition.
CREATE TABLE product_type_attribute (
    product_type_code  varchar(60) NOT NULL REFERENCES product_type (code) ON DELETE CASCADE,
    attribute_code     varchar(60) NOT NULL REFERENCES attribute_definition (code) ON DELETE RESTRICT,
    required           boolean     NOT NULL DEFAULT false,

    PRIMARY KEY (product_type_code, attribute_code)
);

-- "Is this attribute listed by any product type?" (delete / deprecate checks).
CREATE INDEX product_type_attribute_attribute_code_idx ON product_type_attribute (attribute_code);

-- ---------------------------------------------------------------------------
-- Products
-- ---------------------------------------------------------------------------
CREATE TABLE product (
    id                 uuid          PRIMARY KEY DEFAULT uuidv7(),
    slug               varchar(120)  NOT NULL,
    name               varchar(200)  NOT NULL,
    description        varchar(5000),
    brand              varchar(100)  NOT NULL,
    product_type_code  varchar(60)   NOT NULL REFERENCES product_type (code) ON DELETE RESTRICT,
    form               text          NOT NULL,
    dietary_tags       text[]        NOT NULL DEFAULT '{}',
    lifecycle_state    text          NOT NULL DEFAULT 'draft',
    attributes         jsonb         NOT NULL DEFAULT '{}',
    version            bigint        NOT NULL DEFAULT 0,
    created_at         timestamptz   NOT NULL DEFAULT now(),
    updated_at         timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT product_slug_unique UNIQUE (slug),
    CONSTRAINT product_slug_format CHECK (slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    CONSTRAINT product_name_not_blank CHECK (length(btrim(name)) > 0),
    CONSTRAINT product_brand_not_blank CHECK (length(btrim(brand)) > 0),
    CONSTRAINT product_form_valid
        CHECK (form IN ('capsule', 'softgel', 'tablet', 'gummy', 'powder', 'liquid')),
    -- Every tag is a known value and there are no NULLs. Duplicates are removed by the service.
    CONSTRAINT product_dietary_tags_valid
        CHECK (dietary_tags <@ ARRAY['vegan', 'vegetarian', 'gluten_free', 'dairy_free', 'soy_free']::text[]
               AND array_position(dietary_tags, NULL) IS NULL),
    CONSTRAINT product_lifecycle_state_valid
        CHECK (lifecycle_state IN ('draft', 'active', 'discontinued')),
    CONSTRAINT product_attributes_is_object CHECK (jsonb_typeof(attributes) = 'object')
);

-- List endpoint: newest first, keyset pagination on (created_at, id).
CREATE INDEX product_created_at_id_idx ON product (created_at DESC, id DESC);
-- Storefront filters and facets (typed columns, per CLAUDE.md).
CREATE INDEX product_product_type_code_idx ON product (product_type_code);
CREATE INDEX product_brand_idx ON product (brand);
CREATE INDEX product_dietary_tags_idx ON product USING gin (dietary_tags);
-- "Does any product hold a value for this attribute?" (attributes ? 'code').
CREATE INDEX product_attributes_idx ON product USING gin (attributes);

-- ---------------------------------------------------------------------------
-- Variants (SKUs)
-- ---------------------------------------------------------------------------
CREATE TABLE variant (
    id                      uuid          PRIMARY KEY DEFAULT uuidv7(),
    -- RESTRICT: deleting a draft product removes its draft variants explicitly, in the service.
    product_id              uuid          NOT NULL REFERENCES product (id) ON DELETE RESTRICT,
    sku                     varchar(40)   NOT NULL,
    pack_quantity           numeric(12,3) NOT NULL,
    pack_unit               text          NOT NULL,
    servings_per_container  integer,
    lifecycle_state         text          NOT NULL DEFAULT 'draft',
    attributes              jsonb         NOT NULL DEFAULT '{}',
    version                 bigint        NOT NULL DEFAULT 0,
    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT variant_sku_unique UNIQUE (sku),
    CONSTRAINT variant_sku_format CHECK (sku ~ '^[A-Z0-9]+(-[A-Z0-9]+)*$' AND length(sku) >= 3),
    CONSTRAINT variant_pack_quantity_positive CHECK (pack_quantity > 0),
    CONSTRAINT variant_pack_unit_valid CHECK (pack_unit IN ('count', 'g', 'ml')),
    CONSTRAINT variant_servings_positive CHECK (servings_per_container IS NULL OR servings_per_container >= 1),
    CONSTRAINT variant_lifecycle_state_valid
        CHECK (lifecycle_state IN ('draft', 'active', 'discontinued')),
    CONSTRAINT variant_attributes_is_object CHECK (jsonb_typeof(attributes) = 'object')
);

CREATE INDEX variant_product_id_idx ON variant (product_id);
CREATE INDEX variant_attributes_idx ON variant USING gin (attributes);
-- CI proof: this edit must be rejected.
