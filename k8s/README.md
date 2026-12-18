# WorkSphere Kubernetes Deployment

## Prerequisites

- Kubernetes cluster (minikube, kind, EKS, GKE, etc.)
- kubectl configured
- Docker images built and available

## Build Docker Images

```bash
# From the project root:

# 1. Build social-app image
cd social-platform
mvn clean package -DskipTests
docker build -t worksphere/social-app:latest -f Dockerfile .

# 2. Build frontend image
cd social-frontend
npm install && npm run build
docker build -t worksphere/frontend:latest -f Dockerfile .

# 3. Build AOEE images (from setup-aoee.sh)
cd ../../aoee
docker build -t worksphere/aoee-server:latest -f Dockerfile .
docker build -t worksphere/aoee-proxy:latest -f Dockerfile.proxy .

# 4. Build datagen image (for --generate flag)
cd ../social-platform
docker build -t worksphere/datagen:latest -f Dockerfile.datagen .
```

## Deploying to the mp cluster (https://esp.hitorro.com)

`./k8s/deploy.sh` above is the **local-only** path (docker.io images, `imagePullPolicy` was Never). The mp cluster
(microk8s, registry `localhost:32000`) uses three scripts, run on mp2 in this order. The manifests carry
`localhost:32000/worksphere/<name>:GIT_SHA`; `deploy-mp.sh` substitutes the real tag. Nothing is deployed as `:latest`.

1. **Register** (once; rerun to update roles or redirect URIs):
   `CLOUD_STACK_DIR=~/src/cloud-stack scripts/register-access-app.sh [--render]`
   Modelled on Procure's `scripts/register-access-app.sh` and uses the same cloud-stack library (`deploy/lib/oidc.sh`,
   `PUT /v1/access/apps/enterprise-social` through the cloud-stack api pod over ssh; settings from
   `deploy/sites/home.env`). It registers client `enterprise-social` (roles `member`, `admin`, confidential, redirect URI
   `https://esp.hitorro.com/login/oauth2/code/hitorro`) and makes the client secret in this cluster as Secret
   `worksphere/worksphere-access-oidc` (key `client-secret`, never printed); Access receives only its SHA-256.
   `--render` prints the registration and contacts nothing. To rotate: delete that Secret, rerun, restart social-app.
   social-app takes the issuer (`https://auth.hitorro.com`) and client id from its manifest and the secret from that Secret.
2. **Build**: `scripts/build-images-mp.sh` builds social-app, frontend and ws-gateway, tags them with the 12-char git sha
   of HEAD, pushes them, and prints the tag. It refuses a dirty tree.
3. **Deploy**: `scripts/deploy-mp.sh <sha>` checks the images are in the registry and the Secrets have their keys, applies
   social-app, ws-gateway and frontend (the uploads PV/PVC are skipped; no ingress), then waits for the rollouts.

**Scope**: only social-app, frontend and ws-gateway are sha-tagged and deployed by `deploy-mp.sh`.
aoee, datagen, support-bot, slash-commands and spark-consumer still reference `:latest` and are not touched by the
script; they keep running as deployed until they get the same treatment.

**Pod-to-issuer reachability (verify on first deploy)**: social-app fetches OIDC discovery from
`https://auth.hitorro.com` at startup. If pods cannot resolve or reach it (the site env routes it via the proxy IP),
social-app crash-loops: check `kubectl -n worksphere logs deploy/social-app`, then add a `hostAliases` entry or a
back-channel setting to `social-app.yaml`.

**Rollback**: `scripts/deploy-mp.sh <previous-sha>`. The March `:latest` images are still in the registry but are not
OIDC-aware; rolling back to them also brings back the old auth.

**Exposure (decided by Chris, 2026-12-17)**: `esp.hitorro.com` goes behind the cloud-stack proxy like Procure: TLS from
the proxy's wildcard certificate, upstream the existing frontend NodePort **30080** (nginx forwards `/api`, `/oauth2`,
`/login/oauth2`, `/graphql`, `/uploads` to social-app; no new NodePort). `k8s/ingress.yaml` has no host rule, class or
TLS for esp and `deploy-mp.sh` does not apply it. The `esp` inventory stanza and its regeneration are in
`docs/cloud-stack-esp-route.md` (cloud-stack is a separate repo). The app still does its own OIDC sign-in.
Limitation: the frontend nginx does not proxy `/ws`, so the WebSocket gateway is not reachable through this upstream
until a route for it is agreed (no NodePort exists for ws-gateway).

**Proxy identity headers**: social-app only honours `X-Cloudstack-*` headers that come with the proxy's shared secret
(`X-Cloudstack-Proxy-Secret`, constant-time compared); any such header without it, or while `PROXY_AUTH_ENABLED=false`
(the default), is answered 401. The secret is Secret `worksphere-proxy-auth` key `shared-secret` (optional, so old pods
and Secrets keep working):
`kubectl -n worksphere create secret generic worksphere-proxy-auth --from-literal=shared-secret="$(openssl rand -base64 48)"`.
Rotate by replacing the Secret, giving the proxy the new value, and restarting social-app.

**Switch-over (needs Chris; not done by this PR)**: 1. create the proxy secret; 2. merge the cloud-stack `esp` route and
regenerate INFRA_INVENTORY.md; 3. `scripts/register-access-app.sh`; 4. `scripts/build-images-mp.sh` then
`scripts/deploy-mp.sh <sha>`; 5. set `PROXY_AUTH_ENABLED=true` only if the proxy forwards identity headers; 6. verify the
redirect chain from outside the LAN; 7. remove the old microk8s ingress for esp.hitorro.com and repoint DNS.

Tests (no cluster needed): `python3 scripts/tests/test_k8s_manifests.py`, `bash scripts/tests/test_register_access_app.sh`,
`bash scripts/tests/test_build_deploy.sh`.

## Deploy (local)

```bash
# Default: uses ~/data/worksphere
./k8s/deploy.sh

# Deploy and generate test data (200 users, 2K posts, comments, reactions)
./k8s/deploy.sh --generate

# Deploy with large dataset (2K users, 20K posts)
./k8s/deploy.sh --generate-large

# Custom data directory
WORKSPHERE_DATA_DIR=/mnt/storage/worksphere ./k8s/deploy.sh
```

The `WORKSPHERE_DATA_DIR` environment variable controls where persistent data is stored
on the host. It defaults to `$HOME/data/worksphere`. The deploy script creates the
directories automatically.

The `--generate` flag runs a Kubernetes Job after deployment that populates the database
with realistic test data including users, groups, posts, comments, reactions, and
social graph relationships. The first 3 users are admins (password: `password123`).

## Verify

```bash
kubectl -n worksphere get pods
kubectl -n worksphere get services
kubectl -n worksphere logs deployment/social-app --tail=50
```

## Access

Add to /etc/hosts:
```
127.0.0.1 worksphere.local
```

Then visit: http://worksphere.local

## Persistent Data

| Data | Host Path | Purpose |
|------|-----------|---------|
| PostgreSQL | `$WORKSPHERE_DATA_DIR/postgres` | Database files |
| Uploads | `$WORKSPHERE_DATA_DIR/uploads` | User-uploaded images and files |

Both use `hostPath` volumes with `Retain` reclaim policy — data persists across pod restarts and redeployments.

## Services

| Service | Image | Port | Purpose |
|---------|-------|------|---------|
| PostgreSQL | postgres:16 | 5432 | Primary database |
| Redis | redis:7-alpine | 6379 | Caching (L2), Pub/Sub for WebSocket broadcast, feed sorted sets |
| Kafka | bitnami/kafka:3.7 | 9092 | Event streaming (message events, feed fan-out, reactions) |
| OpenSearch | opensearchproject/opensearch:2 | 9200 | Full-text search |
| Ollama | ollama/ollama | 11434 | AI/LLM for Roid bot and summarization |
| AOEE | worksphere/aoee-server + proxy | 50051/8082 | Social graph engine |
| social-app | worksphere/social-app | 8080 | Main API + WebSocket gateway |
| frontend | worksphere/frontend | 80 | React web UI |

## WebSocket

The social-app exposes a STOMP WebSocket endpoint at `/ws` for real-time messaging.
The ingress is configured with WebSocket support (long timeouts, upgrade headers).

## Scaling

```bash
# Scale social-app (stateless, safe to scale)
kubectl -n worksphere scale deployment/social-app --replicas=3

# Scale frontend (stateless)
kubectl -n worksphere scale deployment/frontend --replicas=3

# AOEE and PostgreSQL should remain at 1 replica
```

## Secrets

Real secrets are not committed. Create `k8s/secrets.yaml` (gitignored) from the template before deploying:

```bash
cp k8s/secrets.example.yaml k8s/secrets.yaml   # then replace the REPLACE_ME placeholders
```

- `postgres-password`: Strong random password
- `jwt-secret`: Random string of at least 32 bytes for JWT signing (the apps refuse to start otherwise)

- OIDC client secret: not in `worksphere-secrets`. `scripts/register-access-app.sh` makes Secret `worksphere-access-oidc` (key `client-secret`). Run it **before** rolling out: social-app fails to start without it, on purpose.

Client registration: confidential client, authorization code + PKCE, redirect URI `https://<host>/login/oauth2/code/hitorro`, scopes `openid profile email`, roles `member` and `admin`. The ingress/frontend route `/oauth2` and `/login/oauth2` to social-app and must forward `X-Forwarded-Proto/Host`. Full walkthrough, env var table and design rationale: root `README.md`, section "OIDC sign-in".

For local runs set `SOCIAL_JWT_SECRET` in the environment; use `SPRING_PROFILES_ACTIVE=local-auth` for local password login and the debug auth header (never in production).

## Teardown

```bash
kubectl delete -k k8s/
# Data in your worksphere data directory is preserved (Retain policy)
```
