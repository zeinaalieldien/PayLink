# PayLink Local Deployment, Health Check, and Rollback Runbook

This guide provides the executable Docker Compose deployment, Actuator verification, and zero-data-loss rollback procedures for PayLink on a team laptop or self-hosted Docker host.

---

## 1. Prerequisites & Environment Configuration

1. **Docker & Docker Compose v2** installed and running (`docker version`, `docker compose version`).
2. **Environment file (`.env`):** Copy `.env.example` to `.env` before deploying to customize credentials and ports (never commit `.env`):
   - **Windows PowerShell:** `Copy-Item .env.example .env`
   - **Linux / macOS:** `cp .env.example .env`
   - Update `JWT_SECRET`, `DB_PASSWORD`, `MYSQL_ROOT_PASSWORD`, and `RABBITMQ_PASSWORD` cleanly.

---

## 2. Automated Local Deployment (`main` / Release Tag)

### Windows PowerShell
```powershell
git checkout main
git pull origin main
.\scripts\deploy-local.ps1
# Or deploy a specific immutable tag:
.\scripts\deploy-local.ps1 -Tag sha-abc1234
```

### Linux / macOS / Bash
```bash
git checkout main
git pull origin main
./scripts/deploy-local.sh
# Or deploy a specific immutable tag:
./scripts/deploy-local.sh sha-abc1234
```

### What `deploy-local` Does
1. Determines the target tag (explicit parameter, `IMAGE_TAG`, or `git rev-parse --short HEAD`).
2. Records the previously active version from `.deploy/current-version` into `.deploy/previous-version` so rollback is always ready.
3. Builds `paylink-app:<tag>` via `docker compose build app` and tags `:latest` locally.
4. Starts `mysql` and `rabbitmq` cleanly (`docker compose up -d mysql rabbitmq`), preserving existing `mysql_data` and `rabbitmq_data` volumes.
5. Starts `app` with `IMAGE_TAG=<tag>` (`docker compose up -d --no-build app`).
6. Runs post-deployment health checks (`health-check.ps1` / `health-check.sh`). Fails with non-zero exit if any critical service is unhealthy.

---

## 3. Post-Deployment Health Checks

[`scripts/health-check.ps1`](../scripts/health-check.ps1) and [`scripts/health-check.sh`](../scripts/health-check.sh) verify:
1. **Container health:** `paylink-mysql`, `paylink-rabbitmq`, and `paylink-app` are `healthy` (or `running` during startup transition).
2. **Application & dependency readiness (Spring Boot Actuator):** Queries `http://127.0.0.1:${APP_PORT:-8080}/actuator/health` (configured with `management.endpoint.health.show-components=always`) and asserts:
   - Top-level `status == "UP"`
   - `components.db.status == "UP"` (MySQL + Flyway datasource)
   - `components.rabbit.status == "UP"` (RabbitMQ broker connectivity)

Manual inspection command:
```bash
curl -s http://localhost:8080/actuator/health
```

---

## 4. Rollback Procedure (Zero Data Loss)

> **CRITICAL FINANCIAL RULE:** Never run `docker compose down -v` or delete `mysql_data` / `rabbitmq_data` during an application rollback. Persistent ledger balances, payments, Flyway migration state, notifications, and broker queues MUST be preserved.

### Automated Rollback (Recommended)

#### Windows PowerShell
```powershell
# Automatically rolls back to .deploy/previous-version:
.\scripts\rollback-local.ps1

# Or roll back to an explicit previously built image tag:
.\scripts\rollback-local.ps1 -Tag <previous-tag>
```

#### Linux / macOS / Bash
```bash
# Automatically rolls back to .deploy/previous-version:
./scripts/rollback-local.sh

# Or roll back to an explicit previously built image tag:
./scripts/rollback-local.sh <previous-tag>
```

### Step-by-Step What Rollback Executes
1. **Verify target image exists:** Confirms `paylink-app:<target_tag>` is already present in local Docker (`docker images paylink-app`).
2. **Stop only the failing application container:**
   ```bash
   docker compose stop app
   docker compose rm -f app
   ```
   `paylink-mysql` (`mysql_data`) and `paylink-rabbitmq` (`rabbitmq_data`) stay untouched and running.
3. **Restore previous application version:**
   ```bash
   IMAGE_TAG=<previous-tag> docker compose up -d --no-build --no-deps app
   docker tag paylink-app:<previous-tag> paylink-app:latest
   ```
4. **Verify health after rollback:**
   Runs `health-check` to confirm `/actuator/health` reports `status: UP`, `db: UP`, and `rabbit: UP`.
5. **Audit trail:** Updates `.deploy/current-version` and writes the failed tag into `.deploy/rolled-back-from`.

---

## 5. Deployment Option Comparison

| Deployment Option | How It Works | Pros | Cons |
|---|---|---|---|
| **Local Docker Compose (`deploy-local` scripts)** *(Chosen for current team setup)* | Developer pulls `main` (or downloads CI bundle) and runs `deploy-local.sh` / `deploy-local.ps1` | Works reliably on any team laptop without exposing personal machines to the internet or configuring persistent runners | Manual pull/trigger step after `main` CI passes |
| **Self-Hosted GitHub Runner on Team Laptop** | Laptop runs `actions/runner` service listening for `main` push jobs | Zero-touch deployment right after CI succeeds | Laptop must remain powered on, online, and security-hardened as an active CI runner |
| **Cloud Container Host (VPS / ECS / Cloud Run + Managed MySQL/MQ)** | CI pushes tagged image to GHCR and deploys via SSH or cloud CLI | Always-on public endpoint with central TLS | Requires cloud billing, hosted secrets, and domain infrastructure beyond university scope |
