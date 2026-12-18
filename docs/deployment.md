# PayLink Deployment Documentation

This guide documents the complete deployment architecture, configuration, startup, health verification, troubleshooting, shutdown, and rollback procedures for PayLink (`com.paylink:paylink`, Java 21, Spring Boot 4.2.0, MySQL 8.4, RabbitMQ 3.13).

---

## 1. Project Deployment Architecture

PayLink deploys as three containerized runtime services orchestrated by Docker Compose (`docker-compose.yml`) on a shared bridge network, with durable storage for MySQL and RabbitMQ:

```mermaid
flowchart TB
    Client["Client / Admin / Postman / CI"] -->|"HTTP :8080"| App["paylink-app\nSpring Boot 4.2.0 (Java 21 JRE, non-root user)\n/api/**, /actuator/health"]
    App -->|"JDBC :3306\nFlyway V1..V15"| MySQL["paylink-mysql\nMySQL 8.4\nVolume: mysql_data"]
    App -->|"AMQP :5672\nTopicExchange paylink.events + DLX"| RMQ["paylink-rabbitmq\nRabbitMQ 3.13 Management\nVolume: rabbitmq_data"]
    Admin["Operator"] -->|"Management UI :15672"| RMQ
```

- **Application (`paylink-app`)**: Multi-stage Docker image built from `Dockerfile` (`maven:3.9.9-eclipse-temurin-21` build stage -> `eclipse-temurin:21-jre-noble` runtime stage running as non-root user `paylink`).
- **Relational Database (`paylink-mysql`)**: MySQL `8.4` with persistent named volume `mysql_data` and automatic schema migrations (`V1` through `V15`) managed by Flyway at application startup.
- **Message Broker (`paylink-rabbitmq`)**: RabbitMQ `3.13-management-alpine` with persistent named volume `rabbitmq_data`, durable queues, and dead-letter queues.

---

## 2. Local Deployment Environment

### Prerequisites
- **Git**
- **Docker Engine / Docker Desktop** with **Docker Compose v2** (`docker compose version`)
- **Java 21** (optional for host-side Maven runs; containerized builds use `maven:3.9.9-eclipse-temurin-21`)
- **Ports available on localhost:** `8080` (App HTTP), `3306` (MySQL), `5672` (AMQP), `15672` (RabbitMQ Management UI)

### Preparing Credentials
Copy `.env.example` to `.env` when overriding defaults (never commit `.env`):

```bash
cp .env.example .env
```

PowerShell:
```powershell
Copy-Item .env.example .env
```

---

## 3. Docker and Docker Compose Architecture

### `Dockerfile` (Multi-Stage Build)
1. **Stage 1 (`build`):** Uses `maven:3.9.9-eclipse-temurin-21`, copies `pom.xml`, `mvnw`, `.mvn`, and `config/`, warms dependencies with `./mvnw -B dependency:go-offline`, copies `src/`, and packages `/app/target/*.jar` (`./mvnw -B clean package -DskipTests`, including Checkstyle `validate`).
2. **Stage 2 (`runtime`):** Uses `eclipse-temurin:21-jre-noble`, installs `curl` for healthchecks, creates unprivileged `paylink:paylink` user, copies `app.jar`, exposes `8080`, and defines:
   ```dockerfile
   HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=10 \
       CMD curl -fsS http://localhost:8080/actuator/health || exit 1
   ```

### `docker-compose.yml` Orchestration
- Starts `mysql` (`container_name: paylink-mysql`) and `rabbitmq` (`container_name: paylink-rabbitmq`) first.
- Configures `depends_on` on `app` (`container_name: paylink-app`) using `condition: service_healthy` for both `mysql` and `rabbitmq`.
- Uses `${APP_IMAGE:-paylink-app}:${IMAGE_TAG:-latest}` so deployments and rollbacks target immutable version tags cleanly.
- Persists database and broker state in named volumes `mysql_data` and `rabbitmq_data`.

---

## 4. Application Services

| Container Name | Image | Exposed Ports | Role |
| :--- | :--- | :--- | :--- |
| `paylink-mysql` | `mysql:8.4` | `3306:3306` | Transactional persistence (`paylink_db`), Flyway history (`V1`–`V15`), notification & reconciliation tables, `processed_broker_events`. |
| `paylink-rabbitmq` | `rabbitmq:3.13-management-alpine` | `5672:5672`, `15672:15672` | Async AMQP event broker (`paylink.events`, `paylink.notifications.queue`, `paylink.reconciliation.queue`, DLQs). |
| `paylink-app` | `paylink-app:<tag>` | `8080:8080` | PayLink Spring Boot API (Accounts, Wallets, Pricing, Billers, Payments, Notifications, Reconciliation, RabbitMQ Consumers). |

---

## 5. Database Configuration

- **Engine:** MySQL `8.4`
- **Database name:** `paylink_db` (overridable via `DB_NAME`)
- **JDBC URL (in Compose):** `jdbc:mysql://mysql:3306/${DB_NAME:-paylink_db}`
- **JDBC URL (host Maven tests):** `jdbc:mysql://localhost:3306/paylink_db` (default in `application.properties`)
- **Migrations:** Spring Boot runs Flyway automatically on startup (`spring.flyway.enabled=true`, `spring.flyway.validate-on-migrate=true`, `spring.jpa.hibernate.ddl-auto=none`) applying migrations `V1` through `V15` from `src/main/resources/db/migration/`.
- **MySQL Container Healthcheck:** `mysqladmin ping -h localhost -uroot -p"$MYSQL_ROOT_PASSWORD"` every `10s`.

---

## 6. Message Broker Configuration

- **Broker:** RabbitMQ `3.13-management-alpine`
- **Host in Compose:** `rabbitmq:5672` (host runs use `localhost:5672`)
- **Declared Exchanges & Queues** (`RabbitEventTopologyConfig`):
  - `paylink.events` (`TopicExchange`, durable)
  - `paylink.events.dlx` (`DirectExchange`, durable)
  - `paylink.notifications.queue` -> DLQ `paylink.notifications.dlq`
  - `paylink.reconciliation.queue` -> DLQ `paylink.reconciliation.dlq`
- **Reliability Settings** (`application.properties`):
  - `spring.rabbitmq.listener.simple.acknowledge-mode=manual`
  - `spring.rabbitmq.listener.simple.default-requeue-rejected=false`
  - `paylink.events.rabbitmq.enabled=${EVENTS_RABBITMQ_ENABLED:true}`
  - `paylink.events.consumer.max-attempts=${EVENT_CONSUMER_MAX_ATTEMPTS:3}`
- **RabbitMQ Healthcheck:** `rabbitmq-diagnostics -q ping` every `10s`.

---

## 7. Environment Variables

All runtime secrets and environment settings are externalized in `application.properties`, `docker-compose.yml`, and `.env.example`:

| Variable | Default (Dev/Compose) | Purpose |
| :--- | :--- | :--- |
| `APP_IMAGE` | `paylink-app` | Docker image repository/name |
| `IMAGE_TAG` | `latest` | Immutable tag used for deploy/rollback (e.g. `sha-<7>`) |
| `APP_PORT` | `8080` | Host HTTP port exposed for PayLink |
| `DB_NAME` | `paylink_db` | MySQL schema name |
| `DB_URL` | `jdbc:mysql://localhost:3306/paylink_db` (app) / `jdbc:mysql://mysql:3306/paylink_db` (Compose) | JDBC connection string |
| `DB_USERNAME` | `paylink_user` | Application database user |
| `DB_PASSWORD` | `paylink123` (override in `.env`) | Application database password |
| `MYSQL_ROOT_PASSWORD` | `root123` (override in `.env`) | MySQL root password for container initialization & ping |
| `RABBITMQ_HOST` | `localhost` (app) / `rabbitmq` (Compose) | RabbitMQ hostname |
| `RABBITMQ_PORT` | `5672` | RabbitMQ AMQP port |
| `RABBITMQ_USERNAME` | `paylink_mq` | RabbitMQ username |
| `RABBITMQ_PASSWORD` | `paylink_mq_pass` (override in `.env`) | RabbitMQ password |
| `JWT_SECRET` | Local 256-bit dev default (override in `.env`) | HMAC-SHA256 signing secret for JWT tokens |
| `EVENTS_RABBITMQ_ENABLED` | `true` | Enables RabbitMQ event forwarding and listeners |

---

## 8. Application Startup Process

### Option A: Quick Start (Two Commands after Clone)
```bash
cd PayLink
docker compose up -d --build
```

### Option B: Versioned Deployment Script (Recommended)
Tracked deployment scripts record `.deploy/previous-version`, tag the build, bring up dependencies, and run post-deploy health verification:

- **Linux / macOS / Git Bash:**
  ```bash
  ./scripts/deploy-local.sh
  ```
- **Windows PowerShell:**
  ```powershell
  .\scripts\deploy-local.ps1
  ```

### Startup Order
1. Docker starts `paylink-mysql` and `paylink-rabbitmq` and waits until both pass their container healthchecks.
2. Docker starts `paylink-app`.
3. Spring Boot initializes datasource connections -> executes Flyway validation/migrations (`V1`–`V15`) -> declares RabbitMQ topology (`RabbitEventTopologyConfig`) -> starts Tomcat on port `8080` -> Actuator `/actuator/health` transitions to `UP`.

---

## 9. Health Checks

PayLink uses Spring Boot Actuator (`/actuator/health` and `/actuator/info`, permitted anonymously in `SecurityConfig`) with `management.endpoint.health.show-components=always`.

### Automated Verification Script
- **Linux / macOS:**
  ```bash
  ./scripts/health-check.sh
  ```
- **Windows PowerShell:**
  ```powershell
  .\scripts\health-check.ps1
  ```

Both scripts fail with a non-zero exit code unless:
1. `paylink-mysql` and `paylink-rabbitmq` containers report `healthy`.
2. `paylink-app` is running/healthy.
3. `GET http://127.0.0.1:8080/actuator/health` returns JSON with `status == "UP"`, `components.db.status == "UP"`, and `components.rabbit.status == "UP"`.

### Direct Check
```bash
curl -s http://localhost:8080/actuator/health
```

Expected response shape:
```json
{
  "components": {
    "db": { "status": "UP" },
    "diskSpace": { "status": "UP" },
    "livenessState": { "status": "UP" },
    "ping": { "status": "UP" },
    "rabbit": { "status": "UP" },
    "readinessState": { "status": "UP" },
    "ssl": { "status": "UP" }
  },
  "groups": ["liveness", "readiness"],
  "status": "UP"
}
```

---

## 10. Logs and Troubleshooting

### Inspect Running Containers & Logs
```bash
docker compose ps
docker compose logs -f app
docker compose logs --tail=100 mysql
docker compose logs --tail=100 rabbitmq
```

### Common Failure Modes
- **Flyway checksum or migration failure:** Check `docker compose logs app` and inspect `flyway_schema_history` in MySQL:
  ```bash
  docker exec paylink-mysql mysql -u paylink_user -p"$DB_PASSWORD" paylink_db -e "SELECT installed_rank, version, description, success FROM flyway_schema_history ORDER BY installed_rank;"
  ```
- **RabbitMQ connection refused (`5672`):** Confirm `paylink-rabbitmq` is `healthy` (`docker inspect --format '{{.State.Health.Status}}' paylink-rabbitmq`) and check queues/DLQs at `http://localhost:15672`.
- **Port `8080` or `3306` already in use:** Override `APP_PORT` or `MYSQL_PORT` in `.env` or stop conflicting local services.
- **Unhealthy Actuator response:** Check whether `components.db.status` or `components.rabbit.status` is `DOWN` to isolate database vs broker connectivity immediately.

---

## 11. Shutdown Procedure

### Stop Only the Application Container (Keep Infra Running)
```bash
docker compose stop app
```

### Stop All Containers While Preserving Database & Broker Volumes
```bash
docker compose down
```

> **WARNING:** Never pass `-v` (`docker compose down -v`) on any environment containing data you want to keep, as `-v` destroys `mysql_data` and `rabbitmq_data` named volumes.

---

## 12. Rollback Procedure

Rollbacks replace **only** the `paylink-app` container with a previously built immutable image tag (`paylink-app:<previous-tag>`) while leaving `paylink-mysql`, `paylink-rabbitmq`, `mysql_data`, and `rabbitmq_data` untouched.

### Automated Rollback
- **Linux / macOS / Bash:**
  ```bash
  ./scripts/rollback-local.sh
  # Or specify an explicit previous tag:
  ./scripts/rollback-local.sh sha-abc1234
  ```
- **Windows PowerShell:**
  ```powershell
  .\scripts\rollback-local.ps1
  # Or specify an explicit previous tag:
  .\scripts\rollback-local.ps1 -Tag sha-abc1234
  ```

### Manual Steps Executed by Rollback
1. Verify `paylink-app:<previous-tag>` exists locally (`docker images paylink-app`).
2. Stop and remove only the faulty `app` container:
   ```bash
   docker compose stop app
   docker compose rm -f app
   ```
3. Start the previous image without rebuilding or restarting volumes/dependencies:
   ```bash
   IMAGE_TAG=<previous-tag> docker compose up -d --no-build --no-deps app
   docker tag paylink-app:<previous-tag> paylink-app:latest
   ```
4. Re-run health verification (`./scripts/health-check.sh` or `.\scripts\health-check.ps1`) and confirm `status`, `db`, and `rabbit` are all `UP`.
