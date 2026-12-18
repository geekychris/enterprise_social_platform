# cloud-stack route for esp.hitorro.com (SOCENT-4 handoff)

cloud-stack is a separate repository, so its `infra/inventory.yaml` was not edited here. Chris chose (2026-12-17) to put
`esp.hitorro.com` behind the cloud-stack proxy like Procure. Add this to cloud-stack, modelled on the `procure` entry
(copy its exact field names; the stanza below is a sketch and must be checked against it):

```yaml
  esp:
    host: esp.hitorro.com
    exposure: login          # same as procure: TLS from the proxy wildcard cert, sign-in via auth.hitorro.com
    upstream: <mp node address>:30080   # frontend NodePort (existing, k8s/frontend.yaml); no new NodePort
```

Then regenerate `INFRA_INVENTORY.md` with cloud-stack's generator (as for any inventory change) and commit both.

## Assumptions to confirm against cloud-stack / Procure
- The proxy identity header names. The app defaults to `X-Cloudstack-Subject`, `-Email`, `-Name`, `-Roles` and
  `X-Cloudstack-Proxy-Secret` (all configurable in `ProxyAuthProperties`, `social.proxy-auth.*`). If the proxy does not send a
  secret, leave `PROXY_AUTH_ENABLED=false`: the app then rejects every `X-Cloudstack-*` request, and sign-in works through
  oauth2Login only. Browsers never need these headers.
- The proxy must strip client-supplied `X-Cloudstack-*` headers (it should already); the app enforces the same rule.
- The `routes` entry in the Access registration (`scripts/register-access-app.sh`) is the host name; check against Procure's.
- `exposure: login` adds the proxy's own gate in front of the app's OIDC sign-in; if that double sign-in is unwanted, pick
  the exposure mode that only terminates TLS.
- `/ws` is not served by the frontend nginx, so WebSockets need a separate decision.

Do not register the client or deploy until Chris switches over; see the switch-over list in `k8s/README.md`.
