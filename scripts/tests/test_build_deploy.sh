#!/usr/bin/env bash
# SOCENT-4: build-images-mp.sh and deploy-mp.sh against stubbed docker/mvn/kubectl/curl.
set -uo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); . "$HERE/lib.sh"
REPO=$(cd "$HERE/../.." && pwd)
setup_stubs
stub docker ''; stub mvn ''
stub curl 'exit "${STUB_CURL_RC:-0}"'
stub kubectl 'case "$*" in *"get ingress"*) printf "%s" "${STUB_TLS-}";; *"get secret"*) printf "%s" "${STUB_KEYS-dmFsdWU=}";; *" apply "*) cat >>"$T/applied.yaml";; esac'

# a throwaway clone so we can make it dirty
W=$T/repo; git clone -q "$REPO" "$W" 2>/dev/null; cp -r "$REPO/scripts" "$REPO/k8s" "$W/" 2>/dev/null
( cd "$W" && git -c user.email=t@t -c user.name=t add -A && git -c user.email=t@t -c user.name=t commit -qm t --allow-empty )
SHA=$(git -C "$W" rev-parse --short=12 HEAD)

out=$("$W/scripts/build-images-mp.sh" 2>&1); rc=$?
[ $rc -eq 0 ] && ok "build clean tree exits 0" || fail "build rc=$rc: $out"
log=$(cat "$LOG")
for i in social-app frontend ws-gateway; do
  assert_contains "$log" "docker build -t localhost:32000/worksphere/$i:$SHA" "build tags $i with git sha"
  assert_contains "$log" "docker push localhost:32000/worksphere/$i:$SHA" "push $i"
done
assert_absent "$log" ":latest" "no :latest"
[ "$(tail -1 <<<"$out")" = "$SHA" ] && ok "prints the tag" || fail "tag output"

: >"$LOG"; echo x >"$W/dirty.txt"
out=$("$W/scripts/build-images-mp.sh" 2>&1); rc=$?
[ $rc -ne 0 ] && ok "dirty tree refused" || fail "dirty tree accepted"
assert_absent "$(cat "$LOG")" "docker build" "nothing built when dirty"
rm "$W/dirty.txt"

: >"$LOG"; rm -f "$T/applied.yaml"
out=$("$W/scripts/deploy-mp.sh" "$SHA" 2>&1); rc=$?
[ $rc -eq 0 ] && ok "deploy exits 0" || fail "deploy rc=$rc: $out"
applied=$(cat "$T/applied.yaml")
assert_contains "$applied" "localhost:32000/worksphere/social-app:$SHA" "sha substituted (social-app)"
assert_contains "$applied" "localhost:32000/worksphere/frontend:$SHA" "sha substituted (frontend)"
assert_contains "$applied" "localhost:32000/worksphere/ws-gateway:$SHA" "sha substituted (ws-gateway)"
assert_absent "$applied" "GIT_SHA" "no placeholder left"
assert_absent "$applied" "kind: PersistentVolume" "PV/PVC not re-applied"
assert_absent "$applied" "kind: Ingress" "no ingress applied"
assert_contains "$applied" "nodePort: 30080" "frontend keeps its NodePort (the proxy upstream)"
assert_absent "$applied" "nodePort: 30002" "social-app gets no NodePort on the mp cluster"
[ "$(grep -c 'type: NodePort' <<<"$applied")" = 1 ] && ok "exactly one NodePort Service applied" || fail "NodePort count"
for d in social-app frontend ws-gateway; do
  assert_contains "$(cat "$LOG")" "rollout status deployment/$d" "waits for $d"
done

: >"$LOG"; out=$("$W/scripts/deploy-mp.sh" latest 2>&1); rc=$?
[ $rc -ne 0 ] && ok "rejects non-sha tag" || fail "accepted 'latest'"
out=$(STUB_CURL_RC=22 "$W/scripts/deploy-mp.sh" "$SHA" 2>&1); rc=$?
[ $rc -ne 0 ] && ok "fails when image missing from registry" || fail "missing image accepted"
: >"$LOG"; out=$(STUB_KEYS= "$W/scripts/deploy-mp.sh" "$SHA" 2>&1); rc=$?
[ $rc -ne 0 ] && ok "fails when Secret keys missing" || fail "missing Secret accepted"
assert_absent "$(cat "$LOG")" " apply " "nothing applied without Secret keys"
# no TLS guard any more: a live ingress with TLS does not stop the deploy, and none is queried
: >"$LOG"; rm -f "$T/applied.yaml"; out=$(STUB_TLS='[{"hosts":["esp.hitorro.com"]}]' "$W/scripts/deploy-mp.sh" "$SHA" 2>&1); rc=$?
[ $rc -eq 0 ] && ok "deploy ignores live ingress" || fail "deploy rc=$rc: $out"
assert_absent "$(cat "$LOG")" "get ingress" "ingress not queried"
finish
