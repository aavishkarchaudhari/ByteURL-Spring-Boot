# ByteURL development help

## Start local dependencies

```powershell
Copy-Item .env.example .env
docker compose up -d
```

## Run the application

```powershell
$env:SPRING_PROFILES_ACTIVE = "local"
.\mvnw.cmd spring-boot:run
```

## Verify the project

Docker must be running because integration tests use Testcontainers:

```powershell
.\mvnw.cmd -B verify
```

## Build the application image

```powershell
docker compose --profile app up --build -d
```

See [`README.md`](README.md) for the current setup and verification steps.
Project documentation is kept locally and is not published in this repository.
