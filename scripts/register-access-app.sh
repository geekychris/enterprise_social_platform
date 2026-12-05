#!/usr/bin/env bash
# Register WorkSphere (client "enterprise-social") in the site's Access console and store
# the OIDC settings in the worksphere-secrets Secret (keys oidc-issuer-uri, oidc-client-id,
# oidc-client-secret). The client secret is generated here; only its SHA-256 goes to Access.
#
#   ACCESS_ADMIN_TOKEN=... scripts/register-access-app.sh [--dry-run] [--rotate]
#
# Env: ACCESS_URL (default https://auth.hitorro.com), ACCESS_ADMIN_TOKEN (required),
#      APP_HOST (default esp.hitorro.com), REGISTRATION_ID (default hitorro, must match
#      spring.security.oauth2.client.registration.* in application.yml), NAMESPACE (worksphere).
set -euo pipefail

ACCESS_URL=${ACCESS_URL:-https://auth.hitorro.com}
APP_HOST=${APP_HOST:-esp.hitorro.com}
REGISTRATION_ID=${REGISTRATION_ID:-hitorro}
NAMESPACE=${NAMESPACE:-worksphere}
SECRET_NAME=worksphere-secrets
CLIENT_ID=enterprise-social
REDIRECT_URI="https://${APP_HOST}/login/oauth2/code/${REGISTRATION_ID}"

DRY=0 ROTATE=0
for a in "$@"; do
  case $a in
    --dry-run) DRY=1 ;;
    --rotate) ROTATE=1 ;;
    -h|--help) sed -n '2,10p' "$0"; exit 0 ;;
    *) echo "unknown argument: $a" >&2; exit 2 ;;
  esac
done

request_body() { # $1 = secret sha256
  printf '{"client_id":"%s","name":"WorkSphere","confidential":true,"pkce":"S256","grant_types":["authorization_code"],"redirect_uris":["%s"],"scopes":["openid","profile","email"],"roles":["member","admin"],"secret_sha256":"%s"}' \
    "$CLIENT_ID" "$REDIRECT_URI" "$1"
}

if [ "$DRY" = 1 ]; then
  echo "would PUT ${ACCESS_URL}/api/admin/clients/${CLIENT_ID}:"
  request_body "<sha256 of a freshly generated secret>"; echo
  echo "would patch Secret ${NAMESPACE}/${SECRET_NAME} keys oidc-issuer-uri, oidc-client-id, oidc-client-secret"
  exit 0
fi

: "${ACCESS_ADMIN_TOKEN:?set ACCESS_ADMIN_TOKEN (Access console admin token)}"

kubectl -n "$NAMESPACE" get secret "$SECRET_NAME" >/dev/null ||
  { echo "Secret ${NAMESPACE}/${SECRET_NAME} not found: create it (postgres-password, jwt-secret) first" >&2; exit 1; }

have=$(kubectl -n "$NAMESPACE" get secret "$SECRET_NAME" -o "jsonpath={.data['oidc-client-secret']}")
if [ -n "$have" ] && [ "$ROTATE" = 0 ]; then
  echo "client ${CLIENT_ID} already registered (Secret has oidc-client-secret); use --rotate to replace it"
  exit 0
fi

secret=$(openssl rand -base64 48 | tr -d '=+/\n')
hash=$(printf %s "$secret" | sha256sum | cut -d' ' -f1)

body=$(mktemp); resp=$(mktemp); trap 'rm -f "$body" "$resp"' EXIT
request_body "$hash" >"$body"
# token via stdin config so it never shows in the process list
code=$(printf 'header = "Authorization: Bearer %s"\n' "$ACCESS_ADMIN_TOKEN" |
  curl -sS -K - -X PUT -H 'Content-Type: application/json' --data-binary "@$body" \
    -o "$resp" -w '%{http_code}' "${ACCESS_URL}/api/admin/clients/${CLIENT_ID}")
case $code in
  200|201|204) ;;
  *) echo "Access console returned HTTP $code: $(head -c 300 "$resp")" >&2; exit 1 ;;
esac

# store only after Access accepted the hash; a failure here means re-run with --rotate
printf '{"stringData":{"oidc-issuer-uri":"%s","oidc-client-id":"%s","oidc-client-secret":"%s"}}' \
  "$ACCESS_URL" "$CLIENT_ID" "$secret" |
  kubectl -n "$NAMESPACE" patch secret "$SECRET_NAME" --type merge --patch-file /dev/stdin >/dev/null

echo "registered ${CLIENT_ID} (redirect ${REDIRECT_URI}); Secret ${NAMESPACE}/${SECRET_NAME} updated"
