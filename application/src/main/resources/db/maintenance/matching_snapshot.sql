-- psql -X -qAt -v ON_ERROR_STOP=1 -f matching_snapshot.sql > products.jsonl
-- Optional: -v store_code=SKLAVENITIS_WOLT_YPSONAS for a single store.
BEGIN READ ONLY;
SELECT row_to_json(product)
FROM (
    SELECT s.code, p.name_original, p.name_en, p.brand, p.category, p.available,
           p.pack_qty, p.pack_unit, p.regular_price, p.promo_price, p.promo_until,
           p.match_status, p.match_confidence, i.code AS ingredient
    FROM store_product p
    JOIN store s ON p.store_id = s.id
    LEFT JOIN ingredient i ON i.id = p.ingredient_id
    WHERE s.enabled AND NOT p.is_deleted AND p.match_status IN ('AUTO', 'PENDING', 'CONFIRMED', 'REJECTED')
\if :{?store_code}
      AND s.code = :'store_code'
\endif
    ORDER BY s.code, p.id
) product;
COMMIT;
