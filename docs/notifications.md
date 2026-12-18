# PayLink — Notifications Module & Retry Mechanism Documentation

**Scope:** Person 4 — Customer Notifications (`FR-26`), Bounded Retry Mechanism (`FR-23`), Templates, Mock Channel Providers, and Payment Event Integration (`V12__notifications.sql`, `V13__notification_retries.sql`).

---

## 1. Module Architecture

The `com.paylink.paylink.notifications` package follows PayLink's modular layered design and uses **Strategy**, **Adapter**, **Factory/Registry**, and **Event-Driven** patterns consistent with the rest of the repository (`pricing/`, `billers/adapter/`):

```mermaid
flowchart LR
    P["Payment Processing / Admin API"] -->|"ApplicationEventPublisher.publishEvent(payment.event.PaymentStatusChangedEvent)"| BR["PaymentDomainNotificationBridge\n(@TransactionalEventListener AFTER_COMMIT + REQUIRES_NEW)"]
    N["Direct Event"] -->|"notifications.event.PaymentStatusChangedEvent"| L["PaymentNotificationEventListener\n(@TransactionalEventListener AFTER_COMMIT + REQUIRES_NEW)"]
    BR --> PORT["PaymentNotificationPort"]
    L --> PORT
    PORT --> SVC["NotificationServiceImpl"]
    SVC --> TPL["NotificationTemplateRenderer"]
    SVC --> REPO["NotificationRepository (MySQL)"]
    SVC --> ATT["NotificationAttemptRepository (MySQL)"]
    SVC --> AUDIT["AuditService"]
    SVC --> FAC["NotificationChannelAdapterFactory"]
    FAC --> SMS_A["SmsNotificationAdapter"] --> SMS_P["SmsProvider (MockSmsProvider)"]
    FAC --> EMAIL_A["EmailNotificationAdapter"] --> EMAIL_P["EmailProvider (MockEmailProvider)"]
    FAC --> PUSH_A["PushNotificationAdapter"] --> PUSH_P["PushProvider (MockPushProvider)"]
    SCHED["NotificationRetryScheduler (@Scheduled)"] --> SVC
```

### Package Layout

| Subpackage | Main Classes | Responsibility |
| :--- | :--- | :--- |
| `entity` | `Notification`, `NotificationAttempt`, `NotificationChannel`, `NotificationType`, `NotificationStatus`, `NotificationAttemptOutcome` | JPA persistence models and enums (`SMS`, `EMAIL`, `PUSH`; `PENDING`, `DELIVERED`, `RETRY_SCHEDULED`, `UNDELIVERED`). |
| `repository` | `NotificationRepository`, `NotificationAttemptRepository` | Spring Data JPA queries by customer, payment reference, deduplication tuple, pessimistic locking (`findByIdForUpdate`), due retry/recovery lookup, and attempt history. |
| `dto` | `NotificationDtos` | Request and response records (`SendPaymentNotificationRequest`, `NotificationResponse`, `NotificationAttemptResponse`, `NotificationDispatchSummary`, `RetryBatchResponse`). |
| `template` | `NotificationTemplate`, `NotificationTemplateRenderer`, `PaymentCompletedTemplate`, `PaymentFailedTemplate`, `PaymentPendingTemplate`, `PaymentUnknownTemplate` | Reusable channel-aware message templates supporting `customerName`, `paymentReference`, `billerName`, `amount`, `currency`, and `failureReason`. |
| `channel` | `SmsProvider`, `EmailProvider`, `PushProvider`, `MockSmsProvider`, `MockEmailProvider`, `MockPushProvider`, `ProviderDeliveryOutcome`, `NotificationChannelAdapter`, `SmsNotificationAdapter`, `EmailNotificationAdapter`, `PushNotificationAdapter`, `NotificationChannelAdapterFactory` | Separate provider interfaces, safe local mock gateways distinguishing transient vs permanent failures, and adapter/factory dispatch layer. |
| `event` | `PaymentStatusChangedEvent`, `PaymentLifecycleStatus`, `PaymentNotificationPort`, `PaymentNotificationEventListener`, `PaymentDomainNotificationBridge` | Integration contract, post-commit Spring event listener, and bridge from Person 2's `payment.event.PaymentStatusChangedEvent`. |
| `service` | `NotificationService`, `NotificationServiceImpl`, `NotificationRetryScheduler` | Deduplication, persistence, dispatch, bounded 3-retry scheduling, restart recovery, attempt logging, and audit logging. |
| `controller` | `NotificationController`, `AdminNotificationController` | Customer history (`GET /api/notifications/me`) and Admin/Support query, attempt history (`GET /api/admin/notifications/{id}/attempts`), demo trigger, and retry endpoints (`/api/admin/notifications/**`). |
| `config` | `NotificationProperties`, `NotificationConfig` | Externalized configuration under `paylink.notifications.*`. |

---

## 2. Retry Lifecycle, Limit & Status Transitions (`FR-23`)

### Retry Limit
- **Initial attempt:** `attemptCount = 1`, `retryCount = 0` (`isRetry = false`).
- **Maximum retries after the initial attempt:** `maxRetries = 3` (total `maxAttempts = 4`: 1 initial attempt + up to 3 retry attempts).

### Status Transitions

```mermaid
stateDiagram-v2
    [*] --> PENDING: Persist notification record
    PENDING --> DELIVERED: Initial attempt succeeds (attemptCount=1, retryCount=0)
    PENDING --> RETRY_SCHEDULED: Transient failure or provider exception (retryCount < 3)
    PENDING --> UNDELIVERED: Permanent invalid request (non-retryable)
    RETRY_SCHEDULED --> DELIVERED: Retry succeeds (retryCount <= 3)
    RETRY_SCHEDULED --> RETRY_SCHEDULED: Retry fails and retryCount < 3
    RETRY_SCHEDULED --> UNDELIVERED: Retry #3 fails (retryCount == 3) or permanent failure
```

### Every Attempt Result Stored (`notification_attempts`)
Each dispatch (initial or retry) appends an immutable row to `notification_attempts` (`V13__notification_retries.sql`) recording:
- `attempt_number` (`1..4`) and `is_retry` (`false` for attempt 1, `true` for retries)
- `outcome` (`DELIVERED`, `TRANSIENT_FAILURE`, or `PERMANENT_FAILURE`)
- `provider_message_id` (on success) or `error_message` (on failure)
- `attempted_at` and scheduled `next_retry_at`

And `notifications` maintains `status`, `attempt_count`, `retry_count`, `max_retries`, `max_attempts`, `last_error`, `last_attempt_at`, `next_retry_at`, `delivered_at`, and optimistic `@Version`.

---

## 3. Error Handling, Non-Blocking Payment Completion & Restart Reliability

- **Non-Blocking Payment Completion:** `PaymentDomainNotificationBridge` and `PaymentNotificationEventListener` execute via `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)` with `@Transactional(propagation = Propagation.REQUIRES_NEW)` and catch any `RuntimeException`. Retries run asynchronously in `NotificationRetryScheduler` rather than sleeping inside payment threads, so payment completion is never blocked or rolled back by notification failures.
- **Provider Exceptions:** Any `RuntimeException` thrown by a channel adapter/provider is caught inside `NotificationServiceImpl`, logged, persisted in `notification_attempts` + `notifications.last_error`, and scheduled for retry (unless it is a permanent validation/configuration error).
- **Permanent Invalid Requests:** Missing/malformed recipients (or `permanentFailureMarker`) return `ProviderDeliveryOutcome.permanentFailure(...)` and transition immediately to `UNDELIVERED` without wasting retries.
- **Duplicate Event & Loop Protection:**
  - Unique constraint `uk_notifications_ref_type_channel` on `(payment_reference, notification_type, channel)` prevents duplicate notification records for repeated payment events.
  - `retryDueNotifications()` acquires a `PESSIMISTIC_WRITE` lock (`findByIdForUpdate`), skips terminal `DELIVERED` / `UNDELIVERED` rows, verifies `nextRetryAt <= now`, and enforces `retryCount < maxRetries` so infinite retry loops are impossible.
- **Application Restart Safety:** All state (`PENDING`, `RETRY_SCHEDULED`, `next_retry_at`, `attempt_count`, `retry_count`) is stored in MySQL. On startup/next scheduler tick, `NotificationRepository.findDueForRetryOrRecovery(now)` recovers both due `RETRY_SCHEDULED` rows and any `PENDING` rows left unfinished prior to restart.

---

## 4. Configuration (`application.properties`)

```properties
paylink.notifications.default-channels=${NOTIFICATION_DEFAULT_CHANNELS:SMS,EMAIL,PUSH}
paylink.notifications.retry.max-retries=${NOTIFICATION_MAX_RETRIES:3}
paylink.notifications.retry.delays-seconds=${NOTIFICATION_RETRY_DELAYS_SECONDS:30,60,120}
paylink.notifications.retry.initial-delay-seconds=${NOTIFICATION_RETRY_INITIAL_DELAY_SECONDS:30}
paylink.notifications.retry.backoff-multiplier=${NOTIFICATION_RETRY_BACKOFF_MULTIPLIER:2.0}
paylink.notifications.retry.scheduler-enabled=${NOTIFICATION_RETRY_SCHEDULER_ENABLED:true}
paylink.notifications.retry.initial-poll-delay-ms=${NOTIFICATION_RETRY_INITIAL_POLL_DELAY_MS:10000}
paylink.notifications.retry.poll-interval-ms=${NOTIFICATION_RETRY_POLL_INTERVAL_MS:30000}
```

- `delays-seconds` configures exact delays (in seconds) before retry #1 (`30s`), retry #2 (`60s`), and retry #3 (`120s`). If `delays-seconds` is cleared/empty, exponential backoff (`initialDelaySeconds * backoffMultiplier^retryIndex`) is used automatically.

---

## 5. Integrating Other Modules & Testing Mock Providers

### Payment Module Event Integration
Person 2's `PaymentProcessingService` and `UnknownPaymentRetryService` publish `com.paylink.paylink.payment.event.PaymentStatusChangedEvent`. `PaymentDomainNotificationBridge` listens post-commit and forwards `COMPLETED`, `FAILED`, `UNKNOWN` (and async `ACCEPTED`/`PENDING`), plus async callback `REFUNDED` from `SENT_TO_BILLER`/`UNKNOWN`, to `PaymentNotificationPort`.

### Simulating Failures Locally
- Transient (retryable) failure marker (`paylink.notifications.mock.failure-marker`, default `fail.mock`): e.g. `user@fail.mock.eg` fails transiently and retries up to 3 times before becoming `UNDELIVERED`.
- Permanent failure marker (`paylink.notifications.mock.permanent-failure-marker`, default `invalid.mock`): e.g. `user@invalid.mock.eg` (or blank/invalid email) marks `UNDELIVERED` immediately.

### Admin / Demo REST Endpoints
- `POST /api/admin/notifications/payment-events` (`ROLE_ADMIN`) — trigger a payment notification manually.
- `GET /api/admin/notifications/payment/{paymentReference}` (`ROLE_ADMIN`, `ROLE_SUPPORT`, `ROLE_REGULATOR`) — list notifications for a payment.
- `GET /api/admin/notifications/customer/{customerId}` (`ROLE_ADMIN`, `ROLE_SUPPORT`, `ROLE_REGULATOR`) — list notifications for a customer.
- `GET /api/admin/notifications/{notificationId}/attempts` (`ROLE_ADMIN`, `ROLE_SUPPORT`, `ROLE_REGULATOR`) — inspect every delivery attempt result.
- `GET /api/notifications/me` (`ROLE_CUSTOMER`) — customer views their own notifications.
- `POST /api/admin/notifications/{notificationId}/retry` (`ROLE_ADMIN`, `ROLE_SUPPORT`) — manually retry a notification.
- `POST /api/admin/notifications/retry-due` (`ROLE_ADMIN`) — run due retries immediately.

### Running Tests
```bash
.\mvnw.cmd clean verify
```
