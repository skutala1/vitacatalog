-- Products whose current state still has to be published (ADR 0011: transactional outbox).
-- Every write to a product or its variants adds a row in the same transaction. The relay publishes the
-- product and then deletes the row, so a growing table means that publishing is stuck.

CREATE TABLE product_outbox (
    id          bigint       GENERATED ALWAYS AS IDENTITY,
    -- No foreign key: a deleted product has to be published too.
    product_id  uuid         NOT NULL,
    created_at  timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT product_outbox_pkey PRIMARY KEY (id)
);

-- Products that exist already are published once, like any other change.
INSERT INTO product_outbox (product_id)
SELECT id FROM product ORDER BY created_at, id;
