#!/usr/bin/env bash
# SOCENT-4: register-access-app.sh against a stubbed cloud-stack deploy/lib/oidc.sh (the real library
# is cloud-stack's; here its three functions just record how the script calls them).
set -uo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); . "$HERE/lib.sh"
SCRIPT=$HERE/../register-access-app.sh
setup_stubs
CS=$T/cloud-stack; mkdir -p "$CS/deploy/lib" "$CS/deploy/sites"
cat >"$CS/deploy/lib/oidc.sh" <<'LIB'
oidc_settings() { OIDC_ZONE=hitorro.com; OIDC_ISSUER=https://auth.hitorro.com; }
oidc_client_secret() { echo "oidc_client_secret $1 $2" >>"$LOG"; }
oidc_register_app() { echo "oidc_register_app $1 $2 $3" >>"$LOG"; printf '%s' "$4" >"$T/registration.json"; }
LIB
export CLOUD_STACK_DIR=$CS

# 1. render prints the registration and contacts nothing
out=$("$SCRIPT" --render 2>&1); rc=$?
[ $rc -eq 0 ] && ok "--render exits 0" || fail "--render exit $rc: $out"
python3 -c 'import json,sys; d=json.loads(sys.argv[1]); assert d["roles"]==["member","admin"]; assert d["redirectUris"]==["https://esp.hitorro.com/login/oauth2/code/hitorro"]; assert d["public"] is False; assert d["routes"]==["esp.hitorro.com"]; assert "secretSha256" not in d' "$out" \
  && ok "render: roles member+admin, redirect URI, proxy route, confidential, no hash" || fail "render JSON wrong: $out"
[ ! -s "$LOG" ] && ok "--render calls nothing" || fail "--render called: $(cat "$LOG")"

# 2. real run: secret made in the worksphere namespace first, then registered as enterprise-social
: >"$LOG"; out=$("$SCRIPT" 2>&1); rc=$?
[ $rc -eq 0 ] && ok "run exits 0" || fail "run exit $rc: $out"
assert_contains "$(sed -n 1p "$LOG")" "oidc_client_secret worksphere worksphere-access-oidc" "secret made first, in worksphere"
assert_contains "$(sed -n 2p "$LOG")" "oidc_register_app worksphere worksphere-access-oidc enterprise-social" "registered as enterprise-social"
assert_contains "$(cat "$T/registration.json")" '"redirectUris":["https://esp.hitorro.com/login/oauth2/code/hitorro"]' "redirect URI sent"

# 3. REGISTRATION_ID and APP_HOST feed the redirect URI
out=$(REGISTRATION_ID=other APP_HOST=x.example.com "$SCRIPT" --render)
assert_contains "$out" "https://x.example.com/login/oauth2/code/other" "redirect URI follows env"

# 4. no cloud-stack checkout: refuse
out=$(env -u CLOUD_STACK_DIR "$SCRIPT" 2>&1); rc=$?
[ $rc -ne 0 ] && ok "fails without CLOUD_STACK_DIR" || fail "no CLOUD_STACK_DIR accepted"
assert_contains "$out" "CLOUD_STACK_DIR" "says what to set"

# 5. unknown argument refused
"$SCRIPT" --bogus >/dev/null 2>&1 && fail "unknown arg accepted" || ok "unknown arg refused"
finish
