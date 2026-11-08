# ByteURL Backend

[![CI](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml/badge.svg)](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml)

**Status:** MVP foundation and authentication are implemented; preparing a free-tier test deployment.

ByteURL is an API-first URL shortener backend. The current MVP is a secure,
maintainable modular monolith that supports user accounts, short-link
management, redirects, and basic click analytics. The frontend is a separate
project; this repository provides the REST API contract it will consume.

## MVP scope

- Spring Boot modular monolith with PostgreSQL, Flyway, and Redis where useful
- Registration, email verification, login, logout, JWT access tokens,
  refresh-token handling, password reset, and basic account management
- URL validation and normalization
- Automatic unique short-code generation
- Create, view, update, delete, enable, disable, and expire links
- Cached redirects with correct handling of invalid, expired, and disabled links
- Total clicks, timestamps, click history, and basic analytics APIs
- Validation, Problem Details errors, correlation IDs, structured logs,
  health checks, automated tests, CI, and Docker

Custom aliases, workspaces, API keys, billing, advanced analytics, external
safety providers, and organization administration are deferred. See
[`docs/PRD.md`](docs/PRD.md).

## Technology

- Java 25 and Spring Boot 4.1.1
- Spring MVC with Java virtual threads
- Spring Modulith 2.1.1 and ArchUnit 1.5.1
- PostgreSQL 18 and Redis 8
- Flyway, springdoc-openapi 3.2.0, Maven
- Spotless 3.10.4 with google-java-format 1.36.1
- SpotBugs 4.10.5.0
- Eclipse Temurin `25-jdk` and `25-jre` container images

Resolved versions and verification dates are recorded in
[`docs/Memory.md`](docs/Memory.md).

## Local development

Copy the example environment file and start PostgreSQL, Redis, and Mailpit:

```powershell
Copy-Item .env.example .env
docker compose up -d
```

Set `BYTEURL_JWT_SECRET` to a real secret before starting the application. Generate one in PowerShell with:

```powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

The value must decode to at least 32 bytes. The `.env.example` value is fake and must not be used outside local setup.

Run the application with the local profile:

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"
.\mvnw.cmd spring-boot:run
```

Mailpit is available at `http://localhost:8025`. Local OpenAPI documentation
is available at `http://localhost:8080/v3/api-docs` and
`http://localhost:8080/swagger-ui.html`.

## Run the application in Docker

With Docker Desktop running and `.env` configured:

```powershell
docker compose --profile app up --build -d
```

The health endpoint is `http://localhost:8080/actuator/health`. Stop the stack
without deleting volumes with:

```powershell
docker compose --profile app down
```

## Tests and formatting

Integration tests use Testcontainers with real PostgreSQL and Redis containers.
Docker must be running:

```powershell
.\mvnw.cmd -B verify
```

Apply formatting with:

```powershell
.\mvnw.cmd spotless:apply
```

CI runs verification and builds the Docker image without pushing it.

## Documentation

- [`docs/DEPLOY-RENDER.md`](docs/DEPLOY-RENDER.md): Render, Neon, and Key Value test deployment runbook
- [`docs/PRD.md`](docs/PRD.md): MVP requirements and deferred features
- [`docs/Architecture.md`](docs/Architecture.md): MVP architecture and API shape
- [`docs/Phases.md`](docs/Phases.md): five-phase delivery roadmap
- [`docs/Rules.md`](docs/Rules.md): implementation and quality rules
- [`docs/Memory.md`](docs/Memory.md): verified project state and next task
- [`docs/checklist.md`](docs/checklist.md): MVP delivery checklist
