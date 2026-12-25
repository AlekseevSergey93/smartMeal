#!/usr/bin/env bash
# Run in the owner's Mac terminal. Only tracked files from a single commit are sent.
set -euo pipefail
cd "$(dirname "$0")/.."
rev=$(git rev-parse --verify HEAD)
files=(compose.cover-search.yml deploy/cover-search.sh deploy/cover-search/{Dockerfile,setup.sql,reviewed.sql}
    deploy/smartmeal-cover-search.{service,timer} monitoring/grant.sh monitoring/grafana/dashboards/cover-search.json
    application/src/main/resources/db/migration/V27__recipe_cover_search.sql
    application/src/main/java/org/smart/meal/catalog/importer/Cover{Requests,Search,Sources,Storage,Vision}.java)
payload=$(git archive --format=tar.gz "$rev" "${files[@]}" | base64 | tr -d '\n')
hash=$(printf '%s' "$payload" | shasum -a 256 | cut -d' ' -f1)
[[ $hash =~ ^[0-9a-f]{64}$ && $payload =~ ^[A-Za-z0-9+/=]+$ && ${#payload} -lt 90000 ]]
program=$(git show "$rev:deploy/install-cover-search.sh" |
    python3 -c 'import shlex,sys; print(shlex.quote(sys.stdin.read()))')
echo "SmartMeal · установка подбора обложек на VDS · $rev"
echo 'Введите парольную фразу SSH на Mac и пароль sudo пользователя sergey на VDS.'
exec ssh -t -o StrictHostKeyChecking=yes -o ForwardAgent=no -o ControlPath=none \
    -o ServerAliveInterval=20 -o ServerAliveCountMax=6 smartmeal \
    "sudo -H /bin/bash -c $program smartmeal '$rev' '$hash' '$payload'"
