# ByteURL Backend

## Formatting

Apply the project formatter with:

```text
mvnw.cmd spotless:apply
```

Formatting is checked during `mvnw.cmd verify`.

## Tests

Integration tests use Testcontainers with real PostgreSQL 18 and Redis 8 containers.
Docker must be running before executing the test suite or `mvnw.cmd verify`.
