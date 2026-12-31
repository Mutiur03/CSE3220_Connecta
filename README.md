# Connecta

Unified Instagram and Messenger inbox for teams, with a shared product catalog, agent assignment and analytics.

Live: <https://connecta.torongo.dev>

## Features

- One live inbox for Instagram and Messenger, with sent, delivered and read status on replies.
- Round-robin assignment of new conversations; admins can reassign.
- Product catalog per organization: categories, images, stock movements, low-stock alerts, sharing into a chat.
- Orders from the inbox: customer details and a product, with the stock issued automatically, plus an Orders page with a detail view per order.
- Analytics: conversations started, median first response time, workload and online time per agent.
- Organizations, email invitations, roles (`OWNER`, `ADMIN`, `AGENT`), per-device sessions, password reset.

## Stack

| Part       | Stack                                   | Folder      |
| ---------- | --------------------------------------- | ----------- |
| Frontend   | Next.js, TypeScript, Tailwind CSS, pnpm | `frontend/` |
| Backend    | Spring Boot (Java 25, Maven)            | `backend/`  |
| Data       | PostgreSQL 17, Flyway, RabbitMQ 4       | `backend/`  |
| Monitoring | Actuator, Prometheus, Grafana           | `ops/`      |

```mermaid
flowchart LR
    Browser -->|HTTPS| Proxy["Caddy"]
    Meta["Meta platform"] -->|webhooks| Proxy
    Proxy --> Frontend["Next.js :3000"]
    Proxy -->|/api, /ws| Backend["Spring Boot :8080"]
    Frontend -->|REST| Backend
    Backend --> DB[(PostgreSQL)]
    Backend --> MQ[(RabbitMQ)]
    Backend --> S3[(S3 / MinIO)]
    Backend -->|Graph API| Meta
```

## Getting started

Needs Node.js 24+, pnpm, JDK 25 and Docker.

1. Install tooling and Git hooks: `pnpm install`
2. Copy `backend/.env.example` to `backend/.env`, and `frontend/.env.example` to `frontend/.env.local`.
3. Start the services: `docker compose up -d postgres rabbitmq`
4. Start the backend (Flyway applies pending migrations on startup):
   ```bash
   cd backend && ./mvnw spring-boot:run   # PowerShell: .\mvnw.cmd spring-boot:run
   ```
5. Start the frontend:
   ```bash
   cd frontend && pnpm install && pnpm dev
   ```

The app is on <http://localhost:3000>. On a fresh database, `/setup` creates the owner account.
API docs: <http://localhost:8080/swagger-ui/index.html> (needs `SWAGGER_ENABLED=true`).

To run everything in Docker: `docker compose up --build`. Add `--profile dev` for Mailpit and MinIO.

## Tests

```bash
cd backend && ./mvnw test
cd frontend && pnpm lint && pnpm test && pnpm build
```

## CI/CD and deployment

`.github/workflows/ci.yml` tests every PR. A push to `main` also builds the images, pushes them to GHCR and deploys to the VPS.

## Docs

- [Deployment](docs/deployment.md)
- [Meta webhooks](docs/meta-webhooks.md)
- [GeoIP](docs/geoip.md)
- [Design brief](docs/design-brief.md) and [frontend design](docs/frontend-design.md)
- [Workflow and engineering rules](AGENTS.md)
