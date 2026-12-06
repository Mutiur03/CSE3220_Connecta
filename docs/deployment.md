# Deployment and operations (VPS)

Connecta runs on one Linux VPS (Ubuntu 22.04 or 24.04) with Docker Compose behind Caddy. GitHub Actions tests the code, builds the
images, pushes them to GHCR and deploys over SSH on every push to `main`. The team chose a VPS instead of Render, so this is the
"additional deployment platform" of the course bonus and the automatic-deploy requirement.

The Meta (Messenger and Instagram) side of the deployment, such as webhook URLs and tokens, is described in
[meta-webhooks.md](meta-webhooks.md).

## Contents

1. [Overview](#1-overview)
2. [What is manual](#2-what-is-manual)
3. [DNS](#3-dns)
4. [Server prerequisites and the env file](#4-server-prerequisites-and-the-env-file)
5. [GitHub configuration](#5-github-configuration)
6. [CI/CD pipeline and deploy](#6-cicd-pipeline-and-deploy)
7. [Monitoring](#7-monitoring)
8. [Operations runbook](#8-operations-runbook)
9. [Running more than one backend instance](#9-running-more-than-one-backend-instance)

## 1. Overview

```
Internet -> Caddy (80/443, automatic HTTPS) -> frontend :3000   (APP_DOMAIN)
                                            -> app :8080        (API_DOMAIN: REST, /ws/inbox, Meta webhook; /actuator blocked)
                                            -> minio :9000      (FILES_DOMAIN, public bucket, GET/HEAD only)
                                            -> grafana :3000    (GRAFANA_DOMAIN)
app -> postgres :5432, rabbitmq :5672, minio :9000      (compose network "connecta"; only Caddy publishes ports)
prometheus -> app :8080/actuator/prometheus, node-exporter
```

| Service | Image | Role | Data volume |
|---|---|---|---|
| `caddy` | `caddy:2.8-alpine` | HTTPS termination, security headers, compression, 9 MB request cap; the only service with published ports (80, 443, 443/udp) | `caddy-data`, `caddy-config` |
| `frontend` | `ghcr.io/<owner>/connecta-frontend` | Next.js web app; reaches the backend as `http://app:8080` | none |
| `app` | `ghcr.io/<owner>/connecta-backend` | Spring Boot API, WebSocket, Meta webhook, Flyway migrations on start | none |
| `postgres` | `postgres:17-alpine` | Primary database | `postgres-data` |
| `rabbitmq` | `rabbitmq:4-alpine` | Broker for the webhook queue and outgoing send jobs | `rabbitmq-data` |
| `minio` + `minio-init` | `pgsty/minio`, `pgsty/mc` | S3-compatible storage for product images and message files; `minio-init` creates the public-read bucket once | `minio-data` |
| `prometheus`, `grafana`, `node-exporter` | `prom/prometheus`, `grafana/grafana`, `prom/node-exporter` | Monitoring (section 7) | `prometheus-data`, `grafana-data` |

Files:

| File | Purpose |
|---|---|
| `deploy/docker-compose.prod.yml` | Application stack (Caddy, frontend, backend, PostgreSQL, RabbitMQ, MinIO) |
| `deploy/docker-compose.monitoring.yml` | Monitoring stack, layered over the first file |
| `deploy/Caddyfile` | One site block per domain |
| `deploy/.env.production.example` | Every setting, documented; copied to the server as `.env` |
| `.github/workflows/ci.yml` | Tests, image build, deploy |
| `ops/` | Prometheus config and alert rules, Grafana dashboard and provisioning, local monitoring compose file, Cloudflare webhook fan-out Worker |

Every container logs to the Docker `json-file` driver with rotation (3 files of 10 MB), restarts with `unless-stopped`, and has a
healthcheck where the image supports one; `depends_on` waits for healthy dependencies. All credentials come from the env file; none
is hardcoded. Swagger is off in production (`SWAGGER_ENABLED=false`), and `/actuator/*` is not reachable from the internet (Caddy
answers `404` on the API domain).

## 2. What is manual

Nothing in this list is done by CI:

- Renting the VPS and the domain, and creating the DNS records.
- Preparing the server (section 4).
- Writing `/opt/connecta/.env` on the server. It is the only file you place by hand; the deploy copies the compose files, the Caddyfile
  and the monitoring config. It must include `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD` and `GRAFANA_DOMAIN` (plus its DNS
  record), or the deploy stops before changing anything.
- Adding the GitHub secrets and variables (section 5).
- Registering the Meta webhook, OAuth redirect and deauthorize/data-deletion URLs with the production hostnames. Webhook callback URL:
  `https://<API_DOMAIN>/api/meta/webhooks` with verify token `META_WEBHOOK_VERIFY_TOKEN`; OAuth redirect URI:
  `https://<API_DOMAIN>/api/meta/oauth/callback`. The full list is in [meta-webhooks.md](meta-webhooks.md#2-setup).
- Database backups: there is no automated backup in this setup (a deliberate decision, see section 8).

Not verified yet: the whole chain was written without a real VPS. Expect to fix small things on the first real deploy.

## 3. DNS

Four records (A, plus AAAA if the VPS has IPv6) to the VPS address. The names are yours; these are examples:

| Name | Serves |
|---|---|
| `app.example.com` | web app (`APP_DOMAIN`) |
| `api.example.com` | backend API, WebSocket and Meta webhook (`API_DOMAIN`) |
| `cdn.example.com` | product images and files from MinIO (`FILES_DOMAIN`; the name is only a convention) |
| `grafana.example.com` | Grafana dashboards (`GRAFANA_DOMAIN`) |

DNS must resolve before the first start, otherwise Caddy cannot get certificates (it retries, so it recovers once DNS is right).
Cloudflare proxying (orange cloud) in front of the files domain is an optional later step for caching; start with plain DNS so Caddy
can get its certificate.

## 4. Server prerequisites and the env file

- Ubuntu 22.04 or 24.04 with Docker and the compose plugin (`docker compose version` works).
- Roughly 1 GB of free memory for RabbitMQ (150-300 MB) and the monitoring stack on top of the app (`free -m`).
- Ports 22, 80 and 443 (tcp, and 443 udp for HTTP/3) open in the firewall. Nothing else needs to be public.
- The deploy runs as `root` (secret `SSH_USER=root`), with the GitHub Actions public key in `/root/.ssh/authorized_keys`. Make a key
  pair used only for this on your machine: `ssh-keygen -t ed25519 -f connecta-deploy -C github-actions`. The key has full control of
  the server: keep SSH key-only (`PermitRootLogin prohibit-password`) and pin the host key with the `VPS_KNOWN_HOSTS` secret.
- Confirm `ssh -i connecta-deploy root@<host>` works. The deploy creates `/opt/connecta` (or your `VPS_DIR`) itself.

Put the env file on the server (repeat only when a setting changes):

```bash
ssh root@<host> "mkdir -p /opt/connecta"
scp deploy/.env.production.example root@<host>:/opt/connecta/.env
ssh root@<host> "chmod 600 /opt/connecta/.env && nano /opt/connecta/.env"
```

Replace every `CHANGE` value and the domains. Generate secrets with `openssl rand -base64 48` (`JWT_SECRET`),
`openssl rand -base64 32` (`META_TOKEN_KEY`, `METRICS_SCRAPE_TOKEN`) and `openssl rand -base64 24` (database, RabbitMQ and MinIO
passwords). Every variable is documented inside the file. Summary:

| Group | Variables |
|---|---|
| Hostnames | `APP_DOMAIN`, `API_DOMAIN`, `FILES_DOMAIN`, `GRAFANA_DOMAIN`, `ACME_EMAIL` |
| Images | `GHCR_OWNER` (lower-case GitHub owner), `IMAGE_TAG` (the deploy overrides it with the commit SHA) |
| PostgreSQL | `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `DB_POOL_SIZE` (default 20) |
| RabbitMQ | `RABBITMQ_USER` (default `connecta`), `RABBITMQ_PASSWORD` (required, no default), `WEBHOOK_CONSUMERS` (default 2) |
| Auth and encryption | `JWT_SECRET` (32+ random bytes), `META_TOKEN_KEY` (32 random bytes, base64) |
| Storage (MinIO) | `S3_BUCKET`, `S3_REGION`, `MINIO_ROOT_USER`, `MINIO_ROOT_PASSWORD` |
| Invitation e-mail | `MAIL_FROM`, `SMTP_HOST` (empty: nothing is sent, the admin can still copy the link), `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `SMTP_STARTTLS` |
| Meta | `META_APP_ID`, `META_APP_SECRET`, `META_GRAPH_API_VERSION`, `META_MESSENGER_CONFIG_ID`, `META_INSTAGRAM_APP_ID`, `META_INSTAGRAM_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, `META_HIDE_VIEW_ONCE`, `META_HUMAN_AGENT_*_APPROVED` (blank app values make the Meta features answer `503`) |
| Tuning | `PRESENCE_GRACE_PERIOD`, `PRESENCE_HEARTBEAT_INTERVAL`, `LOG_FORMAT` (`logstash` or `ecs`) |
| Monitoring | `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD` |

Derived by the compose file, do not set: `CORS_ALLOWED_ORIGINS` and `FRONTEND_URL` (from `APP_DOMAIN`), `APP_BASE_URL` and
`PUBLIC_BASE_URL` (from `API_DOMAIN`), `S3_ENDPOINT`, `S3_PUBLIC_BASE_URL`, `DB_URL`, `S3_REQUIRED`, `SPRING_FLYWAY_ENABLED`,
`GEOIP_DB_PATH` (the GeoIP database is baked into the backend image), `API_URL` (frontend to backend over the compose network).
Behind Caddy the backend trusts `X-Forwarded-*` (`forward-headers-strategy: framework`), so sessions record the client IP.

## 5. GitHub configuration

Settings -> Secrets and variables -> Actions:

| Kind | Name | Value |
|---|---|---|
| Secret | `SSH_HOST` | server address or hostname |
| Secret | `SSH_USER` | `root` |
| Secret | `SSH_PRIVATE_KEY` | contents of the private key `connecta-deploy` |
| Secret (optional) | `VPS_PORT` | SSH port if not 22 |
| Secret (optional) | `VPS_KNOWN_HOSTS` | output of `ssh-keyscan -p <port> <host>`; without it the workflow trusts the key it sees on each run |
| Variable | `NEXT_PUBLIC_API_URL` | `https://api.example.com` (baked into the frontend image at build time; changing the API domain means a new image build) |
| Variable (optional) | `VPS_DIR` | install directory, default `/opt/connecta` |

If a required secret or variable is missing, the workflow still goes green: the image build and deploy are skipped with a notice that
names what is missing.

Also set Settings -> Actions -> General -> Workflow permissions to "Read and write" (the workflow asks for `packages: write` itself).
The images are private by default in GHCR; the workflow logs the server in with the run's token on each deploy.

Branch protection (configured in the repository settings, not in the workflow): `main` and `develop` require a pull request and one
approval, forbid force pushes and deletion. `develop` accepts squash merges only; `main` accepts merge commits only (a release PR from
`develop`).

## 6. CI/CD pipeline and deploy

`.github/workflows/ci.yml` runs on every pull request and on pushes to `main` and `develop`.

| Job | Runs on | What it does |
|---|---|---|
| `backend` | PR, push | Java 17, Maven cache, `./mvnw -B test`, then fails the build if any test was skipped (so a missing Docker for the database tests cannot hide) |
| `frontend` | PR, push | Node 24, pnpm cache, `pnpm install --frozen-lockfile`, `pnpm lint`, `pnpm test`, `pnpm build` |
| `commitlint` | PR | Every commit in the PR passes the Conventional Commits rules |
| `compose` | PR | `docker compose config` for the dev and production compose files (with and without monitoring) and `caddy validate` for the Caddyfile |
| `gate` | push to `main` | Checks the required secrets and variables; if any is missing the deploy is skipped with a notice |
| `images` | push to `main`, after `backend`, `frontend`, `gate` | Builds `connecta-backend` and `connecta-frontend`, tags each with the commit SHA and `latest`, pushes to `ghcr.io/<owner>/` (Docker layer cache in the Actions cache) |
| `deploy` | after `images` | Deploys over SSH (below). Runs one at a time (`concurrency: deploy`, no cancel) |

A red build blocks the merge. The deploy job, over SSH, in the install directory on the server:

1. Refuses to continue unless `.env` sets `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD` and `GRAFANA_DOMAIN`. Nothing is changed in
   that case.
2. Copies `docker-compose.prod.yml`, `docker-compose.monitoring.yml` and the `Caddyfile` from that commit, and unpacks
   `ops/prometheus/prometheus.prod.yml`, `ops/prometheus/alerts.yml`, `ops/grafana/connecta-dashboard.json` and
   `ops/grafana/provisioning/`.
3. Logs the server in to GHCR with the run's token.
4. `docker compose pull` and `docker compose up -d --remove-orphans` for that commit's tag, with both compose files.
5. Restarts Prometheus and Grafana so changed rules and dashboards load, and reloads Caddy.

Flyway migrations run when the backend starts. Check with `docker compose ps` and the logs. The first deploy starts with an empty
database: open `https://<APP_DOMAIN>/setup` to create the owner account.

To change a dashboard or an alert, edit the file under `ops/` and merge; there is nothing to copy by hand.

### Rolling back

There is no automatic rollback. To go back to an older version, merge a revert of the bad change into `main`; the push deploys it like
any other. Flyway migrations are not reverted: a rollback starts the old image against the already migrated database, which works
only if the new migration was additive (a new nullable column or table). A migration that dropped or renamed something cannot be
rolled back by swapping images: fix forward with a new migration. Write migrations so the previous image still works with the new
schema, and review risky ones before deploying.

## 7. Monitoring

The stack in `deploy/docker-compose.monitoring.yml` is deployed by CI together with the app: Prometheus (15 days or 2 GB of data),
Grafana and node-exporter, all on the internal network, data on the named volumes `prometheus-data` and `grafana-data`. The only
manual step is the three env values (`METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD`, `GRAFANA_DOMAIN`) and the DNS record.

**Scraping.** Prometheus calls `app:8080/actuator/prometheus` over the compose network with the header
`X-Scrape-Token: <METRICS_SCRAPE_TOKEN>`. The backend accepts that shared secret for this one endpoint only (an ADMIN access token also
works). Caddy answers `404` for `/actuator`, so the endpoint is not public. A blank `METRICS_SCRAPE_TOKEN` disables the token.
Host metrics (CPU, memory, disk) come from node-exporter; it runs on the compose network, so network-interface metrics are the
container's, not the host's.

**Grafana access.** Caddy serves it at `https://<GRAFANA_DOMAIN>` (certificate from Let's Encrypt). Log in with `GRAFANA_ADMIN_USER` and
`GRAFANA_ADMIN_PASSWORD`. Grafana is the only protection: sign-up and anonymous access are off and repeated failed logins are locked
out, so keep the password long. The admin password is read only when Grafana creates its database; change it later in the Grafana UI
or with `docker exec connecta-grafana grafana cli admin reset-admin-password <new>`. To close the public address, remove the
`{$GRAFANA_DOMAIN}` block from the Caddyfile (and the `GRAFANA_DOMAIN` lines from the monitoring compose file); Grafana also listens
on `127.0.0.1:3001` of the server, so an SSH tunnel still works:

```bash
ssh -L 13001:127.0.0.1:3001 root@<host>     # then http://localhost:13001
```

**By hand (debugging).** In the install directory:
`docker compose --env-file .env -f docker-compose.prod.yml -f docker-compose.monitoring.yml up -d`. Stop only the monitoring with
`docker rm -f connecta-prometheus connecta-grafana connecta-node-exporter` (data volumes stay; the next deploy starts it again).

**Run monitoring locally.** For a backend run on the host (`localhost:8080`), `ops/docker-compose.monitoring.local.yml` starts
Prometheus and Grafana with host networking. It needs a Docker engine that supports `network_mode: host` (Linux engine) and a running
backend. Set `METRICS_SCRAPE_TOKEN` in `backend/.env` (`openssl rand -hex 24`) and restart the backend; the file is read only through
`--env-file`.

```bash
docker compose --env-file backend/.env -f ops/docker-compose.monitoring.local.yml up -d
docker compose --env-file backend/.env -f ops/docker-compose.monitoring.local.yml down
```

Grafana: http://localhost:3001 (anonymous admin, local only; the dashboard is in the Connecta folder). Prometheus:
http://localhost:9090. In http://localhost:9090/targets the `connecta-backend` target must be UP (a 401 or 403 means the token in
`backend/.env` differs from the one the running backend started with). The node-exporter panels and the `DiskAlmostFull` alert stay
empty locally because there is no node job.

### Dashboard "Connecta Backend" (folder Connecta)

| Panel | Reads as |
|---|---|
| JVM heap used | Memory the backend holds. A steady climb that never drops after garbage collection means a leak or too small a heap |
| HTTP request rate | Requests per second. A drop to zero with the site up means traffic is not reaching the backend |
| HTTP p95 latency | 95 percent of requests are faster than this. Rising latency with a flat request rate usually means the database |
| HTTP 5xx rate | Server errors per second. Should be flat zero |
| DB pool connections | Active connections against the pool maximum. Active touching the maximum means requests wait for the database |
| Messaging row | Webhook, outbound queue, sync and token metrics (see [meta-webhooks.md](meta-webhooks.md#15-metrics-and-alerts)) |

The dashboard JSON is `ops/grafana/connecta-dashboard.json`, provisioned read-only from `ops/grafana/provisioning/` (datasource uid
`prometheus`). Edit the JSON in git, not in the UI.

### Alerts

Rules live in `ops/prometheus/alerts.yml`. There is no Alertmanager, so nothing is e-mailed or paged: alerts show in the Prometheus UI
(`docker exec -it connecta-prometheus wget -qO- http://127.0.0.1:9090/api/v1/alerts` on the server) and in Grafana under Alerting.
Wire an Alertmanager if someone must be woken up.

| Alert | Fires when | First step |
|---|---|---|
| `BackendDown` | the backend cannot be scraped for 2 min | `$DC ps`, `$DC logs --tail 200 app`; see "Backend unhealthy". A wrong `METRICS_SCRAPE_TOKEN` looks the same |
| `HighServerErrorRate` | over 5 percent of requests are 5xx for 5 min | read the `ERROR` log lines of `app`; roll back if it began with a deploy |
| `DbPoolSaturated` | over 90 percent of the pool in use for 5 min | look for slow queries (`docker exec connecta-postgres psql -U ... -c "select * from pg_stat_activity"`), restart `app` if connections leak |
| `DiskAlmostFull` | root disk over 85 percent for 10 min | see "Disk full" |
| Messaging alerts | webhook backlog, failing events, send failures, token refresh, sync, outbound queue | listed in [meta-webhooks.md](meta-webhooks.md#15-metrics-and-alerts) |

## 8. Operations runbook

All commands run on the server in `/opt/connecta`. Shorthand used below:

```bash
cd /opt/connecta
DC="docker compose --env-file .env -f docker-compose.prod.yml"
# with monitoring running add:  -f docker-compose.monitoring.yml
```

### Health and status

| Check | How |
|---|---|
| All containers | `$DC ps` |
| Backend | `docker inspect -f '{{.State.Health.Status}}' connecta-app`, or `docker exec connecta-app wget -qO- http://127.0.0.1:8080/actuator/health` (`{"status":"UP"}`) |
| Database | `docker exec connecta-postgres pg_isready -U "$POSTGRES_USER"` |
| RabbitMQ | `docker inspect -f '{{.State.Health.Status}}' connecta-rabbitmq` |
| Public site | `curl -fsS https://<APP_DOMAIN>/` |
| Actuator is private | `curl -s -o /dev/null -w '%{http_code}' https://<API_DOMAIN>/actuator/health` must print `404` |

### Logs

```bash
$DC logs -f --tail 100 app            # or caddy, frontend, postgres, rabbitmq, minio, prometheus, grafana
$DC logs --since 30m app | grep -i error
```

The backend writes one JSON object per line (Spring Boot structured logging, `LOG_FORMAT=logstash`), so it can be filtered with `jq`:

```bash
$DC logs --no-log-prefix app | jq -c 'select(.level=="ERROR") | {"@timestamp", logger_name, message}'
```

Set `LOG_FORMAT=ecs` in `.env` for the ECS dialect. There is no request or trace id in the log lines (no MDC filter exists): correlate by
time and logger name. Logs must carry no personal data or secrets; report any line that does.

### Restart one service

```bash
$DC restart app                    # backend only (frontend and caddy keep running)
$DC up -d --force-recreate app     # also re-reads .env changes
```

### Secrets

Edit `.env` (chmod 600), then `$DC up -d` so containers pick it up.

- `JWT_SECRET`: changing it invalidates every access token at once; refresh tokens are stored hashed in the database, so users stay
  signed in after the next refresh. The effect is brief.
- `META_TOKEN_KEY`: do not rotate casually. Stored Meta tokens are encrypted with it; a new key makes the existing Meta connections
  unreadable and each organization must reconnect.
- `POSTGRES_PASSWORD`: also change it inside the database or the app cannot connect:
  `docker exec connecta-postgres psql -U "$POSTGRES_USER" -c "ALTER USER \"$POSTGRES_USER\" PASSWORD 'new'"`, then update `.env` and
  recreate `app`.
- `RABBITMQ_PASSWORD`: the login is created when the volume is first used. Change it later with
  `docker exec connecta-rabbitmq rabbitmqctl change_password <user> <new>` and update `.env`, or recreate the volume.
- `MINIO_ROOT_*`, `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD`: edit `.env`, recreate the affected services. The Grafana password is
  only read on first start (see section 7).

### Certificates

Caddy renews them itself (certificates and account live in the `caddy-data` volume; do not delete it, Let's Encrypt rate limits apply).
Check: `$DC logs caddy | grep -i -E "certificate|obtain|renew"`. If a renewal fails, the usual cause is DNS no longer pointing at the
server or ports 80 and 443 blocked: fix that, then `$DC restart caddy`.

### RabbitMQ

- **What it carries:** only ids of stored webhook events and outgoing send jobs. The payloads stay in PostgreSQL, so the broker holds no
  customer data of its own.
- **No published port.** Only the backend reaches it over the `connecta` network. Memory use is about 150-300 MB.
- **Data:** named volume `rabbitmq-data`. A redeploy or restart keeps the queues. Back it up by stopping the broker and archiving the
  volume (its name is prefixed with the compose project, see `docker volume ls`):

  ```bash
  $DC stop rabbitmq
  docker run --rm -v connecta_rabbitmq-data:/d -v "$PWD":/b alpine tar czf /b/rabbitmq-data.tgz -C /d .
  $DC start rabbitmq
  ```

  Losing the volume loses no customer data: the events and messages are still in PostgreSQL and the sweepers publish them again.
- **If the broker is down:** received webhook events and queued replies wait in PostgreSQL and the sweepers republish them once the
  broker is back. `/actuator/health` stays green.
- **Deploy:** the workflow runs `pull` and `up -d --remove-orphans` on the whole compose file and lists no services. The first deploy
  fails until `RABBITMQ_PASSWORD` is in the env file.

### Disk full

```bash
df -h / ; docker system df
docker image prune -af          # old images
docker builder prune -af
journalctl --vacuum-size=200M
du -sh /var/lib/docker/volumes/* | sort -h | tail
```

Container logs are capped (30 MB per container). Never run `docker volume prune` while a service is stopped: it deletes that service's
data.

### Backend unhealthy

1. `$DC ps` and `$DC logs --tail 200 app`.
2. Database down or still starting: `docker inspect -f '{{.State.Health.Status}}' connecta-postgres`.
3. A Flyway failure on start shows as a migration error in the log. Do not edit the failed migration; roll back the image (merge a
   revert into `main`) if the schema is unchanged, otherwise fix forward.
4. Out of memory: `docker stats --no-stream`, `dmesg | grep -i oom`.
5. `$DC restart app` as a last step, not the first.

### Data safety

There is no automated PostgreSQL backup or restore tooling in this setup (a deliberate decision). Snapshot the VPS with your provider
if you need recovery.

MinIO (images and message files, volume `minio-data`) is not covered by a database dump. Copy it with the mc client, for example:

```bash
docker run --rm --env-file .env --network connecta_connecta -v /opt/connecta/backups/minio:/out \
  --entrypoint sh pgsty/mc:RELEASE.2026-11-12T00-00-00Z \
  -c 'mc alias set l http://minio:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" && mc mirror l/$S3_BUCKET /out'
```

The network name is `<compose project>_connecta` (check `docker network ls`). Or snapshot the VPS. Also keep a copy of `.env`
somewhere safe: without `META_TOKEN_KEY` the Meta connections are lost.

## 9. Running more than one backend instance

The backend can run as several instances behind one load balancer, with these limits.

**Safe (nothing to configure):**

- **Scheduled jobs take a PostgreSQL advisory lock** (`common.service.AdvisoryLockService`, no table, no extra dependency), so a second
  instance skips a run the first one holds: the message sync (including its startup run), the Instagram token refresh, the webhook
  subscription check, the attachment mirror sweep, the view-once mark cleanup, and the webhook and outbound sweepers and retention job.
  A lock is held on one database connection for the run and PostgreSQL frees it if the instance dies, so a crash never leaves a stuck
  lock. While a job runs it keeps one pooled connection checked out; the sync also holds one per account being read (up to
  `app.meta.sync.parallelism`, default 4). The Hikari pool must therefore be larger than the concurrent lock-holding jobs plus the
  request threads. It is set with `DB_POOL_SIZE` (default 20, up to about 6 held by a sync, the rest for requests). PostgreSQL allows 100
  connections by default (no override in the compose files), so instances x `DB_POOL_SIZE` must stay below that: up to 4 instances at 20.
- **One history import per account across instances:** a lock named after the account id; a second import of the same account gets
  `HistoryImportInProgressException` (the sync skips the account), on any instance. The startup catch-up is not locked as a whole: each
  instance submits the unfinished accounts and the per-account lock lets only one of them run.
- **The webhook consumers** (`WebhookEventConsumer`) need no job lock: each takes an event with `FOR UPDATE SKIP LOCKED`, so instances
  share the queue without processing the same event. Outbound sending claims a reply with one atomic update, so replies are never sent
  twice either.

**Not yet safe (run a single instance, or route realtime traffic to one):**

- **Realtime (WebSocket):** the session registry and the one-time connection tickets are in the memory of one instance, and an event is
  pushed only to the sessions of the instance that handled it. Use sticky sessions (a ticket is redeemed on the instance that issued it)
  or one instance; a shared ticket store and a message broker for realtime are out of scope. Presence (online state) is per instance for
  the same reason.
- **Graph rate-limit back-off** (`GraphRateLimiter`) is in memory per instance, so each instance learns a throttle on its own.
- Per-instance in-memory sweeps (realtime session and ticket expiry, presence heartbeat) are meant to run on every instance.
