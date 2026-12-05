#!/usr/bin/env bash
# Deploy sha-tagged WorkSphere images to the mp cluster (namespace worksphere).
#
#   scripts/deploy-mp.sh <12-char-sha>        # roll forward, or back to an earlier sha
#
# Needs: images pushed by build-images-mp.sh, and Secret worksphere-access-oidc
# (key client-secret) from register-access-app.sh (social-app refuses to start without them, by design).
# Applies only social-app, frontend, ws-gateway and the ingress. The uploads PV/PVC are
# skipped: they already exist and a PV's hostPath is host-specific and immutable.
# Refuses to run if the live ingress has TLS that k8s/ingress.yaml lacks (ALLOW_TLS_DROP=1 overrides).
# Env: REGISTRY (localhost:32000), NAMESPACE (worksphere), ROLLOUT_TIMEOUT (300s).
set -euo pipefail

SHA=${1:-}
[[ $SHA =~ ^[0-9a-f]{12}$ ]] || { echo "usage: $0 <12-char git sha>  (never 'latest')" >&2; exit 2; }
REGISTRY=${REGISTRY:-localhost:32000}
NAMESPACE=${NAMESPACE:-worksphere}
ROLLOUT_TIMEOUT=${ROLLOUT_TIMEOUT:-300s}
K8S=$(cd "$(dirname "$0")/../k8s" && pwd)

for img in social-app frontend ws-gateway; do
  curl -fsS -o /dev/null -H 'Accept: application/vnd.docker.distribution.manifest.v2+json' \
    "http://${REGISTRY}/v2/worksphere/${img}/manifests/${SHA}" ||
    { echo "image worksphere/${img}:${SHA} not in ${REGISTRY}; run scripts/build-images-mp.sh" >&2; exit 1; }
done

check_key() { # secret key
  v=$(kubectl -n "$NAMESPACE" get secret "$1" -o "jsonpath={.data['$2']}" 2>/dev/null || true)
  [ -n "$v" ] || { echo "Secret ${NAMESPACE}/$1 lacks key $2; $3" >&2; exit 1; }
}
check_key worksphere-access-oidc client-secret "run scripts/register-access-app.sh"
check_key worksphere-secrets jwt-secret "see k8s/README.md, Secrets"
check_key worksphere-secrets postgres-password "see k8s/README.md, Secrets"

# The ingress is applied wholesale: refuse to drop a TLS block the live one has (OIDC redirect URIs are https).
live_tls=$(kubectl -n "$NAMESPACE" get ingress worksphere-ingress -o 'jsonpath={.spec.tls}' 2>/dev/null || true)
if [ -n "$live_tls" ] && ! grep -q '^  tls:' "${K8S}/ingress.yaml" && [ "${ALLOW_TLS_DROP:-0}" != 1 ]; then
  echo "live ingress terminates TLS ($live_tls) but k8s/ingress.yaml has no tls block: copy it from" >&2
  echo "  kubectl -n ${NAMESPACE} get ingress worksphere-ingress -o yaml   (or set ALLOW_TLS_DROP=1)" >&2
  exit 1
fi

render() { # drop PV/PVC documents, substitute the sha
  awk -v RS='\n---\n' -v ORS='\n---\n' '!/^kind: PersistentVolume/ && !/\nkind: PersistentVolume/' "$1" |
    sed "s/:GIT_SHA\$/:${SHA}/"
}
for f in social-app ws-gateway frontend ingress; do
  render "${K8S}/${f}.yaml" | kubectl -n "$NAMESPACE" apply -f -
done

for d in social-app ws-gateway frontend; do
  kubectl -n "$NAMESPACE" rollout status "deployment/${d}" --timeout="$ROLLOUT_TIMEOUT"
done
kubectl -n "$NAMESPACE" get deploy social-app ws-gateway frontend \
  -o 'custom-columns=NAME:.metadata.name,IMAGE:.spec.template.spec.containers[0].image'
