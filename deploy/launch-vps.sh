#!/usr/bin/env bash
# Run on the owner's Mac after the catalog-only archive has been uploaded.
set -euo pipefail
cd "$(dirname "$0")/.."
archive=${1:?Usage: bash deploy/launch-vps.sh data/vds-.../release.tar COMMIT}
revision=$(git rev-parse --verify "${2:?Expected release commit}^{commit}")
digest=$(shasum -a 256 < "$archive" | cut -d' ' -f1)
[[ $digest =~ ^[0-9a-f]{64}$ && $revision =~ ^[0-9a-f]{40}$ ]]

running=$(docker ps --filter label=com.docker.compose.service=application \
    --format '{{.Label "com.docker.compose.project"}}')
if grep -Eq '^smartmeal(-wolt-pilot)?$' <<<"$running"; then
    echo "Stop the Mac SmartMeal application before activating the server." >&2
    exit 1
fi

# The login shell opens the file. Only a verified copy is extracted as root.
# Pass the reviewed script from this checkout, never execute a script from ~/transfer.
program=$(python3 -c 'import shlex, sys; print(shlex.quote(sys.stdin.read()))' < deploy/first-start.sh)
echo "smartmeal.io · $revision · $digest"
ssh -t -o StrictHostKeyChecking=yes -o ForwardAgent=no -o ControlPath=none \
    -o ServerAliveInterval=20 -o ServerAliveCountMax=6 smartmeal \
    "sudo -H /bin/bash -c $program smartmeal '$revision' '$digest' < ~/transfer/smartmeal-$digest.tar"
