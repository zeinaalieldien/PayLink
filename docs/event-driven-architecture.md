# PayLink Event-Driven Architecture (RabbitMQ)

This document explains how PayLink's **Notifications** and **Reconciliation** modules were evolved into an asynchronous, broker-backed event-driven architecture using **RabbitMQ**, durable queues, persistent messages, manual acknowledgments, duplicate-event protection, bounded retries, and Dead-Letter Queues (DLQs).

---

## 1. Before and After Architecture

### Before: In-Process Synchronous/In-JVM Bridge

```mermaid
flowchart LR
    P["Payment Processing Service"] -->|"In-JVM Spring Event"| B["PaymentDomainNotificationBridge"]
    B -->|"Direct Call (same JVM)"| N["Notifications Module"]
    R["Reconciliation Upload API"] -->|"Local DB Save Only"| RS["Reconciliation Service"]
```

- Events were restricted to the local Spring `ApplicationContext`.
- If notifications or reconciliation were scaled out or restarted while handling a burst, unqueued in-memory events could be dropped before persistence.
- Consumers were coupled to Spring bean lifecycle in the same JVM.

### After: Broker-Backed Event-Driven Architecture (RabbitMQ)

```mermaid
flowchart LR
    PS["Payment Processing Service"] -->|"1. Tx Commit + Spring Event"| PF["PaymentEventForwarder"]
    RS["Reconciliation Upload Service"] -->|"1. Tx Commit + SettlementReceivedEvent"| SF["SettlementEventForwarder"]

    PF -->|"2. Persistent JSON"| EX["TopicExchange: paylink.events"]
    SF -->|"2. Persistent JSON"| EX

    EX -->|"payment.completed / payment.failed / payment.status.changed / notification.requested"| NQ["Durable Queue: paylink.notifications.queue"]
    EX -->|"settlement.received / payment.completed / payment.failed"| RQ["Durable Queue: paylink.reconciliation.queue"]

    NQ -->|"3. Manual ACK + Retry"| NC["NotificationEventConsumer"]
    NC -->|"SMS / Email / Push"| NP["PaymentNotificationPort -> NotificationService"]
    NQ -.->|"NACK (requeue=false)"| DLX["DirectExchange: paylink.events.dlx"]

    RQ -->|"3. Manual ACK + Retry"| RC["ReconciliationEventConsumer"]
    RC -->|"Read-Only Audit / Optional Auto-Run"| RA["AuditService / ReconciliationService"]
    RQ -.->|"NACK (requeue=false)"| DLX

    DLX -->|"notifications.dlq"| NDLQ["Durable DLQ: paylink.notifications.dlq"]
    DLX -->|"reconciliation.dlq"| RDLQ["Durable DLQ: paylink.reconciliation.dlq"]
```

---

## 2. Why Event-Driven Architecture Was Selected

1. **Temporal Decoupling & Non-Blocking Payments:** Payment completion commits in MySQL first (`AFTER_COMMIT`), then publishes events asynchronously. Biller settlement or customer SMS/Email/Push failures never roll back or block payment completion.
2. **Module Independence:** Notifications and Reconciliation depend only on public event contracts (`PaymentCompletedEvent`, `PaymentFailedEvent`, `PaymentStatusChangedEvent`, `NotificationRequestedEvent`, `SettlementReceivedEvent`) and `PaymentNotificationPort` without modifying `payments` or `wallets` directly.
3. **Reliability Under Faults:** Durable exchanges/queues, persistent AMQP messages (`MessageDeliveryMode.PERSISTENT`), manual acknowledgments (`AcknowledgeMode.MANUAL`), consumer retries (`ConsumerRetryExecutor`), idempotency tracking (`processed_broker_events`), and Dead-Letter Queues ensure events are neither silently lost nor re-processed into duplicate notifications.
4. **Evolution Path Toward Service Split:** Moving Notifications or Reconciliation into standalone Spring Boot microservices requires no change to the `PaymentProcessingService` producer logic—only moving consumers to separate deployable units connected to the same RabbitMQ broker.

---

## 3. Alternatives Considered

| Alternative | Strengths | Why Not Chosen |
|---|---|---|
| Keep in-memory `@TransactionalEventListener` only | Zero extra infrastructure | Does not survive restarts/service splits; fails the broker/service-split requirement |
| Database polling (outbox table only) | Transactional DB guarantees without a broker | Adds polling latency and leaves modules coupled to a shared MySQL schema |
| Apache Kafka | High throughput partitioned event streaming | Overweight operational footprint (broker/controller state) for PayLink's team size and request/queue routing needs |
| **RabbitMQ (`TopicExchange` + DLX)** *(Selected)* | Native routing keys, durable queues, persistent messages, manual ACK/NACK + DLQ semantics, simple Docker + Spring AMQP setup | Requires running RabbitMQ alongside MySQL in Docker Compose and CI |

---

## 4. Event Catalog & Routing Topology

| Event Class | Source | Routing Key | Target Queue(s) |
|---|---|---|---|
| `PaymentCompletedEvent` | `PaymentEventForwarder` | `payment.completed` | `paylink.notifications.queue`, `paylink.reconciliation.queue` |
| `PaymentFailedEvent` | `PaymentEventForwarder` | `payment.failed` | `paylink.notifications.queue`, `paylink.reconciliation.queue` |
| `com.paylink.paylink.payment.event.PaymentStatusChangedEvent` | `PaymentEventForwarder` | `payment.status.changed` | `paylink.notifications.queue` |
| `NotificationRequestedEvent` | `PaymentEventForwarder` | `notification.requested` | `paylink.notifications.queue` |
| `SettlementReceivedEvent` | `SettlementEventForwarder` | `settlement.received` | `paylink.reconciliation.queue` |

### Dead-Letter Topology

- **Dead-Letter Exchange:** `paylink.events.dlx` (`DirectExchange`, durable)
- `paylink.notifications.queue` -> on `basicNack(requeue=false)` routes via `notifications.dlq` -> `paylink.notifications.dlq`
- `paylink.reconciliation.queue` -> on `basicNack(requeue=false)` routes via `reconciliation.dlq` -> `paylink.reconciliation.dlq`

---

## 5. Event Flow Sequence

```mermaid
sequenceDiagram
    participant Pay as PaymentProcessingService
    participant Fwd as PaymentEventForwarder
    participant RMQ as RabbitMQ (paylink.events)
    participant NC as NotificationEventConsumer
    participant DB as MySQL (notifications + processed_broker_events)
    participant DLQ as paylink.notifications.dlq

    Pay->>DB: Commit payment status (COMPLETED/FAILED/UNKNOWN)
    Pay-->>Fwd: Publish PaymentStatusChangedEvent (AFTER_COMMIT)
    Fwd->>RMQ: Persistent JSON events (non-blocking catch on outage)
    RMQ->>NC: Deliver message + deliveryTag
    NC->>DB: Check processed_broker_events (consumer_name, event_id)
    alt Already processed
        NC-->>RMQ: basicAck(deliveryTag)
    else First processing
        loop Up to max-attempts (default 3)
            NC->>DB: Create & send SMS/Email/Push via PaymentNotificationPort
        end
        alt Success
            NC->>DB: Insert processed_broker_events
            NC-->>RMQ: basicAck(deliveryTag)
        else Permanent error or retries exhausted
            NC-->>RMQ: basicNack(deliveryTag, requeue=false)
            RMQ->>DLQ: Route failed message via paylink.events.dlx
        end
    end
```

---

## 6. Advantages and Disadvantages

### Advantages
- Non-blocking payment completion even during external provider slowdowns or broker downtime (logged cleanly by forwarders).
- At-least-once broker delivery combined with **effective-once application processing** via `processed_broker_events` (`V15__event_consumption_log.sql`) and unique notification constraint `uk_notifications_ref_type_channel`.
- Inspectable failed events preserved safely in `paylink.notifications.dlq` and `paylink.reconciliation.dlq` rather than discarded or stuck in infinite redelivery loops.

### Disadvantages / Trade-offs
- Eventual consistency between payment commit and notification record creation (milliseconds under normal broker load).
- Operational dependency on RabbitMQ in Docker Compose (`paylink-rabbitmq`) and GitHub Actions CI, mitigated with container healthchecks (`rabbitmq-diagnostics -q ping`) and a `paylink.events.rabbitmq.enabled=false` fallback switch (`PaymentDomainNotificationBridge`).
