# Social Enterprise Platform

A full-featured social networking platform built with Spring Boot, React, PostgreSQL, OpenSearch, and AOEE (a custom Rust-based social graph cache).

![Home Feed](social-platform/docs/screenshots/02-home-feed.png)

## Features

### Social Feed
- Personalized home feed with 80% organic + 20% recommended content
- Create posts with text, images, videos, and file attachments
- Six reaction types (Like, Love, Haha, Wow, Sad, Angry) with hover picker
- Nested comments (one level of replies)
- Link previews with OpenGraph metadata
- Cursor-based infinite scroll

![Home Feed](social-platform/docs/screenshots/02-home-feed.png)

### User Profiles
- Follow/unfollow other users
- View follower and following lists
- User bio, avatar, and activity history

![Profile](social-platform/docs/screenshots/04-profile.png)

### Friend Requests
- Send, accept, and reject friend requests from suggested people
- Accepting creates mutual follow relationships
- Status persists across page refreshes

![Right Panel](social-platform/docs/screenshots/15-right-panel.png)

### Groups
- Create and join public or restricted groups
- Role-based membership (Owner, Admin, Member)
- Group feed with pinned posts
- Pending member approval for restricted groups

![Group](social-platform/docs/screenshots/07-group.png)

### Pages
- Create pages for organizations, brands, or topics
- Follow/unfollow pages
- Page feed with pinned posts

![Page](social-platform/docs/screenshots/08-page.png)

### Direct Messages
- Real-time messaging between users
- Conversation list with unread counts
- File attachments in messages

![Messages](social-platform/docs/screenshots/05-messages.png)

### Search
- Full-text search across users, groups, and pages
- Powered by OpenSearch with PostgreSQL fallback
- "People You May Know" suggestions

![Search](social-platform/docs/screenshots/03-search.png)

### Admin Dashboard
- Real-time platform metrics (DAU, WAU, MAU)
- Engagement analytics per group, page, or user
- User management with admin privilege toggles
- Content moderation (delete posts/comments)
- System health monitoring

![Admin Dashboard](social-platform/docs/screenshots/09-admin-dashboard.png)
![Admin Engagement](social-platform/docs/screenshots/10-admin-engagement.png)
![Admin Users](social-platform/docs/screenshots/11-admin-users.png)

### Graph Explorer (AOEE Integration)
- Interactive force-directed network visualization
- Multi-hop graph traversal with configurable depth
- Friend-of-friend discovery with connection scoring
- Mutual friends finder between any two users
- Node profile with edge counts across all relationship types
- Fullscreen mode for large graph exploration
- One-click backfill from PostgreSQL into AOEE graph cache

![Graph Profile](social-platform/docs/screenshots/12-graph-profile.png)
![Graph Network](social-platform/docs/screenshots/13-graph-network.png)
![Graph FOF](social-platform/docs/screenshots/14-graph-fof.png)

---

## Architecture

```
Browser (React SPA)
   |
   +-- REST /api/* -------> Spring Boot (:8080) ----> PostgreSQL (:5432)
   +-- GraphQL /graphql --/        |
   |                               +-- OpenSearch (:9200)
   |                               +-- AOEE Proxy (:8082) --> AOEE gRPC (:50051)
   +-- /uploads/* ---------> Static file serving
```

| Layer | Technology |
|-------|-----------|
| Frontend | React 18, TypeScript, Vite, Tailwind CSS, TanStack React Query, Zustand |
| Backend | Spring Boot 3.4.3, Java 21, Spring Data JPA, GraphQL |
| Database | PostgreSQL 16 (Flyway migrations, partitioned tables) |
| Search | OpenSearch 2.12 (with DB LIKE fallback) |
| Graph Cache | [AOEE](https://github.com/geekychris/AOEE_Attribute_object_enterprise_edition) — Rust gRPC server with Spring Boot REST proxy |
| Auth | OIDC sign-in (auth.hitorro.com) → app JWT (HMAC-SHA256, 24h expiry); `local-auth` dev profile only for passwords |

### AOEE — Social Graph Cache

AOEE (Attribute Object Enterprise Edition) is a high-performance, TAO-inspired in-memory relationship cache. It provides sub-millisecond graph queries for:

- **FOLLOWS** — who a user follows
- **LIKES** — what a user has liked
- **AUTHORED** — posts by a user
- **MEMBER_OF** — group memberships
- **CONTAINS** — posts in a group

The social platform syncs domain events (follows, reactions, posts, memberships) to AOEE asynchronously and uses it for friend-of-friend recommendations, reactor ranking, and the admin graph explorer.

AOEE is **not checked into this repo** — it's fetched from GitHub at build time by `setup-aoee.sh`.

---

## Quick Start

### Prerequisites

- Java 21+
- Node.js 18+
- Docker & Docker Compose
- Maven 3.9+

### Start Everything

```bash
# Clone the repo
git clone git@github.com:geekychris/enterprise_social_platform.git
cd enterprise_social_platform

# Start infrastructure + app + frontend
./start.sh

# Optional: generate test data
./start.sh --generate

# Optional: start with AOEE graph cache
./start.sh --with-aoee
```

This will:
1. Fetch AOEE from GitHub (if not present)
2. Start PostgreSQL and OpenSearch via Docker
3. Build and start the Spring Boot backend on `:8080`
4. Start the Vite dev server on `:3999`

### Access Points

| Service | URL |
|---------|-----|
| Frontend | http://localhost:3999 |
| Backend API | http://localhost:8080 |
| GraphiQL | http://localhost:8080/graphiql |
| OpenSearch | http://localhost:9200 |

### Debug Login (local-auth profile only)

Only with `SPRING_PROFILES_ACTIVE=local-auth` (default in `start.sh`). Deployed environments use OIDC sign-in, see below.


On the login page, enable "Debug Mode" and enter any user ID to log in without a password. The first user in the test dataset is `72057594037927937`.

### Stop

```bash
./start.sh --stop
```

---

## OIDC sign-in (shared login at auth.hitorro.com)

WorkSphere signs people in through the site's OIDC provider (the Access console at `https://auth.hitorro.com`).
There is no local password login in the default profile and no debug bypass.

### Why a server-side client + the app's own JWT (not a resource server)
`ws-gateway`, the WebSocket handshake, GraphQL and the SPA all already trust the app's own HS256 JWT whose subject is
the numeric local user id. Acting as an OIDC *client* (Spring Security `oauth2Login`, authorization code + PKCE) keeps
the client secret server-side, makes the callback the single place provider tokens are handled, and leaves every
downstream service unchanged. Validating provider tokens as a resource server would instead need a browser OIDC/PKCE
client with refresh, provider JWKS in every service, and a `sub` to user-id lookup on every request.

### Flow
1. The SPA login page's **Sign in with Hitorro** button sends the browser to `/oauth2/authorization/hitorro`.
2. The backend redirects to the provider (PKCE S256, state, nonce); the person signs in there.
3. The provider redirects to `https://<host>/login/oauth2/code/hitorro`; the backend exchanges the code and validates the ID token.
4. Roles are read from the role claim. `admin` → administrator, `member` → regular user, **neither → refused**
   (redirect to `/login?error=access_denied`, no local user, no token).
5. The local profile is created on first login (username from `preferred_username`, email, display name from `name`) and linked
   by issuer + `sub` (`users.oidc_issuer/oidc_subject`). An existing account is linked only by a **verified** email. `is_admin` is re-synced on every login.
6. The backend mints the app JWT and redirects to `/auth/callback#token=...` (URL fragment, so it stays out of server logs); the SPA stores it.

### Register the client in the Access console
Create an OIDC client with:
- Client type: confidential (client secret), authorization code flow, PKCE enabled
- Redirect URI: `https://<your-host>/login/oauth2/code/hitorro` (exact; the backend builds it from `X-Forwarded-*`, so the ingress must forward them)
- Scopes: `openid profile email` plus whatever releases the role claim
- Roles: `member`, `admin` — grant them to people; a person with neither cannot sign in
- Make sure `email_verified` and `preferred_username` are released

### Environment
| Variable | Required | Meaning |
|---|---|---|
| `OIDC_ISSUER_URI` | yes | Issuer, e.g. `https://auth.hitorro.com` (discovery at `/.well-known/openid-configuration`; fetched at startup) |
| `OIDC_CLIENT_ID` | yes | Client id from the Access console |
| `OIDC_CLIENT_SECRET` | yes | Client secret (k8s Secret `worksphere-access-oidc`, key `client-secret`, made by `scripts/register-access-app.sh`) |
| `OIDC_ROLE_CLAIM` | no (`roles`) | Claim holding roles: array, space/comma string, or dotted path (`realm_access.roles`) |
| `OIDC_SCOPES` | no (`openid,profile,email`) | Comma-separated scopes requested. Add the scope that releases the role claim if the provider needs one (otherwise every login is refused) |
| `OIDC_MEMBER_ROLE` / `OIDC_ADMIN_ROLE` | no (`member` / `admin`) | Role names |
| `OIDC_REDIRECT_URI` | no (built from the request) | Exact redirect URI; the mp manifest pins `https://esp.hitorro.com/login/oauth2/code/hitorro`, the one registered in Access |
| `SESSION_COOKIE_SECURE` | no (`false`) | `Secure` on the handshake session cookie; `true` in the mp manifest (https only) |
| `SOCIAL_JWT_SECRET` | yes | Signs the app JWT (>= 32 bytes) |

There are deliberately **no defaults** for the issuer or client: the app refuses to start without them. The default
role claim name `roles` is an assumption (cloud-stack `docs/ACCESS.md` was not available when this was written): confirm it
in the console and set `OIDC_ROLE_CLAIM` if different.

### Sessions and replicas
The authorization handshake (state, PKCE verifier, nonce) is kept in the HTTP session for the few seconds of the redirect round trip, so with more than one `social-app` replica the ingress needs sticky sessions (k8s runs `replicas: 1` today). After the callback the session is invalidated; the API stays stateless (app JWT).

### Local development
`SPRING_PROFILES_ACTIVE=local-auth` turns the OIDC client off and re-enables username/password login,
registration, invite redemption and the `X-Debug-User-Id` header (`start.sh` uses it; so do `scripts/test-rest-api.sh` and other scripts calling `/api/auth/login`, which need a backend started with this profile). Never use it in a deployed environment.

### Not covered
Single logout / RP-initiated logout (logout only drops the app JWT), refresh/silent renewal (app JWT keeps its 24h expiry),
carrying the selected tenant through the provider round trip (the callback uses the default tenant).

## Build

```bash
# Full build (AOEE + backend + frontend)
./build.sh

# Skip AOEE fetch
./build.sh --skip-aoee

# Backend only
./build.sh --skip-frontend --skip-aoee
```

---

## API

The platform exposes 70+ REST endpoints and a GraphQL API. See the full reference:

- **[API Reference](docs/API_REFERENCE.md)** — every endpoint with request/response examples
- **[Architecture Guide](docs/ARCHITECTURE.md)** — system design, event model, feed algorithm
- **[Data Model](docs/DATA_MODEL.md)** — database schema, programming patterns, configuration

### Test Scripts

```bash
# Run all 106 REST API tests
./scripts/test-rest-api.sh

# Run all 27 GraphQL tests
./scripts/test-graphql-api.sh
```

---

## Project Structure

```
enterprise_social_platform/
├── social-platform/
│   ├── social-core/          # Shared DTOs, models, GlobalId system
│   ├── social-app/           # Spring Boot backend (REST + GraphQL)
│   ├── social-frontend/      # React SPA (Vite + Tailwind)
│   └── social-datagen/       # Test data generator
├── aoee/                     # Fetched from git (not checked in)
├── docs/                     # Architecture, API, data model docs
├── scripts/                  # API test scripts
├── docker-compose.yml        # PostgreSQL, OpenSearch, AOEE services
├── build.sh                  # Full build pipeline
├── setup-aoee.sh             # AOEE git clone/build
└── start.sh                  # Service orchestration
```

---

## License

This project is for demonstration and educational purposes.
