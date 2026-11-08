# Free tier test deployment: Render, Neon, and Key Value

This runbook describes a test deployment, not a production service. Render's free web service sleeps after 15 minutes without inbound traffic and takes about a minute to wake. Render terminates TLS at its proxy and forwards requests to the container. The app therefore trusts forwarded headers only behind Render's proxy and keeps Spring Security's standard response headers enabled.

## 1. Create a Neon project

Create a Neon project with PostgreSQL 18. In the Neon dashboard, copy the **direct** connection details (the hostname without `-pooler`). Use the direct endpoint for both the application and Flyway migrations. Neon requires TLS; the `prod` profile sets pgJDBC `sslmode=require`. Flyway retries connections while a suspended Neon compute wakes.

Set these Render secrets using the direct endpoint and Neon role credentials:

- `SPRING_DATASOURCE_URL`
- `SPRING_DATASOURCE_USERNAME`
- `SPRING_DATASOURCE_PASSWORD`

For example, if the Neon dashboard shows host `ep-fake-123.us-east-2.aws.neon.tech`, database `byteurl`, role `byteurl_owner`, and a fake password, the JDBC URL is:

```text
jdbc:postgresql://ep-fake-123.us-east-2.aws.neon.tech/byteurl?sslmode=require
```

Put the role name in `SPRING_DATASOURCE_USERNAME` and its password in `SPRING_DATASOURCE_PASSWORD`; do not embed credentials in the URL. The hostname is illustrative and does not connect to a real Neon project. URL reserved characters in credentials need percent encoding when placed in a URL; keeping credentials in the separate variables avoids that issue.

Neon's pooled endpoint uses PgBouncer transaction pooling. This app uses the direct host so Flyway's schema migration behavior does not depend on transaction pooling.

## 2. Create an SMTP app password

For a test deployment using Gmail, enable 2-Step Verification on the sending Google account and create an app password in Google Account security settings. Set `SPRING_MAIL_USERNAME` to the full Gmail address and `SPRING_MAIL_PASSWORD` to the generated app password. Keep both in Render's secret fields; do not commit them or use your normal account password. Render's Blueprint configures Gmail SMTP at `smtp.gmail.com:587` with authentication and STARTTLS.

Set `BYTEURL_EMAIL_FROM` to an address permitted by that Gmail account. The verification link points to `BYTEURL_FRONTEND_BASE_URL`; use the frontend's public URL. For a test without a separate frontend, point it at a local or temporary page that can accept the verification link.

## 3. Generate the JWT secret

Generate 32 cryptographically random bytes in PowerShell, then store the Base64 output as `BYTEURL_JWT_SECRET` in Render:

```powershell
[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

Never paste a real value into this repository, a commit, or a log.

## 4. Deploy the Blueprint

Push `render.yaml` to `main`, then create a Blueprint in Render from this repository. It defines a Docker web service and a free Key Value instance in Oregon. The web service auto-deploys commits to `main`, checks `/actuator/health/liveness`, and gets its Redis URL from the Key Value service's internal connection string. The Key Value allow-list is empty, so it accepts internal connections only.

During Blueprint setup, fill the `sync: false` fields:

- Database URL, username, and password from the Neon **direct** endpoint.
- `BYTEURL_JWT_SECRET` with the generated Base64 secret.
- `SPRING_MAIL_USERNAME` and `SPRING_MAIL_PASSWORD` with the Gmail address and app password.
- `BYTEURL_CORS_ALLOWED_ORIGINS` with the exact frontend origin(s), comma-separated if the bound property accepts a list; never use `*`.
- `BYTEURL_FRONTEND_BASE_URL` with the frontend base URL and `BYTEURL_EMAIL_FROM` with the sender address.

`BYTEURL_JWT_ISSUER` and `BYTEURL_SHORT_BASE_URL` are wired to Render's `RENDER_EXTERNAL_URL`, so the API issuer and generated short links follow the assigned service URL. `SPRING_PROFILES_ACTIVE=prod` selects the production configuration. OpenAPI and Swagger UI remain disabled in this profile.

The configured JVM options cap heap at 60% of container memory, select SerialGC for a one-CPU service, use 512 KiB thread stacks, cap metaspace at 128 MiB, and stop tiered compilation at level 1 to reduce startup compilation work. These settings were selected for this 512 MiB free-tier test target and must be revisited before increasing traffic or changing service size.

## 5. Verify deployment

Open the Render service's health check URL:

```text
https://<your-service>.onrender.com/actuator/health/liveness
```

It should return HTTP 200 and `{"status":"UP"}`. The liveness group contains only Spring's liveness state, so the request does not connect to PostgreSQL or Redis. Readiness can still report database or Redis failures. Do not use readiness as an uptime ping because Neon can scale to zero after five minutes of inactivity.

For local API exploration, start the local application and export its OpenAPI document:

```powershell
curl http://localhost:8080/v3/api-docs -o openapi.json
```

In Postman, select **Import**, choose `openapi.json`, and import the generated collection. OpenAPI stays off in the `prod` profile.

An optional uptime monitor can ping the liveness URL. This keeps the Render web service from sleeping, so use it only when that tradeoff is wanted; it does not query Neon or Redis.

## Known limitations of this test deployment

- The free Render web service sleeps after 15 minutes idle and cold starts take about a minute or more.
- Login has no rate limiting or lockout yet.
- Email is sent through a personal SMTP account and Gmail app password.
- Free Render Key Value has no persistence; its data can be lost on restart.
- Neon Free provides 100 CU-hours and 1 GB per project; compute scales to zero after five minutes idle.
- Keep the API URL private while this test deployment is in use.
