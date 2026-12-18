# esp.hitorro.com behind the cloud-stack proxy (SOCENT-4)

Chris decided on 2026-12-17 to put WorkSphere behind the cloud-stack proxy the way Procure is: TLS from the proxy's
wildcard certificate, an `exposure: login` route, and the app's own OIDC sign-in (Access app `enterprise-social`).

## The cloud-stack change

This is draft PR geekychris/cloud-stack#901. Merge it only at go-live, step 4 below.

```yaml
services:
  - {name: worksphere-web, host: mp2, port: 30080, url: "http://mp2.local:30080/", ...}   # replaces worksphere (mp2:80, the ingress)
proxyRoutes:
  - {name: esp, service: mp2/worksphere-web, exposure: login}                             # same shape as procure
```

`docs/INFRA_INVENTORY.md` is regenerated there with `go run ./cmd/infradoc`.

- **Upstream**: the frontend Service's NodePort 30080 (`k8s/frontend.yaml`, `externalTrafficPolicy: Local`). It is the
  app's only NodePort on the mp cluster: `scripts/deploy-mp.sh` applies social-app's Service as ClusterIP. nginx in the
  frontend forwards `/api`, `/oauth2`, `/login/oauth2`, `/graphql` and `/uploads` to social-app.
- **Identity**: the proxy sends `X-Cloudstack-User` and `X-Cloudstack-Roles` on a login route, and a LAN client
  hitting 30080 can send its own. social-app never reads them; only its OIDC sign-in and the app JWT it mints identify
  a person. So the route has no `secretHeader`.
- **Access**: the registration lists route `esp` (`scripts/register-access-app.sh`), so a grant for `enterprise-social`
  admits the person to the proxy route as well.
- **Limitation**: `/ws` (the WebSocket gateway) is not proxied by the frontend nginx, so it doesn't work through esp yet.

## Go live (Chris; changes sign-in)

All on mp2 (kubectl on the mp cluster), from a checkout of this repo at the merged commit.

1. **Register the client**: `CLOUD_STACK_DIR=~/src/cloud-stack scripts/register-access-app.sh`. Run `--render` first
   to see the JSON. This makes Secret `worksphere/worksphere-access-oidc` (key `client-secret`, made with `--from-file`,
   never printed) and PUTs `/v1/access/apps/enterprise-social` with its SHA-256, roles member/admin, route `esp` and
   redirect URI `https://esp.hitorro.com/login/oauth2/code/hitorro`. Grant yourself `admin` on `enterprise-social` in
   the Access console.
2. **Build**: `scripts/build-images-mp.sh`. It refuses a dirty tree, runs the tests, pushes
   `localhost:32000/worksphere/{social-app,frontend,ws-gateway}:<12-char sha>` and prints the sha.
3. **Deploy**: once, `scripts/create-kafka-topics-mp.sh` (WorkSphere's topics on the SaaS pack's Kafka, which has
   auto-create off). Then `scripts/deploy-mp.sh <sha>`. It checks that the images, Secrets and topics exist, applies Redis
   (`k8s/redis.yaml`: cache and pub/sub only, ClusterIP, NetworkPolicy, no persistence), then social-app, ws-gateway
   and frontend (frontend gets NodePort 30080 with the Local policy, social-app is ClusterIP), and waits for the
   rollouts. Then check `curl -sI http://mp2.local:30080/` (200) and
   `kubectl -n worksphere logs deploy/social-app | grep -i oidc` (discovery fetched, no crash loop).
4. **Route**: merge geekychris/cloud-stack#901. The proxy reads `proxyRoutes` from GitHub main every 30 s, so the route is live within a minute of the merge.
   Check that `https://esp.hitorro.com/` is served by the proxy.
5. **Retire the ingress**: save it with
   `kubectl -n worksphere get ingress worksphere-ingress -o yaml > ~/worksphere-ingress.bak.yaml`, then
   `kubectl -n worksphere delete ingress worksphere-ingress`. That removes the catch-all rule and its default fake
   certificate on mp2:80/443. If anything else still points at mp2:80/443 for esp (DNS, router), point it at the proxy.
6. **Verify from outside the LAN** (phone off Wi-Fi), and quote the result on the PR:
   - `curl -sI https://esp.hitorro.com/` redirects to `https://auth.hitorro.com/_auth/login?...` (the proxy gate).
   - In a browser, sign in. Then `/oauth2/authorization/hitorro` goes to `auth.hitorro.com/authorize?...client_id=enterprise-social...code_challenge_method=S256...`,
     and back to `/login/oauth2/code/hitorro`, then `/auth/callback#token=...`, and you land in WorkSphere with the
     Access role (admin shows the Admin menu).
   - Someone with no `enterprise-social` grant ends at `/login?error=access_denied`.
   - A spoof is refused:
     `curl -s -o /dev/null -w '%{http_code}' -H 'X-Cloudstack-User: chris' -H 'X-Cloudstack-Roles: admin' http://mp2.local:30080/api/admin/dashboard`
     gives `401`.

## Rollback

- **App**: `scripts/deploy-mp.sh <previous-sha>`. The March `:latest` images are not OIDC-aware, and going back to them
  also brings back the old auth. For those, re-apply the March manifests from branch `mp2/local-deploy-edits-2026-12-04`.
- **Route**: revert geekychris/cloud-stack#901 (or remove the `esp` line) and the proxy stops serving esp.
- **Ingress**: `kubectl apply -f ~/worksphere-ingress.bak.yaml`.
- **Access**: deleting the app `enterprise-social` in the Access console revokes the client. Delete Secret
  `worksphere/worksphere-access-oidc` to make a new secret on the next registration.
