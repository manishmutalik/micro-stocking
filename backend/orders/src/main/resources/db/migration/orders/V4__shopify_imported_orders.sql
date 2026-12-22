-- Build step 7: orders imported from a brand's Shopify store (Fulfil plan, handover module 9).
-- A Shopify customer never signs in to the network, so a customer row may have no user account and is
-- keyed instead by the shop's own customer reference. ORD-06 still holds: the row belongs to one brand.

ALTER TABLE customers ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE customers ADD COLUMN external_ref text;
ALTER TABLE customers ADD CONSTRAINT customers_user_or_external CHECK (user_id IS NOT NULL OR external_ref IS NOT NULL);
CREATE UNIQUE INDEX customers_brand_external_ref ON customers (brand_id, external_ref) WHERE external_ref IS NOT NULL;

-- The shop order an imported order came from (for example `shopify:my-store.myshopify.com:5512345`).
-- SHP-01: importing the same shop order twice returns the first order instead of creating a second.
ALTER TABLE orders ADD COLUMN external_ref text;
CREATE UNIQUE INDEX orders_brand_external_ref ON orders (brand_id, external_ref) WHERE external_ref IS NOT NULL;
