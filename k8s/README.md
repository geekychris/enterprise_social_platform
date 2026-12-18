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
3. **Kafka topics** (once): `scripts/create-kafka-topics-mp.sh` makes WorkSphere's 14 topics on the SaaS pack's Kafka
   (namespace saaspack, auto-create off; 4 partitions, replication 1, 30-day retention). social-app reaches it at
   `kafka.saaspack.svc.cluster.local:29092` (the in-cluster listener; `deploy-mp.sh` sets `KAFKA_SERVERS`).
4. **Deploy**: `scripts/deploy-mp.sh <sha>` checks the images are in the registry, the Secrets have their keys and the
   Kafka topics exist, applies Redis (`k8s/redis.yaml`) and then social-app, ws-gateway and frontend (the uploads PV/PVC
   are skipped; no ingress), then waits for the rollouts.

**Redis** is a cache and a pub/sub bus (L2 cache, precomputed feeds with a Postgres fallback, WebSocket broadcast), so it
keeps nothing: no AOF or snapshots, emptyDir, `allkeys-lru`. ClusterIP only, pinned `redis:7.4.2-alpine`, non-root, and
a NetworkPolicy (`redis-from-app`) that admits only social-app and ws-gateway pods. A restart costs a cold cache.

**Scope**: only social-app, frontend and ws-gateway are sha-tagged and deployed by `deploy-mp.sh` (plus Redis, pinned).
aoee, datagen, support-bot, slash-commands and spark-consumer still reference `:latest` and are not touched by the
script; they keep running as deployed until they get the same treatment.

**Rollback**: `scripts/deploy-mp.sh <previous-sha>`. The March `:latest` images are still in the registry but are not
OIDC-aware; rolling back to them also brings back the old auth.

**Exposure (decided by Chris, 2026-12-17)**: `esp.hitorro.com` goes behind the cloud-stack proxy like Procure
(`exposure: login` route `esp`, TLS from the proxy's wildcard certificate), and the app still does its own OIDC
sign-in. The upstream is the frontend NodePort **30080** (`externalTrafficPolicy: Local`), the app's only NodePort
on the mp cluster: nginx there forwards `/api`, `/oauth2`, `/login/oauth2`, `/graphql` and `/uploads` to social-app,
whose Service `deploy-mp.sh` applies as ClusterIP (30002 is for local devportal use only). `deploy-mp.sh` applies
no ingress. The cloud-stack inventory change is in `docs/cloud-stack-esp-route.md`.
Limitation: the frontend nginx does not proxy `/ws`, so the WebSocket gateway is not reachable through the proxy
until a route for it is agreed.

**Identity**: only the app's own OIDC sign-in (and the app JWT it mints) identifies a person. The proxy sends
`X-Cloudstack-User`/`-Roles` on every request of a login route, and a LAN client hitting 30080 can send its own;
social-app never reads any of them, so a spoofed header grants nothing (401 without a token, and no change of user
or role with one; `ProxyHeaderSpoofTest`, `OidcLoginFlowIT`). The handshake cookie is `Secure`, `HttpOnly`,
`SameSite=Lax`, and the redirect URI is pinned (`OIDC_REDIRECT_URI`), never built from forwarded headers.

**Pod-to-issuer reachability**: checked 2026-12-17: an existing worksphere pod resolves `auth.hitorro.com` to the
public address and gets 200 for discovery (router hairpin), so no `hostAliases` are needed. If that ever changes,
social-app crash-loops at startup (`kubectl -n worksphere logs deploy/social-app`).

**Switch-over (needs Chris; not done by this PR)**: see "Go live" in `docs/cloud-stack-esp-route.md`.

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
| Redis | redis:7.4.2-alpine | 6379 | Caching (L2), Pub/Sub for WebSocket broadcast, feed sorted sets |
| Kafka | bitnami/kafka:3.7 | 9092 | Event streaming (message events, feed fan-out, reactions) |
| OpenSearch | opensearchproject/opensearch:2 | 9200 | Full-text search |
| Ollama | ollama/ollama | 11434 | AI/LLM for Roid bot and summarization |
| AOEE | worksphere/aoee-server + proxy | 50051/8082 | Social graph engine |
| social-app | worksphere/social-app | 8080 | Main API + WebSocket gateway |
| frontend | worksphere/frontend | 80 | React web UI |

## WebSocket

The social-app exposes a STOMP WebSocket endpoint at `/ws` for real-time messaging.
The ingress is configured with WebSocket support (long timeouts, upgrade headers).

The `/ws` handshake requires a valid JWT (SOCENT-7), and SUBSCRIBE to `/topic/conversation.{id}.*` requires
membership of that conversation. Allowed origins default to `http://localhost:*,http://127.0.0.1:*`; a browser
connecting to the app's `/ws` from another origin needs `SOCIAL_WS_ALLOWED_ORIGINS` (`social.ws.allowed-origins`,
comma separated) set. The frontend normally uses ws-gateway (:8090) instead.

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
