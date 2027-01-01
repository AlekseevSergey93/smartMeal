#!/usr/bin/env bash
# Start only disposable volumes and use different credentials from the host.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${SMARTMEAL_RELEASE:?Expected local release tag}"
: "${SMARTMEAL_REGISTRY:?Expected local image prefix}"
sandbox=$(mktemp -d)
cp -R compose.vps.yml docker-compose.monitoring.yml deploy monitoring "$sandbox/"
cd "$sandbox"
project="smartmeal-ci-$(openssl rand -hex 6)"
export COMPOSE_PROJECT_NAME=$project SMARTMEAL_DOMAIN=localhost
cat > local-https.yml <<'EOF'
services:
  caddy:
    ports: !override ["127.0.0.1::443"]
EOF
compose() {
    docker compose -p "$project" -f compose.vps.yml -f local-https.yml --profile public "$@"
}
cleanup() {
    compose down -v --remove-orphans
    cd /
    rm -rf -- "$sandbox"
}
bash deploy/init.sh
trap cleanup EXIT
[[ $(bash deploy/sm.sh compose --profile jobs config --format json |
    jq -er '.services.publication.entrypoint[-2]') == https://localhost ]]
export SMARTMEAL_WEB_PORT=0 SMARTMEAL_GRAFANA_PORT=0
export SMARTMEAL_ADMIN_EMAILS='' SMARTMEAL_TELEGRAM_CHAT_ID=''
export SMARTMEAL_WOLT_SCHEDULING_ENABLED=false SMARTMEAL_PRICING_CRON=- SMARTMEAL_PRICING_CLEANUPCRON=-
echo 'smoke-test' > data/images/check.txt
chmod 755 data/images
chmod 644 data/images/check.txt
# Only in the private mktemp tree. The CI runner and Java have different UIDs.
chmod 733 data/reports
docker compose -f compose.vps.yml --profile jobs --profile public config --format json | jq -e '
    ([.services.caddy.ports[].target] | sort) == [80,443] and
    [.services | del(.caddy) | to_entries[] | .key as $name | .value.ports[]? |
        select(.host_ip != "127.0.0.1" or ($name != "web" and $name != "grafana"))] == []
' >/dev/null
compose up -d --wait postgres redis
if ! bash deploy/sm.sh deploy "$SMARTMEAL_RELEASE"; then
    compose logs --tail 60 application web postgres
    exit 1
fi
[[ $(<data/release) = "$SMARTMEAL_RELEASE" ]]
compose up -d --no-deps caddy
port=$(compose port web 8080)
[[ $(curl -fsS "http://$port/media/check.txt") = smoke-test ]]
tls=$(compose port caddy 443)
curl -kfsS --retry 10 --retry-all-errors --retry-delay 1 "https://localhost:${tls##*:}/" >/dev/null
compose exec -T caddy cat /data/caddy/pki/authorities/local/root.crt > local.crt
curl -fsS --cacert local.crt "https://localhost:${tls##*:}/api/v1/recipes?size=1" | jq -e '.totalElements == 0'
[[ $(curl -sS --cacert local.crt -o /dev/null -w '%{http_code}' "https://localhost:${tls##*:}/api/v1/admin/test") = 404 ]]
[[ $(compose exec -T postgres psql -XAt -U smart_meal -c 'SHOW is_superuser') = off ]]
compose up -d node-exporter grafana
grafana=$(compose port grafana 3000)
curl -fsS --retry 20 --retry-delay 2 --retry-all-errors "http://$grafana/api/health" | jq -e '.database == "ok"'
bash deploy/sm.sh import MATCHING_REPORT
grep -q '^name,lines,recipes,example' data/reports/unmatched-ingredients-*.csv

# Exercise planning on the runtime JRE, which has fewer modules than the build JDK.
compose exec -T postgres psql -X -v ON_ERROR_STOP=1 -U smart_meal <<'SQL'
WITH meals AS (
    INSERT INTO recipe (id, code, meal_category, servings, source, source_url, source_locale,
                        kcal_portion, protein_portion, fat_portion, carbs_portion, availability_score, status, created_at, updated_at)
    SELECT gen_random_uuid(), 'smoke_' || category, category, 1, 'EDA_RU', 'https://example.com/' || category,
           'en', kcal, kcal * 0.06, kcal / 30.0, kcal * 0.115, 1, 'ACTIVE', now(), now()
    FROM (VALUES ('BREAKFAST', 500), ('SNACK', 200), ('SOUP', 700), ('MAIN', 600)) AS slots(category, kcal)
    RETURNING id, code
)
INSERT INTO recipe_i18n (recipe_id, locale, title) SELECT id, 'en', code FROM meals;
SQL
api="http://$port/api/v1"
credentials='{"email":"planner@example.com","password":"smoke-test-only"}'
curl -fsS --json "$credentials" "$api/users" >/dev/null
token=$(curl -fsS --json "$credentials" "$api/auth/login" | jq -er '.accessToken')
curl -fsS -H "Authorization: Bearer $token" "$api/meal-plans" \
    --json '{"days":7,"mealsPerDay":4,"target":{"kcal":2000,"protein":120,"fat":67,"carbs":230}}' |
    jq -e '(.dayPlans | length) == 7 and all(.dayPlans[]; [.variants[] | select(.selected) | .meals | length] == [4])'

# Force CP-SAT in the packaged JRE with /tmp mounted noexec. Buying the cheapest chicken
# leaves B below its minimum. Only moving the chicken to B covers all three items.
sql() { compose exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal "$@"; }
list_id=$(sql <<'SQL'
INSERT INTO shopping_list (id, meal_plan_id, user_id, start_date, days, created_at)
SELECT gen_random_uuid(), id, user_id, start_date, days, now() FROM meal_plan
RETURNING id \gset
INSERT INTO shopping_item (id, list_id, ingredient_id, name, total_grams, amount_incomplete, is_staple, include)
SELECT gen_random_uuid(), :'id', id, code, 100, false, false, true FROM ingredient
WHERE code IN ('egg', 'chicken_breast', 'beef');
INSERT INTO store (id, code, name, type, locale, min_order, enabled) VALUES
    (gen_random_uuid(), 'SMOKE_A', 'A', 'ONLINE', 'en', 0, true),
    (gen_random_uuid(), 'SMOKE_B', 'B', 'ONLINE', 'en', 3, true);
INSERT INTO store_product (id, store_id, external_id, name_original, pack_qty, pack_unit, regular_price,
                           ingredient_id, match_status, is_deleted, first_seen_at, last_seen_at)
SELECT gen_random_uuid(), s.id, i.code, i.code, 100, 'G', p.price, i.id, 'CONFIRMED', false, now(), now()
FROM (VALUES ('SMOKE_A', 'egg', 1), ('SMOKE_A', 'chicken_breast', 1),
             ('SMOKE_B', 'beef', 1), ('SMOKE_B', 'chicken_breast', 2)) p(store, ingredient, price)
JOIN store s ON s.code = p.store JOIN ingredient i ON i.code = p.ingredient;
SELECT :'id';
SQL
)
curl -fsS -H "Authorization: Bearer $token" "$api/shopping-lists/$list_id/cart-options" |
    jq -e '.missing == [] and .options[0].total == 4 and (.options[0].stores | length) == 2'

# Run the real batch script on a tiny PNG and 101 copies of its URL. No external HTTP or host timers.
# Keep ownership of the disposable directories on the CI runner so cleanup can unlink UID 10001's files.
mkdir -p data/images/recipes/smoke_SOUP data/images/recipes/photo_{1..101} bin
chmod 755 data/images/recipes
chmod 733 data/images/recipes/*
printf '%s' 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=' |
    openssl base64 -d -A > data/images/recipes/smoke_SOUP/main.png
chmod 644 data/images/recipes/smoke_SOUP/main.png
printf '%s\n' '#!/bin/sh' 'test "$1" = disable' > bin/systemctl
chmod 755 bin/systemctl
sql <<'SQL'
INSERT INTO catalog_image_run(source) VALUES ('EDA_RU');
UPDATE recipe SET image_path='recipes/smoke_SOUP/main.png', source_image_url='https://example.invalid/a'
WHERE code='smoke_SOUP';
INSERT INTO recipe(id, code, servings, source, source_url, source_locale,
                   status, created_at, updated_at, source_image_url)
SELECT gen_random_uuid(), 'photo_'||n, 1, 'EDA_RU', 'https://example.invalid/'||n, 'en',
       'IMPORTED', now(), now(), 'https://example.invalid/a' FROM generate_series(1,101) n;
SQL
for expected in 'PILOT|WAITING|1|1' 'BULK|WAITING|101|101' 'BULK|DONE|102|101'; do
    PATH="$PWD/bin:$PATH" bash deploy/images.sh run
    [[ $(sql -c 'SELECT phase,state,ready,checked FROM monitoring.image_progress') = "$expected" ]]
done
[[ ! -e data/images/recipes/smoke_SOUP/main.png && $(find data/images -name '*.webp' | wc -l) -eq 102 ]]

# Simulate a failed post-deployment check without changing the host checkout.
echo 'exit 1' > deploy/check.sh
if bash deploy/sm.sh deploy "$SMARTMEAL_RELEASE"; then exit 1; fi
[[ -s data/deploy.pending && $(<data/release) = "$SMARTMEAL_RELEASE" ]]
