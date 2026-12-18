# ADR 0002: Evolving Notifications and Reconciliation to an Event-Driven Architecture via RabbitMQ

Status: **Accepted** (implemented across Events, Notifications, Reconciliation, Docker Compose, and GitHub Actions CI).

## Context
In PayLink's initial modular monolith, `PaymentProcessingService` published payment lifecycle updates (`com.paylink.paylink.payment.event.PaymentStatusChangedEvent`) to an in-memory Spring `@TransactionalEventListener` (`PaymentDomainNotificationBridge`) running in the same JVM, while `ReconciliationServiceImpl` ran purely synchronously without publishing or observing settlement events.

The project architecture explicitly requires **Notifications** and **Reconciliation** to evolve using a message broker, event bus, or service-based split so that:
1. Payment completion never blocks on or fails because of SMS/Email/Push notification delivery.
2. Modules remain decoupled via stable event contracts rather than sharing internal mutable state or modifying `payments`/`wallets`.
3. Events survive restarts, handle duplicate deliveries safely, and route unprocessable messages to Dead-Letter Queues (DLQs).

## Decision
We adopt **RabbitMQ** (`rabbitmq:3.13-management-alpine` via `spring-boot-starter-rabbitmq`) as PayLink's persistent message broker:
- `PaymentEventForwarder` and `SettlementEventForwarder` observe committed transactions (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`) and publish persistent JSON events (`PaymentCompletedEvent`, `PaymentFailedEvent`, `PaymentStatusChangedEvent`, `NotificationRequestedEvent`, `SettlementReceivedEvent`) to a durable `TopicExchange` (`paylink.events`).
- `NotificationEventConsumer` (`paylink.notifications.queue`) and `ReconciliationEventConsumer` (`paylink.reconciliation.queue`) process deliveries with `AcknowledgeMode.MANUAL`, bounded retries (`paylink.events.consumer.max-attempts=3`), database-backed idempotency (`processed_broker_events` via `V15__event_consumption_log.sql`), and non-requeued rejection (`basicNack(requeue=false)`) into durable Dead-Letter Queues (`paylink.notifications.dlq`, `paylink.reconciliation.dlq`) via `paylink.events.dlx`.
- `PaymentDomainNotificationBridge` stays guarded behind `paylink.events.rabbitmq.enabled=false` as a documented fallback when running without RabbitMQ.

## Alternatives

| Alternative | How It Works | For | Against |
| :--- | :--- | :--- | :--- |
| **A. Keep In-JVM Spring `@TransactionalEventListener` Only** | In-process observer bridge triggers `PaymentNotificationPort` synchronously/locally inside one Spring context. | Zero extra containers; minimal operational setup. | Events are volatile in memory; fails the message-broker/service-split brief; no durable queues or DLQ inspection; tight runtime coupling in one JVM. |
| **B. Database Outbox + Periodic `@Scheduled` Polling Table Only** | Persist events to a MySQL outbox table and poll every few seconds without an external broker. | Strong ACID persistence using MySQL only. | Adds continuous DB polling overhead, higher delivery latency, lacks native pub/sub routing keys, and keeps consumer modules coupled to shared DB polling locks. |
| **C. RabbitMQ Topic Exchange + Durable Queues + Manual ACK + DLX *(Chosen)*** | Forward committed domain events to RabbitMQ JSON queues consumed independently by Notifications & Reconciliation. | Native topic routing, persistent queues, manual ACK/NACK, DLQ fault isolation, clean path to standalone microservices. | Adds `paylink-rabbitmq` container dependency in Docker Compose and CI. |
| **D. Apache Kafka Event Streaming** | Append-only partitioned topic log with consumer groups. | High-throughput partitioned replay and log retention. | Operational complexity (KRaft/broker configuration, manual DLQ topic patterns) disproportionate to PayLink's 4-person university team and workload. |

## Advantages
- **Temporal decoupling & payment resilience:** Broker outages are logged in forwarders without rolling back or delaying payment completion.
- **At-least-once broker delivery with effective-once processing:** Durable queues + persistent messages prevent event loss, while `processed_broker_events` (`V15`) and `uk_notifications_ref_type_channel` prevent duplicate customer notifications on redelivery.
- **Dead-letter observability:** Permanently malformed messages and exhausted retry failures are isolated in `paylink.notifications.dlq` and `paylink.reconciliation.dlq` rather than discarded or stuck in infinite requeue loops.
- **Service-split readiness:** Extracting Notifications or Reconciliation into standalone Spring Boot services later requires no changes to Payment producers—only moving consumers to separate deployable units.

## Disadvantages
- **Infrastructure footprint:** Local developer machines (`docker-compose.yml`) and CI (`.github/workflows/ci.yml`) must run and health-check `rabbitmq:3.13-management-alpine` alongside MySQL `8.4`.
- **Eventual consistency:** Notification rows in MySQL are created milliseconds asynchronously after payment commit rather than inside the synchronous HTTP payment call.
- **Serialization contract discipline:** Producers and consumers must keep shared event records (`events.model`, `payment.event`) backward-compatible and registered in `DefaultJacksonJavaTypeMapper` trusted packages.

## Consequences
- Added `spring-boot-starter-rabbitmq` and `spring-boot-starter-rabbitmq-test` in `pom.xml`.
- Added Flyway migration `V15__event_consumption_log.sql` for idempotent consumer tracking.
- Updated `docker-compose.yml`, `.github/workflows/ci.yml`, `application.properties`, and Actuator `/actuator/health` probes (`db` + `rabbit`) to verify RabbitMQ readiness before and after deployment.
- Preserved an explicit fallback switch (`paylink.events.rabbitmq.enabled=false`) for isolated unit/fallback testing (`PaymentDomainNotificationBridge`).
