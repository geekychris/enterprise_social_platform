#!/usr/bin/env bash
# Registers WorkSphere as an app (OIDC client "enterprise-social") with the site's Access console, and
# makes the client secret in THIS cluster (Secret worksphere/worksphere-access-oidc, key client-secret).
# Only the secret's SHA-256 leaves the cluster (cloud-stack deploy/lib/oidc.sh; docs/ACCESS.md, "The
# client model"). Modelled on Procure's scripts/register-access-app.sh and uses the same cloud-stack library.
# Idempotent: the secret is made once; rerunning updates the registration (roles, redirect URIs), and a
# registration that failed after the secret was made is simply repeated with the same secret.
#
#   CLOUD_STACK_DIR=~/src/cloud-stack scripts/register-access-app.sh [--render]
#
# Run where kubectl points at the mp cluster (or on an mp node) and where ssh to the site's cloud-stack
# host works (OIDC_CLOUDSTACK_SSH in cloud-stack deploy/sites/home.env). --render prints the registration
# JSON and contacts nothing. Roles: member, admin. esp.hitorro.com is behind the cloud-stack proxy (the
# esp route in cloud-stack's infra/inventory.yaml, docs/cloud-stack-esp-route.md); the app still does its own
# OIDC sign-in, so the registration lists the route for the host and a grant for the app admits the person at
# login, token exchange and userinfo. DO NOT RUN until Chris switches over (SOCENT-4). To rotate the secret: delete Secret
# worksphere/worksphere-access-oidc, rerun this script, then restart social-app.
# REGISTRATION_ID must match spring.security.oauth2.client.registration.<id> in application.yml.
set -euo pipefail
set +x
NS=${NAMESPACE:-worksphere}
SECRET=${WORKSPHERE_ACCESS_SECRET:-worksphere-access-oidc}
CLIENT_ID=enterprise-social
APP_HOST=${APP_HOST:-esp.hitorro.com}
# The cloud-stack proxy route serving the app (proxyRoutes name in infra/inventory.yaml): Access lists
# route NAMES here (docs/ACCESS.md, "routes"), so a grant for the app admits the person to that route too.
ROUTE=${ROUTE:-esp}
REGISTRATION_ID=${REGISTRATION_ID:-hitorro}
SITE=${CLOUDSTACK_SITE:-home}

die() { echo "[register-access-app] $*" >&2; exit 1; }
app_die() { die "$@"; }

CS=${CLOUD_STACK_DIR:-}
[ -n "$CS" ] && [ -f "$CS/deploy/lib/oidc.sh" ] || die "set CLOUD_STACK_DIR to a cloud-stack checkout (needs deploy/lib/oidc.sh)"
# shellcheck disable=SC1090
[ -f "$CS/deploy/sites/$SITE.env" ] && . "$CS/deploy/sites/$SITE.env"
# shellcheck disable=SC2034  # read by oidc.sh
APP_SITE=$SITE
# oidc.sh runs "on data": here the data host is this machine (kubectl on the mp cluster).
# shellcheck disable=SC2034  # read by oidc.sh
if command -v kubectl >/dev/null; then DATA_KUBECTL=kubectl; else DATA_KUBECTL="microk8s kubectl"; fi
# shellcheck disable=SC2034
APP_HOST_DATA=localhost
on() { shift; bash -c "$1"; }
# shellcheck disable=SC1091
. "$CS/deploy/lib/oidc.sh"
oidc_settings

REDIRECT_URI="https://${APP_HOST}/login/oauth2/code/${REGISTRATION_ID}"
JSON=$(printf '{"name":"Hitorro WorkSphere","roles":["member","admin"],"routes":["%s"],"redirectUris":["%s"],"postLogoutRedirectUris":["https://%s/"],"public":false}' \
  "$ROUTE" "$REDIRECT_URI" "$APP_HOST")

if [ "${1:-}" = --render ]; then echo "$JSON"; exit 0; fi
[ $# -eq 0 ] || die "usage: $0 [--render]"
# Make the client secret here from a 0600 temp file (--from-file: the value is never on a command line,
# printed or in a last-applied annotation). oidc_client_secret then finds it and leaves it alone.
K=$DATA_KUBECTL
$K create namespace "$NS" --dry-run=client -o yaml | $K apply -f - >/dev/null
if ! $K -n "$NS" get secret "$SECRET" >/dev/null 2>&1; then
  tmp=$(umask 077; mktemp -d)
  trap 'rm -rf "$tmp"' EXIT
  (umask 077; openssl rand -base64 32 | tr '+/' '-_' | tr -d '=\n' >"$tmp/client-secret")
  $K -n "$NS" create secret generic "$SECRET" --from-file=client-secret="$tmp/client-secret" >/dev/null
  rm -rf "$tmp"
  echo "  made the client secret $NS/$SECRET (not shown)"
fi
oidc_client_secret "$NS" "$SECRET"
oidc_register_app "$NS" "$SECRET" "$CLIENT_ID" "$JSON"
echo "Done. Next: scripts/build-images-mp.sh, then scripts/deploy-mp.sh <sha> (social-app reads Secret $NS/$SECRET)."
