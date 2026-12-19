-- Module 2 (catalogue), build step 4: a short product description for the Storefront product page
-- (module 10, `/[brandSlug]/p/[sku]`). Optional; the brand portal edits it in a later step.
ALTER TABLE skus ADD COLUMN description text;
