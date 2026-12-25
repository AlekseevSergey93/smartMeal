-- Visually reviewed serving suggestions. Require an exact recipe, author, license and file revision.
-- The worker resolves a fresh Commons URL and verifies its bytes before using any of these.
WITH reviewed(id, fingerprint, title, sha1, author, license_url) AS (
    VALUES
    ('760cec1b-6953-492b-92b0-433d112c1f40'::uuid, 'cc788b46fd28cf2e6509b2247750d5a0',
     'Mango Smoothie.JPG', '4f09c8c40dc9de94360c57d26d5b6a603825b6de', 'Miansari66',
     'https://creativecommons.org/publicdomain/zero/1.0/'),
    ('f7476e80-6947-441b-a70c-2a9bf0f8634c'::uuid, 'c6326741abbaf666118b1a650489aae4',
     'Khachapuri.jpg', '2c6e582d0398cb28b18156076cfd8980fe2ff1fc', 'Sercut',
     'https://creativecommons.org/licenses/by-sa/4.0/')
)
UPDATE catalog_cover_search c SET state='APPROVED', reviewed=true, fingerprint=v.fingerprint,
    candidate=jsonb_build_object('provider','Commons', 'title','File:'||v.title, 'sha1',v.sha1,
        'author',v.author, 'licenseUrl',v.license_url,
        'page','https://commons.wikimedia.org/wiki/File:'||replace(v.title,' ','_'))
FROM reviewed v JOIN catalog_cover_recipe i ON i.id=v.id AND i.fingerprint=v.fingerprint
WHERE c.recipe_id=v.id AND c.state='PENDING' AND c.attempts=0 AND NOT c.reviewed;
