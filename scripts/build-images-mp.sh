#!/usr/bin/env bash
# Build the WorkSphere app images (social-app, frontend, ws-gateway), tag them with the
# 12-char git sha of HEAD (never :latest) and push to the mp cluster registry.
#
#   scripts/build-images-mp.sh        # prints the tag; then: scripts/deploy-mp.sh <tag>
#
# Refuses a dirty working tree so a tag always names exactly one source state.
# Env: REGISTRY (default localhost:32000), DOCKER, MVN.
set -euo pipefail

REGISTRY=${REGISTRY:-localhost:32000}
DOCKER=${DOCKER:-docker}
MVN=${MVN:-mvn}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"

if [ -n "$(git status --porcelain)" ]; then
  echo "working tree is dirty; commit or stash first (a sha tag must name one source state)" >&2
  exit 1
fi
SHA=$(git rev-parse --short=12 HEAD)

# social-app's Dockerfile copies the prebuilt jar; frontend and ws-gateway build in Docker.
# Tests run here by default (the repo has no CI); SKIP_TESTS=1 only after "mvn verify" passed on this sha.
skip=(); [ "${SKIP_TESTS:-0}" = 1 ] && skip=(-DskipTests)
(cd social-platform && "$MVN" -B "${skip[@]}" package -pl social-app -am)

build() { # name context dockerfile
  "$DOCKER" build -t "${REGISTRY}/worksphere/$1:${SHA}" -f "$3" "$2"
  "$DOCKER" push "${REGISTRY}/worksphere/$1:${SHA}"
}
build social-app social-platform social-platform/Dockerfile
build frontend social-platform/social-frontend social-platform/social-frontend/Dockerfile
build ws-gateway social-platform/ws-gateway social-platform/ws-gateway/Dockerfile

echo "$SHA"
