# ByteURL Backend

[![CI](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml/badge.svg)](https://github.com/aavishkarchaudhari/ByteURL-Spring-Boot/actions/workflows/ci.yml)

CI runs `./mvnw verify` on pushes and pull requests targeting `main`.

## Run everything in Docker

With Docker Desktop running and `.env` configured, start PostgreSQL, Redis, and the application with:

```text
docker compose --profile app up --build -d
```

The application is available at `http://localhost:8080/actuator/health`.

## Formatting

Apply the project formatter with:

```text
mvnw.cmd spotless:apply
```

Formatting is checked during `mvnw.cmd verify`.

## Tests

Integration tests use Testcontainers with real PostgreSQL 18 and Redis 8 containers.
Docker must be running before executing the test suite or `mvnw.cmd verify`.

## API documentation

When running with the `local` profile, API documentation is available at:

- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Swagger UI: `http://localhost:8080/swagger-ui.html`

These endpoints are enabled only for local and test profiles. They are disabled by
default in other profiles.
