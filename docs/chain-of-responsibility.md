# Chain of Responsibility in PayLink



## 1. Overview



PayLink uses the Chain of Responsibility Pattern to organize payment fraud checks.



Instead of placing all fraud conditions inside one large method, each rule is implemented separately. The fraud check service executes the rules in order and stops when a rule rejects the payment.



## 2. Problem Solved



Payment processing needs to check different conditions before creating a payment and holding wallet funds.



Combining all these conditions in one method would make the code difficult to maintain and extend.



The Chain of Responsibility Pattern separates each check into its own rule. This makes the fraud checking process more organized and allows new rules to be added without putting all the logic in one class.



## 3. Main Classes



| Class | Responsibility |

|---|---|

| `FraudCheckRule` | Defines the common interface for fraud rules. |

| `FraudCheckContext` | Carries the payment and customer information needed by the rules. |

| `FraudCheckService` | Executes the configured rules in order and handles rejected checks. |

| `FraudCheckException` | Represents a fraud rule rejection. |

| `HighAmountFraudRule` | Checks whether the payment amount is within the configured minimum and maximum. |

| `VelocityFraudRule` | Checks payment attempt frequency and temporary account blocking. |

| `DuplicateInFlightPaymentRule` | Checks for another matching payment that is still in progress. |

| `PaymentAttemptService` | Records payment attempts and manages temporary fraud blocks. |



## 4. Individual Fraud Rules



### 4.1 High Amount Rule



Class: `HighAmountFraudRule`



This rule checks whether the payment amount is within the configured limits.



Default configuration:

- Minimum amount: 5.00 EGP.

- Maximum amount: 10,000.00 EGP.



The rule rejects a payment if its amount is null, below the minimum, or above the maximum.



Configuration properties:

- `paylink.payment.fraud.minimum-amount`

- `paylink.payment.fraud.maximum-amount`



Rule name: `PAYMENT_AMOUNT_LIMIT`.



### 4.2 Velocity Rule



Class: `VelocityFraudRule`



This rule uses `PaymentAttemptService` to track payment attempts.



Default configuration:

- Maximum attempts: 5.

- Time window: 60 seconds.

- Temporary block duration: 10 minutes.



The service locks the customer's user record while registering an attempt. It checks whether the customer is already blocked and counts recent attempts.



If five attempts already exist within the configured window, the next attempt is blocked and a temporary block is applied.



A repeated attempt using the same customer and idempotency key is treated as a duplicate rather than a new attempt.



Configuration properties:

- `paylink.payment.fraud.max-attempts`

- `paylink.payment.fraud.window-seconds`

- `paylink.payment.fraud.block-minutes`



Rule name: `VELOCITY_LIMIT`.



### 4.3 Duplicate In-Flight Payment Rule



Class: `DuplicateInFlightPaymentRule`



This rule checks whether the same customer already has a matching payment for the same biller, service, and amount.



It checks payments in these statuses:

- `FUNDS_HELD`

- `SENT_TO_BILLER`

- `UNKNOWN`



The current request's idempotency key is excluded from this duplicate check.



If another matching in-flight payment exists, the rule rejects the request.



Rule name: `DUPLICATE_IN_FLIGHT_PAYMENT`.



## 5. Execution Order



The rules use Spring's `@Order` annotation:



| Order | Rule | Purpose |

|---|---|---|

| 1 | `HighAmountFraudRule` | Checks minimum and maximum payment amounts. |

| 2 | `VelocityFraudRule` | Checks attempt frequency and temporary blocks. |

| 3 | `DuplicateInFlightPaymentRule` | Detects matching payments already in progress. |



`FraudCheckService` receives a list of `FraudCheckRule` implementations and evaluates them in the injected order.



Fraud checks run in `PaymentProcessingService` before payment creation and wallet holding.



## 6. Rule Failure Behavior



Each rule implements:



```java

void evaluate(FraudCheckContext context);

```



If a rule detects a violation, it throws `FraudCheckException`.



`FraudCheckService` catches this exception, records an audit event with:

- Event type: `PAYMENT_FRAUD_REJECTED`

- Category: `FRAUD_CHECK`

- The rule name and rejection reason.



The exception is then rethrown. This stops the chain, so later rules are not executed and payment processing does not continue to wallet holding.



## 7. Benefits



- Each fraud rule has one clear responsibility.

- Rules can be maintained separately.

- Rules execute in a defined order.

- A failed check stops further processing.

- Additional rules can be introduced through the common interface.



## 8. Actual Implementation Files



All paths below are relative to `src/main/java/com/paylink/paylink/`.



**Fraud package:**

- `payment/fraud/FraudCheckRule.java`

- `payment/fraud/FraudCheckContext.java`

- `payment/fraud/FraudCheckException.java`

- `payment/fraud/FraudCheckService.java`

- `payment/fraud/HighAmountFraudRule.java`

- `payment/fraud/VelocityFraudRule.java`

- `payment/fraud/DuplicateInFlightPaymentRule.java`



**Supporting payment classes:**

- `payment/service/PaymentAttemptService.java`

- `payment/service/PaymentProcessingService.java`

- `payment/repository/PaymentAttemptRepository.java`

- `account/repository/UserRepository.java`



**Related database migration:**

- `src/main/resources/db/migration/V9__payment_fraud_protection.sql`


