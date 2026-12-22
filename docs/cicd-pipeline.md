# PayLink CI/CD Pipeline Guide

This document describes PayLink's automated GitHub Actions pipeline ([`.github/workflows/ci.yml`](../.github/workflows/ci.yml)), static quality checks, JaCoCo coverage enforcement, Docker image build verification, and local continuous deployment workflow.

---

## 1. Pipeline Overview

```mermaid
flowchart LR
    T["Push / PR (main, master, develop)"] --> CI["Job 1: ci (ubuntu-latest + MySQL 8.4 + RabbitMQ 3.13)"]
    CI -->|"407+ tests + Checkstyle + JaCoCo >=71% domain & >=80% core + JAR"| D["Job 2: docker (Buildx + Compose Smoke Health Check)"]
    D -->|"Verified paylink-app:sha-<7> + /actuator/health UP"| M{"Branch == main / master?"}
    M -->|Yes| B["Job 3: deploy-release-bundle (Upload Deployment Bundle + Manifest)"]
    M -->|No| E["Done (PR / develop verified)"]
    B --> L["Operator on Team Laptop: deploy-local.sh / deploy-local.ps1"]
```

---

## 2. Workflow Jobs & Steps

### Job 1: `ci` (`Build, Lint, Test & Coverage`)
Runs on `ubuntu-latest` with live backing service containers:
- `mysql:8.4` (`paylink_db`, healthchecked via `mysqladmin ping`)
- `rabbitmq:3.13-management-alpine` (healthchecked via `rabbitmq-diagnostics -q ping`)

Steps executed in order:
1. **Checkout repository:** `actions/checkout@v4`
2. **Set up Java 21 + Maven caching:** `actions/setup-java@v4` (`temurin`, JDK `21`, `cache: maven`)
3. **Prepare executable wrapper & scripts:** `chmod +x mvnw scripts/*.sh`
4. **Optional JWT Secret injection:** Reads `secrets.CI_JWT_SECRET` if configured without echoing or exposing secrets in logs.
5. **Compile & Checkstyle quality check:** `./mvnw -B clean test-compile checkstyle:check`
6. **Unit & WebMvc slice tests:** `./mvnw -B test "-Dtest=!*IntegrationTest,!*Tests" -DfailIfNoTests=true`
7. **Integration tests (MySQL & RabbitMQ):** `./mvnw -B test "-Dtest=*IntegrationTest,*Tests" -DfailIfNoTests=true`
8. **JaCoCo report & threshold enforcement:** `./mvnw -B jacoco:report jacoco:check@scoped-check jacoco:check@domain-coverage-check`
9. **Spring Boot JAR packaging:** `./mvnw -B package -DskipTests`
10. **Artifacts:** Uploads `target/surefire-reports/`, `target/site/jacoco/`, and `target/paylink-*.jar`.

### Job 2: `docker` (`Build Docker Images & Compose Health Check`)
Runs after `ci`:
1. Computes deterministic lowercase tags: `paylink-app:sha-<short_sha>` and `paylink-app:<safe_branch>`.
2. Validates bash scripts (`bash -n scripts/*.sh`) and Compose YAML (`docker compose config --quiet`).
3. Builds the multi-stage `paylink-app` Docker image from `Dockerfile` using `docker/build-push-action@v6` (`load: true`).
4. Pulls required component images (`mysql:8.4` and `rabbitmq:3.13-management-alpine`).
5. Starts `mysql`, `rabbitmq`, and the newly built `paylink-app` via `docker compose up -d`, verifies `./scripts/health-check.sh` against `/actuator/health`, and cleans up with `docker compose down -v`.

### Job 3: `deploy-release-bundle` (`Prepare Main Deployment Bundle`)
Runs only on pushes to `main` or `master` after `ci` and `docker` succeed:
- Generates `release-manifest.txt` with the verified commit SHA and recommended image tag (`sha-<short_sha>`).
- Packages `Dockerfile`, `docker-compose.yml`, `.env.example`, `scripts/`, and CI/CD docs into a downloadable artifact (`paylink-deployment-bundle-sha-<sha>`).
- **Infrastructure Reality Note:** No self-hosted GitHub runner is registered on team laptops. GitHub-hosted `ubuntu-latest` runners cannot directly SSH into or modify a student's local laptop Docker daemon, so actual local deployment runs via [`deploy-local.sh`](../scripts/deploy-local.sh) or [`deploy-local.ps1`](../scripts/deploy-local.ps1) (see [Deployment and Rollback Guide](./deployment-and-rollback.md)).

---

## 3. Code Quality (Checkstyle) Configuration

- Plugin: `maven-checkstyle-plugin:3.6.0` bound cleanly and invoked via `checkstyle:check` (`failsOnError=true`).
- Ruleset: [`config/checkstyle/checkstyle.xml`](../config/checkstyle/checkstyle.xml) enforces:
  - `AvoidStarImport`, `RedundantImport`, `UnusedImports`
  - `EqualsHashCode`, `EmptyBlock`, `NeedBraces`, `OneStatementPerLine`
  - `MissingOverride`, `StringLiteralEquality`, `SimplifyBooleanExpression`, `SimplifyBooleanReturn`
  - `FallThrough`, `DefaultComesLast`, `NoFinalizer`, `CovariantEquals`, `NewlineAtEndOfFile`
- [`config/checkstyle/suppressions.xml`](../config/checkstyle/suppressions.xml) isolates pre-existing untouched formatting in other team members' modules while enforcing full checks on Notifications, Reconciliation, Events, and new code.

---

## 4. JaCoCo Coverage Configuration (>70% Domain & 80% Core)

[`pom.xml`](../pom.xml) configures `jacoco-maven-plugin:0.8.13` with two verification gates during `verify`:

| Execution ID | Scope | Minimum Line Coverage |
|---|---|---|
| `scoped-check` | `account/service`, `wallet/service`, `pricing/service`, `common/idempotency`, `security` (excluding `JwtProperties*`) | **80% (`0.80`)** |
| `domain-coverage-check` | All domain packages: `account/service`, `biller/service`, `ledger/service`, `notifications/(service\|channel\|template\|event)`, `payment/(service\|state\|fraud\|retry)`, `pricing/service`, `reconciliation/service`, `wallet/service`, `events/(consumer\|publisher)` | **71% (`0.71` — strictly >70%)** |

No tests are excluded from coverage collection (`prepare-agent` records both unit and integration tests).

---

## 5. Security & Secrets Handling

- **Least-privilege permissions:** Top-level and job-level `permissions: contents: read` only (no write tokens requested).
- **Secrets hygiene:** GitHub Actions secrets (`CI_DB_USERNAME`, `CI_DB_PASSWORD`, `CI_MYSQL_ROOT_PASSWORD`, `CI_RABBITMQ_USERNAME`, `CI_RABBITMQ_PASSWORD`, `CI_JWT_SECRET`) are supported without printing secret values to logs; local overrides live in untracked `.env` (`.gitignore` excludes `.env`, `.env.local`, and `.deploy/`).
- **Non-root container:** `Dockerfile` creates and switches to an unprivileged `paylink` user in Stage 2.
