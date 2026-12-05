#!/usr/bin/env bash
# SOCENT-4: register-access-app.sh against stubbed curl/kubectl.
set -uo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); . "$HERE/lib.sh"
SCRIPT=$HERE/../register-access-app.sh
setup_stubs
export ACCESS_ADMIN_TOKEN=tok-abc123

# curl stub: copies the request body file and stdin config, answers 200
stub curl 'for a in "$@"; do [ "${prev:-}" = "--data-binary" ] && cp "${a#@}" "$T/body.json"; [ "${prev:-}" = "-o" ] && echo "{}" >"$a"; prev=$a; done; cat >"$T/curlcfg"; printf 200'
# kubectl stub: "get secret" answers from STUB_HAVE; patch captures stdin
stub kubectl 'case "$*" in *"get secret"*"oidc-client-secret"*) printf "%s" "${STUB_HAVE:-}";; *"get secret"*) echo exists;; *patch*) cat >"$T/patch.json";; esac'

# 1. first run
out=$("$SCRIPT" 2>&1); rc=$?
[ $rc -eq 0 ] && ok "first run exits 0" || fail "first run exit $rc: $out"
body=$(cat "$T/body.json")
assert_contains "$body" '"client_id":"enterprise-social"' "client id"
assert_contains "$body" '"member"' "role member"
assert_contains "$body" '"admin"' "role admin"
assert_contains "$body" 'https://esp.hitorro.com/login/oauth2/code/hitorro' "redirect URI"
assert_contains "$body" '"pkce":"S256"' "PKCE required"
assert_contains "$body" '"secret_sha256":"' "sends hash"
patch=$(cat "$T/patch.json")
secret=$(sed -E 's/.*"oidc-client-secret":"([^"]+)".*/\1/' <<<"$patch")
[ ${#secret} -ge 32 ] && ok "secret generated (len ${#secret})" || fail "secret too short"
assert_absent "$body" "$secret" "plaintext secret not sent to Access"
want=$(printf %s "$secret" | sha256sum | cut -d' ' -f1)
assert_contains "$body" "$want" "hash is SHA-256 of the stored secret"
assert_contains "$(cat "$LOG")" "-n worksphere" "kubectl uses worksphere namespace"
assert_contains "$patch" '"oidc-client-id":"enterprise-social"' "secret has client id"
assert_contains "$patch" '"oidc-issuer-uri":"https://auth.hitorro.com"' "secret has issuer"
assert_absent "$out" "$secret" "secret not printed"
assert_absent "$(cat "$LOG")" "$secret" "secret not in any command line"
assert_absent "$(cat "$LOG")" "tok-abc123" "admin token not in command line"
assert_contains "$(cat "$T/curlcfg")" "tok-abc123" "admin token passed via stdin config"

# 2. idempotent
: >"$LOG"; rm -f "$T/body.json"; out=$(STUB_HAVE=c2VjcmV0 "$SCRIPT" 2>&1)
[ ! -e "$T/body.json" ] && ok "no re-registration without --rotate" || fail "re-registered"
assert_contains "$out" "already" "says already registered"

# 3. rotate
STUB_HAVE=c2VjcmV0 "$SCRIPT" --rotate >/dev/null 2>&1
[ -e "$T/body.json" ] && ok "--rotate re-registers" || fail "--rotate did nothing"

# 4. dry run
: >"$LOG"; rm -f "$T/body.json" "$T/patch.json"; out=$("$SCRIPT" --dry-run 2>&1)
[ ! -e "$T/body.json" ] && [ ! -e "$T/patch.json" ] && ok "dry-run changes nothing" || fail "dry-run wrote"
assert_contains "$out" "enterprise-social" "dry-run prints the request"

# 5. missing token
out=$(env -u ACCESS_ADMIN_TOKEN "$SCRIPT" 2>&1); rc=$?
[ $rc -ne 0 ] && ok "fails without ACCESS_ADMIN_TOKEN" || fail "no token accepted"
finish
