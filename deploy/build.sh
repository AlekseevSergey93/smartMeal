#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${SMARTMEAL_REGISTRY:?Expected image prefix}"
: "${SMARTMEAL_RELEASE:?Expected git SHA}"
[[ $SMARTMEAL_RELEASE =~ ^[0-9a-f]{40}$ ]]
build_image() {
    docker build -f "deploy/$1.Dockerfile" \
        --label "org.opencontainers.image.revision=$SMARTMEAL_RELEASE" \
        --label "org.opencontainers.image.source=https://github.com/${GITHUB_REPOSITORY:-AlekseevSergey93/smartMeal}" \
        -t "$SMARTMEAL_REGISTRY-$2:$SMARTMEAL_RELEASE" .
}
build_image application app
build_image web web
