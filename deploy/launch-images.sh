#!/usr/bin/env bash
# Run from the Mac once main has been released. Only ship the reviewed, tracked server files.
set -euo pipefail
cd "$(dirname "$0")/.."
git fetch origin main
revision=$(git rev-parse --verify origin/main)
files=(deploy/images.sh deploy/smartmeal-images.service deploy/smartmeal-images.timer
    monitoring/grant.sh monitoring/grafana/dashboards/images.json
    monitoring/grafana/provisioning/alerting/images.yml monitoring/grafana/telegram{,-route}.yml)
git cat-file -e "$revision:deploy/install-images.sh" || { echo "Merge the images PR first" >&2; exit 1; }
payload=$(git archive --format=tar.gz "$revision" "${files[@]}" | base64 | tr -d '\n')
digest=$(printf '%s' "$payload" | shasum -a 256 | cut -d' ' -f1)
[[ $digest =~ ^[0-9a-f]{64}$ && $payload =~ ^[A-Za-z0-9+/=]+$ ]]
program=$(git show "$revision:deploy/install-images.sh" |
    python3 -c 'import shlex, sys; print(shlex.quote(sys.stdin.read()))')
echo "SmartMeal covers · $revision"
ssh -t -o StrictHostKeyChecking=yes -o ForwardAgent=no -o ControlPath=none \
    -o ServerAliveInterval=20 -o ServerAliveCountMax=6 smartmeal \
    "sudo -H /bin/bash -c $program smartmeal '$digest' '$payload'"
