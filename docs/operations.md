# Operations runbook (VPS)

Setup and first deploy are in [deployment.md](deployment.md). This page is for running the server afterwards. Nothing here
has been run on a real VPS yet; the commands are written against `deploy/docker-compose.prod.yml` and may need small fixes.

All commands run on the server in `/opt/connecta` as the `deploy` user. Shorthand used below:

```bash
cd /opt/connecta
DC="docker compose --env-file .env -f docker-compose.prod.yml"
# with monitoring running add:  -f docker-compose.monitoring.yml
```

## Health and status
| Check | How |
|---|---|
| All containers | `$DC ps` |
| Backend | `docker inspect -f '{{.State.Health.Status}}' connecta-app` or `docker exec connecta-app wget -qO- http://127.0.0.1:8080/actuator/health` (`{"status":"UP"}`) |
| Database | `docker exec connecta-postgres pg_isready -U "$POSTGRES_USER"` |
| Public site | `curl -fsS https://<APP_DOMAIN>/` and `curl -fsS https://<API_DOMAIN>/api/...` |
| Actuator is private | `curl -s -o /dev/null -w '%{http_code}' https://<API_DOMAIN>/actuator/health` must print `404` (Caddy blocks `/actuator`) |

## Logs
Every service logs to the Docker `json-file` driver with rotation (3 files of 10 MB per container).
```bash
$DC logs -f --tail 100 app            # one service: app, frontend, caddy, postgres, minio, prometheus, grafana
$DC logs --since 30m app | grep -i error
docker logs --since 1h connecta-app 2>&1 | grep ERROR
```
The backend writes one JSON object per line (Spring Boot structured logging, `LOG_FORMAT=logstash`, set in the compose file), so
it can be filtered with `jq`:
```bash
$DC logs --no-log-prefix app | jq -c 'select(.level=="ERROR") | {"@timestamp", logger_name, message}'
```
Set `LOG_FORMAT=ecs` in `.env` for the ECS dialect. There is no request or trace id in the log lines yet (no MDC filter exists);
correlate by time and logger name. Logs must carry no personal data or secrets; report any line that does.

## Monitoring
Stack in `deploy/docker-compose.monitoring.yml`: Prometheus (15 days or 2 GB of data), Grafana and node-exporter,
all on the internal network, data on the named volumes `prometheus-data` and `grafana-data`.

The deploy workflow ships it with every deploy: it copies the monitoring compose file, `ops/prometheus/prometheus.prod.yml`,
`ops/prometheus/alerts.yml`, `ops/grafana/connecta-dashboard.json` and `ops/grafana/provisioning/` to the server, starts the app
with both compose files and restarts Prometheus and Grafana so changed rules and dashboards load. The only manual step is three
values in `/opt/connecta/.env` (plus the DNS record for Grafana): `METRICS_SCRAPE_TOKEN` (`openssl rand -base64 32`), `GRAFANA_ADMIN_PASSWORD` and `GRAFANA_DOMAIN`. The deploy checks
for all three first and stops before touching the server if one is missing. To change a dashboard or an alert, edit the file under
`ops/` and merge; there is nothing to copy. By hand (debugging), run
`docker compose --env-file .env -f docker-compose.prod.yml -f docker-compose.monitoring.yml up -d` in the install directory.
Stop only the monitoring with `docker rm -f connecta-prometheus connecta-grafana connecta-node-exporter` (data volumes stay;
the next deploy starts it again).

How the backend is scraped: Prometheus calls `app:8080/actuator/prometheus` over the compose network with the header
`X-Scrape-Token: <METRICS_SCRAPE_TOKEN>`. The backend accepts that shared secret for this one endpoint only (an ADMIN access
token also works). Caddy answers 404 for `/actuator`, so the endpoint is not public. A blank `METRICS_SCRAPE_TOKEN` disables the token.

Grafana access: Caddy serves it at `https://<GRAFANA_DOMAIN>` (a site block in `deploy/Caddyfile`, certificate from Let's Encrypt).
Set up a DNS record (A, plus AAAA if the VPS has IPv6) for that name pointing at the server and put `GRAFANA_DOMAIN` in the server
`.env`; the deploy stops before changing anything while it is missing. Log in with `GRAFANA_ADMIN_USER` and
`GRAFANA_ADMIN_PASSWORD`. Grafana is the only protection: sign-up and anonymous access are off and repeated failed logins are
locked out, so keep the password long. The admin password is read only when Grafana creates its database; to change it later use
the Grafana UI or `docker exec connecta-grafana grafana cli admin reset-admin-password <new>`. To close the public address,
remove the `{$GRAFANA_DOMAIN}` block from the Caddyfile (and the `GRAFANA_DOMAIN` lines from the monitoring compose file).
The tunnel still works as a fallback because Grafana also listens on `127.0.0.1:3001` of the server:
```bash
ssh -L 13001:127.0.0.1:3001 root@<host>     # then http://localhost:13001
```

### Run monitoring locally
For a backend run on the host (devtools, `localhost:8080`), `ops/docker-compose.monitoring.local.yml` starts Prometheus and Grafana
with host networking. It needs a Docker engine that supports `network_mode: host` (Linux engine) and a running backend. Set
`METRICS_SCRAPE_TOKEN` in `backend/.env` (`openssl rand -hex 24`) and restart the backend so it picks it up; the file is read only
through `--env-file`, nothing is committed.
```bash
docker compose --env-file backend/.env -f ops/docker-compose.monitoring.local.yml up -d      # start
docker compose --env-file backend/.env -f ops/docker-compose.monitoring.local.yml restart    # restart
docker compose --env-file backend/.env -f ops/docker-compose.monitoring.local.yml down       # stop
```
Grafana: http://localhost:3001 (anonymous admin, local only; the Connecta dashboard is in the Connecta folder). Prometheus:
http://localhost:9090. Check http://localhost:9090/targets: `connecta-backend` must be UP (a 401/403 there means the token in
`backend/.env` differs from the one the running backend started with). The node-exporter panels and the `DiskAlmostFull` alert stay
empty locally because there is no node job.

### Dashboard tour ("Connecta Backend", folder Connecta)
| Panel | Reads as |
|---|---|
| JVM heap used | Memory the backend holds. A steady climb that never drops after garbage collection means a leak or too small a heap. |
| HTTP request rate | Requests per second. A drop to zero with the site up means traffic is not reaching the backend. |
| HTTP p95 latency | 95 percent of requests are faster than this. Rising latency with a flat request rate usually means the database. |
| HTTP 5xx rate | Server errors per second. Should be flat zero. |
| DB pool connections | Active connections against the pool maximum. Active touching the maximum means requests wait for the database. |

The dashboard JSON is `ops/grafana/connecta-dashboard.json`, provisioned read-only from `ops/grafana/provisioning/` (datasource
uid `prometheus`). Edit the JSON in git, not in the UI.

### Alerts
Rules live in `ops/prometheus/alerts.yml`. There is no Alertmanager, so nothing is emailed or paged: they show in the Prometheus UI
(`docker exec -it connecta-prometheus wget -qO- http://127.0.0.1:9090/api/v1/alerts` on the server) and in Grafana under Alerting,
state from the Prometheus datasource. Wire an Alertmanager if someone must be woken up.

| Alert | Fires when | First step |
|---|---|---|
| BackendDown | the backend cannot be scraped for 2 min | `$DC ps`, `$DC logs --tail 200 app`; see "Backend unhealthy". A wrong `METRICS_SCRAPE_TOKEN` looks the same |
| HighServerErrorRate | over 5 percent of requests are 5xx for 5 min | read the `ERROR` log lines of `app`; roll back if it began with a deploy |
| DbPoolSaturated | over 90 percent of the pool in use for 5 min | look for slow queries (`docker exec connecta-postgres psql -U ... -c "select * from pg_stat_activity"`), restart `app` if connections leak |
| DiskAlmostFull | root disk over 85 percent for 10 min | see "Disk full" |

Host metrics come from node-exporter (CPU, memory, disk). It runs on the compose network, so network-interface metrics are the
container's, not the host's.

## Deploy and roll back
Deploy: merge to `main` (see deployment.md section 4).
Roll back: merge a revert into `main`. There is no automatic rollback; check `docker compose ps` and the logs after a deploy.

Flyway caveat: migrations only go forward. A rollback starts the old image against the already migrated database. That works only if
the new migration was additive (new nullable column, new table). A migration that dropped or renamed something cannot be rolled back
by swapping images: fix forward with a new migration. There is no automated database backup in this setup, so review risky
migrations before deploying them.

## Restart one service
```bash
$DC restart app              # backend only (frontend and caddy keep running)
$DC up -d --force-recreate app   # also re-reads .env changes
```

## Secrets
Edit `.env` (chmod 600), then `$DC up -d` so containers pick it up.
- `JWT_SECRET`: changing it invalidates every access token at once; refresh tokens are stored hashed in the database, so users stay
  signed in after the next refresh. Access tokens live 15 s in production settings, so the effect is brief.
- `META_TOKEN_KEY`: do not rotate casually. Stored Meta tokens are encrypted with it; a new key makes the existing Meta connections
  unreadable and each organization must reconnect.
- `POSTGRES_PASSWORD`: also change it inside the database or the app cannot connect:
  `docker exec connecta-postgres psql -U "$POSTGRES_USER" -c "ALTER USER \"$POSTGRES_USER\" PASSWORD 'new'"`, then update `.env` and recreate `app`.
- `MINIO_ROOT_*`, `METRICS_SCRAPE_TOKEN`, `GRAFANA_ADMIN_PASSWORD`: edit `.env`, recreate the affected services. The Grafana password
  is only read on first start; change it later with `docker exec connecta-grafana grafana cli admin reset-admin-password <new>`.

## Certificates
Caddy renews them itself (certificates and account live in the `caddy-data` volume; do not delete it, Let's Encrypt rate limits apply).
Check: `$DC logs caddy | grep -i -E "certificate|obtain|renew"`. If a renewal fails, the usual cause is DNS no longer pointing at the
server or ports 80/443 blocked: fix that, then `$DC restart caddy`.

## Disk full
```bash
df -h / ; docker system df
docker image prune -af          # old images (deploys already prune dangling ones)
docker builder prune -af
journalctl --vacuum-size=200M
du -sh /var/lib/docker/volumes/* | sort -h | tail
```
Container logs are capped (30 MB per container). Never `docker volume prune` while a service is stopped: it deletes that service's data.

## Backend unhealthy
1. `$DC ps` and `$DC logs --tail 200 app`.
2. Database down or still starting: `docker inspect -f '{{.State.Health.Status}}' connecta-postgres`.
3. Flyway failure on start shows as a migration error in the log. Do not edit the failed migration; roll back the image
   (merge a revert into `main`) if the schema is unchanged, otherwise fix forward.
4. Out of memory: `docker stats --no-stream`, `dmesg | grep -i oom`.
5. `$DC restart app` as a last step, not the first.

## Data safety
There is no automated PostgreSQL backup or restore tooling in this setup (a deliberate decision). Snapshot the VPS with your
provider if you need recovery.

MinIO (product images, volume `minio-data`) is not covered by `pg_dump`. Copy it with the mc client, for example
`docker run --rm --network connecta_connecta -v /opt/connecta/backups/minio:/out --entrypoint sh pgsty/mc:RELEASE.2026-11-12T00-00-00Z -c 'mc alias set l http://minio:9000 "$MINIO_ROOT_USER" "$MINIO_ROOT_PASSWORD" && mc mirror l/$S3_BUCKET /out'`
(pass the three variables with `--env-file .env`; the network name is `<compose project>_connecta`, check `docker network ls`),
or snapshot the VPS. Also keep a copy of `.env` somewhere safe: without `META_TOKEN_KEY` the Meta connections are lost.
