# ByteURL Backend

[![CI](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml/badge.svg)](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml)

**Status:** Phase 0 complete; Phase 1 (Identity) not started.

ByteURL is an API-first URL shortener backend for developers and small teams.
It is designed as a modular monolith with link analytics, workspaces, smart
routing, and link safety in the approved delivery scope.

## Technology stack

- Java 25 and Spring Boot 4.1.1
- Spring MVC with Java virtual threads
- Spring Modulith 2.1.1 and ArchUnit 1.5.1
- PostgreSQL 18 and Redis 8
- springdoc-openapi 3.2.0 for local/test API documentation
- Maven, Spotless 3.10.4 with google-java-format 1.36.1, and SpotBugs 4.10.5.0
- Eclipse Temurin `25-jdk` and `25-jre` container images

The versions above are the versions resolved or configured for this repository
and are recorded with check dates in [`docs/Memory.md`](docs/Memory.md).

## Quick start

Copy the example environment file and start the local dependencies:

```powershell
Copy-Item .env.example .env
docker compose up -d
```

Mailpit captures local email delivery. Open its web UI at
`http://localhost:8025` (SMTP is available on localhost port `1025`).
The Compose service uses the pinned `axllent/mailpit:v1.32.0` image, verified
on 2026-10-28.

Run the application from the IDE or Maven with the local profile:

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"
.\mvnw.cmd spring-boot:run
```

The local profile reads connection settings from `.env` and enables the local
API documentation endpoints.

## Run everything in Docker

With Docker Desktop running and `.env` configured, start PostgreSQL, Redis, and
the application with:

```powershell
docker compose --profile app up --build -d
```

The application health endpoint is available at
`http://localhost:8080/actuator/health`. Stop the stack without deleting its
volumes with:

```powershell
docker compose --profile app down
```

## Tests

Integration tests use Testcontainers with real PostgreSQL 18 and Redis 8
containers. Docker must be running before executing the suite:

```powershell
.\mvnw.cmd -B verify
```

## Formatting

Apply the project formatter with:

```powershell
.\mvnw.cmd spotless:apply
```

Formatting is checked during `verify`.

## API documentation

When running with the `local` profile, API documentation is available at:

- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Swagger UI: `http://localhost:8080/swagger-ui.html`

These endpoints are enabled only for local and test profiles.

## Documentation and CI

- Project decisions and delivery documents are in the [`docs/`](docs/) folder.
- CI runs `./mvnw -B verify` and builds the Docker image without pushing it on
  pushes and pull requests targeting `main`.
