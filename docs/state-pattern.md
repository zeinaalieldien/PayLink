# State Pattern in PayLink



## 1. Overview



PayLink uses the State Design Pattern to manage the lifecycle of a payment.



A payment can move through different statuses, such as `INITIATED`, `FUNDS_HELD`, `SENT_TO_BILLER`, and `COMPLETED`.



Each status has its own rules that define which status can come next.



## 2. Problem Solved



Without the State Pattern, payment transition rules could be spread across many conditional statements in the payment service.



This would make the system harder to maintain and increase the risk of invalid transitions.



For example:

- A payment should not become `COMPLETED` before the wallet hold is settled.

- A `REJECTED` payment should not return to processing.

- A `FAILED` payment should not become `COMPLETED` directly.



The State Pattern keeps these rules organized by payment status.



## 3. How It Works



PayLink defines a common `PaymentState` interface.



Each concrete state implements this interface and provides:

- Its corresponding payment status.

- The statuses that can legally follow it.

- Additional conditions required for specific transitions.



`PaymentStateRegistry` stores the implementation associated with each status.



When a payment attempts to change status, the `Payment` entity retrieves its current state from the registry and validates the requested transition.



If the transition is not allowed, the system throws `InvalidPaymentTransitionException`.



## 4. Classes Involved



| Class | Responsibility |

|---|---|

| `PaymentState` | Defines the common state interface and transition validation methods. |

| `PaymentStateRegistry` | Maps each `PaymentStatus` to its concrete state implementation. |

| `InitiatedState` | Controls transitions from `INITIATED`. |

| `FundsHeldState` | Controls transitions from `FUNDS_HELD`. |

| `SentToBillerState` | Controls transitions from `SENT_TO_BILLER`. |

| `UnknownState` | Controls transitions from `UNKNOWN`. |

| `FailedState` | Controls transitions from `FAILED`. |

| `CompletedState` | Controls transitions from `COMPLETED`. |

| `RejectedState` | Represents the terminal `REJECTED` state. |

| `RefundedState` | Represents the terminal `REFUNDED` state. |

| `Payment` | Uses the registry to validate and apply status changes. |

| `PaymentStatus` | Defines the eight possible payment statuses. |



The concrete state classes are package-private final classes.



## 5. Invalid Transition Prevention



The `PaymentState` interface provides `canTransitionTo` and `validateTransition`.



The implementation checks whether the requested next status belongs to the current state's allowed status set.



The concrete state classes also check important payment conditions.



For example:



- `InitiatedState` requires a valid wallet hold transaction before allowing `FUNDS_HELD`.

- `SentToBillerState` requires funds to be settled before allowing `COMPLETED`.

- `UnknownState` allows resolution to `COMPLETED` or `FAILED`, subject to the required wallet conditions.

- `FailedState` requires the held funds to be released before allowing `REFUNDED`.

- `RejectedState` and `RefundedState` allow no further transitions.



This prevents a payment from reaching a status without satisfying its required conditions.



## 6. Example



Consider a payment that starts in `INITIATED`.



1. The wallet successfully holds the funds.

2. The payment moves to `FUNDS_HELD`.

3. The request is sent to the biller, so the payment moves to `SENT_TO_BILLER`.

4. The biller confirms success.

5. The wallet settles the hold.

6. The payment moves to `COMPLETED`.



If the system tries to move directly from `INITIATED` to `COMPLETED`, the transition is rejected because it is not allowed by the current state.



## 7. Benefits



- Keeps transition rules organized by status.

- Prevents invalid payment lifecycle transitions.

- Makes the payment lifecycle easier to understand.

- Makes it easier to add or update state-specific rules.

- Reduces the need to place all transition conditions inside one large service.



## 8. Actual Implementation Files



All paths below are relative to `src/main/java/com/paylink/paylink/`.



**State implementation:**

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



**Related payment classes:**

- `payment/entity/Payment.java`

- `payment/entity/PaymentStatus.java`



**Lifecycle coordination:**

- `payment/service/PaymentLifecycleService.java`


