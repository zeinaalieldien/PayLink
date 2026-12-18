# Observer Pattern in PayLink (Notifications Module)

## 1. Overview

PayLink uses the **Observer Design Pattern** (implemented via Spring's `ApplicationEventPublisher` and `@TransactionalEventListener` mechanism, evolved alongside RabbitMQ event listeners) to decouple **Payment Processing** from **Customer Notifications** and **Reconciliation**.

---

## 2. The Original Problem

When a customer payment completes (`COMPLETED`), fails (`FAILED` / `REFUNDED`), or enters an asynchronous `UNKNOWN` / pending state, customers must be notified across **SMS**, **Email**, and **Push** channels (`FR-26`).

Calling `NotificationService` directly inside `PaymentProcessingService` or `UnknownPaymentRetryService` creates tight coupling and reliability hazards:
1. Payment Processing would have to know about notification templates, customer contact resolution, and SMS/Email/Push adapters.
2. An exception or latency spike in a notification provider could roll back or block a committed financial payment transaction.
3. Adding new post-payment subscribers (such as Reconciliation event consumers or audit trackers) would require modifying core Payment service code on every feature addition.

---

## 3. Why the Observer Pattern Was Suitable

- **Decoupled Subject and Observers:** Payment services publish a state-change event (`PaymentStatusChangedEvent`) without holding references to concrete notification or reconciliation implementations.
- **Transactional Safety (`AFTER_COMMIT`):** Using Spring's `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)`, observers react **only after** the payment transaction commits in MySQL. Rolled-back transactions never dispatch false "payment completed" notifications.
- **Extensibility:** Multiple independent observers (`PaymentEventForwarder`, `PaymentDomainNotificationBridge`, `PaymentNotificationEventListener`) subscribe to payment lifecycle events without modifying Person 2's `PaymentProcessingService`.

---

## 4. Participating Classes

| Role (GoF Observer) | PayLink Class / Component | Package | Responsibility |
| :--- | :--- | :--- | :--- |
| **Subject / Publisher** | `PaymentProcessingService`, `UnknownPaymentRetryService`, `ApplicationEventPublisher` | `com.paylink.paylink.payment.*` | Publishes `com.paylink.paylink.payment.event.PaymentStatusChangedEvent` whenever a payment transitions status. |
| **Event Payload** | `payment.event.PaymentStatusChangedEvent`, `notifications.event.PaymentStatusChangedEvent` | `payment.event`, `notifications.event` | Immutable Java `record` carrying payment reference, customer ID, old/new status, amount, biller reference, and reason. |
| **Domain Event Observer (RabbitMQ Mode)** | `PaymentEventForwarder` | `events.publisher` | Observes committed `payment.event.PaymentStatusChangedEvent` and forwards typed events (`PaymentCompletedEvent`, `PaymentFailedEvent`, `NotificationRequestedEvent`, `PaymentStatusChangedEvent`) to RabbitMQ. |
| **Fallback Direct Observer (No-Broker Mode)** | `PaymentDomainNotificationBridge` | `notifications.event` | Active when `paylink.events.rabbitmq.enabled=false`; maps Payment statuses into `PaymentLifecycleStatus` and invokes `PaymentNotificationPort`. |
| **Direct Notification Event Observer** | `PaymentNotificationEventListener` | `notifications.event` | Observes direct `notifications.event.PaymentStatusChangedEvent` instances after commit and delegates to `PaymentNotificationPort`. |
| **Subscriber Target Interface** | `PaymentNotificationPort` (`NotificationServiceImpl`) | `notifications.event` / `notifications.service` | Processes notification creation, template rendering, channel dispatch, deduplication, and retries. |

---

## 5. How Payment Events Trigger Notifications

```mermaid
flowchart LR
    PS["PaymentProcessingService / UnknownPaymentRetryService\n(Subject)"] -->|"1. ApplicationEventPublisher.publishEvent(...)"| BUS["Spring ApplicationEventMulticaster"]
    BUS -->|"2a. @TransactionalEventListener AFTER_COMMIT\n(rabbitmq.enabled=true)"| FWD["PaymentEventForwarder\n(Observer -> Broker Producer)"]
    BUS -->|"2b. @TransactionalEventListener AFTER_COMMIT\n(rabbitmq.enabled=false)"| BR["PaymentDomainNotificationBridge\n(Fallback Direct Observer)"]
    FWD -->|"3. Persistent AMQP Events"| RMQ["RabbitMQ: paylink.events\n-> paylink.notifications.queue"]
    RMQ -->|"4. Distributed Consumer"| NC["NotificationEventConsumer"]
    NC --> PORT["PaymentNotificationPort"]
    BR --> PORT
    PORT --> NSVC["NotificationServiceImpl\n(SMS + Email + Push + Retries)"]
```

1. **Subject publishes event:** `PaymentProcessingService.publishStatusEvent(...)` calls `eventPublisher.publishEvent(new PaymentStatusChangedEvent(...))`.
2. **Wait for commit:** `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)` guarantees observers only execute once MySQL commits the payment row.
3. **Notify observers:**
   - With RabbitMQ enabled (`true`, default), `PaymentEventForwarder` publishes persistent events to RabbitMQ (`paylink.events`), and `NotificationEventConsumer` invokes `PaymentNotificationPort`.
   - With RabbitMQ disabled (`false`), `PaymentDomainNotificationBridge` invokes `PaymentNotificationPort` directly inside a `REQUIRES_NEW` transaction.
4. **Fault isolation:** Exceptions in `PaymentEventForwarder`, `PaymentDomainNotificationBridge`, or `PaymentNotificationEventListener` are caught and logged so notification errors never break payment processing.

---

## 6. Code Implementation

### Subject Publishing Status Transition (`PaymentProcessingService`)
```java
private void publishStatusEvent(Payment payment, PaymentStatus oldStatus, String reason) {
	eventPublisher.publishEvent(new PaymentStatusChangedEvent(
			payment.getPaymentId(),
			payment.getPaymentReference(),
			payment.getCustomerId(),
			oldStatus,
			payment.getStatus(),
			payment.getTotalAmount(),
			payment.getBillerReference(),
			reason,
			clock.instant()
	));
}
```

### Observer Listener (`PaymentNotificationEventListener`)
```java
@Component
public class PaymentNotificationEventListener {

	private final PaymentNotificationPort paymentNotificationPort;

	public PaymentNotificationEventListener(PaymentNotificationPort paymentNotificationPort) {
		this.paymentNotificationPort = paymentNotificationPort;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
	public void onPaymentStatusChanged(PaymentStatusChangedEvent event) {
		if (event == null) {
			return;
		}
		try {
			paymentNotificationPort.notifyPaymentStatus(event);
		} catch (RuntimeException ex) {
			log.error("Failed to process payment notification event for reference={}", event.paymentReference(), ex);
		}
	}
}
```

---

## 7. Relationship to the Event-Driven Architecture

The in-process **Observer Pattern** was the architectural stepping stone to PayLink's **RabbitMQ Event-Driven Architecture**:
- In Phase 2, Spring's in-JVM `ApplicationEventPublisher` decoupled Payment Processing from Notifications using an intra-process observer (`PaymentDomainNotificationBridge`).
- When evolving to RabbitMQ (`docs/event-driven-architecture.md` and `docs/adr/0002-event-driven-rabbitmq.md`), `PaymentProcessingService` did **not** need a single line changed: `PaymentEventForwarder` simply replaced `PaymentDomainNotificationBridge` as the active `AFTER_COMMIT` observer and bridged events onto durable RabbitMQ queues (`paylink.notifications.queue` and `paylink.reconciliation.queue`), extending local Observer semantics into durable, broker-backed pub/sub across bounded contexts.

---

## 8. Advantages and Limitations

### Advantages
- **Zero compile-time dependency** from Payment Processing to Notifications or Reconciliation.
- **Commit safety:** `AFTER_COMMIT` prevents phantom notifications for rolled-back transactions (`NotificationsPersistenceIntegrationTest.transactionalEventListenerFiresAfterCommitAndSkipsOnRollback`).
- **Open/Closed compliance:** New observers (e.g., forwarding to RabbitMQ) plug in cleanly without editing Payment service methods.

### Limitations (In-Process Observer Only)
- **Single-JVM volatility:** Without an external broker, unconsumed in-memory events vanish if the JVM crashes immediately after database commit.
- **No built-in Dead-Letter Queue or backpressure:** In-JVM observers lack durable queues and operator-inspectable DLQs—limitations directly solved by pairing the Observer forwarder with RabbitMQ in `com.paylink.paylink.events`.
