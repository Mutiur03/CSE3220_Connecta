# GeoIP: city shown on signed-in devices

Each signed-in device in Settings shows a location such as "Dhaka, Bangladesh" next to its browser, IP address and last activity.
The location comes from an **offline** GeoIP database file. No IP address is ever sent to an outside service.

## How it works

1. At sign-in, `RefreshTokenService.issue` calls `IpLocator.locate(client.ip())` and stores the result in `refresh_tokens.location`
   (null when nothing is found). The location is looked up once per session, not on every request or token rotation.
2. `ClientInfo` takes the client address from the request. Behind Caddy, `server.forward-headers-strategy: framework` makes the
   backend read the real address from `X-Forwarded-For`.
3. `GeoIpConfig.ipLocator` picks the implementation at startup:

   | Situation | Implementation | Result |
   |---|---|---|
   | `app.geoip.database-path` is set and the file exists | `MaxMindIpLocator` (reads the `.mmdb` with the MaxMind `DatabaseReader`) | "City, Country" |
   | path blank, or the file is missing | `NoopIpLocator` | no location; a missing file logs a WARN (`GeoIP database not found at ...`) |

4. `MaxMindIpLocator` builds the text from the city name (or the most specific subdivision when there is no city) and the country
   name, joined with a comma. Either part may be absent. A blank or null IP, an address not in the database (private and local
   addresses included) and any lookup error give an empty result (lookup errors are logged at debug). A lookup never fails a sign-in.

Sessions work the same with or without the database; only the location text is missing.

Design pattern: **Strategy** (`IpLocator` with two variants) chosen by a **Factory Method** (`GeoIpConfig.ipLocator`). The service depends only on the `IpLocator` interface (dependency inversion).

## The database file

The code reads any database in the MaxMind GeoLite2 City format (`.mmdb`). The project uses the free **DB-IP City Lite** database
(license CC BY 4.0, same file format), which needs no account or license key. The file is never committed (`backend/geoip/` is in
`.gitignore`).

### Docker image (production and `docker compose up`)

The backend `Dockerfile` downloads the file at build time into `/opt/geoip/GeoLite2-City.mmdb` with `backend/fetch-geoip.sh`:

- With no argument, it tries this month's file, then last month's, from
  `https://download.db-ip.com/free/dbip-city-lite-<yyyy-MM>.mmdb.gz` (a new month's file may not be published yet).
- Build argument `GEOIP_DB_URL` points the download at another direct link (`.mmdb` or `.mmdb.gz`).
- `GEOIP_DB_URL=none` skips the download.
- A failed download does **not** fail the build: the script prints "GeoIP download failed, continuing without it" and the image runs with
  `NoopIpLocator`.

Both compose files set `GEOIP_DB_PATH=/opt/geoip/GeoLite2-City.mmdb` for the container. In the dev `docker-compose.yml`, set
`GEOIP_DB_URL` in the environment to override the build argument. The production image is built by CI on every deploy, so it carries the
database of that month; the file is only refreshed when a new image is built.

### Local development

```bash
pnpm geoip          # from the repository root; writes backend/geoip/GeoLite2-City.mmdb
```

`scripts/download-geoip.mjs` downloads this month's (or last month's) DB-IP file, or the link in `GEOIP_DB_URL`, unpacks it and saves it
to `backend/geoip/GeoLite2-City.mmdb`. That is the default value of `app.geoip.database-path`, so nothing else needs configuring. Restart the
backend and sign in again: existing sessions keep the location (or lack of one) they were created with.

## Configuration

| Setting | Where | Default | Meaning |
|---|---|---|---|
| `GEOIP_DB_PATH` | environment, `app.geoip.database-path` in `application.yml` | `geoip/GeoLite2-City.mmdb` (relative to the backend working directory) | Path of the `.mmdb` file. Blank turns the lookup off. |
| `GEOIP_DB_URL` | Docker build argument, or environment for `pnpm geoip` | this month's DB-IP file | Direct link to a `.mmdb` or `.mmdb.gz` file; `none` skips the download (Docker build only) |

`GEOIP_DB_PATH` is derived by `deploy/docker-compose.prod.yml` and should not be set in the production `.env`.

## Testing

- `NoopIpLocatorTests` covers the no-database variant.
- `RefreshTokenServiceTests` checks that the session stores the location returned by the `IpLocator`.
- The lookup itself needs a real database file, so it is not part of the automated tests; check it by hand by running `pnpm geoip`,
  starting the backend and signing in from a public address.

## Attribution and privacy

- DB-IP City Lite is licensed CC BY 4.0: keep the attribution "IP Geolocation by DB-IP" (https://db-ip.com) where the database is credited.
- Only the stored IP and the derived city are kept, in `refresh_tokens`, and they are removed when expired refresh tokens are deleted (`RefreshTokenRepository.deleteByExpiresAtBefore`). The IP is shown only to the
  signed-in user who owns the session.
- The lookup is local and offline: no IP address leaves the server.
