# PayLink

PayLink is a bill-payment and digital-wallet backend system for customers in Egypt, enabling utility bill payments (electricity, water, mobile top-ups, and internet services) as well as wallet operations and agent-assisted transactions. It focuses on financial integrity (ledger-backed balances, fund holds, idempotency, and safe timeout/retry/reconciliation handling), event-driven notifications, and extensible biller integrations.

- **Course:** CS251 — Advanced Software Engineering (Cairo University — Faculty of Computers and Artificial Intelligence)
- **Repository:** https://github.com/zeinaalieldien/PayLink

## Team Members & Roles

| ID | Name | Role |
| :--- | :--- | :--- |
| `20240228` | Zeina Ali Eldien Reda | Quality & DevOps Lead |
| `20240144` | Joudy Moamen | System Analyst & NFRs Lead |
| `20240238` | Salma Mohamed | Architecture & Data Lead |
| `20240108` | Alaa Ayman | Requirements & Product Lead |

## Quick Start (Two Commands After Cloning)

After cloning the repository (`git clone https://github.com/zeinaalieldien/PayLink.git`), start the complete stack (**MySQL 8.4**, **RabbitMQ 3.13**, and the **PayLink Spring Boot App** on port `8080`) with two commands:

```bash
cd PayLink
docker compose up -d --build
```

Verify application, database, and message broker health once started:

```bash
curl http://localhost:8080/actuator/health
```

- **App HTTP API & Actuator:** `http://localhost:8080` (`/actuator/health`)
- **RabbitMQ Management UI:** `http://localhost:15672`

For versioned deployments, environment overrides (`.env.example`), automated health verification, and zero-data-loss rollbacks, use [`scripts/deploy-local.sh`](./scripts/deploy-local.sh) / [`scripts/deploy-local.ps1`](./scripts/deploy-local.ps1) and [`scripts/rollback-local.sh`](./scripts/rollback-local.sh) / [`scripts/rollback-local.ps1`](./scripts/rollback-local.ps1).

## Project Documentation

### Core Requirements & Architecture
- **Requirements Specification:** [`requirements.md`](./requirements.md) — Problem summary, stakeholders, functional user stories (`FR-1` to `FR-28`), non-functional requirements (`NFR-1` to `NFR-6`), and design decisions.
- **Full Phase 1 Report:** `PayLink Year Work Project.pdf` — Complete requirements, architecture & UML/ERD diagrams, testing evidence, and CI verification.
- **AI Prompt Log:** `Prompt_Log (1).pdf` — Documented AI interactions, prompt refinements, and verification verdicts.

### Modules & Design Patterns
- **State Pattern (Payment Lifecycle):** [`docs/state-pattern.md`](./docs/state-pattern.md) & [`docs/payment-lifecycle.md`](./docs/payment-lifecycle.md)
- **Observer Pattern (Notifications):** [`docs/observer-pattern.md`](./docs/observer-pattern.md)
- **Notifications & Bounded Retry Mechanism (`FR-23`, `FR-26`):** [`docs/notifications.md`](./docs/notifications.md)
- **Financial Reconciliation Engine (`FR-23`):** [`docs/reconciliation.md`](./docs/reconciliation.md)
- **Event-Driven Architecture (RabbitMQ):** [`docs/event-driven-architecture.md`](./docs/event-driven-architecture.md)
- **ADR 0001 (Biller Port):** [`docs/adr/0001-biller-integration-port.md`](./docs/adr/0001-biller-integration-port.md)
- **ADR 0002 (Event-Driven RabbitMQ):** [`docs/adr/0002-event-driven-rabbitmq.md`](./docs/adr/0002-event-driven-rabbitmq.md)

### DevOps, CI/CD & Deployment
- **Complete Deployment Guide:** [`docs/deployment.md`](./docs/deployment.md)
- **Deployment Options Comparison:** [`docs/deployment-comparison.md`](./docs/deployment-comparison.md)
- **CI/CD Pipeline Documentation:** [`docs/cicd-pipeline.md`](./docs/cicd-pipeline.md)
- **Deployment & Rollback Scripts Runbook:** [`docs/deployment-and-rollback.md`](./docs/deployment-and-rollback.md)
- **Person 4 AI Prompt Log (Phase 2):** [`docs/prompt-log-person4.md`](./docs/prompt-log-person4.md)


### Project Demo Video
- **Complete Project Demo:** [Watch on Google Drive](https://drive.google.com/file/d/1QacYkhEtIk2fuVcziGzk_JKs07uJYb1e/view?usp=sharing)
