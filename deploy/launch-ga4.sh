#!/usr/bin/env bash
# Run from the owner's Mac. Change the analytics banner without restarting the site.
set -euo pipefail
case ${1:-} in
    enable|disable) ;;
    *) echo "Usage: bash deploy/launch-ga4.sh enable|disable" >&2; exit 2 ;;
esac

program=$(python3 -c 'import shlex, sys; print(shlex.quote(sys.stdin.read()))' <<'SERVER'
set -euo pipefail
cd /opt/smartmeal
umask 077
exec 9>data/operation.lock
flock -w 30 9 || { echo "Another deployment or import is running" >&2; exit 1; }
[[ ! -e data/deploy.pending ]] || { echo "Deployment pending" >&2; exit 1; }

settings=data/publication-settings.json
site=data/publication
source_file=$settings
if [[ ! -e $settings ]]; then source_file=deploy/publication-settings.example.json; fi
mode=''
if [[ $1 == enable ]]; then mode=local; fi
work=$(mktemp -d data/ga4.XXXXXXXX)
trap 'rm -f "$work/settings.json" "$work/publication.json" "$work/ads.txt"; rmdir "$work"' EXIT

# Never replace Google CMP, a different stream, or advertising settings.
jq -e --arg mode "$mode" --arg stream G-ZBBCR70KVF --slurpfile live "$site/publication.json" '
    def compatible:
        (.cmp == "" or .cmp == "local") and (.analytics == "" or .analytics == $stream)
        and .ads.enabled == false;
    if compatible and ($live[0] | compatible) and .ads == $live[0].ads
    then .cmp = $mode | .analytics = $stream
    else error("Review current consent, GA4 and ad settings before changing them") end
' "$source_file" > "$work/settings.json"

# Stage the public fields with the installed publisher. Keep ads.txt untouched.
python3 deploy/publication-config.py "$work/settings.json" --directory "$work"
cmp "$work/ads.txt" "$site/ads.txt"
mv -T "$work/settings.json" "$settings"
mv -T "$work/publication.json" "$site/publication.json"
cat "$site/publication.json"
SERVER
)
exec ssh -t -o StrictHostKeyChecking=yes -o ForwardAgent=no -o ControlPath=none smartmeal \
    "sudo -H /bin/bash -c $program smartmeal-ga4 $1"
