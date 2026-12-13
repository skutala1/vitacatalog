-- The whole legacy schema. Runs on every start, so everything is IF NOT EXISTS.
-- Deliberately messy (ADR 0008): the quirks are listed in README.md.

-- Seed rows use ids below 1000.
CREATE SEQUENCE IF NOT EXISTS products_id_seq START 1000;

-- One row per size. master_id points to the "main" size, when somebody filled it in.
CREATE TABLE IF NOT EXISTS products (
    id             integer       PRIMARY KEY DEFAULT nextval('products_id_seq'),
    master_id      integer,
    sku            text          NOT NULL,
    name           text          NOT NULL,
    brand          text,
    category       text,
    form           text,
    size_text      text,
    tags           text,
    extra          text,
    description    text,
    status         char(1)       NOT NULL DEFAULT 'P',  -- P pending, A active, D discontinued
    price_us       numeric(10,2) NOT NULL,
    price_ca       numeric(10,2),
    price_uk       numeric(10,2),
    sale_price_us  numeric(10,2),
    stock          integer       NOT NULL DEFAULT 0,
    updated        timestamp     NOT NULL DEFAULT now()
);

-- Added later for the second warehouse. products.stock was never removed.
CREATE TABLE IF NOT EXISTS inventory (
    product_id  integer NOT NULL,
    warehouse   text    NOT NULL,
    qty         integer NOT NULL,
    PRIMARY KEY (product_id, warehouse)
);
