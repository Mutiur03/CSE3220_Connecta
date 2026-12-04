# Deployment (VPS)

Connecta runs on one Linux VPS (Ubuntu 22.04 or 24.04) with Docker. GitHub Actions builds the images, pushes them to GHCR and
deploys over SSH on every push to `main`. The team chose a VPS instead of Render, so this is the "additional deployment
platform" of the course bonus and the auto-deploy requirement.

```
Internet -> Caddy (80/443, automatic HTTPS) -> frontend :3000   (APP_DOMAIN)
                                            -> app :8080        (API_DOMAIN, REST, /ws/inbox, Meta webhook)
                                            -> minio :9000      (FILES_DOMAIN, public bucket, GET/HEAD only)
app -> postgres :5432, minio :9000   (compose network "connecta"; only Caddy publishes ports)
```

Files: `deploy/docker-compose.prod.yml`, `deploy/Caddyfile`, `deploy/.env.production.example`,
`.github/workflows/ci.yml` and `deploy/docker-compose.monitoring.yml` (deployed by CI together with the app).
Running the server afterwards (logs, monitoring, secrets, disk, runbook): [operations.md](operations.md).

## What is manual (nothing here is done by CI)
- Renting the VPS, the domain and DNS records.
- Preparing the server (prerequisites below) and writing the `.env` file on it.
- Adding the GitHub secrets and variables below.
- Registering the Meta webhook and OAuth redirect URLs with the production hostnames.
- Writing `/opt/connecta/.env` on the server. It is the only file you put there; the deploy copies the compose files, the
  Caddyfile and the monitoring config. It must include `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD` and `GRAFANA_DOMAIN` (plus its DNS record), or the deploy stops
  before changing anything. Monitoring itself is deployed by CI, see [operations.md](operations.md). Database backups are not part of this setup.

Not verified yet: the whole chain was written without a real VPS. Expect to fix small things on the first real deploy.

## 1. DNS
Four records (A, plus AAAA if the VPS has IPv6) to the VPS address. Names are yours; these are examples:

| Name | Serves |
|---|---|
| `app.example.com` | web app (`APP_DOMAIN`) |
| `api.example.com` | backend API, WebSocket and Meta webhook (`API_DOMAIN`) |
| `cdn.example.com` | product images from MinIO (`FILES_DOMAIN`; the name is only a convention) |
| `grafana.example.com` | Grafana dashboards (`GRAFANA_DOMAIN`) |

Cloudflare proxying (orange cloud) in front of `cdn.<domain>` is an optional later step for caching; start with plain DNS so Caddy can get its certificate.

DNS must resolve before the first start, otherwise Caddy cannot get certificates (it retries, so it recovers once DNS is right).

## 2. Server prerequisites (done by you)
- Ubuntu 22.04 or 24.04 with Docker and the compose plugin (`docker compose version` works).
- The deploy runs as `root` (secret `SSH_USER=root`), with the GitHub Actions public key in `/root/.ssh/authorized_keys`. Make a key pair used
  only for this on your machine: `ssh-keygen -t ed25519 -f connecta-deploy -C github-actions`. The key has full control of the server:
  keep SSH key-only (`PermitRootLogin prohibit-password`) and pin the host key with the `VPS_KNOWN_HOSTS` secret.
- Ports 22, 80 and 443 (tcp, and 443 udp for HTTP/3) open in the firewall. Nothing else needs to be public.
- Confirm `ssh -i connecta-deploy root@<host>` works. The deploy creates `/opt/connecta` (or your `VPS_DIR`) itself.

Then put the env file on the server (the only file you place by hand; repeat it only when a setting changes):
   ```bash
   ssh root@<host> "mkdir -p /opt/connecta"
   scp deploy/.env.production.example root@<host>:/opt/connecta/.env
   ssh root@<host> "chmod 600 /opt/connecta/.env && nano /opt/connecta/.env"
   ```
   Replace every `CHANGE` value and the three domains. Generate secrets with `openssl rand -base64 48` (JWT_SECRET),
   `openssl rand -base64 32` (META_TOKEN_KEY) and `openssl rand -base64 24` (database and MinIO passwords).
   Every variable is documented inside the file.

## 3. GitHub configuration
Settings -> Secrets and variables -> Actions.

| Kind | Name | Value |
|---|---|---|
| Secret | `SSH_HOST` | server address or hostname |
| Secret | `SSH_USER` | `root` |
| Secret | `SSH_PRIVATE_KEY` | contents of the private key `connecta-deploy` |
| Secret (optional) | `VPS_PORT` | SSH port if not 22 |
| Secret (optional) | `VPS_KNOWN_HOSTS` | output of `ssh-keyscan -p <port> <host>`; without it the workflow trusts the key it sees on each run |
| Variable | `NEXT_PUBLIC_API_URL` | `https://api.example.com` (baked into the frontend image at build time) |
| Variable (optional) | `VPS_DIR` | install directory, default `/opt/connecta` |

If a required secret or variable is missing, the workflow still goes green: the image build and deploy are skipped with a notice
that names what is missing.

Also set Settings -> Actions -> General -> Workflow permissions to "Read and write" (the workflow asks for `packages: write` itself).
The images are private by default in GHCR; the workflow logs the server in with the run's token for each deploy.

## 4. Deploy
Merge to `main` (the release PR). The `deploy` jobs of `ci.yml` then run, only after the backend and frontend tests pass:
1. the backend and frontend tests (the same jobs every PR runs);
2. builds `connecta-backend` and `connecta-frontend`, tags them with the commit SHA and `latest`, and pushes to
   `ghcr.io/<owner>/` (Docker layer cache in the Actions cache);
3. over SSH, in `/opt/connecta` on the server: copies `docker-compose.prod.yml` and `Caddyfile` from that commit, logs the server
   in to GHCR with the run's token, then `docker compose pull` and `docker compose up -d` for that commit's tag. Nothing else is
   changed on the server. Flyway migrations run when the backend starts; check with `docker compose ps` and the logs.

First deploy: the database starts empty. Open `https://<APP_DOMAIN>/setup` to create the owner account.

## 5. Roll back
There is no automatic rollback. Flyway migrations are not reverted: write migrations so the previous image still works
with the new schema (additive changes first).

To go back to an older version, merge a revert of the bad change into `main`; the push deploys it like any other.

## 6. Logs and status
```bash
cd /opt/connecta
docker compose --env-file .env -f docker-compose.prod.yml ps
docker compose --env-file .env -f docker-compose.prod.yml logs -f --tail 100 app     # or caddy, frontend, postgres, rabbitmq, minio
```
Logs rotate (3 files of 10 MB per container). `/actuator/*` is not reachable from the internet; check health on the server with
`docker inspect -f '{{.State.Health.Status}}' connecta-app`.

## 6a. RabbitMQ
RabbitMQ (`rabbitmq:4-alpine`, container `connecta-rabbitmq`) is the broker for the webhook queue and, later, the outgoing send jobs.
- **What it carries:** only ids of stored webhook events (and later send-job ids). The payloads stay in PostgreSQL, so the
  broker holds no customer data of its own.
- **Settings** (in `/opt/connecta/.env`): `RABBITMQ_PASSWORD` is required, with no default: the first deploy fails with
  "set RABBITMQ_PASSWORD" until it is added. `RABBITMQ_USER` (default `connecta`) and `WEBHOOK_CONSUMERS` (default 2) are optional.
  The login is created when the volume is first used; to change the password later run
  `docker exec connecta-rabbitmq rabbitmqctl change_password <user> <new>` (and update `.env`), or recreate the volume.
- **No published port.** Only the backend reaches it over the `connecta` network.
- **Data:** named volume `rabbitmq-data` (`/var/lib/rabbitmq`). A redeploy or restart keeps the queues. Back it up by stopping
  the broker and archiving the volume (the volume name is prefixed with the compose project, see `docker volume ls`):
  ```bash
  docker compose --env-file .env -f docker-compose.prod.yml stop rabbitmq
  docker run --rm -v connecta_rabbitmq-data:/d -v "$PWD":/b alpine tar czf /b/rabbitmq-data.tgz -C /d .
  docker compose --env-file .env -f docker-compose.prod.yml start rabbitmq
  ```
  Losing the volume loses no customer data: the events are still in PostgreSQL and the sweeper publishes them again.
- **Memory:** about 150-300 MB. Check the VPS has room (`free -m`) before the first deploy.
- **If the broker is down:** received webhook events wait in PostgreSQL and a sweeper republishes them once the broker is
  back. The health endpoint stays green. Check with `docker inspect -f '{{.State.Health.Status}}' connecta-rabbitmq`.
- **Deploy and rollback:** the workflow runs `pull` and `up -d --remove-orphans` on the whole compose file and lists no
  services, so it needs no change. The first deploy after this lands fails until `RABBITMQ_PASSWORD` is in the env file.

## 7. Meta and other manual settings
- Webhook callback URL: `https://<API_DOMAIN>/api/meta/webhooks`, verify token = `META_WEBHOOK_VERIFY_TOKEN`.
  To feed production and a local instance at the same time, use the Cloudflare Worker in [`ops/cf-webhook-fanout`](../ops/cf-webhook-fanout/README.md) as the callback URL instead.
- OAuth redirect URI: `https://<API_DOMAIN>/api/meta/oauth/callback`.
- Behind Caddy the backend trusts `X-Forwarded-*` (`forward-headers-strategy: framework`), so sessions record the client IP.

## 8. Running more than one backend instance
The backend can run as several instances behind one load balancer with these limits.

Safe (nothing to configure):
- **Scheduled jobs take a PostgreSQL advisory lock** (`common.service.AdvisoryLockService`, no table, no extra
  dependency), so the second instance skips a run the first one holds: the message sync (including its startup run),
  the Instagram token refresh, the webhook subscription check, the attachment mirror sweep and the view-once mark
  cleanup. A lock is held on one database connection for the run and PostgreSQL frees it if the instance dies, so a
  crash never leaves a stuck lock. While a job runs it keeps one pooled connection checked out; the sync also holds
  one per account being read (up to `app.meta.sync.parallelism`, default 4), so the Hikari pool must be larger than the concurrent lock-holding jobs plus the request threads. It is set with
  `DB_POOL_SIZE` (default 20, up to about 6 held by a sync, the rest for requests). PostgreSQL allows 100 connections
  by default (no override in the compose files), so instances x `DB_POOL_SIZE` must stay below that: up to 4 instances
  at 20.
- **One history import per account across instances**: a lock named after the account id; a second import of the same
  account gets `HistoryImportInProgressException` (the sync skips the account), on any instance. The startup catch-up is not locked as a
  whole: each instance submits the unfinished accounts and this per-account lock lets only one of them run.
- **The webhook consumers** (`WebhookEventConsumer`) need no job lock: each takes an event with `FOR UPDATE SKIP LOCKED`, so
  instances share the queue without processing the same event. The sweeper and the retention job each hold a job lock.

Not yet safe (run a single instance, or route realtime traffic to one):
- **Realtime (WebSocket)**: the session registry and the one-time connection tickets are in the memory of one
  instance, and an event is pushed only to the sessions of the instance that handled it. Use sticky sessions (a ticket
  is redeemed on the instance that issued it) or one instance; a shared ticket store and a message broker are out of
  scope. Presence (online state) is per instance for the same reason.
- **Graph rate-limit back-off** (`GraphRateLimiter`) is in memory per instance, so each instance learns a throttle on
  its own.
- Per-instance in-memory sweeps (realtime session and ticket expiry, presence heartbeat) are meant to run on every
  instance.
