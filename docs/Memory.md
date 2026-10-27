# ByteURL Backend — Memory

> Read this file at the **start** of every session. Update it at the **end** of every task.
> It exists so no one has to re-read the whole codebase or guess where things stand.

---

## Instructions for the AI (read first)

1. Read this file, then the current phase in `Phases.md`. Do not scan the whole codebase unless needed.
2. Follow `Rules.md`. If documents conflict: `PRD.md` > `Architecture.md` > `Rules.md` > `Phases.md`. Do not guess; ask.
3. Work on **one task at a time**, inside the **current phase only**. No building ahead.
4. State a short plan (files to create or change) before coding anything non-trivial.
5. Keep diffs small. Change only what the task needs.
6. Write tests with the code. Run the build and tests; report the **real** result. Never claim success without running.
7. Verify library versions and APIs from official sources. Never use memory for version numbers. Latest stable that supports Java 25, no older versions (exception process in `Rules.md` section 3.4).
8. Never invent APIs, results, or numbers. If unsure, say so.
9. Ask before anything destructive or irreversible, or before adding a dependency.
10. When the task is done: update the sections below and stop.

---

## Project snapshot

- **Product:** ByteURL, a URL shortener SaaS (analytics-first, smart routing, link safety, AI insights)
- **This repo:** `byteurl-backend` (Spring Boot). Frontend is a separate repo (`byteurl-frontend`, Next.js), built after the backend.
- **Architecture:** modular monolith, Spring Modulith, base package `com.byteurl`
- **Baseline:** Java 25 (LTS), Spring Boot 4.1.x (latest stable at scaffold), PostgreSQL 18.x, Redis, Maven
- **Docs:** `docs/PRD.md`, `docs/Architecture.md`, `docs/Rules.md`, `docs/Phases.md`

## Key decisions so far

- Modular monolith, not microservices; Spring MVC with virtual threads (no WebFlux)
- Redis Streams for click events, behind a `ClickEventPublisher` interface
- Shared schema multi-tenancy with `workspace_id` and Hibernate `@TenantId`
- Razorpay first for billing, behind a `PaymentGateway` interface
- **Custom domains are out of scope for now**
- No Lombok; records and plain Java

## Current status

- **Current phase:** Phase 0, Foundation and scaffold
- **State:** Phase 0 Docker image and full Compose stack implemented and verified
- **Last task completed:** Phase 0, task 11 (Dockerfile and Docker Compose app)
- **Next task:** Phase 0, task 12 (Documentation wrap-up and Phase 0 exit check)

## Resolved dependency versions

*Fill in during Phase 0. Record the version and the date it was checked.*

| Dependency | Version | Checked on |
|---|---|---|
| Java | 25.0.4 | 2026-10-25 |
| Spring Boot | 4.1.1 | 2026-10-25 |
| Spring Modulith | 2.1.1 | 2026-10-25 |
| PostgreSQL image | 18 | 2026-10-25 |
| Redis image | 8 | 2026-10-25 |
| Spotless Maven plugin | 3.10.4 | 2026-10-25 |
| SpotBugs Maven plugin | 4.10.5.0 | 2026-10-25 |
| ArchUnit JUnit 5 | 1.5.1 | 2026-10-25 |
| Testcontainers | 2.0.5 (Boot-managed) | 2026-10-25 |
| google-java-format | 1.36.1 | 2026-10-25 |
| springdoc-openapi | 3.2.0 | 2026-10-26 |
| actions/checkout | v7 | 2026-10-27 |
| actions/setup-java | v6 | 2026-10-27 |
| actions/upload-artifact | v7 | 2026-10-27 |
| Eclipse Temurin JDK image | 25-jdk | 2026-10-27 |
| Eclipse Temurin JRE image | 25-jre | 2026-10-27 |

## Known issues and open risks

- **springdoc-openapi** may not yet support Spring Boot 4.1. Check before adding; if there is no compatible release, follow the exception process (ADR) and re-check each phase.
- google-java-format 1.37.0 was checked as the current release but failed with `InvocationTargetException` under Java 25.0.4. Version 1.36.1 is the latest stable release verified to run successfully on Java 25 and is used for Spotless AOSP formatting.

## Log

*Newest first. One short entry per completed task: date, what was done, anything the next session must know.*

- 2026-10-27: Completed Phase 0 task 11. Added a multi-stage Java 25 Dockerfile using official Eclipse Temurin `25-jdk` and `25-jre` images, Maven BuildKit dependency caching, Spring Boot 4.1 `tools` layered-jar extraction, ordered dependency/loader/snapshot/application layers, UTC, container memory sizing, port 8080, and a non-root `spring` user. Added `.dockerignore` for source-control metadata, secrets, build output, IDE files, logs, documentation, and local-only files. Added the `app` Compose service under the `app` profile; plain `docker compose up -d` remains PostgreSQL/Redis only. The container uses the `prod` profile so local-only API documentation and `.env` import are not enabled, while default ECS structured logging remains active. The Temurin JRE image did not contain `wget` or `curl`, so the runtime installs only `wget` for the HTTP healthcheck. The first layered runtime attempt exposed that Spring Boot 4.1 tools extraction produced `byteurl-0.0.1-SNAPSHOT.jar` rather than `application.jar`; the build stage now renames that extracted application jar before the exec-form entrypoint. Added dependency-aware health checks and environment-based PostgreSQL/Redis settings. Added a no-push Docker image build to CI and Docker run instructions to README. Official image tags and Spring Boot tools-mode documentation were checked on 2026-10-27. Final `docker build` succeeded; image size was 795,601,800 bytes. `docker compose --profile app up --build -d` succeeded; `/actuator/health` returned HTTP 200 with status UP, the app ran as `uid=999(spring)`, logs were ECS JSON, `/v3/api-docs` and `/swagger-ui.html` returned HTTP 401 under the non-local profile, the container healthcheck became healthy, and `docker compose --profile app down` completed without `-v`. Next task is Phase 0 task 12, documentation wrap-up and Phase 0 exit check.
- 2026-10-27: Completed Phase 0 task 10. Added GitHub Actions CI for `main` pushes and pull requests with least-privilege contents read access, cancellation of superseded runs, a 15-minute timeout, Temurin Java 25 and Maven caching, `./mvnw -B verify`, and failure-only Surefire/Failsafe report artifacts. Verified the official stable action majors on 2026-10-27: checkout v7, setup-java v6, and upload-artifact v7. Added weekly grouped minor/patch Dependabot updates for Maven and GitHub Actions. Added the CI badge and verification command note to README. The Maven wrapper was mode `100644`; it was changed to executable with `git update-index --chmod=+x mvnw` for Linux CI. YAML was validated locally; GitHub Actions itself was not run locally. No secrets, dependencies, Docker image build, or deployment were added. Next task is Phase 0 task 11, Dockerfile.
- 2026-10-26: Completed Phase 0 task 9. Added springdoc-openapi 3.2.0 (verified against official GitHub release notes and Maven Central on 2026-10-26), local/test-only OpenAPI and Swagger UI exposure, `/api/v1/**` path filtering, ByteURL metadata, reusable RFC 9457 Problem Details schema and error responses, and integration tests for enabled and disabled documentation. No security schemes were added. Next task is Phase 0 task 10, CI with GitHub Actions.
- 2026-10-25: Completed Phase 0 task 8 quality gates. Added Spotless 3.10.4 with google-java-format 1.36.1 AOSP formatting and `verify` enforcement, SpotBugs 4.10.5.0 with default effort/threshold, ArchUnit JUnit 5 1.5.1 rules, a shared PostgreSQL 18/Redis 8 Testcontainers integration base, smoke integration coverage, and README formatting/test instructions. Architecture and Modulith tests pass. SpotBugs reported one `HRS_REQUEST_PARAMETER_TO_HTTP_HEADER` warning for the correlation ID response; it is narrowly excluded because the value is constrained to a 1-64 character header-safe allowlist before writing. No blanket suppressions were added. `mvnw.cmd verify` ran 24 tests: 23 passed, 1 errored because Docker is unavailable for the required real-container smoke test; Spotless passed and SpotBugs passed with zero findings after the justified exclusion. The Docker-dependent gate must be rerun with Docker running. Next task is Phase 0 task 9, OpenAPI with springdoc 3.1.0.
- 2026-10-25: Completed Phase 0 task 7 shared plumbing. UTC is enforced at application startup and in Surefire tests; the Maven-run-only timezone setting was removed. Added the open `shared` Modulith module, stable-code exception hierarchy, RFC 9457 Problem Details advice, correlation ID filter, UTC `Clock`, validated `byteurl.short-base-url` properties, and profile-specific logging (readable `local`, Boot structured JSON otherwise). Added focused MVC tests for exception mappings, validation, malformed JSON, unknown routes, safe generic errors, correlation IDs, and UTC. Verified the exact Modulith 2.1.1 and Spring 7 APIs against local resolved JARs and official Spring documentation. No dependencies or future database tables were added. Next task is Phase 0 task 8.
- 2026-10-25: Quality gate for task 7: `mvnw.cmd verify` passed with 14 tests, zero failures/errors/skips, and successful Spring Boot repackaging. The output included existing Java 25/Lombok Unsafe and Mockito dynamic-agent warnings; no task-7 failure.
- 2026-10-24: Initial scaffold state recorded.
- 2026-10-24: Reviewed the project documentation and initial repository status. Created the root `checklist.md` with the phased implementation and learning plan. The repository remains at Phase 0, task 1; the baseline test is blocked because Docker is unavailable to Testcontainers.
- 2026-10-24: Added the `com.byteurl` Modulith root, module `package-info.java` markers, and `ModularityTests`. The focused architecture test passes; the full application test still requires Docker for Testcontainers.
- 2026-10-24: Removed the obsolete `com.aavishkar.byteurl` application and generated tests after switching the scaffold to `com.byteurl`. No stale Java references remain; `ModularityTests` still passes.
- 2026-10-24: Verified local startup after fixing the JVM timezone for the forked Spring Boot Maven process, adding the Spring Modulith `event_publication` Flyway schema, and adding the required completion/status columns. `mvnw.cmd spring-boot:run` starts successfully with the local profile and `/actuator/health` returns HTTP 200 with `status: UP`.
- 2026-10-24: Phase 0 scaffold work is ready for delivery review: `com.byteurl` module markers and Modulith verification test, Docker Compose for PostgreSQL/Redis, UTC JVM configuration, and Flyway migrations V1-V4 for Spring Modulith event publication. `mvnw.cmd verify` passes and the local health endpoint is UP. The ShedLock table is deferred to Phase 9 when ShedLock is introduced.