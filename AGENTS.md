# Workflow rules

Stack: Next.js + TypeScript + Tailwind + pnpm (`frontend/`), Spring Boot + Maven (`backend/`), PostgreSQL + Flyway.

## Project structure (strict)
Put every file in its proper place from the first commit.

**Backend** (`backend/`, standard Maven layout, same as IntelliJ generates)
- `src/main/java/com/connecta/backend/<feature>/`: package by feature (`config`, `auth`, `org`, `product`, `inbox`, `meta`, ...). Inside a feature use sub-packages by layer: `controller` (REST controllers + exception handlers), `service`, `repository`, `domain` (entities), `dto`. Only `BackendApplication` lives in the root package.
- `src/test/java/...`: **mirrors the production package exactly.** The test for `a.b.Foo` is `a.b.FooTests`, in package `a.b`. Context or database tests are `FooIntegrationTests`. No catch-all test classes in the root package; a cross-cutting behavior is tested in the package of the class that implements it. Group with `@Nested`, not with extra classes.
- `src/main/resources/`: properties and `db/migration/`. Test-only resources go in `src/test/resources/`.

**Frontend** (`frontend/src/`)
- `app/`: routes only (`page`, `layout`, route handlers, route-private pieces). Two route groups: `(app)` is the signed-in shell with the sidebar, `(auth)` is login, signup, setup and invitation acceptance with no sidebar. A new signed-in page goes in `(app)`, a new public page in `(auth)`.
- `components/`: shared UI components. `lib/`: non-UI code (API client, helpers).
- Tests sit next to the file they test: `name.test.ts(x)`. End-to-end tests go in `frontend/e2e/`.

**Repo root**: `backend/`, `frontend/`, `scripts/` (tooling), `.github/` (workflows). No application code at the root.

## Branch model
- `main`: protected, always deployable, receives releases only. The VPS deploy runs from it.
- `develop`: protected staging branch. All feature PRs target it. `main` stays the default branch, so `Closes #<n>` does not fire on a merge into `develop`: close the issue by hand, or let the release PR close it.
- Release: when `develop` is green, open a PR `develop` -> `main` titled `chore: release <date or version>`, merged with a **merge commit** (not squash), so `main` keeps each feature commit and shows every release as one merge point.
- Merge method differs per branch (enforced by the rulesets `protect-develop` and `protect-main`): `develop` accepts squash only, `main` accepts merge commit only.

## Roles and onboarding (how people get an account)
- **OWNER** is the system owner of the SaaS: global, tied to no organization, sees every organization (`/admin/**`, `/admin/organizations` in the UI). There is exactly one owner path: `/setup` on a system that has none. It is guarded by the single-row `system_setup` table, so two simultaneous first visits cannot both win. After an owner exists `/setup` redirects to `/signup`, and `/login` and `/signup` redirect to `/setup` until then.
- **ADMIN** is made by public `/signup`. An admin creates organizations and becomes their admin.
- **AGENT** is never made by signup. Agents join only through an emailed invitation (`/invitations/accept?token=`). A new person creates their account on that page, an existing one signs in first.
- **Organization roles** (`memberships`, `invitations`) are only `ADMIN` and `AGENT`. There is no org-level owner. An admin may invite another admin or an agent. The last admin of an organization cannot leave or be demoted (`LastAdminException`, 422).
- Invitation email goes through the `InvitationMailer` interface: SMTP when `SMTP_HOST` is set, otherwise a no-op that logs "not sent" (the admin can still copy the link). Dev uses Mailpit (`docker compose --profile dev up`, inbox at `localhost:8025`). Settings: `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `SMTP_STARTTLS`, `MAIL_FROM`, `FRONTEND_URL` (all in `backend/.env.example`; `MAIL_FROM` and `FRONTEND_URL` have no defaults).
- Dev seed data does not exist. The database starts empty; roles are the only seeded rows.

## Engineering standards

### Layering
- `controller` -> `service` -> `repository` -> `domain`. A controller never touches a repository or an entity directly; it takes a request DTO and returns a response DTO. A repository is only called from a service. Entities never leave the service layer and never appear in JSON.
- Business rules live in services (or in the entity when it is a rule about that entity alone). Controllers only validate input, call one service method, and map the result to a status code.
- Constructor injection only (no field `@Autowired`); Lombok `@RequiredArgsConstructor` generates it. Services are `@Service`; transactions are declared on service methods (`@Transactional`, `readOnly = true` for reads).
- Cross-feature calls go through the other feature's service, never its repository.

### SOLID (applies to all new and changed code)
- **S, single responsibility:** a class has one reason to change. A service that does two jobs (issuing tokens and storing them, parsing and persisting) is split. A method does one thing.
- **O, open/closed:** a new variant (assignment rule, channel, parser) is a new class behind an existing interface, never a new `if`/`switch` branch in old code. Chosen by a factory or Spring injection (see Design patterns).
- **L, Liskov:** every implementation honors its interface contract: same inputs accepted, no new checked or surprise exceptions, no `UnsupportedOperationException` stubs. A shared contract test or the same test per variant proves it.
- **I, interface segregation:** keep interfaces small and role-specific (`ChannelClient` sends, it does not also parse webhooks). Do not force an implementation to carry methods it does not use.
- **D, dependency inversion:** depend on abstractions (`PasswordEncoder`, `Clock`, `JwtEncoder`, our own strategy/adapter interfaces), injected through the constructor. Never `new` a collaborator inside a service, and never read a static singleton, when an injected one exists: two copies drift apart.
- **Interfaces only where they pay:** introduce one when there are two or more implementations, or a boundary to an outside system (Meta API, clock). One implementation and no boundary means a plain class. Do not create an interface to tick SOLID.
- **Constructors:** `@RequiredArgsConstructor` by default. Write the constructor by hand only when it must run code (for example derive a value from an injected dependency, as `AuthService` does). Keep the fields `final`.

### Design patterns
Use a pattern only where it removes a real problem. Patterns in use or planned:

| Pattern | Where in Connecta |
|---|---|
| Repository | every persistence access goes through a Spring Data repository |
| DTO + mapper | request/response `record`s with a static `from(entity)` factory (see `auth/dto`) |
| Strategy | invitation delivery: `InvitationMailer` with `SmtpInvitationMailer` and `NoopInvitationMailer` (built); conversation assignment: an `AssignmentStrategy` with a round-robin variant (built) |
| Adapter | channel providers: one `ChannelClient` interface, one adapter each for Instagram and Messenger, so the inbox never knows Meta's API |
| Factory | picks the `ChannelClient` / `AssignmentStrategy` for an organization's settings |
| Observer | Spring `ApplicationEventPublisher`: `InvitationCreatedEvent` is sent after commit (`@TransactionalEventListener`) and the mail listener reacts (built); a new message publishes an event; assignment, notifications and live updates listen |
| Template Method | webhook intake: shared verify -> parse -> dedupe -> persist skeleton, per-channel parsing step |
| Chain of Responsibility | the Spring Security filter chain (already in place) |
| Builder | test data and complex immutable objects |

When you add a pattern: put it in clearly named classes (`...Strategy`, `...Adapter`, `...Factory`) and add a unit test per variant.

### REST conventions
- Base path `/api`. Resources are plural lowercase nouns in kebab-case: `/api/organizations`, `/api/organizations/{orgId}/members`, `/api/conversations/{id}/messages`. No verbs in paths; a non-CRUD action is a sub-resource (`POST /api/conversations/{id}/assignment`).
- Methods: `GET` read (safe, no side effects), `POST` create, `PUT` full replace, `PATCH` partial update, `DELETE` remove. Idempotent methods stay idempotent.
- Status codes: `200` read or update with a body, `201` create (with a `Location` header), `204` delete or no body, `400` malformed or invalid input, `401` not authenticated, `403` authenticated but not allowed, `404` not found (also for another tenant's data, so ids are not leaked), `409` conflict (duplicate, state clash), `422` a well-formed request that breaks a business rule, `500` never on purpose.
- JSON: camelCase fields, ISO-8601 UTC timestamps, UUID ids, enums as strings. Never expose password hashes, token hashes, or another tenant's data.
- Lists are paginated with `page` and `size` (default 20, max 100) and a stable `sort`, and return `{content, page, size, totalElements}`. Never return an unbounded list.
- Validation: Jakarta Bean Validation annotations on request records (`@NotBlank`, `@Size`, `@Email`) and `@Valid` on the controller parameter. Mirror the DB limits (see `RegisterRequest`).
- Every endpoint is documented for OpenAPI (summary, response codes).

### Exception handling
- Services throw small domain exceptions named for the problem (`EmailAlreadyUsedException`), never bare `RuntimeException` or `Exception`, and never return `null` to signal failure.
- Exceptions are mapped to `ProblemDetail` (RFC 9457) in one place: feature handlers in `<feature>/controller/<Feature>ExceptionHandler`, the shared fallback in `common/controller/GlobalExceptionHandler`. Controllers have no try/catch.
- Error bodies have `status`, `title`, `detail` (and `errors` per field for validation). No stack traces, SQL, class names or secrets in a response. Unknown errors are logged and answered with a generic `500`.
- Authentication failures give the same message for an unknown user and a wrong password.
- Each new exception gets a MockMvc test that checks the status and body.

### Security
- Default is deny: a new path is authenticated unless it is added to the public list on purpose. Admin-only paths sit under `/api/admin/**`.
- Authorization is stated twice: a URL rule in `SecurityConfig` for coarse access, and `@PreAuthorize` on service methods for fine rules (for example "only an admin of this organization").
- Passwords only as BCrypt. Secrets (`JWT_SECRET`, DB password, Meta tokens) only from the environment, never in code, tests, logs or the README.
- Tenant isolation: every query on tenant data is filtered by organization, and a cross-tenant id returns `404`. Each such feature has a test for the cross-tenant case.

### Database and JPA
- Schema changes only through new Flyway migrations (`V<yyyyMMddHHmm>__desc.sql`); `ddl-auto=validate`.
- Foreign keys, `NOT NULL`, unique and check constraints belong in the migration, not only in Java. Index every foreign key and every column used in a `WHERE` or join.
- Relationships: `@ManyToOne(fetch = LAZY)` by default; map the owning side explicitly; no `CascadeType.ALL` or `EAGER` without a written reason. Use `@EntityGraph` or a fetch join to avoid N+1 queries on lists.
- Entities: Lombok `@Getter` and `@NoArgsConstructor(access = AccessLevel.PROTECTED)` are allowed; never `@Data`, `@Setter`, `@EqualsAndHashCode` or `@ToString` (lazy relations, id-based equality). Keep a meaningful public constructor; `equals`/`hashCode` on the id. No logic inside an entity that needs a repository.

### Code quality
- Package by feature. Names say what the thing does (`RefreshTokenService.rotate`, not `process`). Methods are short and single-purpose. No commented-out code, no dead code, no `TODO` without an issue number.
- No magic numbers or strings: use constants, enums or `@ConfigurationProperties` (see `JwtProperties`).
- Logging through SLF4J (never `System.out`), at the right level, without personal data or secrets.
- Lombok is allowed (`@Getter`, `@RequiredArgsConstructor`, `@NoArgsConstructor`, `@Slf4j`, `@Builder`); keep it `optional` in the pom. Not on DTOs: use `record`.
- Prefer `record` for DTOs and immutability. `Optional` only as a return type.
- Frontend: TypeScript strict, no `any`, API calls only through `src/lib`, server actions for mutations, no secrets in client code.
- Frontend UI building blocks (use them, do not re-style per page):
  - Buttons: `Button` in `components/ui/button.tsx`. Default height 40px to match fields, `size="sm"` (32px) only inside table rows, `block` only for sign-in style forms, never a full-width bar elsewhere. Variants: `primary`, `secondary`, `danger`, `destructive` (solid red, confirm dialogs only).
  - A label that swaps while pending uses `PendingLabel`, so the button never changes width.
  - Never `window.confirm`, `alert` or `prompt`. A confirmation is the native `<dialog>` in `OrgActionButton` (`confirm` prop).
  - Tables sit in `TableScroll`, which is the rounded, bordered panel. Cells have 16px side padding, rows are 56px, cells are vertically centred, row actions are right-aligned.
  - Field errors show on the field only. The form alert line (`alertText`) shows only a failure from the action itself, never a copy of a field error.
  - Do not ask for what can be derived: an organization slug is generated from its name on the server (`slugify`, retried with a suffix on a 409).
  - Theme: the pinned theme is a `theme` cookie that `app/layout.tsx` turns into `<html data-theme>`, so the first paint is right. Do not add a script to apply a theme.
  - The sidebar (`components/org/app-rail.tsx`) holds the organization switcher (`org-switcher.tsx`); the current organization is the one in the URL, else the `connecta_org` cookie, else the first. Actions that change the organization list call `refreshSidebar()` in `lib/org/org-actions.ts`.

### Testing
- Unit tests (service layer): JUnit 5 and Mockito, no Spring context, `@Nested` per behavior. One happy path and every failure path for each public service method. Each pattern variant (every strategy, every adapter) has its own test.
- Integration tests (controller layer): `@SpringBootTest` with MockMvc per controller: status, body, validation errors, `401`, `403` and the cross-tenant `404`. Database-backed tests run against real PostgreSQL once the harness exists.
- Tests are deterministic (inject `Clock`, no sleeps, no order dependence) and mirror the production package (see Project structure). `./mvnw test` passes locally and in CI before every PR.

### Docker, configuration and CI/CD
- `backend/Dockerfile` is multi-stage: build with Maven, run on a slim JRE image as a non-root user, with a `HEALTHCHECK` on `/actuator/health`. A frontend Dockerfile follows the same idea.
- `docker-compose.yml` runs the app, PostgreSQL and the frontend (plus Mailpit under the `dev` profile) with named volumes and a `depends_on` healthcheck, and takes every credential from `backend/.env` (documented in `backend/.env.example`). `docker compose up --build` from a clean clone must work.
- Configuration: one `backend/src/main/resources/application.yml`, no Spring profiles. Per-environment values come only from environment variables (`backend/.env` locally, see `backend/.env.example`). Secrets have no default in the file; Swagger is off unless `SWAGGER_ENABLED=true`.
- Workflows in `.github/workflows`: build and test on every PR; on push to `main` build, test and deploy to the VPS automatically. Maven and pnpm caches are enabled. A red build blocks the merge.
- Observability: Actuator health, info and metrics, a Micrometer Prometheus endpoint, and a Grafana dashboard JSON committed under `ops/`.

### Frontend design and quality (every UI change)
**The design is fixed: read `docs/design-brief.md` (the source of truth) and `docs/frontend-design.md` (how it maps to code) before any UI work.** Calm, dense, ink-and-bone, one navy accent, brass highlight for unread/status dots only, rows and dividers instead of cards, Geist at 13px, 150ms ease-out, light and dark from one token scale, channel identity as small badges only. Use the tokens and base components, never raw colours, and run the brief's anti-slop checklist on every screen. A change that departs from the brief updates the brief in the same PR, with the owner's agreement.

Load these skills with the Skill tool **before** designing or writing UI, not after. They are part of the work, not optional polish. The brief decides the direction; the skills help execute it.
1. **`frontend-design:frontend-design`**: work within the direction in `docs/design-brief.md`: do not pick a new aesthetic. Use it for layout, hierarchy and detail. No templated defaults.
2. **`modern-web-guidance:modern-web-guidance`**: run it first for HTML, CSS and client-side JS (forms, dialogs, layout, motion, Core Web Vitals). Prefer native platform features over libraries.
3. **Web design guidelines** (accessibility, forms, focus, contrast, touch targets, reduced motion, responsive layout): run `design:accessibility-review` (WCAG 2.1 AA) on every new or changed screen before the PR. If a dedicated web-design-guidelines skill is installed, load it too.
4. **React and Next.js best practices:** first read the guide for the installed version in `frontend/node_modules/next/dist/docs/` (see `frontend/AGENTS.md`; this Next.js differs from older versions). Server Components by default, `"use client"` only where state or browser APIs need it, data fetched on the server in the page or in a Server Component, with no loading skeletons or `loading.tsx` (Cache Components are off on purpose, so pages render complete; do not turn `cacheComponents` back on without the human's agreement), no request waterfalls (use `Promise.all`), server actions for mutations, `next/image` and `next/font`, no `any`. If a React/Next best-practices skill is installed, load it too.
5. **`unslop`:** run it on each finished screen to remove AI-looking defaults (gradients, glows, emoji labels, uneven spacing).
6. **Prove it in the running app.** Unit tests are not enough for UI: start the stack (`docker compose up --build`, only when the human has asked for migrations to run), drive the changed flow in a browser, and check the console for errors. Report what you clicked through.
- A subagent brief for frontend work must name them so the agent loads them too.

## Task playbook
1. **Branch.** `git fetch --prune && git switch develop && git pull --ff-only && git switch -c <type>/<slug>`. Never branch from `main`.
2. **Plan.** Roles allowed on each new endpoint, tables touched (migration needed?), tests needed. Put each file where "Project structure" says. For UI work, load the skills in "Frontend design and quality" first.
3. **Build small.** One concern, about 400 changed lines at most.
4. **Prove it.** Run `./mvnw test` (on Windows `mvnw.cmd`) and the frontend `pnpm lint`, `pnpm test`, `pnpm build` for the areas touched. For anything that needs a database, run it against real PostgreSQL, since mocks hid two bugs before. Fix failures; never weaken or delete a test to pass.
5. **Self-check before the PR:**
   - [ ] SOLID checked: no new `if`/`switch` for a variant, no `new` collaborator inside a service, no fat interface
   - [ ] Every new endpoint has a role rule plus allowed and denied tests
   - [ ] Errors go through the global handler, correct status codes
   - [ ] No hardcoded credentials, `backend/.env.example` and `deploy/.env.production.example` updated
   - [ ] New tables come from a new timestamped Flyway migration, never an edited old one
   - [ ] README updated if setup, stack or pipeline changed
   - [ ] Tenant data is scoped to the organization
   - [ ] `docker compose up --build` still works if the change affects running the app
   - [ ] Frontend change: follows `docs/design-brief.md` and the flow is checked in a running app
6. **PR** against `develop`; squash-merge once CI is green, then delete the branch.
7. **Release to `main`** only when the owner asks. After the deploy workflow ships it, check the live URL and `/actuator/health`.

**Stop and ask** when a step needs a secret, a paid service, a Meta account, a database migration run or a repo-settings change, or CI is red for a reason outside the change.

## Commits
- Conventional Commits, enforced by Husky + commitlint: `type(scope): subject`. Body lines under 100 characters.
- Scopes: `frontend`, `backend`, `db`, `ci`, `docs`.
- Never use `--no-verify`.
- Clean messages only: no `Co-authored-by` trailers, no "Generated with" or tool/AI attribution lines, no pasted bot summaries. The commit-msg hook rejects them. The PR title becomes the squash commit on `develop`, so it must be a clean conventional commit.

## Database and lockfile safety
- Flyway migrations: name by timestamp, `V<yyyyMMddHHmm>__<desc>.sql`. Never edit a migration already on `main`.
- Never run DB migrations (`flyway migrate`, `prisma migrate`, `db push` or equivalents) unless the user explicitly asks. Writing migration files is fine.
- Lockfiles (`pnpm-lock.yaml`, etc.): never hand-merge. On conflict, take `main`'s version and re-run the install.
