# Connecta

Unified Instagram and Messenger inbox for teams: one inbox for customer conversations, shared product catalog, agent assignment and analytics.

| Part | Stack | Folder |
|---|---|---|
| Frontend | Next.js, TypeScript, Tailwind CSS, pnpm | `frontend/` |
| Backend | Spring Boot (Java 17, Maven), Spring Security, JPA | `backend/` |
| Database | PostgreSQL 17 + Flyway migrations | `docker-compose.yml`, `backend/src/main/resources/db/migration/` |

## Prerequisites
Node.js 24+, pnpm, JDK 17, Docker.

## Local setup

1. **Install root tooling and Git hooks** (do this first, it installs the commit hooks):
   ```bash
   pnpm install
   ```
2. **Environment.** Copy `backend/.env.example` to `backend/.env` (used by docker compose for PostgreSQL and the app). The backend reads `backend/.env` (spring-dotenv) on a local run, and the container environment elsewhere. The frontend reads `frontend/.env.local` (see `frontend/.env.example`).
3. **Start PostgreSQL:**
   ```bash
   docker compose up -d postgres rabbitmq
   ```
4. **Start the backend** (port 8080). Flyway applies pending migrations on startup.
   ```bash
   cd backend
   ./mvnw spring-boot:run        # Windows PowerShell: .\mvnw.cmd spring-boot:run
   ```
   Health: <http://localhost:8080/actuator/health>. API docs (dev only): <http://localhost:8080/swagger-ui/index.html>.
5. **Start the frontend** (port 3000):
   ```bash
   cd frontend
   pnpm install
   pnpm dev
   ```
   The home page shows `Backend: UP` when it can reach the API.

### Tests and checks
```bash
cd backend && ./mvnw test                                  # tests never touch a database
cd frontend && pnpm lint && pnpm test && pnpm build   # build also type-checks
```

### Configuration
Backend configuration is one file, `application.yml`, with no profiles. What differs between environments comes from environment variables (`backend/.env` locally, the container environment in production). A value without a default, such as `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `META_TOKEN_KEY`, `CORS_ALLOWED_ORIGINS`, `MAIL_FROM` and `FRONTEND_URL`, is required and startup fails without it. Production also sets `S3_REQUIRED=true` and leaves `SWAGGER_ENABLED` unset. Variables are listed in `.env.example`.

| Setting | Variable | Default | Purpose |
|---|---|---|---|
| `app.public-base-url` | `PUBLIC_BASE_URL` | blank | This backend's public address. The signed attachment links Meta fetches (`/api/files/{id}?expires=&signature=`) are built from it, so it cannot be `localhost`: use the deployed URL or a tunnel. Blank: sending an attachment answers `422`. Set it in production. |
| `app.signed-file-url-ttl` | `SIGNED_FILE_URL_TTL` | `1h` | How long a signed attachment link works. Meta downloads the file while the send call runs. The HMAC key is derived from `JWT_SECRET` (fixed label), so no extra secret is needed. |
| `app.attachments.max-bytes` | `APP_ATTACHMENTS_MAXBYTES` | 8388608 (8 MB) | Largest attachment an agent may send. `spring.servlet.multipart.max-file-size` (8MB) and `max-request-size` (9MB) are aligned with it; raise them together. |
| `app.attachments.mirror-max-bytes` | `APP_ATTACHMENTS_MIRRORMAXBYTES` | 26214400 (25 MB) | Largest incoming file copied from Meta; a bigger download is aborted and the attachment keeps Meta's URL. |
| `app.attachments.mirror-allowed-host-suffixes` | `APP_ATTACHMENTS_MIRRORALLOWEDHOSTSUFFIXES` | `fbcdn.net,cdninstagram.com,fbsbx.com,facebook.com` | The only hosts incoming media is downloaded from (https, default port, every redirect hop re-checked, private and loopback addresses refused). |
| `app.attachments.mirror-max-age` | `APP_ATTACHMENTS_MIRRORMAXAGE` | `3d` | Attachments older than this are no longer retried. |
| `app.attachments.mirror-retry-after` / `mirror-sweep-delay` / `mirror-batch-size` | `APP_ATTACHMENTS_MIRRORRETRYAFTER` / `..._MIRRORSWEEPDELAY` / `..._MIRRORBATCHSIZE` | `15m` / `5m` / 20 | Retry sweep: every `mirror-sweep-delay`, up to `mirror-batch-size` uncopied attachments, each at most once per `mirror-retry-after`. |
| `app.meta.token-refresh.enabled` / `interval` / `refresh-before` | none (set in `application.yml`) | `true` / `12h` / `10d` | Instagram token refresh: every `interval`, each valid Instagram token that expires within `refresh-before` (or has no stored expiry) and is at least 24 hours old is refreshed for another 60 days. A token Meta rejects marks the connection invalid until it is reconnected. |
| `app.meta.subscription-check.enabled` / `interval` | none (set in `application.yml`) | `true` / `6h` | Webhook subscription check: at startup and every `interval`, each connected Page and Instagram account with a working token is checked with `GET /{id}/subscribed_apps` and resubscribed when its message fields are missing. A failure is shown on the connection as `webhookSubscriptionFailedAt`; a rejected token marks it invalid. |
| `app.meta.sync.parallelism` / `account-budget` | none (set in `application.yml`) | 4 / `2m` | Recent-message sync: accounts read at once (round-robin across organizations) and the most time one account's read may take in a run. |
| `app.meta.rate-limit.app-usage-threshold` / `base-backoff` / `max-backoff` | none (set in `application.yml`) | 90 / `5m` / `1h` | Graph rate limits: reads stop when a usage header reaches the threshold (percent) or Meta answers a throttle code; the account or the app then waits Meta's regain time, else a jittered wait doubling from `base-backoff` up to `max-backoff`. |
| `app.presence.grace-period` | `PRESENCE_GRACE_PERIOD` | `60s` | How long a member's last realtime connection must stay gone before they count as offline and their online interval closes. |
| `app.presence.heartbeat-interval` | `PRESENCE_HEARTBEAT_INTERVAL` | `30s` | How often the open interval of each connected member is stamped (`last_seen_at`); a restart loses at most this much per session. |
| `app.attachments.mirror-timeout` / `mirror-pool-size` / `mirror-queue-capacity` | `APP_ATTACHMENTS_MIRRORTIMEOUT` / `..._MIRRORPOOLSIZE` / `..._MIRRORQUEUECAPACITY` | `20s` / 2 / 100 | Connect and read timeout of each download, and the bounded executor the copies run on (a full queue leaves the copy to the sweep). |

Attachment storage ceiling: sent files and copies of incoming media live in PostgreSQL (`stored_files.data`, `bytea`). Each sent file is at most 8 MB and each incoming copy at most 25 MB (`mirror-max-bytes`); a download is held in memory while it is stored, so the copy executor (2 threads) bounds that memory at about 50 MB. The files add up in the database plan's storage and every read goes through the backend. Nothing expires files yet; deleting an organization deletes its files. Move them to object storage when volume grows.

## Contributing
Read [AGENTS.md](AGENTS.md) first. In short:
- Work only on issues assigned to you; one issue = one branch = one PR; branch `type/<issue#>-slug`.
- Commits follow Conventional Commits (`type(scope): subject`, scopes `frontend|backend|db|ci|docs`), no `Co-authored-by` or attribution lines. Husky + commitlint enforce this locally.
- The commit author, the `gh` account and the issue assignee must be the same person (checked on commit and push).
- Branches: `main` (protected, releases only), `develop` (protected, integration), feature branches. Feature PRs target `develop` and are squash-merged with 1 approval; `develop` is merged into `main` with a merge commit for a release. CI runs per area (path-filtered).

## Architecture
```mermaid
flowchart LR
    Browser --> Frontend["Next.js frontend :3000"]
    Frontend -->|REST /api| Backend["Spring Boot backend :8080"]
    Backend -->|JPA + Flyway| DB[(PostgreSQL)]
    Backend -->|webhook and send queues| MQ[(RabbitMQ)]
```
In production a Caddy reverse proxy (automatic HTTPS) sits in front of the frontend, the backend and MinIO on one VPS; only Caddy publishes ports. See [docs/deployment.md](docs/deployment.md).
Backend layers per feature: `controller` (REST controllers + exception handlers) -> `service` -> `repository` -> `domain`, with `dto` records at the edges. Design patterns are listed in [docs/design-patterns.md](docs/design-patterns.md).

Assignment: an admin turns a member's `assignable` switch on (`agent_availability`, endpoint `PUT .../members/{membershipId}/assignable`). When a new inbound conversation is stored, `MessageReceivedEvent` reaches `AutoAssignmentListener`, which asks the `RoundRobinAssignmentStrategy` for the assignable, enabled member who waited longest and records the hand-over in `conversation_assignments`. An admin can reassign by hand. Both paths publish `AssignmentChangedEvent`, which the realtime layer pushes to the organization as `conversation.assigned`.

Presence: a member counts as online while at least one realtime WebSocket of theirs is open. `RealtimeSessionRegistry` publishes connection opened and closed events, `PresenceService` opens an `availability_intervals` row on the first connection and closes it after the grace period once the last one drops, and `PresenceHeartbeatJob` stamps `last_seen_at` every 30 s. The availability list shows `online`, and the availability report sums the intervals per UTC day.

## Roles
Roles are `OWNER > ADMIN > AGENT` (a higher role inherits the lower ones). They map to the course roles as `OWNER` = ADMIN, `ADMIN` = SELLER, `AGENT` = BUYER, giving three-tier role-based access. Default is deny: every path needs a valid access token unless it is on the public list in `SecurityConfig`.

| Role | Who | How they get it |
|---|---|---|
| `OWNER` | The system (SaaS) owner. Not tied to any organization; sees all of them through `/api/admin/organizations`. | The first-run setup on a fresh database. Exactly one. |
| `ADMIN` | A customer who runs organizations: creates them, invites people, manages members. | Signs up at `/signup`, or is invited as an admin of an organization. |
| `AGENT` | A team member who works in an organization's inbox. | Invitation only. There is no agent signup. |

Inside an organization only `ADMIN` and `AGENT` exist (the `memberships` role). An organization always keeps at least one `ADMIN`.

### First-run flow
1. On a fresh database `GET /api/setup/status` answers `{"setupRequired": true}` and the web app sends every visitor to `/setup`.
2. `POST /api/setup` creates the `OWNER` once. After that it answers `409` to everyone and the web app sends `/setup` visitors to `/signup`. Signup (`POST /api/auth/register`) is closed (`409`) until the owner exists.
3. Anyone can then sign up; they become an `ADMIN`, create an organization and invite their team.
4. An invitation is emailed over SMTP as a link to `/invitations/accept?token=...`. An invited person without an account chooses a name and password on that page (`POST /api/invitations/accept-new`) and joins with the invited role; someone with an account signs in and accepts (`POST /api/invitations/accept`). The invite response also returns the raw link token once, as a fallback for the admin to copy.

### Invitation email (SMTP)
Set `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `SMTP_STARTTLS`, `MAIL_FROM` and `FRONTEND_URL` (see `.env.example`). With a blank `SMTP_HOST` nothing is sent and only a log line says so; the invitation is still created. A mail outage never undoes an invitation. For local work, `docker compose --profile dev up -d mailpit` starts Mailpit (SMTP `localhost:1025`, inbox <http://localhost:8025>), which `.env.example` shows how to point at.

### Product image storage (any S3-compatible service)
Product images go through `product.service.image.ProductImageStorage`, with one S3 adapter (`S3ProductImageStorage`) for any S3 API service: AWS S3, Cloudflare R2, MinIO, Backblaze B2, Wasabi, DigitalOcean Spaces. There is no service-specific code path. Set `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` and `S3_PUBLIC_BASE_URL` (see `.env.example`) to use it. `S3_ENDPOINT` is blank for AWS and set for other services, `S3_REGION` defaults to `us-east-1` (R2 uses `auto`), and `S3_PATH_STYLE_ACCESS=true` is needed by MinIO. Local MinIO example (backend run on the host): `S3_ENDPOINT=http://localhost:9000`, `S3_PATH_STYLE_ACCESS=true`, `S3_PUBLIC_BASE_URL=http://localhost:9000/<bucket>`, with the bucket created beforehand. Compose has no MinIO service; it only passes these variables through. Without the four required values, images stay in memory; with `S3_REQUIRED=true` (production) the app refuses to start. Keys are `organizations/{orgId}/products/{productId}/{uuid}.{ext}`, so the client filename is never used. Uploads, listing, streaming and deletes go through `ProductImageController` (see the endpoint table); the content endpoint streams the bytes through the backend, so it works for private buckets and the in-memory store. Limits come from `APP_PRODUCT_IMAGES_MAX_SIZE_BYTES` (default 5 MB) and `APP_PRODUCT_IMAGES_MAX_PER_PRODUCT` (default 8), i.e. `app.product-images.max-size-bytes` and `app.product-images.max-per-product`.

Tenant isolation: an organization's data is reached only through `org.service.TenantAccessService`. A user who is not a member of an organization gets `404` (the same answer as an unknown organization), and a member whose role is too low gets `403`.

## ER diagram
```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    ROLES ||--o{ USER_ROLES : granted_by
    USERS ||--o{ REFRESH_TOKENS : owns
    USERS { uuid id PK
        string email UK
        string password_hash
        string full_name
        boolean enabled }
    ROLES { uuid id PK
        string name UK }
    USER_ROLES { uuid user_id FK
        uuid role_id FK }
    REFRESH_TOKENS { uuid id PK
        uuid user_id FK
        uuid session_id "one per device, kept across rotations"
        string user_agent
        string ip
        timestamptz last_used_at }
    ORGANIZATIONS ||--o{ MEMBERSHIPS : has
    USERS ||--o{ MEMBERSHIPS : joins
    ROLES ||--o{ MEMBERSHIPS : held_in
    ORGANIZATIONS { uuid id PK
        string name
        string slug UK }
    MEMBERSHIPS { uuid id PK
        uuid organization_id FK
        uuid user_id FK
        uuid role_id FK }
    USERS ||--o| SYSTEM_SETUP : owner_of
    SYSTEM_SETUP { smallint id PK "always 1"
        uuid owner_id FK
        timestamptz completed_at }
    ORGANIZATIONS ||--o{ PRODUCT_CATEGORIES : owns
    ORGANIZATIONS ||--o{ PRODUCTS : owns
    PRODUCT_CATEGORIES ||--o{ PRODUCTS : groups
    PRODUCT_CATEGORIES { uuid id PK
        uuid organization_id FK
        string name
        string description }
    PRODUCTS { uuid id PK
        uuid organization_id FK
        uuid category_id FK "nullable"
        string name
        string description
        string sku "nullable, unique per organization ignoring case"
        decimal unit_price
        int stock_quantity
        int reorder_level }
    PRODUCTS ||--o{ STOCK_MOVEMENTS : records
    ORGANIZATIONS ||--o{ STOCK_MOVEMENTS : owns
    USERS ||--o{ STOCK_MOVEMENTS : makes
    STOCK_MOVEMENTS { uuid id PK
        uuid organization_id FK
        uuid product_id FK
        string type "RECEIVE, ISSUE or ADJUST"
        int quantity_delta
        int quantity_after
        string reason "nullable"
        uuid created_by FK "nullable"
        timestamp created_at }
    PRODUCTS ||--o{ PRODUCT_IMAGES : shows
    ORGANIZATIONS ||--o{ PRODUCT_IMAGES : owns
    PRODUCT_IMAGES { uuid id PK
        uuid organization_id FK
        uuid product_id FK
        string object_key UK
        string content_type
        bigint size_bytes
        int position }
    ORGANIZATIONS ||--o{ INVITATIONS : receives
    ROLES ||--o{ INVITATIONS : offers
    USERS ||--o{ INVITATIONS : sends
    INVITATIONS { uuid id PK
        uuid organization_id FK
        string email
        uuid role_id FK
        uuid invited_by FK
        string token_hash UK
        string status }
    ORGANIZATIONS ||--o| META_AUTHORIZATIONS : connects
    USERS ||--o{ META_AUTHORIZATIONS : grants
    META_AUTHORIZATIONS { uuid id PK
        uuid organization_id FK "unique"
        uuid granted_by_user_id FK "nullable"
        text access_token_encrypted
        timestamp expires_at "nullable" }
    ORGANIZATIONS ||--o{ META_CONNECTED_PAGES : connects
    USERS ||--o{ META_CONNECTED_PAGES : connects_as
    META_CONNECTED_PAGES { uuid id PK
        uuid organization_id FK
        string page_id "unique per organization"
        string page_name
        text page_access_token_encrypted
        uuid granted_by_user_id FK "nullable"
        timestamp last_webhook_at "nullable"
        timestamp token_invalid_at "nullable"
        timestamp webhook_subscription_failed_at "nullable" }
    ORGANIZATIONS ||--o{ META_CONNECTED_ACCOUNTS : connects
    USERS ||--o{ META_CONNECTED_ACCOUNTS : grants
    META_CONNECTED_ACCOUNTS { uuid id PK
        uuid organization_id FK
        string platform "INSTAGRAM"
        string external_account_id "unique per organization and platform"
        string username "nullable"
        uuid granted_by_user_id FK "nullable"
        text access_token_encrypted
        timestamp token_expires_at "nullable"
        timestamp token_invalid_at "nullable"
        timestamp last_webhook_at "nullable"
        timestamp webhook_subscription_failed_at "nullable" }
    ORGANIZATIONS ||--o{ META_WEBHOOK_EVENTS : receives
    META_WEBHOOK_EVENTS { uuid id PK
        string object "PAGE or INSTAGRAM"
        text payload "raw JSON, as signed by Meta"
        timestamp received_at
        timestamp processed_at "nullable until processed"
        int attempts "claims so far"
        timestamp last_attempt_at "nullable"
        timestamp failed_at "nullable, worker gave up" }
    ORGANIZATIONS ||--o{ META_PROCESSED_MESSAGES : receives
    META_PROCESSED_MESSAGES { uuid id PK
        uuid organization_id FK
        string object "PAGE or INSTAGRAM"
        string external_message_id "unique per organization and object"
        timestamp processed_at }
    ORGANIZATIONS ||--o{ CONVERSATIONS : owns
    META_CONNECTED_PAGES |o--o{ CONVERSATIONS : "receives (SET NULL)"
    META_CONNECTED_ACCOUNTS |o--o{ CONVERSATIONS : "receives (SET NULL)"
    CONVERSATIONS { uuid id PK
        uuid organization_id FK
        string channel "INSTAGRAM or MESSENGER"
        string external_thread_id "unique per organization and channel"
        uuid meta_page_id FK "nullable, the Page of a Messenger conversation"
        uuid instagram_account_id FK "nullable, the account of an Instagram conversation"
        string status "OPEN or CLOSED"
        boolean unread "a customer wrote since a member read it"
        uuid assignee_membership_id FK "nullable, the member handling it"
        timestamp closed_at "nullable, set on close, cleared on reopen"
        uuid closed_by_user_id FK "nullable, who closed it"
        timestamp last_message_at "nullable" }
    MEMBERSHIPS |o--o{ CONVERSATIONS : "handles (SET NULL)"
    USERS |o--o{ CONVERSATIONS : "closed (SET NULL)"
    MEMBERSHIPS ||--o| AGENT_AVAILABILITY : "assignable switch"
    AGENT_AVAILABILITY { uuid id PK
        uuid organization_id FK
        uuid membership_id FK "unique, on delete cascade"
        boolean assignable "admin switch for auto-assignment"
        timestamp last_assigned_at "nullable, round-robin cursor" }
    MEMBERSHIPS ||--o{ AVAILABILITY_INTERVALS : "online stretches"
    AVAILABILITY_INTERVALS { uuid id PK
        uuid organization_id FK
        uuid membership_id FK "on delete cascade, one open row per member"
        timestamp started_at
        timestamp ended_at "nullable while online"
        timestamp last_seen_at "nullable, heartbeat" }
    CONVERSATIONS ||--o{ CONVERSATION_ASSIGNMENTS : "assignment history"
    MEMBERSHIPS |o--o{ CONVERSATION_ASSIGNMENTS : "from / to (SET NULL)"
    USERS |o--o{ CONVERSATION_ASSIGNMENTS : assigns
    CONVERSATION_ASSIGNMENTS { uuid id PK
        uuid organization_id FK
        uuid conversation_id FK "on delete cascade"
        uuid from_membership_id FK "nullable, null on the first assignment"
        uuid to_membership_id FK "nullable, null on an unassignment"
        uuid assigned_by_user_id FK "nullable, null when automatic"
        string source "AUTO_ROUND_ROBIN or MANUAL"
        timestamp created_at }
    ORGANIZATIONS ||--o{ PARTICIPANTS : owns
    PARTICIPANTS { uuid id PK
        uuid organization_id FK
        string channel
        string external_id "unique per organization and channel"
        string display_name "nullable" }
    CONVERSATIONS ||--o{ CONVERSATION_PARTICIPANTS : includes
    PARTICIPANTS ||--o{ CONVERSATION_PARTICIPANTS : joins
    CONVERSATION_PARTICIPANTS { uuid id PK
        uuid organization_id FK
        uuid conversation_id FK
        uuid participant_id FK }
    CONVERSATIONS ||--o{ MESSAGES : contains
    PARTICIPANTS ||--o{ MESSAGES : sends
    USERS ||--o{ MESSAGES : sends_as_agent
    MESSAGES { uuid id PK
        uuid organization_id FK
        uuid conversation_id FK
        string direction "INBOUND or OUTBOUND"
        uuid sender_participant_id FK "inbound only, nullable"
        uuid sent_by_user_id FK "outbound, nullable"
        string external_message_id "unique per organization, null until SENT"
        text body
        timestamp sent_at
        string status "QUEUED, SENDING, UNCERTAIN, SENT, DELIVERED, READ or FAILED (default SENT)"
        string failure_reason "WINDOW_CLOSED, SEND_FAILED, TOKEN_INVALID or RETRIES_EXHAUSTED, only when FAILED"
        int attempts "Meta calls the outbound queue made"
        timestamp next_attempt_at "when a QUEUED reply may be claimed"
        timestamp last_attempt_at "when it was last claimed"
        string client_message_id "the sender's own id for a reply, unique per organization, nullable" }
    MESSAGES ||--o{ MESSAGE_ATTACHMENTS : carries
    ORGANIZATIONS ||--o{ MESSAGE_ATTACHMENTS : owns
    MESSAGE_ATTACHMENTS { uuid id PK
        uuid organization_id FK
        uuid message_id FK "on delete cascade"
        string kind "IMAGE, VIDEO, AUDIO, FILE or LINK"
        text url "served URL: our copy once stored, else Meta's"
        text source_url "nullable, the Meta link it came from"
        uuid stored_file_id FK "nullable, our copy, on delete set null"
        timestamp mirror_attempted_at "nullable, last copy attempt"
        string file_name "nullable"
        string content_type "nullable"
        timestamp created_at }
    STORED_FILES |o--o{ MESSAGE_ATTACHMENTS : copy_of
    ORGANIZATIONS ||--o{ STORED_FILES : stores
    STORED_FILES { uuid id PK "random, the public read's only check"
        uuid organization_id FK "on delete cascade"
        string content_type
        string file_name "nullable"
        bigint size_bytes "equals the data length"
        bytea data
        timestamp created_at }
```
`users` to `roles` is many-to-many through `user_roles`; `users` to `refresh_tokens` is one-to-many; `users` to `password_reset_tokens` is one-to-many in the schema, but a new request replaces the old row, so a user holds at most one live link (only its SHA-256 hash is stored). `users` to `organizations` is many-to-many through `memberships`, which also stores the user's role in that organization (one membership per user and organization). `system_setup` holds one row (id 1), written when the first-run setup creates the system `OWNER`. A membership has at most one `agent_availability` row (no row means not assignable; its `assignable` flag, set by an admin, decides who receives automatic assignments, online or not); `conversations.assignee_membership_id` is the current assignee and `conversation_assignments` keeps every hand-over, append-only. `availability_intervals` records each stretch a member was online (open while `ended_at` is null, at most one open per membership). It opens with a member's first realtime connection and closes `app.presence.grace-period` (env `PRESENCE_GRACE_PERIOD`, default 60 s) after the last one drops, ended at the drop time; a heartbeat every `app.presence.heartbeat-interval` (env `PRESENCE_HEARTBEAT_INTERVAL`, default 30 s) stamps `last_seen_at` on the open intervals of connected members, and open intervals are closed at `last_seen_at` on startup, so a restart loses at most one heartbeat per session. Presence is held in one instance's memory; it feeds the availability report. More tables arrive with later milestones.

## API endpoints
| Method | Path | Access | Success | Description |
|---|---|---|---|---|
| GET | `/api/setup/status` | public | 200 | `{"setupRequired": boolean}`: true until the system `OWNER` exists. |
| POST | `/api/setup` | public, once | 201 | Create the system `OWNER`. `409` after the first success. |
| POST | `/api/auth/register` | public | 201 | Create an `ADMIN` account. `409` until the first-run setup is done. |
| POST | `/api/auth/login` | public | 200 | Exchange email and password for access and refresh tokens. |
| POST | `/api/auth/refresh` | public | 200 | Rotate the refresh token (single use). |
| POST | `/api/auth/logout` | public | 204 | Revoke the refresh token. |
| GET | `/api/auth/me` | authenticated | 200 | Current user. |
| GET | `/api/auth/sessions` | authenticated | 200 | The caller's active sessions (devices), paginated, with a `current` flag and a `location` ("City, Country") when `GEOIP_DB_PATH` points to a MaxMind GeoLite2 City file (offline lookup; otherwise `null`). |
| DELETE | `/api/auth/sessions/{id}` | authenticated | 204 | Revoke one of the caller's sessions. `404` for an unknown or another user's session. |
| DELETE | `/api/auth/sessions` | authenticated | 204 | Revoke every session except the current one. |
| PUT | `/api/auth/password` | authenticated | 204 | Change the caller's password (`currentPassword`, `newPassword`) and sign out their other devices. `422` for a wrong current password or an unchanged one. |
| POST | `/api/auth/password-reset-requests` | public | 202 | Email a reset link (`email`). Always `202`, so accounts cannot be probed; the link works once for `app.password-reset.ttl` (1 h). |
| POST | `/api/auth/password-resets` | public | 204 | Set a new password from the emailed link (`token`, `newPassword`) and sign out every device. `422` for an unknown, expired or used link. |
| GET | `/api/organizations` | authenticated | 200 | Organizations the caller belongs to (`page`, `size` max 100). |
| POST | `/api/organizations` | authenticated | 201 | Create an organization; the caller becomes its `ADMIN`. |
| GET | `/api/organizations/{id}` | member | 200 | One organization. Non-members get `404`. |
| PATCH | `/api/organizations/{id}` | `ADMIN` of it | 200 | Rename it. The slug is fixed. |
| DELETE | `/api/organizations/{id}` | `ADMIN` of it | 204 | Delete it and its memberships. |
| POST | `/api/organizations/{id}/invitations` | `ADMIN` of it | 201 | Invite an email as `ADMIN` or `AGENT`. Emails the link; also returns the raw token once. |
| GET | `/api/organizations/{id}/invitations` | `ADMIN` of it | 200 | List its invitations, newest first (`page`, `size` max 100). Never includes tokens. |
| DELETE | `/api/organizations/{id}/invitations/{invitationId}` | `ADMIN` of it | 204 | Revoke an invitation. An accepted one gets `409`. |
| POST | `/api/invitations/preview` | public (the token is the credential) | 200 | Invited email, organization, role, inviter and `accountExists`. Unknown, expired, revoked or used tokens all answer `404`. |
| POST | `/api/invitations/accept-new` | public (the token is the credential) | 201 | Create the account for the invited email (global role = invited role), join, and sign in. `409` if the email has an account; `422` if expired or revoked. |
| POST | `/api/invitations/accept` | authenticated; email must match the invitation | 200 | Accept with the token. Joins the organization with the invited role. |
| GET | `/api/organizations/{id}/members` | any member of it | 200 | List its members with their role (`page`, `size` max 100). No password data. |
| PATCH | `/api/organizations/{id}/members/{membershipId}` | `ADMIN` of it | 200 | Change a member's role (`ADMIN` or `AGENT`). The last `ADMIN` cannot be demoted (`422`). |
| DELETE | `/api/organizations/{id}/members/{membershipId}` | the member themselves, or `ADMIN` of it | 204 | Remove a member, or leave. The last `ADMIN` cannot leave (`422`). |
| GET | `/api/organizations/{id}/availability` | `ADMIN` of it | 200 | Every member with their availability (`page`, `size` max 100). Items: `membershipId`, `userId`, `email`, `name`, `role`, `assignable`, `updatedAt`, `openConversations` (OPEN conversations assigned to them, one grouped query), `online`. An `AGENT` gets `403`. |
| PUT | `/api/organizations/{id}/members/{membershipId}/assignable` | `ADMIN` of it | 200 | Let a member receive automatic assignments, body `{"assignable":true\|false}`, returns `{membershipId, assignable}`. Creates the availability row on first use. Missing or non-boolean gives `400`; an `AGENT` gets `403`; an unknown or other organization's member gets `404`. Availability list items also carry `assignable`. |
| GET | `/api/organizations/{id}/availability/report?from=&to=` | `ADMIN` of it | 200 | Seconds each member was online per UTC day. `from` and `to` are required inclusive `YYYY-MM-DD` dates, at most 31 days; reversed, over-long, missing or malformed gives `400`. Returns `{from, to, content: [{membershipId, userId, name, role, totalSeconds, days: [{date, availableSeconds}]}], page, size, totalElements}`; `days` has every date zero-filled, members by name (`page`, `size` max 100), open intervals count up to now, future days are 0. An `AGENT` gets `403`. |
| GET | `/api/organizations/{id}/products` | any member | 200 | List products by name (`page`, `size` max 100). Optional filters, combined with AND: `q` (name or SKU contains, ignoring case), `categoryId` (must be this organization's, else `404`), `stockStatus` (`IN_STOCK`, `LOW_STOCK`, `OUT_OF_STOCK`, else `400`). Each product shows `sku`, `unitPrice`, `stockQuantity` (read only), `reorderLevel` and `stockStatus`. |
| POST | `/api/organizations/{id}/products` | `ADMIN` of it | 201 | Create a product. `categoryId` is optional and must be this organization's (`404` otherwise). Duplicate name or SKU (ignoring case) `409`. Optional `sku` (max 64), `unitPrice` (>= 0, 2 decimals, default 0), `reorderLevel` (>= 0, default 0). |
| GET | `/api/organizations/{id}/products/{productId}` | any member | 200 | One product. Another organization's id gets `404`. |
| PUT | `/api/organizations/{id}/products/{productId}` | `ADMIN` of it | 200 | Replace a product, including `sku`, `unitPrice` and `reorderLevel`. A `null` `categoryId` clears its category. `409` on a name or SKU clash. |
| DELETE | `/api/organizations/{id}/products/{productId}` | `ADMIN` of it | 204 | Delete a product and its stored images. |
| POST | `/api/organizations/{id}/products/{productId}/images` | `ADMIN` of it | 201 | Upload an image (multipart field `file`; JPEG, PNG or WebP checked by magic bytes). `415` bad type, `413` over 5 MB, `422` over 8 images. |
| GET | `/api/organizations/{id}/products/{productId}/images` | any member | 200 | List the product's images in display order. |
| GET | `/api/organizations/{id}/products/{productId}/images/{imageId}/content` | any member | 200 | Stream the image bytes (stored `Content-Type`, `inline`, `Cache-Control: private`, `nosniff`). Another organization's id gets `404`. |
| DELETE | `/api/organizations/{id}/products/{productId}/images/{imageId}` | `ADMIN` of it | 204 | Delete an image and its stored object. |
| POST | `/api/organizations/{id}/products/{productId}/stock-movements` | any member | 201 | Record a stock movement: `RECEIVE` or `ISSUE` a `quantity` (>= 1), or `ADJUST` to an absolute level (`quantity` >= 0). Optional `reason` (max 255). The product row is locked while the stock changes. An `ISSUE` beyond stock is `422`; a quantity below its type's minimum is `400`. `Location` points to the movement. |
| GET | `/api/organizations/{id}/products/{productId}/stock-movements` | any member | 200 | One product's movements, newest first (`page`, `size` max 100). |
| GET | `/api/organizations/{id}/conversations` | any member | 200 | The inbox list, most recent message first (`page`, `size` max 100). Both channels in one list. Optional filters, combined with AND: `channel` (`INSTAGRAM`, `MESSENGER`, else `400`), `q` (customer name contains, ignoring case), `status` (`OPEN`, `CLOSED`, else `400`), `assignee` (`me` = held by the caller, `none` = unassigned, else `400`; the Unassigned count is `totalElements` of `assignee=none&size=1`). Each row: `id`, `channel`, `status`, `unread` (a customer wrote since a member last read it), `participantName`, `avatarUrl` (the customer's Meta profile picture, an https link that may expire, or `null`), `lastMessagePreview` (max 140 chars), `lastMessageAt`, `assignee` (`{membershipId, userId, name, online}` or `null`; `online` as in the availability list). Non-member or another organization `404`. |
| GET | `/api/organizations/{id}/conversations/unread-count` | any member | 200 | `{count}`: how many of the organization's conversations are unread (the team shares one read state). Feeds the `(3)` prefix in the browser tab title. Non-member or another organization `404`. |
| GET | `/api/organizations/{id}/stock-movements` | any member | 200 | The organization's movements, newest first. Optional `productId` narrows to one product (must be this organization's, else `404`). |
| GET | `/api/organizations/{id}/stock-movements/{movementId}` | any member | 200 | One movement. Another organization's id gets `404`. |
| GET | `/api/organizations/{id}/inventory/summary` | any member | 200 | `productCount`, `totalUnits`, `stockValue` (stock times unit price, 2 decimals), `lowStockCount` and `outOfStockCount`. |
| GET | `/api/organizations/{id}/conversations/{conversationId}/product-search` | any member of it | 200 | Search the organization's products to share in a conversation. `q` (name or SKU contains), `page`, `size` max 100 (else `400`). Each candidate has `id`, `name`, `sku`, `unitPrice`, `stockStatus` and `imageUrl` (the first image's content path, or `null`). Another organization's conversation gets `404`. |
| GET | `/api/organizations/{id}/product-categories` | any member of it | 200 | List its product categories, by name (`page`, `size` max 100). |
| POST | `/api/organizations/{id}/product-categories` | `ADMIN` of it | 201 | Create a category. `409` if the name is already used in the organization. |
| GET | `/api/organizations/{id}/product-categories/{categoryId}` | any member of it | 200 | One category. Another organization's id gets `404`. |
| PUT | `/api/organizations/{id}/product-categories/{categoryId}` | `ADMIN` of it | 200 | Replace a category's name and description. `409` on a name clash. |
| DELETE | `/api/organizations/{id}/product-categories/{categoryId}` | `ADMIN` of it | 204 | Delete a category. Its products stay, uncategorized. |
| GET | `/api/organizations/{id}/conversations/{conversationId}` | `ADMIN` or `AGENT` of it | 200 | One conversation with participants, status, `unread`, `assignee` (`{membershipId, userId, name}` or null), `replyEligibility` and `replyWindowEndsAt` (see Reply windows below). Another organization id gets `404`. |
| GET | `/api/organizations/{id}/conversations/{conversationId}/messages` | `ADMIN` or `AGENT` of it | 200 | Message history, newest first (`page`, `size` max 100). Each message: `id`, `direction`, `status`, `failureReason`, `text`, `sentAt`, `senderId`, `senderName`, `attachments` (`status` of an outbound message is `QUEUED` (stored, waiting for the outbound queue), `SENDING`, `UNCERTAIN` (the request may have reached Meta, never retried automatically), `SENT`, `DELIVERED`, `READ` or `FAILED`, and only moves forward (a throttled attempt goes from `SENDING` back to `QUEUED`); inbound messages are always `SENT`; `failureReason` is `WINDOW_CLOSED`, `SEND_FAILED`, `TOKEN_INVALID` or `RETRIES_EXHAUSTED` when `FAILED`, else null; `[{id, kind, url, fileId, fileName, contentType, available}]`, `kind` is `IMAGE`, `VIDEO`, `AUDIO`, `FILE` or `LINK`; `fileId` set and `url` null for a file we hold; `available` false for Meta media never copied and older than `mirror-max-age`, whose link has expired; empty array when none). A `LINK` is an Instagram reel or story shared in the thread (webhook types `share`, `ig_reel`, `reel`, `story_mention`; only `image`, `video`, `audio` and `file` are media). A regular post (`ig_post`) is an `IMAGE` named `Shared post` and is copied like a photo (Instagram sends no post permalink, only a signed CDN image). For a `LINK`: `url` is the instagram.com link, `fileName` is `Shared post` or `Story mention`, `contentType` is null, and it is never copied. A message with only attachments has a label such as `[Photo]`, `[Shared post]` or `[Story mention]` as `text`. |
| GET | `/api/organizations/{id}/conversations/{conversationId}/product-shares/preview?productId=` | `ADMIN` or `AGENT` of it | 200 | Preview sharing a catalog product into the conversation: `{productId, text, imageUrl}`. `text` (name, price, SKU, availability, description cut with an ellipsis) always fits the 1000 character reply limit; `imageUrl` is the content path of the product's first image, or null. `400` missing or malformed `productId`; `404` for an unknown or another organization's conversation or product, or a non-member. |
| POST | `/api/organizations/{id}/conversations/{conversationId}/product-shares` | `ADMIN` or `AGENT` of it | 201 | Share a catalog product: body `{productId, text}` (`text` required, at most 1000 characters; the agent may have edited the preview). Queues the product's first image when the channel can deliver one, then the text (one shard queue per conversation, so the image leaves first). Returns `{messages}` (status `QUEUED`): the image message first when it was queued, then the text message; if the image cannot be queued the text still goes and only it is returned. `400` invalid body; `404` unknown or another organization's conversation or product, or a non-member; `422` channel not connected, reply window closed, or the channel's stored token unreadable or rejected by Meta (Graph 190 or a revoked permission: the connection is marked invalid, reconnect it); delivery failures show later on each message's `status`. |
| PATCH | `/api/organizations/{id}/conversations/{conversationId}` | `ADMIN` or `AGENT` of it | 200 | Set the status (`OPEN` or `CLOSED`). Closing an open conversation records `closed_at` and the caller as `closed_by_user_id`; reopening clears both. `400` on a missing or unknown status. |
| POST | `/api/organizations/{id}/conversations/{conversationId}/assignment` | `ADMIN` of it (OWNER inherits) | 200 | Assign, reassign or unassign: `{membershipId}` (a member's membership id, or `null` to unassign). Returns the current assignee `{conversationId, membershipId, userId, name}` (all null when unassigned). The target may be away (manager override). Writes a `MANUAL` history row. `403` AGENT, `404` conversation or member not in the organization, `422` already assigned to that member (or already unassigned) or the member is disabled. |
| GET | `/api/organizations/{id}/conversations/{conversationId}/assignments` | `ADMIN` of it (OWNER inherits) | 200 | Assignment history, newest first (`page`, `size` max 100). Each row: `id`, `from`, `to` (`{membershipId, userId, name}` or null), `assignedBy` (`{userId, name}` or null for automatic), `source` (`MANUAL` or `AUTO_ROUND_ROBIN`), `createdAt`. `403` AGENT, `404` another organization. |
| GET | `/api/organizations/{id}/analytics/conversations?from=&to=&zone=` | `ADMIN` of it (OWNER inherits) | 200 | Conversation metrics for a date range (`from`, `to` inclusive ISO dates, default the last 30 days; `zone` an IANA id, default `UTC`): started (by first message) in total, per day and per channel, status now, messages received and sent, median first response in seconds, unanswered. `400` for `from` after `to`, a range over 366 days or an unknown zone. See `docs/analytics-metrics.md`. |
| GET | `/api/organizations/{id}/analytics/agents?from=&to=&zone=&page=&size=` | `ADMIN` of it (OWNER inherits) | 200 | One page of members (`size` default 20, max 100), sorted by name, each with `membershipId`, `name`, `role` and, for the range (same `from`, `to`, `zone` rules as above): `assigned` (hand-overs to them), `resolved` (conversations they closed), `openNow` (open conversations assigned now), `repliesSent` (their outbound messages), `availableSeconds` (time online), `medianFirstResponseSeconds` (over conversations started in range whose first reply was theirs, or `null`). Returns `{from, to, zone, content, page, size, totalElements}`. `400` for a bad range, zone, page or size. See `docs/analytics-metrics.md`. |
| PUT | `/api/organizations/{id}/conversations/{conversationId}/read-state` | `ADMIN` or `AGENT` of it | 204 | Mark read `{unread: false}` or unread `{unread: true}` for the whole team. A live customer message marks a conversation unread; a reply from the team marks it read; imported history does neither. `400` missing flag, `404` non-member or another organization. |
| PUT | `/api/realtime/uploads/{uploadId}` | public (the slot id is the credential) | 204 | Puts one file (multipart `file`, up to the 8 MB multipart limit) into a slot from the socket command `attachments.upload-slot`. Nothing is sent or checked yet: the socket send that names the slot checks the file and sends it as that member. `404` unknown, expired or already filled slot, `413` over the limit. See Realtime below. |
| POST | `/api/organizations/{id}/realtime/tickets` | `ADMIN` or `AGENT` of it | 201 | A single-use ticket for the live inbox WebSocket: `{"ticket", "expiresInSeconds"}` (30 s). Non-member or another organization `404`; too many tickets `429` with a `Retry-After` header (seconds). See Realtime below. |
| POST | `/api/organizations/{id}/conversations/{conversationId}/messages` | `ADMIN` or `AGENT` of it | 202 | Queue a reply `{text, clientMessageId}` (`text` 1-1000 chars; `clientMessageId` optional, 8-64 of `A-Z a-z 0-9 _ -`) for the conversation's channel (Messenger or Instagram). The web app sends replies over the socket instead (see Realtime); this endpoint follows the same rules. A repeated `clientMessageId` of the same sender and conversation answers with the reply already stored and queues nothing (`409` when it names another sender's or conversation's reply). `429` with `Retry-After` past `app.realtime.sends-per-window` (60) replies per `app.realtime.send-rate-window` (1 m) per user; a repeat is never limited. Meta is not called in the request: the reply is stored as `QUEUED` and answered with `202` and the message (`id`, `direction`, `status` `QUEUED`, `failureReason` null, `text`, `sentAt`, `senderId`, `senderName`, `attachments` always empty); no `Location` header, there is no single-message route. `400` blank or too long, `404` non-member or another organization, `422` (checked before anything is stored) reply not allowed (window closed or the customer never wrote), channel not connected, conversation not linked to one of several accounts, or the channel's stored token unreadable or rejected by Meta earlier (the connection is marked invalid, reconnect it). After the commit the id goes to the shard queue of the conversation and one consumer sends it: `QUEUED` then `SENDING` then `SENT` (Meta's id), or back to `QUEUED` with a wait when Meta throttled or could not be reached (up to `app.outbound.max-attempts`, then `FAILED` with `RETRIES_EXHAUSTED`), or `FAILED` with `WINDOW_CLOSED`, `TOKEN_INVALID` or `SEND_FAILED`, or `UNCERTAIN` when the request may have reached Meta (a timeout after it was sent): that is never retried automatically, the webhook echo or the sync of the same text in that conversation within 5 minutes confirms it (Meta's id, `SENT`), otherwise the agent resends by hand. The status changes are pushed like receipts (`MessageStatusChangedEvent`). See `docs/meta-webhooks.md`, section Outbound queue. |
| POST | `/api/organizations/{id}/conversations/{conversationId}/messages/attachments` | `ADMIN` or `AGENT` of it | 202 | Queue one file (multipart field `file`) for the conversation's channel. Allowed: JPEG, PNG, GIF images; MP4 video; MP3, M4A/MP4, AAC, WAV audio; PDF (Messenger only). The declared type must be allowed and the file's leading bytes must match it. Up to `app.attachments.max-bytes` (8 MB). The file is kept in `stored_files` before the reply is queued and until the send is final: the consumer builds a fresh signed, expiring `PUBLIC_BASE_URL/api/files/{fileId}?expires=&signature=` for Meta when it sends, deletes the file only when the send failed for good (`FAILED`, the attachment row goes with it), and keeps it on `SENT` and `UNCERTAIN` (Meta may still fetch it). The reply is stored `QUEUED` with a label (`[Photo]`, `[Video]`, `[Voice message]`, `[Attachment]`) as `text` and the attachment (its `fileId`, `url` null) in `attachments`; same statuses and rules as a text reply. `400` file part missing or empty, `404` non-member or another organization, `413` over the limit, `415` type not allowed or content does not match, `422` reply not allowed (checked first: nothing is stored), channel not connected, kind not supported on the channel (a PDF on Instagram), `PUBLIC_BASE_URL` not set, or the channel's stored token unreadable or rejected by Meta. |
| POST | `/api/organizations/{id}/meta/authorization` | `ADMIN` of it | 200 | Start connecting Meta. Returns `{"authorizationUrl"}`, the Facebook login dialog with a signed, 10-minute state. `503` if the Meta app is not configured. |
| GET | `/api/organizations/{id}/meta/authorization` | `ADMIN` of it | 200 | Whether the organization is connected: `{"connected", "connectedAt", "expiresAt"}`. No token is returned. |
| GET | `/api/meta/oauth/callback` | public (the signed state is the check) | 302 | Meta's redirect target. Exchanges the code for a long-lived token and stores it encrypted, then redirects the browser to the Integrations page (`?facebook=connected`). A failure redirects back with `metaError` (`denied`, `invalid_state`, `forbidden`, `meta_failed`, `not_configured`). |
| GET | `/api/organizations/{id}/meta/pages` | `ADMIN` of it | 200 | The organization's connected Facebook Pages, by name (`page`, `size` max 100): `id` (the connection id), `pageId`, `name`, `connectedAt`, `lastWebhookAt` (ISO-8601 UTC, null until a webhook arrives for the Page), `historyImportError` (`PERMISSION` or `FETCH` while the last import of past conversations failed, else `null`), `historyImportFailedAt`, `webhookSubscriptionFailedAt` (set while the Page could not be resubscribed to message webhooks, else `null`). No tokens. |
| GET | `/api/organizations/{id}/meta/pages/available` | `ADMIN` of it | 200 | The Pages the Meta grant includes, by name, each with `connected` (true when this organization already connected it). Empty before Facebook is connected. No tokens. `502` if Meta refuses the lookup. |
| POST | `/api/organizations/{id}/meta/pages` | `ADMIN` of it | 200 | Connect Pages from the Meta grant: body `{"pageIds": [...]}` (1 to 100). Each Page is subscribed to `messages` and `message_echoes`, then stored with its token encrypted. Reconnecting replaces the token. If a later Page fails, the Pages this request subscribed are unsubscribed again (unless an organization has them connected). `422` if a Page is not in the grant, `502` if Meta refused. |
| POST | `/api/organizations/{id}/meta/instagram` | `ADMIN` of it | 200 | Start connecting an Instagram professional account. Returns `{"authorizationUrl"}` (Instagram Business Login, signed 10-minute state). `503` if Instagram is not configured. |
| GET | `/api/organizations/{id}/meta/instagram` | `ADMIN` of it | 200 | The organization's connected Instagram accounts, paginated (`page`, `size` max 100): `id`, `externalAccountId`, `username`, `lastWebhookAt` (ISO-8601 UTC, null until a webhook arrives for the account), `connectedAt`, `historyImportError`, `historyImportFailedAt`, `webhookSubscriptionFailedAt` (as for Pages). No token is returned. |
| GET | `/api/meta/instagram/callback` | public (the signed state is the check) | 302 | Instagram's redirect target. Exchanges the code, extends the token, subscribes the account to `messages` webhooks (`POST /{ig-id}/subscribed_apps`, Bearer token) and only then stores the account with its token encrypted, which starts the history import. A failed subscription does not fail the connect; it is logged at WARN with the account id, shown on the account as `webhookSubscriptionFailedAt` and retried by the scheduled subscription check. `400` bad or expired state, `403` if the admin lost the role, `502` if Instagram refused. |
| DELETE | `/api/organizations/{id}/meta/pages/{connectionId}` | `ADMIN` of it | 204 | Disconnect a Page (`connectionId` is the `id` from the Page list). Unsubscribes the app (`DELETE /{page-id}/subscribed_apps`) unless another organization still has the Page connected; best effort, a Meta failure is logged and the Page is still removed, then deletes the row and its token. Conversations stay, unlinked (`ON DELETE SET NULL`). `403` AGENT, `404` non-member or another organization's Page. |
| DELETE | `/api/organizations/{id}/meta/instagram/{connectionId}` | `ADMIN` of it | 204 | Disconnect an Instagram account, as for a Page (`DELETE /{ig-id}/subscribed_apps`, Bearer token). |
| POST | `/api/meta/deauthorize` | public (the `signed_request` is the check) | 200 | Meta's deauthorize callback (form field `signed_request`, HMAC-SHA256 with the Facebook or the Instagram app secret; the secret that matches says which app). Instagram: the account with that id is marked invalid (`token_invalid_at`) in every organization. Facebook: the Pages of every organization whose grant that Meta user made are marked invalid and the grant is deleted. An unknown user is a no-op. `401` bad signature or payload, `400` field missing, `503` no app secret. |
| POST | `/api/meta/data-deletion` | public (the `signed_request` is the check) | 200 | Meta's data-deletion callback. Deletes that user's connections and tokens (Instagram accounts, or the Pages and grant of a Facebook user); conversations stay, unlinked. Returns `{"url", "confirmation_code"}` as Meta requires; `url` is `<APP_BASE_URL>/api/meta/data-deletion/{code}`. Same errors as deauthorize. |
| GET | `/api/meta/data-deletion/{code}` | public (shows only a code's state) | 200 | Status of a deletion: `{"confirmationCode", "status": "COMPLETED", "requestedAt"}`. Deletion runs inside the callback, so every issued code is completed. The code is HMAC-signed, so nothing about the user is stored; `404` for a code not issued here. |
| GET | `/api/meta/webhooks` | public (the verify token is the check) | 200 | Meta's subscription check. Returns `hub.challenge` as plain text when `hub.mode` is `subscribe` and `hub.verify_token` matches `META_WEBHOOK_VERIFY_TOKEN`; `403` otherwise. |
| GET | `/api/organizations/{id}/files/{fileId}` | `ADMIN` or `AGENT` of it | 200 / 206 | A stored file (a sent attachment or the copy of a customer's media) for the inbox. An attachment with a `fileId` is read here; the web app streams it through its own route `/api/organizations/{id}/files/{fileId}`, which adds the session token. `Content-Type` is the stored type, `Content-Length`, `Accept-Ranges: bytes`, `X-Content-Type-Options: nosniff`, `Content-Disposition: inline` with the encoded file name, `Cache-Control: max-age=300, private`. A `Range` header gives `206` with `Content-Range` (`416` outside the file). `401` no token, `404` non-member (also a removed one), another organization's file or unknown id. |
| GET | `/api/files/{fileId}?expires=&signature=` | public on purpose (the HMAC signature is the check) | 200 / 206 | The link Meta fetches when an agent sends a file. Valid for `app.signed-file-url-ttl` (1 hour). Same headers as above with `Cache-Control: no-store`. `404` for a missing, expired or tampered signature, a link signed for another file, or an unknown id. |
| POST | `/api/meta/webhooks` | public (the `X-Hub-Signature-256` is the check) | 200 | Receive a Messenger (`page`) or Instagram event. The signature is verified over the raw body with that product's app secret, then the event is stored unprocessed and `200` is returned; a scheduled worker processes it entry by entry, retries a failing event with back-off and marks it failed after 10 attempts or 24h (`meta.webhook.processing{result=processed|retried|failed}`, see `docs/meta-webhooks.md`). `401` bad or missing signature, `400` body not JSON, `503` app secret not set. A refused delivery logs one WARN line (reason class and object only) and counts in `meta.webhook.deliveries{result=rejected}`, an accepted one in `{result=accepted}`. Other Meta products are acknowledged and not stored. Manual step: in the Meta app dashboard the Messenger and Instagram webhook callback URL must be `<APP_BASE_URL>/api/meta/webhooks` (another path such as `/api/webhooks/meta` answers `401`). At startup and every `app.meta.subscription-check.interval` every connected Page and Instagram account whose subscription is missing is subscribed again (see `docs/meta-webhooks.md`). |
| GET | `/api/admin/organizations` | `OWNER` only | 200 | Every organization with its member count (`page`, `size` max 100). |
| GET | `/api/admin/users` | `OWNER` only | 200 | Every user account (`id`, `email`, `fullName`, `enabled`, `roles`), the caller's own account first, then sorted by email (`page`, `size` max 100). |
| PATCH | `/api/admin/users/{userId}` | `OWNER` only | 200, 404, 422 | Body `{"enabled": boolean}` enables or disables an account. Disabling revokes its refresh tokens and closes its live sessions (`4003`); repeating it is a no-op; an `OWNER` account cannot be disabled (422). |

Errors use RFC 9457 problem-detail JSON. Swagger UI is served only when `SWAGGER_ENABLED=true` (local `.env`).

Notes on the auth endpoints:
- `/api/auth/refresh` and `/api/auth/logout` are verb-style paths by convention: they are auth actions, not resources.
- `logout` is public by design. It revokes the refresh token in the request body, so it needs no access token.
- Role rules: `register`, `login`, `refresh` and `logout` are public; `me` needs any authenticated role (`OWNER`, `ADMIN` or `AGENT`).
- Error bodies for the `409`s: `{"status":409,"title":"Conflict","detail":"Setup is already complete"}`, `"Setup is required before accounts can be created"` and `"An account with this email already exists"`. The shape is always RFC 9457 `status`, `title`, `detail`.

### Realtime (live inbox updates)
`POST /api/organizations/{id}/realtime/tickets` (bearer token) returns a single-use ticket. Open `ws(s)://<api>/ws/inbox?ticket=<ticket>` from the web app origin (`FRONTEND_URL`; other origins get `403`; a missing, used or expired ticket gets `401`). The session is bound to that organization and receives only its events as JSON text frames, for example `{"type":"message.created","conversationId":"...","messageId":"...","channel":"MESSENGER","direction":"INBOUND","newConversation":false,"message":{"id","direction","status","failureReason","text","sentAt","senderId","senderName","attachments"}}`. When a delivery or read receipt moves message statuses, the server pushes `{"type":"participant.updated","conversationId":"..."}` once for that conversation and clients refresh it. After a customer's name is fetched from Meta the server also pushes `{"type":"participant.updated","conversationId":"..."}` and clients refresh that conversation. When a conversation is assigned, reassigned or unassigned (automatically or by an admin) the server pushes, after commit, `{"type":"conversation.assigned","conversationId":"...","assigneeMembershipId":"..."}` (`null` when unassigned) to that organization only; open lists refresh and the open thread refreshes when the id matches. The client sends the text `ping` every ~30 s and gets `{"type":"pong"}`; a session silent for 90 s is closed (code `4001`), the oldest of a user's more than 5 sessions is closed with `4002`. Tuning: `app.realtime.*` in `application.yml`. When a member is removed from (or leaves) the organization, their sessions for that organization are closed with `4003` (access revoked); their other organizations stay connected. When a user account is disabled, their sessions in every organization are closed with `4003`. A role change closes nothing, because both organization roles (ADMIN, AGENT) have access. When the organization is deleted, all of its sessions are closed with `4003`. A text frame above `app.realtime.max-frame-bytes` (8192) closes the session with `1009`. Revoking a sign-in session (logout, "sign out this device", log out elsewhere, a password change) closes the sockets opened with it with `4003`. The ticket endpoint answers `429` (with a `Retry-After` of the rate window in seconds) once a user holds `app.realtime.max-outstanding-tickets` (5) unredeemed tickets or asks for more than `app.realtime.max-tickets-per-window` (20) per `app.realtime.ticket-rate-window` (1 m). The Origin is checked before the ticket is redeemed, so a foreign Origin never burns a ticket.

Close codes: `1009` frame too big, `4001` idle, `4002` too many sessions, `4003` access revoked.

Ops: the ticket travels in the query string (`/ws/inbox?ticket=...`). The application never logs it at the default log levels (do not enable `DEBUG` for `org.springframework.security` or `org.springframework.web` in production: Spring Security's request line includes the query), but a reverse proxy or the Caddy access logs may record query strings; redact the `ticket` parameter there (this cannot be fixed in code). A ticket is single use and expires in 30 s, which limits the damage of a leaked log line.

Limitation: tickets and sessions are in memory, so more than one backend instance needs a shared ticket store and a broker. Scheduled jobs and imports are safe on several instances (advisory locks); see `docs/deployment.md`, section 8.

**Sending a reply over the socket.** The web app never sends a reply through an HTTP request to send it (a file is only uploaded over HTTP first, see Sending a file). It writes `{"type":"send","clientMessageId":"...","conversationId":"...","text":"..."}` and only that session gets the answer: `{"type":"send.ack","clientMessageId":"...","message":{...}}` with the stored reply (`QUEUED`), or `{"type":"send.error","clientMessageId":"...","code":"...","retryable":false,"retryAfterSeconds":null,"detail":"..."}`. Codes: `INVALID` (bad frame, blank or over 1000 characters), `NOT_FOUND` (unknown conversation, another organization's, or not a member), `CONFLICT` (the id names another sender's or conversation's reply), `REFUSED` (reply window closed, channel not connected, token rejected), `FORBIDDEN` (account disabled or the sign-in session was revoked), `RATE_LIMITED` (retryable, with `retryAfterSeconds`) and `UNAVAILABLE` (retryable, nothing was stored twice). Every frame is checked again: membership, a live sign-in session, the per-user limit and the reply window, through the same `OutgoingMessageService` as the REST endpoint. The client keeps one unacknowledged reply per conversation (the rest wait, so replies leave in order), resends with the same `clientMessageId` when no answer comes within 8 s or a connection opens again (up to 5 times), and keeps unanswered replies in `localStorage` so a reload sends them again. A repeated id is answered with the stored reply, so a resend never sends a reply twice.

**Inbox commands over the socket.** After the first page load the web app runs every inbox read and change over the same socket, never through a Next server action. It writes `{"type":"command","id":"<request id, 1-64 of A-Z a-z 0-9 _ ->","name":"...","args":{...}}` and only that session gets `{"type":"command.result","id":"...","result":...}` or `{"type":"command.error","id":"...","code":"...","detail":"..."}` (codes as for replies: `INVALID` also covers an unknown command or a bad argument). Each command calls the same service as its REST endpoint, as the socket's user, with that user's current roles in the security context, so the role rule (`@PreAuthorize`) and the tenant rule are the endpoint's; a revoked sign-in session or a disabled account is `FORBIDDEN`, another organization's conversation `NOT_FOUND`.

| Command | Args | Same as | Role |
|---|---|---|---|
| `conversations.list` | `channel, q, status, assignee (ME, NONE), page, size` | `GET .../conversations` | any member |
| `conversations.unread-count` | none | `GET .../conversations/unread-count` | any member |
| `conversation.get` | `conversationId` | `GET .../conversations/{id}` | any member |
| `messages.list` | `conversationId, page, size` | `GET .../messages` | any member |
| `conversation.status` | `conversationId, status` | `PATCH .../conversations/{id}` | any member |
| `conversation.read-state` | `conversationId, unread` | `PUT .../read-state` | any member |
| `conversation.assign` | `conversationId, membershipId` (null unassigns) | `POST .../assignment` | ADMIN |
| `products.search` | `conversationId, q, page, size` | `GET .../product-search` | any member |
| `products.preview` | `conversationId, productId` | `GET .../product-shares/preview` | any member |
| `products.share` | `conversationId, productId, text` | `POST .../product-shares` | any member |
| `attachments.upload-slot` | `conversationId` | (first half of `POST .../messages/attachments`) | any member |

**Sending a file.** A file does not fit in a socket frame, so the web app sends it in two steps and still never through Next. `attachments.upload-slot` answers `{"uploadId","expiresInSeconds"}`: a 24-byte random slot bound to that member, organization and conversation, valid for 5 minutes, at most 5 open per user (`RATE_LIMITED` past that). The browser puts the bytes straight to the backend with `PUT /api/realtime/uploads/{uploadId}` (multipart `file`), then writes a normal send frame naming the slot, `{"type":"send","clientMessageId":...,"conversationId":...,"uploadId":"..."}`. That frame runs the same `OutgoingAttachmentService` as the REST endpoint, as that member, once: a repeat of the frame gets the stored reply. Answers and codes are those of a text reply; a bad or rejected file is `INVALID`, a kind the channel cannot carry or a missing `PUBLIC_BASE_URL` `REFUSED`, and an unknown, expired or someone else's slot `INVALID` ("Upload the file again"). Slots live in the memory of one backend instance (`PendingUploads`), so a second instance would need a shared store.

A status or read state change is pushed to the organization after commit as `{"type":"conversation.updated","conversationId":"..."}`, so open lists, threads and the tab title count update without a reload. The web app renders the inbox on the server once, then keeps the list, the open conversation and its messages in the browser: a new message is added from the event itself, a status tick is patched in place, and anything else about a conversation (an assignment, a status or read state change, a customer name, an attachment copy, a history import, a reconnect) reads that piece again with the commands above. Nothing re-renders the page through Next.

When a reply moves to a new status the server pushes `{"type":"message.status","conversationId":...,"messageId":...,"status":"SENT","failureReason":null,"upTo":null}`. A delivery or read receipt covers many messages, so it has `"messageId":null` and `upTo` (the latest send time covered): every outbound message sent up to then moves forward to `status`. The open thread patches those marks in place and refetches only after a reconnect.

After a history import (below) the server pushes one `{"type":"inbox.refresh"}` frame to the organization instead of one `message.created` per imported message; the web app reloads the list and the open thread once.

### Past conversations are imported automatically (Messenger and Instagram)
There is no endpoint and no button. When a Facebook Page or an Instagram account is connected (or reconnected), the server reads its past conversations from Meta in the background and reconciles them with the inbox through the normal pipeline (`IncomingMessageService`, tenant scoped; a new conversation is linked to the connected account). For the window it reads: a message the organization lacks is inserted; one it has is updated only where Meta now knows more (`MessageReconciler`: a body such as `[Attachment]` becomes `[Photo]` or `[Shared post]`, and attachments the message lacks are added, matched by Meta URL against `url` and `source_url` so a copied attachment is never added twice); an equal one is untouched, and nothing absent from Meta is deleted. Read state, sender, conversation and timestamps never change, and a duplicate webhook delivery never reconciles. The import logs counts only: conversations, messages inserted, updated and unchanged. At startup it also imports every connection whose `history_imported_at` is still empty: connections made before this existed, or an import that failed. A failed import leaves the column empty, so the next start or reconnect retries (a connection whose token Meta rejected, `token_invalid_at`, waits for a reconnect instead); what was stored stays and a re-run is idempotent.

Settings (`app.meta.history-import.*` in `application.yml`): the import reads every conversation Meta has and keeps the newest `messages-per-conversation` 50 of each, with no cap on the number of conversations or on total messages by default (optional caps `max-conversations` and `max-messages` exist if an import must be bounded), `page-size` 5 (a bigger page made Instagram answer HTTP 500, Graph code 1, "reduce the amount of data"), `request-timeout` 15s, `worker-threads` 2, `queue-capacity` 100 (one job per account on the `historyImportExecutor` pool; a job that finds the queue full waits for the next start), `max-graph-pages` 100000 (loop guard only: page requests per import), `enabled` true. A hit optional cap ends the import as done (the account is marked), not failed. Meta permissions: `pages_messaging` (Messenger) and `instagram_manage_messages` (Instagram); without them Meta answers with a permission error, the import is logged and retried at the next start. Timestamps are Meta's `created_time`; attachments are stored with their URL in `message_attachments` and a message with no text gets a label (`[Photo]`, `[Video]`, `[Voice message]`, `[Attachment]`); on Instagram a message with neither text nor attachments is looked up once more (`GET /{message-id}?fields=shares`, with a budget of its own of the same size) and each shared post or reel becomes a `LINK` attachment labelled `[Shared post]` (a failed lookup leaves the message `[Attachment]` and never fails the import); customer names come from the Graph participants and never overwrite a name already stored. The one-import-per-account guard is a PostgreSQL advisory lock, so it holds across instances; the job queue is in memory per instance.

Reply windows: before every send (text, attachment and product share) `MessagingEligibilityService` checks the customer's latest message. Up to 24 hours after it (inclusive) the reply is `STANDARD` and goes out with `messaging_type: RESPONSE`. From 24 hours to 7 days it is `HUMAN_AGENT` only when that channel's app approval flag is on (`META_HUMAN_AGENT_MESSENGER_APPROVED`, `META_HUMAN_AGENT_INSTAGRAM_APPROVED`, both `false` by default), and goes out with `messaging_type: MESSAGE_TAG` and `tag: HUMAN_AGENT`; the tag is never sent while the flag is off. Otherwise the reply is `CLOSED`, or `NO_CUSTOMER_MESSAGE` when the customer never wrote; both answer `422` without calling Meta or storing a file. The conversation detail returns the decision as `replyEligibility` and the end of the current window as `replyWindowEndsAt` (null when no reply is allowed).

View-once photos: an Instagram disappearing photo arrives as the sender's echo (no media) and the receiver's normal photo. Our own show as the note "Disappearing photo. It isn't kept or shown here." With `META_HIDE_VIEW_ONCE=false` (default) a received view-once photo is kept permanently like any photo; with `true` it is recognised by the echo's timestamp (a heuristic) and stored only as that note, never downloaded or copied. Details in `docs/meta-webhooks.md`.


Recent-message sync: the webhook is the fast path and a scheduled sync is the safety net behind it. At startup and every `app.meta.sync.interval` (10m) what changed on each connected Page and Instagram account since its last good run (minus a 15 minute `overlap`; `first-window` 1d for an account never synced) is read from Meta, newest conversations first, stopping at the first conversation or message older than that, so a quiet account costs one request and a long outage is read in full (`max-conversations` 1000 and `messages-per-conversation` 200 are only safety ceilings), and any message the organization lacks is stored (idempotent, nothing deleted; one failing account never stops the others). The time of the last good run is kept in `last_synced_at` on `meta_connected_pages` and `meta_connected_accounts`. `app.meta.sync.enabled=false` turns it off. Accounts are taken round-robin across organizations by `parallelism` (4) workers, each account with a time budget `account-budget` (2m).

Graph rate limits: every Meta read checks the `X-App-Usage` and `X-Business-Use-Case-Usage` headers and Graph's throttle codes (4, 17, 32, 613, 80000-80014). At `app.meta.rate-limit.app-usage-threshold` (90%) or on a throttle, the account (or, for code 4 and app usage, the whole app) backs off for Meta's regain time, else a jittered wait doubling from `base-backoff` (5m) to `max-backoff` (1h); the import and sync skip it meanwhile. Sends are never retried: a throttled send answers `503` with `Retry-After` when Meta gave one. Details in `docs/meta-webhooks.md`.

Token health: Instagram long-lived tokens last 60 days, so `InstagramTokenRefreshJob` refreshes them before they expire (`token_expires_at`, settings `app.meta.token-refresh.*`). When Meta rejects a token (Graph 190 or a revoked permission) on a send, a sync or an import, the connection gets `token_invalid_at`: a send answers `422` "Reconnect this channel", and the import and sync skip the connection until it is reconnected, which clears the mark. Details in `docs/meta-webhooks.md`.

## Run with Docker
```bash
docker compose up --build
```
Add `--profile dev` to also start Mailpit, a local mail catcher for invitation emails (inbox <http://localhost:8025>; set `SMTP_HOST=mailpit` and `SMTP_PORT=1025` in `.env`).

Starts PostgreSQL, RabbitMQ (the broker for the webhook and send queues, data in the named volume `rabbitmq-data`; its login is `RABBITMQ_DEFAULT_USER` / `RABBITMQ_DEFAULT_PASS` in `backend/.env`, equal to `RABBITMQ_USER` / `RABBITMQ_PASSWORD`), the backend `app` (<http://localhost:8080>, production settings) and the `frontend` (<http://localhost:3000>). Configuration comes only from `.env` (copy `.env.example`): `POSTGRES_PASSWORD`, `JWT_SECRET`, `CORS_ALLOWED_ORIGINS` and `NEXT_PUBLIC_API_URL` are required, there are no default secrets. Invitation email uses `SMTP_*`, `MAIL_FROM` and `FRONTEND_URL` (non-secret defaults in compose; blank `SMTP_HOST` sends nothing). Product images need the `S3_*` variables (see `.env.example`), passed through to the app as-is: `S3_ENDPOINT` (optional, blank for AWS), `S3_REGION`, `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY`, `S3_PATH_STYLE_ACCESS` and `S3_PUBLIC_BASE_URL`. Compose sets `S3_REQUIRED=true`, so the app refuses to start while the bucket, keys or public base URL are blank. The frontend also reads `API_URL` (server-side backend address, set to `http://app:8080` in compose; defaults to `NEXT_PUBLIC_API_URL` outside Docker). Start order: database and broker, then app (health-checked), then frontend. Data lives in the named volume `postgres-data`. Session locations on a local run: `pnpm geoip` once (downloads to `backend/geoip/`, git-ignored), then restart the backend. Session locations in compose: compose downloads the free DB-IP City Lite database into the app image at build time (`GEOIP_DB_URL` blank is that default, a direct link to your own `.mmdb` or `.mmdb.gz` replaces it, `none` skips it; DB-IP data is CC BY 4.0, credit [DB-IP.com](https://db-ip.com)) and points `GEOIP_DB_PATH` at it; if the download fails the app still starts and sessions show no location. In the CI image build the backend image uses the DB-IP default.

## Monitoring
Actuator exposes `health` (public), and `info`, `metrics` and `prometheus` (ADMIN access token; `/actuator/prometheus` also accepts
the shared `X-Scrape-Token` header that Prometheus sends, set by `METRICS_SCRAPE_TOKEN`). Config lives in `ops/`:
`ops/prometheus/prometheus.yml` (local) and `prometheus.prod.yml` (production) scrape `/actuator/prometheus`, `alerts.yml` holds nine alert
rules (backend down, 5xx rate, DB pool, disk, plus five messaging rules: webhook backlog age, failed webhook events, send failure ratio, token refresh, sync failures; meters in `docs/meta-webhooks.md`; no Alertmanager, so they are only visible in the UI), and
`ops/grafana/connecta-dashboard.json` is a Grafana dashboard (JVM heap, request rate, p95 latency, 5xx rate, DB pool, and a Messaging row: webhook processing and backlog, send outcomes, sync and import, token refresh, Graph back-offs, executors), provisioned from
`ops/grafana/provisioning/`. In production `deploy/docker-compose.monitoring.yml` (deployed by the CI workflow with the app; only `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD` and `GRAFANA_DOMAIN` are set by hand in the server's `.env`)
runs Prometheus, Grafana and node-exporter on the internal network; Grafana is served by Caddy at `https://<GRAFANA_DOMAIN>` (own login, DNS record needed) and also bound to `127.0.0.1:3001` of the server (SSH tunnel).
To try it against a backend run on your machine, see "Run monitoring locally" in [docs/operations.md](docs/operations.md) (`ops/docker-compose.monitoring.local.yml`).
Backend logs are JSON lines in production. Dashboard tour, alert meanings and the runbook: [docs/operations.md](docs/operations.md).
Bonus mapping: Actuator (health, info, metrics), Prometheus application metrics (Micrometer, `/actuator/prometheus`), Grafana dashboard
(provisioned file) and the VPS deployment as the second platform. The monitoring stack and the VPS have not been run on a real server yet.

## CI/CD
GitHub Actions: one workflow, `.github/workflows/ci.yml`. Every PR and every push to `develop` and `main` runs the backend and frontend tests (Maven and pnpm caches on); PRs also run commitlint and a `docker compose config` check. Feature PRs are squash-merged into `develop`; a release PR `develop` -> `main` is merged with a merge commit. On a push to `main` only, the same workflow continues once the tests pass: it builds both Docker images (layer cache on) and pushes them to GHCR tagged with the commit SHA and `latest`, then deploys to the VPS over SSH (the deploy job copies the compose files, the Caddyfile and the monitoring config, then runs `docker compose pull` and `up -d` for the app and the monitoring stack in the server's install directory). Without the secrets `SSH_HOST`, `SSH_USER`, `SSH_PRIVATE_KEY` and the variable `NEXT_PUBLIC_API_URL` the build and deploy are skipped with a notice and the workflow stays green.

## Deployment
Production is one VPS running `deploy/docker-compose.prod.yml`: Caddy (HTTPS for `APP_DOMAIN`, `API_DOMAIN`, `FILES_DOMAIN`), frontend, backend, PostgreSQL, RabbitMQ and MinIO, all on an internal Docker network where only Caddy publishes ports 80 and 443. Settings live in an env file on the server (`deploy/.env.production.example` documents every variable). Step-by-step setup, DNS records, GitHub secrets and rollback: [docs/deployment.md](docs/deployment.md). Logs, secret rotation and troubleshooting: [docs/operations.md](docs/operations.md). The team deploys to a VPS instead of Render.
