

# Payment Lifecycle



## 1. Overview



PayLink uses eight payment statuses to represent the progress of a bill payment. The State Pattern controls which status transitions are allowed.



## 2. Payment Statuses



| Status | Meaning |

|---|---|

| `INITIATED` | Payment record created; wallet funds not yet held. |

| `FUNDS_HELD` | Required amount reserved in the customer's wallet. |

| `SENT_TO_BILLER` | Payment request sent to the external biller. |

| `COMPLETED` | Biller confirmed success and wallet hold was settled. |

| `FAILED` | Biller confirmed failure; held funds are awaiting release. |

| `UNKNOWN` | Final biller result is uncertain; funds remain held while the result is checked. |

| `REJECTED` | Payment rejected before proceeding, for example, when the wallet hold fails. |

| `REFUNDED` | Held funds released or a completed payment refunded. |



## 3. Allowed Transitions



| Current Status | Allowed Next Status |

|---|---|

| `INITIATED` | `FUNDS_HELD`, `REJECTED` |

| `FUNDS_HELD` | `SENT_TO_BILLER` |

| `SENT_TO_BILLER` | `COMPLETED`, `FAILED`, `UNKNOWN` |

| `UNKNOWN` | `COMPLETED`, `FAILED` |

| `FAILED` | `REFUNDED` |

| `COMPLETED` | `REFUNDED` |

| `REJECTED` | None |

| `REFUNDED` | None |



Additional transition conditions:



- `INITIATED` to `FUNDS_HELD`: a hold transaction ID must exist.

- `INITIATED` to `REJECTED`: funds must not already be held.

- `FUNDS_HELD` to `SENT_TO_BILLER`: funds must still be held.

- `SENT_TO_BILLER` to `COMPLETED`: funds must no longer be held, and a settlement transaction ID must exist.

- `SENT_TO_BILLER` to `FAILED` or `UNKNOWN`: funds must still be held.

- `UNKNOWN` to `COMPLETED`: funds must no longer be held, and a settlement transaction ID must exist.

- `UNKNOWN` to `FAILED`: funds must still be held.

- `FAILED` to `REFUNDED`: funds must have been released, and a release transaction ID must exist.

- `COMPLETED` to `REFUNDED`: a refund transaction ID must exist.



## 4. Forbidden Transitions



Transitions not explicitly allowed by the current state are rejected.



Examples:



- `INITIATED` to `COMPLETED`

- `INITIATED` to `SENT_TO_BILLER`

- `FUNDS_HELD` to `COMPLETED`

- `FAILED` to `COMPLETED`

- `REJECTED` to `FUNDS_HELD`

- `REFUNDED` to `COMPLETED`

- `COMPLETED` to `FAILED`



`REJECTED` and `REFUNDED` are terminal states. They cannot transition to another status.



A repeated transition to the same status is treated as a duplicate rather than a new transition.



## 5. UNKNOWN Status Handling



`UNKNOWN` is used when PayLink cannot confirm whether the external biller completed the payment.



A timeout or missing response does not necessarily mean that the payment failed.



PayLink handles this situation as follows:



1. The payment moves to `UNKNOWN`.

2. The wallet funds remain held.

3. The retry service checks the payment status if the biller supports status inquiry.

4. If the biller confirms success, the payment moves to `COMPLETED` and the wallet hold is settled.

5. If the biller confirms failure, the payment moves to `FAILED`, and the held funds are released.

6. If the result remains unknown, another status inquiry may be scheduled.

7. When the retry limit is reached, the payment can be escalated for reconciliation.



The default retry delays are 1, 5, and 15 minutes, with a maximum of three attempts.



If the biller does not support status inquiry, the payment is escalated instead of being resubmitted.



TopUpNet asynchronous callbacks can also resolve an unknown payment.



## 6. Failed Payment Refunds



When a biller confirms failure, PayLink first marks the payment as `FAILED`.



The system then calls the wallet module to release the previously held funds. After the release succeeds, the payment moves to `REFUNDED`.



The release operation uses an idempotency reference based on the payment ID.



A completed payment has a separate refund path. An approved refund of a completed payment uses the wallet refund operation and records the refund transaction before moving to `REFUNDED`.



Therefore, `REFUNDED` can represent either:



- A failed payment whose wallet hold was released.

- A completed payment whose settled amount was refunded.



## 7. Payment State Diagram



```mermaid

stateDiagram-v2

    [*] --> INITIATED



    INITIATED --> FUNDS_HELD: Wallet hold succeeds

    INITIATED --> REJECTED: Payment rejected



    FUNDS_HELD --> SENT_TO_BILLER: Request dispatched



    SENT_TO_BILLER --> COMPLETED: Biller confirms success

    SENT_TO_BILLER --> FAILED: Biller confirms failure

    SENT_TO_BILLER --> UNKNOWN: Timeout or uncertain result



    UNKNOWN --> COMPLETED: Retry or callback confirms success

    UNKNOWN --> FAILED: Retry or callback confirms failure



    FAILED --> REFUNDED: Held funds released

    COMPLETED --> REFUNDED: Approved refund processed



    REJECTED --> [*]

    REFUNDED --> [*]

```



## 8. Main Implementation Files



All paths below are relative to `src/main/java/com/paylink/paylink/`.



- `payment/entity/PaymentStatus.java`

- `payment/entity/Payment.java`

- `payment/state/PaymentState.java`

- `payment/state/PaymentStateRegistry.java`

- `payment/state/InitiatedState.java`

- `payment/state/FundsHeldState.java`

- `payment/state/SentToBillerState.java`

- `payment/state/UnknownState.java`

- `payment/state/FailedState.java`

- `payment/state/CompletedState.java`

- `payment/state/RejectedState.java`

- `payment/state/RefundedState.java`

- `payment/service/PaymentLifecycleService.java`

- `payment/retry/UnknownPaymentRetryService.java`

- `payment/retry/PaymentRetryPolicy.java`




