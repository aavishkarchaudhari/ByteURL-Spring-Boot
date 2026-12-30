# ByteURL Backend

[![CI](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml/badge.svg)](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml)
![Java 25](https://img.shields.io/badge/Java-25-orange)
![Spring Boot 4.1.1](https://img.shields.io/badge/Spring%20Boot-4.1.1-brightgreen)
![License: All Rights Reserved](https://img.shields.io/badge/License-All%20Rights%20Reserved-red.svg)

Production-deployed URL shortener REST API built as a Java 25 and Spring Boot 4.1 modular monolith with two-tier redirect caching and asynchronous click analytics.

## What it does

- **Authentication and sessions**: Immediate account activation on registration, Argon2id password hashing, HS256 JWT access tokens (`15m`), rotating opaque refresh-token families with reuse detection (`30d`), `logout-all`, and token-based password reset via async Thymeleaf emails.
- **Link management**: Owner-scoped CRUD (`POST`, `GET` list/detail, `PATCH`, soft `DELETE`) with URL normalization (`http`/`https` only, IDN normalization, default-port stripping, self-host rejection), `100`-link per-user quota locking, paginated search/filtering, and optional UTC expiry.
- **Short codes and redirects**: Keyed, non-sequential Base62 codes with `shortUrl` formatted from `byteurl.short-base-url` (`https://byteurl.vercel.app` in prod, `http://localhost:3000` locally), while `RedirectController` serves `302 Found` (`Cache-Control: no-store`), `404` for missing/disabled/deleted/reserved paths (Problem Details JSON or HTML via `Accept` negotiation), and `410` for expired links behind the Next.js pass-through proxy.
- **Click analytics**: Non-blocking queued click ingestion into PostgreSQL with totals, UTC daily history (up to 366 days), recent clicks (origin-only referrer, no IPs stored), and scheduled 365-day retention cleanup.
- **API reliability and security**: Versioned `/api/v1` endpoints, RFC 9457 Problem Details errors, `X-Correlation-Id` request tracing, Redis-backed Bucket4j rate limiting, structured ECS logs, and Actuator health probes.

## Architecture

Module boundaries are enforced by Spring Modulith and ArchUnit; `shared` is an open module.

```mermaid
flowchart LR
  Dashboard["Next.js Dashboard / API Client"] -->|"/api/v1/auth/*, /me"| Identity["identity (Auth, JWT, Reset)"]
  Dashboard -->|"/api/v1/links/*"| Link["link (CRUD, ShortCode, Quota)"]
  Dashboard -->|"/api/v1/links/*/analytics/*"| Analytics["analytics (Queue, Queries, Retention)"]
  Proxy["Next.js /[code] Proxy / Visitor"] -->|"GET/HEAD /{code}"| Redirect["redirect (L1/L2 Cache, 302/404/410)"]

  Identity --> Notification["notification (SMTP / Thymeleaf)"]
  Notification --> Mail["SMTP Server"]

  Identity --> PG[("PostgreSQL 18")]
  Link --> PG
  Analytics --> PG

  Redirect -->|"LinkLookup"| Link
  Link -.->|"LinkChanged (cache evict)"| Redirect
  Redirect -.->|"ClickEvent (async queue)"| Analytics

  Redirect --> Caffeine["L1 Caffeine (30s / 10k)"]
  Redirect --> Redis[("Redis 8")]
  Identity -->|"Rate limit"| Redis
  Link -->|"Rate limit"| Redis
```

### Redirect path

```mermaid
sequenceDiagram
  participant V as Visitor
  participant N as Next.js /[code] Proxy
  participant R as RedirectController
  participant L1 as L1 Caffeine
  participant L2 as L2 Redis
  participant DB as PostgreSQL
  participant Q as ClickQueue

  V->>N: GET /{code} (short domain)
  N->>R: GET /{code} (forward UA, Referer, X-Forwarded-For)
  R->>L1: get(code)
  alt L1 hit
    L1-->>R: CachedRedirectEntry
  else L1 miss
    R->>L2: GET rd:{code} (fail-open on error)
    alt L2 hit
      L2-->>R: CachedRedirectEntry
      R->>L1: populate L1 (30s TTL)
    else L2 miss or Redis error
      R->>DB: LinkLookup.findByCode(code)
      DB-->>R: ResolvedLink / notFound
      R->>L2: SET rd:{code} (5m / neg 60s)
      R->>L1: populate L1 (30s TTL)
    end
  end
  R--)Q: offer ClickEvent (cap 10k, drops if full)
  R-->>N: 302 Location (no-store) / 404 / 410
  N-->>V: 302 Location (no-store) / Styled HTML or Problem JSON
```

## Key engineering decisions and trade-offs

| Decision | Implementation | Trade-off |
|---|---|---|
| Two-level redirect cache | L1 Caffeine (`30s`, max `10,000`) + L2 Redis (`5m`, negative `60s`, TTL capped by `expiresAt`), failing open to PostgreSQL on Redis errors. | Mutations evict local L1 + Redis after commit; multi-instance deployments can serve stale L1 entries up to `30s` (or `5m` if Redis eviction fails). |
| Non-blocking click analytics | `ClickIngestionService` buffers clicks in an `ArrayBlockingQueue` (`10,000`) and flushes JDBC batches (`500` rows / `2s`) on a virtual thread. | Redirect latency stays isolated from DB writes, while `offer()` drops clicks when full and un-flushed in-memory clicks are lost on hard crash. |
| Rotating refresh-token families | Opaque 32-byte tokens stored as SHA-256 hashes; atomic SQL `consume` rotates tokens and revokes the entire family on replay. | Detects stolen refresh-token reuse immediately, while already-issued HS256 access JWTs remain valid until their `15m` expiry. |
| Argon2id and hashed tokens | `Argon2PasswordEncoder` (Spring Security 5.8 defaults) with dummy-hash timing check for unknown emails; SHA-256 for refresh and reset tokens. | Higher CPU/memory cost on login and DB lookup on refresh/reset, avoiding plaintext secret storage. |
| Keyed non-sequential codes | PostgreSQL `link_code_seq` scrambled via 6-round HMAC-SHA256 Feistel permutation into 6-character Base62 codes (with automatic overflow to longer codes beyond $62^6$) and `FOR UPDATE` quota check. | Prevents enumerable link IDs without random-collision churn; `BYTEURL_LINK_CODE_KEY` must remain fixed once links exist. |
| Fail-open rate limiting | Bucket4j + Redis CAS buckets keyed by SHA-256 hashed IP, email, or user ID across auth and link mutations. | Preserves availability during Redis outages by logging a warning and allowing requests through. |
| Enforced module boundaries | `ModularityTests` (Spring Modulith) and `ArchitectureRulesTests` (ArchUnit: constructor injection, injected `Clock`, no JPA entities in web layer). | Catches coupling at build time and enforces explicit module ports (`LinkLookup`, `LinkOperations`, `ClickEventPublisher`, `EmailService`). |
| Additive-only migrations | Flyway `V1`–`V12` strictly add tables, columns, indexes, and data backfills (`V12` activates pre-existing rows). | Supports zero-downtime application rollbacks without schema down-migrations. |

## Tech stack

| Layer | Technology |
|---|---|
| Language & Runtime | Java 25 (Eclipse Temurin `25-jdk` / `25-jre`, virtual threads enabled) |
| Framework | Spring Boot 4.1.1 (Web MVC, Security, OAuth2 Resource Server, Actuator, Mail, Thymeleaf) |
| Modularity | Spring Modulith 2.1.1, ArchUnit 1.5.1 |
| Database & Migrations | PostgreSQL 18, Flyway, Spring Data JPA, Spring JDBC |
| Cache & Rate Limiting | Caffeine, Redis 8 (Lettuce), Bucket4j 8.14.0 |
| Security & Crypto | Argon2id (`bcprov-jdk18on` 1.86), Nimbus HS256 JWT |
| Docs & Quality | springdoc-openapi 3.2.0, Spotless 3.10.4 (`google-java-format` 1.36.1), SpotBugs 4.10.5.0 |
| Testing & Load | JUnit 5, Testcontainers (`postgres:18`, `redis:8`, `mailpit:v1.32.0`), k6 |

## API overview

All `/api/v1/**` errors return `application/problem+json` with `code` and `correlationId`. OpenAPI/Swagger UI is enabled in the `local` profile and disabled in `prod`.

| Method | Path | Auth | Purpose |
|---|---|---|---|
| `POST` | `/api/v1/auth/register` | Public | Register user (`ACTIVE` immediately, returns `202`) |
| `POST` | `/api/v1/auth/login` | Public | Authenticate and issue access JWT + refresh token (`200`) |
| `POST` | `/api/v1/auth/refresh` | Public | Rotate refresh token; revokes family on reuse (`200`) |
| `POST` | `/api/v1/auth/logout` | Public | Revoke current refresh-token family (`204`) |
| `POST` | `/api/v1/auth/logout-all` | Bearer | Revoke all refresh tokens for the user (`204`) |
| `POST` | `/api/v1/auth/forgot-password` | Public | Send password-reset email with 60s cooldown (`202`) |
| `POST` | `/api/v1/auth/reset-password` | Public | Consume one-time reset token and revoke sessions (`204`) |
| `GET` | `/api/v1/me` | Bearer | Return authenticated user `id`, `email`, `status`, `created_at` (`200`) |
| `POST` | `/api/v1/links` | Bearer | Create short link (max 100 non-deleted links/user) (`201`) |
| `GET` | `/api/v1/links` | Bearer | Paginated link list (`size` 1..50, `status`, `q`, `sortBy`, `direction`) |
| `GET` | `/api/v1/links/{id}` | Bearer | Fetch single owned link (`200`) |
| `PATCH` | `/api/v1/links/{id}` | Bearer | Update `destinationUrl`, `title`, `expiresAt`, or `status` (`200`) |
| `DELETE` | `/api/v1/links/{id}` | Bearer | Soft-delete owned link (`204`; code stays reserved) |
| `GET`/`HEAD` | `/{code}` | Public | Redirect (`302` + `Cache-Control: no-store`), `404`, or `410` |
| `GET` | `/api/v1/links/{id}/analytics/totals` | Bearer | Total clicks and first/last click timestamps (`200`) |
| `GET` | `/api/v1/links/{id}/analytics/history` | Bearer | UTC daily click counts (default 30d, max 366d) (`200`) |
| `GET` | `/api/v1/links/{id}/analytics/recent` | Bearer | Most recent clicks (`limit` 1..100, origin-only referrer, no IP) |

### Example requests

Create a short link:

```bash
BASE_URL="https://<your-api-domain>"

curl -sS -X POST "$BASE_URL/api/v1/links" \
  -H "Authorization: Bearer $ACCESS_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"destinationUrl":"https://example.com/article","title":"Example"}'
```

Inspect a redirect response without auto-following (directly on the backend or through the frontend short domain):

```bash
curl -i "$BASE_URL/4fG7Aq2"
# or via the Next.js frontend proxy:
curl -i "https://byteurl.vercel.app/4fG7Aq2"
```

## Run locally

Prerequisites: **Java 25** and **Docker** (PostgreSQL 18, Redis 8, Mailpit).

```bash
git clone https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot.git
cd ByteURL-Spring-Boot
cp .env.example .env
docker compose up -d
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

On Windows PowerShell, use `Copy-Item .env.example .env` and `$env:SPRING_PROFILES_ACTIVE="local"; .\mvnw.cmd spring-boot:run`. Local Swagger UI runs at `/swagger-ui.html` and Mailpit at `:8025`.

## Testing and quality

```bash
./mvnw -B verify
```

The test suite comprises **29 test classes (92 tests)**: 18 non-Docker unit, WebMvc, Spring Modulith (`ModularityTests`), and ArchUnit (`ArchitectureRulesTests`) classes, plus 11 `IntegrationTest` subclasses running against real `postgres:18`, `redis:8`, and `axllent/mailpit:v1.32.0` Testcontainers (including Flyway `V1`–`V12` migration verification). `verify` also runs Spotless formatting checks (`google-java-format` 1.36.1 AOSP) and SpotBugs (`4.10.5.0`, fail on error). GitHub Actions CI ([ci.yml](.github/workflows/ci.yml)) runs `./mvnw -B verify` and builds the layered Docker image.

## Performance

Local measurements recorded against an uncapped `byteurl-app` Docker Compose (`prod` profile) container on a single developer machine (Intel Core i7-13620H, 16 logical CPUs, 16 GB RAM, Docker Desktop WSL2). **These are single-run local numbers, not production capacity.**

| Benchmark | Conditions | Result |
|---|---|---|
| Sustained warm redirect (`k6/redirect.js`) | Single run, 20 VUs for 20s, `redirects: 0` | `99,055` requests, `4,935.59 req/s`, `p50 = 3.62 ms`, `p95 = 6.32 ms`, `p99 = 10.15 ms`, `0.00%` errors |
| Cold vs. warm (`N = 200` distinct links) | Empty cache (1st request) vs. warm cache (2nd request) | Cold: `p50 = 6.51 ms`, `p95 = 9.06 ms`; Warm: `p50 = 1.85 ms`, `p95 = 3.10 ms` (`200/200` HTTP 302) |

## Deployment

[render.yaml](render.yaml) configures a layered Docker web service (`Dockerfile`, `SPRING_PROFILES_ACTIVE=prod`, `BYTEURL_SHORT_BASE_URL=https://byteurl.vercel.app`, Hikari `maximum-pool-size: 5`, serial GC, `/actuator/health/liveness` & `/actuator/health/readiness`) paired with Neon PostgreSQL 18 (`sslmode=require`, direct endpoint for Flyway) and Render Key Value (`byteurl-test-kv`). On Render's free tier (`0.1 CPU`, `512 MiB`), cold starts after 15 minutes of idle sleep measured `193.2 s`, and outbound SMTP is blocked—so password-reset email delivery on Render free tier requires an HTTP email API if enabled there.

## License and author

All rights reserved. See [LICENSE](LICENSE) for details.
Built by **Aavishkar Chaudhari** — [GitHub](https://github.com/aavishkarchaudhari)
