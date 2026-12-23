#!/usr/bin/env bash
# On the Mac, after uploading the Git archive. The VPS prompts for sudo on its TTY.
set -euo pipefail
cd "$(dirname "$0")/.."
revision=$(git rev-parse --verify "${1:?Usage: bash deploy/init-vps.sh COMMIT}^{commit}")
digest=$(git archive --format=tar.gz "$revision" compose.vps.yml docker-compose.monitoring.yml deploy monitoring |
    shasum -a 256 | cut -d" " -f1)
[[ $digest =~ ^[0-9a-f]{64}$ ]]
echo "smartmeal · $revision · PostgreSQL + Redis"

# Only the unprivileged shell opens the uploaded file. Verify a private copy before extraction.
program=$(python3 -c 'import shlex, sys; print(shlex.quote(sys.stdin.read()))' <<'SERVER'
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
exec 9>/run/smartmeal-init.lock
flock -n 9 || { echo "Another initialization is running" >&2; exit 1; }
archive=$(mktemp)
trap 'rm -f -- "$archive"' EXIT
cat > "$archive"
echo "$1  $archive" | sha256sum -c -

sshd -t
sshd -T | grep -E '^(allowusers|authenticationmethods|permitrootlogin|passwordauthentication|kbdinteractiveauthentication|permitopen) '
ufw status verbose
docker version --format 'Docker Engine {{.Server.Version}}'
docker compose version

dir=/opt/smartmeal
if [[ ! -e $dir && ! -L $dir ]]; then mkdir -m 755 "$dir"; fi
[[ ! -L $dir && $(stat -c '%u:%g:%a' "$dir") = 0:0:755 ]] ||
    { echo "Expected a root-owned directory with mode 755: $dir" >&2; exit 1; }
cd "$dir"
existing=$(find . -mindepth 1 -maxdepth 1 -print -quit)
containers=$(docker ps -aq --filter label=com.docker.compose.project=smartmeal-vps)
volumes=$(docker volume ls -q --filter 'name=^smartmeal-vps_(postgres|redis)_data$')
if [[ -n $existing || -n $containers || -n $volumes ]]; then
    echo "Existing SmartMeal files, containers or volumes. Check the installation before continuing." >&2
    exit 1
fi

umask 022
tar --no-same-owner -xzf "$archive"
bash deploy/init.sh
compose() { bash deploy/sm.sh compose "$@"; }
compose config --quiet
compose up -d --wait --wait-timeout 180 postgres redis
compose exec -T postgres psql -XAt -U smart_meal -d smart_meal -c 'SELECT current_database(), current_user'
compose exec -T redis redis-cli ping
compose ps
SERVER
)
ssh -t -o StrictHostKeyChecking=yes -o ForwardAgent=no -o ControlPath=none smartmeal \
    "sudo -H /bin/bash -c $program smartmeal '$digest' < ~/transfer/smartmeal-deploy.tar.gz"
