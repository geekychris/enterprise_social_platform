#!/usr/bin/env bash
# Deploy sha-tagged WorkSphere images to the mp cluster (namespace worksphere).
#
#   scripts/deploy-mp.sh <12-char-sha>        # roll forward, or back to an earlier sha
#
# Needs: images pushed by build-images-mp.sh, and Secret worksphere-access-oidc
# (key client-secret) from register-access-app.sh (social-app refuses to start without them, by design).
# Applies Redis (k8s/redis.yaml: a cache and pub/sub, ClusterIP, NetworkPolicy, no persistence), then social-app,
# frontend and ws-gateway. social-app's Kafka is the SaaS pack's broker on the mp cluster (KAFKA_SERVERS_MP), whose
# topics scripts/create-kafka-topics-mp.sh makes (checked here; auto-create is off there).
# The uploads PV/PVC are skipped: they already exist and a PV's hostPath is host-specific and immutable.
# No ingress is applied: esp.hitorro.com is served by the cloud-stack proxy (TLS from its wildcard certificate) -> frontend NodePort 30080
# (externalTrafficPolicy Local), the app's only NodePort on the mp cluster: social-app's Service is
# applied as ClusterIP here (its 30002 is for local devportal use). See docs/cloud-stack-esp-route.md.
# The March microk8s ingress (worksphere-ingress) is not touched; k8s/README.md says when to delete it.
# Env: REGISTRY (localhost:32000), NAMESPACE (worksphere), ROLLOUT_TIMEOUT (300s),
#      KAFKA_SERVERS_MP (kafka.saaspack.svc.cluster.local:29092, the broker's in-cluster listener).
set -euo pipefail

SHA=${1:-}
[[ $SHA =~ ^[0-9a-f]{12}$ ]] || { echo "usage: $0 <12-char git sha>  (never 'latest')" >&2; exit 2; }
REGISTRY=${REGISTRY:-localhost:32000}
NAMESPACE=${NAMESPACE:-worksphere}
ROLLOUT_TIMEOUT=${ROLLOUT_TIMEOUT:-300s}
KAFKA_SERVERS_MP=${KAFKA_SERVERS_MP:-kafka.saaspack.svc.cluster.local:29092}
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
"$(dirname "$0")/create-kafka-topics-mp.sh" --check

render() { # drop PV/PVC documents, substitute the sha; only frontend keeps its NodePort
  awk -v RS='\n---\n' -v ORS='\n---\n' '!/(^|\n)kind: PersistentVolume(Claim)?(\n|$)/' "$1" |
    sed "s/:GIT_SHA\$/:${SHA}/" |
    if [ "$(basename "$1")" = frontend.yaml ]; then cat; else sed -E '/^  type: NodePort$/d; /^ +nodePort: [0-9]+$/d'; fi |
    if [ "$(basename "$1")" = social-app.yaml ]; then sed "s#value: \"kafka:9092\"#value: \"${KAFKA_SERVERS_MP}\"#"; else cat; fi
}
render "${K8S}/redis.yaml" | kubectl -n "$NAMESPACE" apply -f -
kubectl -n "$NAMESPACE" rollout status deployment/redis --timeout="$ROLLOUT_TIMEOUT"
for f in social-app ws-gateway frontend; do
  render "${K8S}/${f}.yaml" | kubectl -n "$NAMESPACE" apply -f -
done

for d in social-app ws-gateway frontend; do
  kubectl -n "$NAMESPACE" rollout status "deployment/${d}" --timeout="$ROLLOUT_TIMEOUT"
done
kubectl -n "$NAMESPACE" get deploy social-app ws-gateway frontend \
  -o 'custom-columns=NAME:.metadata.name,IMAGE:.spec.template.spec.containers[0].image'
