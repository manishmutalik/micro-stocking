-- Build step 7: the postal codes each area serves. Shopify asks for delivery rates with the buyer's postal
-- code but no map point (flow 6), so the Shopify integration offers same-day and express only where the
-- code belongs to an open area. Ops keep the list with the area (PATCH /areas/{id}).

ALTER TABLE areas ADD COLUMN postcodes text[] NOT NULL DEFAULT '{}';
CREATE INDEX areas_postcodes_idx ON areas USING gin (postcodes);
