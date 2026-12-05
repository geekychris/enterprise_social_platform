#!/usr/bin/env bash
# Deploy sha-tagged WorkSphere images to the mp cluster (namespace worksphere).
#
#   scripts/deploy-mp.sh <12-char-sha>        # roll forward, or back to an earlier sha
#
# Needs: images pushed by build-images-mp.sh, and Secret worksphere-secrets with the OIDC
# keys from register-access-app.sh (social-app refuses to start without them, by design).
# Applies only social-app, frontend, ws-gateway and the ingress. The uploads PV/PVC are
# skipped: they already exist and a PV's hostPath is host-specific and immutable.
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

for key in oidc-issuer-uri oidc-client-id oidc-client-secret jwt-secret postgres-password; do
  v=$(kubectl -n "$NAMESPACE" get secret worksphere-secrets -o "jsonpath={.data['${key}']}" 2>/dev/null || true)
  [ -n "$v" ] || { echo "Secret ${NAMESPACE}/worksphere-secrets lacks key ${key}; run scripts/register-access-app.sh" >&2; exit 1; }
done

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
