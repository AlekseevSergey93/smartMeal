-- Review only. A candidate department is not proof that each item in it should be deleted.
-- Normalize decorations on the observed paths, not names of products or arbitrary substrings.
WITH active AS (
    SELECT s.wolt_slug, p.category, count(*) AS products,
           count(*) FILTER (WHERE p.match_status IN ('AUTO','CONFIRMED')) AS matched,
           count(*) FILTER (WHERE p.match_status IN ('CONFIRMED','REJECTED')) AS manual
    FROM store_product p JOIN store s ON p.store_id = s.id
    WHERE s.wolt_slug IS NOT NULL AND s.enabled AND NOT p.is_deleted
    GROUP BY s.wolt_slug, p.category
), normalized AS (
    SELECT *, trim(regexp_replace(lower(category), '[^[:alnum:]/,&%-]+', ' ', 'g')) AS path
    FROM active
), paths AS (
    SELECT *, trim(split_part(path, ' / ', 1)) AS department
    FROM normalized
), review AS (
    SELECT *, CASE
      WHEN department IN ('toys', 'toys & collectibles', 'toys, funko pop & anime figures',
                          'model cars', 'gifts, toys, party', 'birthday accessories', 'greeting cards')
           OR path IN ('holiday / toys', 'holiday / candles', 'holiday / christmas decoration') THEN 'toys_party'
      WHEN department IN ('tobacco products', 'cigarettes accessories', 'shisha')
           OR path IN ('kiosk / cigarettes & tobacco', 'kiosk / e-cigarettes', 'kiosk / other tobacco',
                       'kiosk / smoking accessories') THEN 'tobacco'
      WHEN department IN ('baby', 'baby care', 'baby food', 'baby products', 'baby & kids food',
                          'baby & toddler', 'baby meals & drinks', 'diapers') THEN 'baby'
      WHEN department IN ('pets', 'pet', 'pets - food & accessories', 'pet products', 'pet food') THEN 'pet'
      WHEN department IN ('adult', 'adult care', 'arabian perfumes', 'bath & shower', 'bath supplies',
                 'beauty accessories', 'caravan fragances', 'cotton & accessories', 'cream/lotion',
                 'deodorant', 'deodorants', 'durex', 'facecare', 'feminine care', 'fragrances', 'hair care',
                 'hair care & dye', 'hair color', 'hair removal', 'haircare', 'hand & body soap',
                 'hand hygiene', 'hand soap', 'hand wash & soap', 'hand wash & soaps', 'health & beauty',
                 'health & pharmacy', 'health care', 'intimate care', 'intimate wellness', 'korean cosmetics',
                 'lip balm', 'men toiletries', 'mens care', 'moleqlar', 'nail care', 'oral care',
                 'personal care & beauty', 'pharmaceutical', 'pharmacy', 'sanitary protection',
                 'shampoo & conditioner', 'shaving', 'shower gel', 'skincare', 'sun care', 'sunscreen',
                 'wet wipes', 'women care') THEN 'personal'
      WHEN department IN ('air freshener/candles', 'batteries', 'batteries & gadgets', 'bbq charcoal',
                 'candles & home fragrance', 'charcoal & tools', 'charcoal/grill', 'cleaning', 'dish washer',
                 'dishwashing', 'electrical appliances', 'electronics', 'extension leads & adaptors',
                 'fabric washing', 'firelighter', 'garden & flower store', 'general products', 'hand mixer',
                 'home & general', 'home & living', 'home & office', 'home candles', 'house cleaning',
                 'household', 'household & cleaning', 'household essentials', 'households', 'houseware',
                 'insect & pests control', 'insect & pets control', 'kitchen', 'lamps', 'laundry',
                 'laundry detergents', 'padel', 'paper & disposables', 'paper products', 'pest control',
                 'phone charges & earphones', 'pic-nic tools', 'plastic & paper utensils', 'purenn - organic family',
                 'sano category', 'shoes care', 'socks & tights', 'stationery', 'tights', 'types of cleaning',
                 'umbrella', 'yankee candles') THEN 'home'
      -- Do not count zero-alcohol sections, cooking wine, vinegar, mixers or mixed promotional collections.
      WHEN (department IN ('beer & cider', 'beer, cider', 'beers', 'cava', 'champagne & wine', 'ciders',
                          'spirits', 'the beer shop', 'wine cellar', 'wine, champagne')
           AND path !~ '/ (non.alcohol|alcohol free|dealcoholized|wine for cooking|mixers|cocktail syrups)')
           OR path ~ '^spirits & mixers / (brandy|gin|liquer and cognac|ouzo|rum|tequila|tsipouro|vermouth|vodka|whisky|zivania)$'
           OR path IN ('bio, organic / wine, cider', 'italian gourmet products / italian wine') THEN 'alcohol'
    END AS reason
    FROM paths
)
SELECT wolt_slug, sum(products) AS active, sum(products) FILTER (WHERE reason = 'toys_party') AS toys_party,
       sum(products) FILTER (WHERE reason = 'tobacco') AS tobacco,
       sum(products) FILTER (WHERE reason = 'alcohol') AS alcohol,
       sum(products) FILTER (WHERE reason = 'personal') AS personal,
       sum(products) FILTER (WHERE reason = 'home') AS home,
       sum(products) FILTER (WHERE reason IN ('baby','pet')) AS baby_pet,
       coalesce(sum(products) FILTER (WHERE reason IS NOT NULL), 0) AS candidates,
       round(100 * coalesce(sum(products) FILTER (WHERE reason IS NOT NULL), 0) / sum(products), 2) AS pct,
       coalesce(sum(matched) FILTER (WHERE reason IS NOT NULL), 0) AS matched,
       coalesce(sum(manual) FILTER (WHERE reason IS NOT NULL), 0) AS manual,
       coalesce(sum(products) FILTER (WHERE reason IS NOT NULL), 0) > sum(products) * 0.2 AS over_limit
FROM review GROUP BY wolt_slug ORDER BY wolt_slug;
