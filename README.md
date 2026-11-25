# PayLink

PayLink is a bill-payment and digital-wallet backend system for customers in Egypt, enabling utility bill payments (electricity, water, mobile top-ups, and internet services) as well as wallet operations and agent-assisted transactions. It focuses on financial integrity (ledger-backed balances, fund holds, idempotency, and safe timeout/retry/reconciliation handling) and extensible biller integrations.

- **Course:** CS251 — Advanced Software Engineering (Cairo University — Faculty of Computers and Artificial Intelligence)
- **Repository:** https://github.com/zeinaalieldien/PayLink

## Team Members & Roles

| ID | Name | Role |
| :--- | :--- | :--- |
| `20240228` | Zeina Ali Eldien Reda | Quality & DevOps Lead |
| `20240144` | Joudy Moamen | System Analyst & NFRs Lead |
| `20240238` | Salma Mohamed | Architecture & Data Lead |
| `20240108` | Alaa Ayman | Requirements & Product Lead |

## Project Documentation

- **Requirements Specification:** [`requirements.md`](./requirements.md) — Problem summary, stakeholders, functional user stories (`FR-1` to `FR-28`), non-functional requirements (`NFR-1` to `NFR-6`), and design decisions.
- **Full Phase 1 Report:** `PayLink Year Work Project.pdf` — Complete requirements, architecture & UML/ERD diagrams, testing evidence, and CI verification.
- **AI Prompt Log:** `Prompt_Log (1).pdf` — Documented AI interactions, prompt refinements, and verification verdicts.

## Quick Start (Docker)

To run the application and MySQL database locally from a clean clone:

```bash
git clone [https://github.com/zeinaalieldien/PayLink.git](https://github.com/zeinaalieldien/PayLink.git)
cd PayLink
docker compose up --build
