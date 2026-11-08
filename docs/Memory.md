# ByteURL Backend — Memory

Read this file and the current phase before implementation work. Update it
after each implementation task with verified facts only.

## Current status

- **MVP scope:** secure user accounts, core short links, redirects, and basic
  click analytics
- **Current phase:** Phase 1 — Authentication
- **Phase 0:** Foundation implementation and Docker-backed verification gate are
  complete
- **Last completed implementation:** user registration, Argon2id password
  hashing, email verification, and resend cooldown
- **Next task:** login and JWT access tokens
- **Argon2 timing:** configured `Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8()` measured
  237 ms on first invocation, then 27 ms and 23 ms on two warm invocations on
  Java 25.0.4 in this environment on 2026-11-06
- **MVP completion estimate:** approximately 15%; foundation is complete, but
  authentication, links, redirects, and analytics are not implemented

## Implemented

- Java 25 Spring Boot modular monolith under `com.byteurl`
- Shared exceptions, Problem Details, correlation IDs, UTC clock, structured
  logging, and health configuration
- PostgreSQL/Flyway and Redis configuration
- Dockerfile, Compose services, local/prod/test configuration, and CI
- Spotless, SpotBugs, ArchUnit, Spring Modulith verification, and tests
- Notification abstraction, SMTP adapter, templates, metrics, and Mailpit
  integration
- Identity registration with normalized emails, UUIDv7 users, Argon2id password
  hashes, email-verification tokens, activation, and database-backed resend
  cooldown
- Workspace/membership/invitation persistence and domain rules exist in source
  but are deferred from MVP and are not integrated with authentication

## Not implemented

- Password reset and account management beyond the authenticated `/api/v1/me`
  endpoint
- Link creation, code generation, link lifecycle, redirect endpoint, caching,
  and ownership APIs
- Click recording, click history, totals, and analytics APIs
- Final frontend-facing API contract, performance testing, and deployment

## Deferred code and scope decisions

The existing `workspace` code, workspace migration, and invitation templates
are preserved because this task changes documentation only. They are outside
the MVP and must not receive new implementation work until MVP completion.
Review their safe removal in a separate cleanup change.

Redis Streams remain an optional implementation choice for click processing,
not a requirement before a simple reliable path is demonstrated. Billing,
API keys, aliases, advanced analytics, safety providers, and organization
features are future enhancements.

## Verified dependency baseline

| Dependency | Version | Checked |
|---|---:|---|
| Java | 25.0.4 | 2026-10-25 |
| Spring Boot | 4.1.1 | 2026-10-25 |
| Spring Security | 7.1.1 (Boot-managed) | 2026-11-08 |
| Spring Security OAuth2 Resource Server starter | 4.1.1 | 2026-11-08 |
| Spring Modulith | 2.1.1 | 2026-10-25 |
| PostgreSQL image | 18 | 2026-10-25 |
| Redis image | 8 | 2026-10-25 |
| Spotless Maven plugin | 3.10.4 | 2026-10-25 |
| SpotBugs Maven plugin | 4.10.5.0 | 2026-10-25 |
| ArchUnit JUnit 5 | 1.5.1 | 2026-10-25 |
| Testcontainers | 2.0.5 (Boot-managed) | 2026-10-25 |
| google-java-format | 1.36.1 | 2026-10-25 |
| springdoc-openapi | 3.2.0 | 2026-10-26 |
| Mailpit image | axllent/mailpit:v1.32.0 | 2026-10-28 |
| BouncyCastle `bcprov-jdk18on` | 1.86 | 2026-11-06 |
| GitHub checkout/setup-java/upload-artifact | v7/v6/v7 | 2026-10-27 |

## Verification notes

Login, HS256 JWT access tokens, opaque refresh-token rotation with family reuse
detection, logout, logout-all, and `/api/v1/me` are implemented. Refresh tokens
are stored as SHA-256 hashes. OAuth2 Resource Server provides Nimbus JWT
encoding and decoding; no separate JWT library is used.

Known authentication limitations:

- Access tokens cannot be revoked before expiry (maximum 15 minutes); logout
  revokes refresh tokens only.
- Login has no rate limiting or account lockout yet.
- Concurrent refreshes with the same token result in one successful rotation
  and one 401; the second request detects reuse and revokes the family, making
  the newly issued token unusable. The frontend must serialize refresh calls.
- The frontend keeps tokens in httpOnly cookies on its own server side.

The next task is password reset. Full verification on 2026-11-08 ran 46 tests
with 0 failures and 0 errors; Spotless passed and SpotBugs reported 0 findings.
The workflow's Docker image build also passed. Docker-backed integration tests
require Docker and Testcontainers.

Verification emails are sent by an after-commit transaction synchronization.
The raw token is deliberately not placed in a Spring Modulith event because the
event publication registry persists event payloads in `event_publication`.
If the process crashes after commit and before delivery, the resend endpoint can
issue another token subject to its database cooldown.

## Documentation maintenance

The MVP scope and roadmap are defined in `PRD.md`, `Architecture.md`,
`Phases.md`, `Rules.md`, and `checklist.md`. README and HELP must describe the
same scope. ADR 0001 and ADR 0003 remain relevant; ADR 0002 is deferred with
analytics, and ADR 0004 records the scope reduction.
