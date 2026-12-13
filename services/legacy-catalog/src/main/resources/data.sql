-- Synthetic data only. The inconsistencies are deliberate: they are what the migration has to clean up.
INSERT INTO products (id, master_id, sku, name, brand, category, form, size_text, tags, extra, description,
                      status, price_us, price_ca, price_uk, sale_price_us, stock)
VALUES
 -- Two sizes, linked. The second has no Canadian price.
 (1, NULL, 'SW-D3-60',   'Vitamin D3 Softgels',        'Samplewell', 'Vitamins', 'Softgel',  '60 ct',    'gluten free,soy free', 'potency=25 mcg', 'Softgels in a 60 count bottle.', 'A', 10.00, 13.99, 8.99, 8.00, 40),
 (2, 1,    'SW-D3-120',  'Vitamin D3 Softgels 120',    'Samplewell', 'vitamins', 'softgels', '120 count','gluten-free, soy-free','potency=25mcg',  'Softgels in a 120 count bottle.','A', 18.50, NULL,  15.99, NULL, 25),
 -- The same product again, entered by hand under another spelling.
 (3, NULL, 'SWD3-60',    'Vitamin D-3 Soft Gels',      'SampleWell', 'Vitamin',  'Soft Gel', '60',       'GF',                   NULL,             'Vitamin D3, 60 softgels.',       'A', 10.50, NULL,  NULL,  NULL, 3),
 -- A "sale" price above the normal price.
 (4, NULL, 'TT-C-100',   'Vitamin C Tablets',          'Testerra',   'Vitamins', 'Tablet',   '100 tabs', 'Vegan',                'potency=500mg',  'Tablets in a 100 count bottle.', 'A', 12.00, 15.50, 9.50,  14.00, 60),
 -- products.stock and inventory disagree in both directions.
 (5, NULL, 'TT-MG-90',   'Magnesium Capsules',         'Testerra',   'Minerals', 'caps',     '90 ct',    'vegan;gluten free',    'ingredient=magnesium citrate', 'Capsules in a 90 count bottle.', 'A', 15.00, 19.99, 12.50, NULL, 12),
 (6, NULL, 'TT-ZN-60',   'Zinc Capsules',              'Testerra',   'Minerals', 'Capsule',  '60 ct',    'vegan',                NULL,             'Capsules in a 60 count bottle.', 'A',  9.00, 11.99, 7.50,  NULL, 0),
 -- Sizes linked to each other's flavors; weight in three notations.
 (7, NULL, 'EX-WP-V-1',  'Whey Protein Vanilla',       'Examplia',   'Protein',  'Powder',   '1 kg',     'gluten free',          'flavor=Vanilla;source=whey',   'Vanilla protein powder.',   'A', 35.00, 46.00, 29.00, 30.00, 18),
 (8, 7,    'EX-WP-C-1',  'Whey Protein Chocolate',     'Examplia',   'Protein Powder','powder','1000g',  'GF',                   'flavour=choc;source=Whey',     'Chocolate protein powder.', 'A', 35.00, NULL,  29.00, NULL, 22),
 (9, 7,    'EX-WP-V-5',  'Whey Protein Vanilla LARGE', 'Examplia',   'Protein',  'Powder',   '5 lbs',    NULL,                   'flavor=vanilla',               'Vanilla protein powder.',   'A', 70.00, 92.00, NULL,  NULL, 6),
 -- Discontinued and pending.
 (10, NULL,'EX-OM-90',   'Algae Omega Softgels',       'Examplia',   'Oils',     'Softgel',  '90 ct',    'vegan',                NULL,             'Softgels in a 90 count bottle.', 'D', 22.00, 28.99, 18.00, NULL, 4),
 (11, NULL,'SW-GUM-60',  'Multivitamin Gummies',       'Samplewell', 'Vitamins', 'Gummies',  '60',       'vegetarian',           'flavor=Mixed Berry',           'Gummies in a 60 count jar.','P', 14.00, NULL,  NULL,  NULL, 100),
 -- No brand, no category.
 (12, NULL,'MISC-001',   'Liquid Iron',                NULL,         NULL,       'liq.',     '250ml',    '',                     NULL,             NULL,                             'A', 16.00, NULL,  NULL,  0.00, 9)
ON CONFLICT (id) DO NOTHING;

INSERT INTO inventory (product_id, warehouse, qty)
VALUES (1, 'EAST', 30), (1, 'WEST', 10), (2, 'EAST', 25), (3, 'EAST', 3), (4, 'EAST', 60),
       (5, 'EAST', 0), (6, 'EAST', 8), (7, 'EAST', 10), (7, 'WEST', 8), (8, 'EAST', 22),
       (9, 'WEST', 6), (10, 'EAST', 4), (11, 'EAST', 100)
ON CONFLICT (product_id, warehouse) DO NOTHING;
